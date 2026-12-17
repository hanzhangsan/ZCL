#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <vulkan/vulkan.h>


#include <stdint.h>
#include <time.h>
// Monotonic CPU-side timings. These measure queue calls, not GPU execution.
static atomic_llong last_present_start;
static atomic_llong present_interval = -1;
static atomic_llong present_duration = -1;
static int64_t monotonic_ns(void) {
    struct timespec t;
    if (clock_gettime(CLOCK_MONOTONIC, &t) != 0) return -1;
    return (int64_t)t.tv_sec * 1000000000LL + t.tv_nsec;
}
__attribute__((visibility("default"))) void zcl_present_stats(int64_t *interval, int64_t *duration) {
    *interval = atomic_load(&present_interval);
    *duration = atomic_load(&present_duration);
}

// Keep SDL and LWJGL on the same vkGetInstanceProcAddr entry point. The system
// libvulkan still owns all handles, queues, and window surfaces.
static pthread_once_t loader_once = PTHREAD_ONCE_INIT;
static PFN_vkGetInstanceProcAddr loader_proc;
static PFN_vkEnumerateDeviceExtensionProperties system_extensions;
static PFN_vkGetPhysicalDeviceFeatures2 system_features;
static PFN_vkGetPhysicalDeviceProperties2 system_properties;
static PFN_vkCreateDevice system_create_device;
static PFN_vkGetPhysicalDeviceSurfaceCapabilitiesKHR system_surface_capabilities;
static PFN_vkGetDeviceProcAddr system_device_proc;
static PFN_vkCreateSwapchainKHR system_create_swapchain;
static PFN_vkQueuePresentKHR system_queue_present;
static atomic_bool surface_view_transform_compat;

// Minecraft queries/creates/presents its window swapchain on the render thread.
static _Thread_local VkSurfaceKHR checked_surface;
static _Thread_local VkSurfaceTransformFlagsKHR checked_transforms;
static _Thread_local VkSwapchainKHR compositor_rotated_swapchain;

static void load_system_vulkan(void) {
    void *loader = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!loader) return;
    loader_proc = (PFN_vkGetInstanceProcAddr) dlsym(loader, "vkGetInstanceProcAddr");
    system_extensions = (PFN_vkEnumerateDeviceExtensionProperties) dlsym(loader, "vkEnumerateDeviceExtensionProperties");
    system_features = (PFN_vkGetPhysicalDeviceFeatures2) dlsym(loader, "vkGetPhysicalDeviceFeatures2");
    system_properties = (PFN_vkGetPhysicalDeviceProperties2) dlsym(loader, "vkGetPhysicalDeviceProperties2");
    system_create_device = (PFN_vkCreateDevice) dlsym(loader, "vkCreateDevice");
    system_surface_capabilities = (PFN_vkGetPhysicalDeviceSurfaceCapabilitiesKHR)
            dlsym(loader, "vkGetPhysicalDeviceSurfaceCapabilitiesKHR");
    system_device_proc = (PFN_vkGetDeviceProcAddr) dlsym(loader, "vkGetDeviceProcAddr");
    system_create_swapchain = (PFN_vkCreateSwapchainKHR) dlsym(loader, "vkCreateSwapchainKHR");
    system_queue_present = (PFN_vkQueuePresentKHR) dlsym(loader, "vkQueuePresentKHR");
}

static VkExtensionProperties *extensions_for(VkPhysicalDevice gpu, uint32_t *count) {
    *count = 0;
    if (!system_extensions || system_extensions(gpu, NULL, count, NULL) != VK_SUCCESS || !*count) return NULL;
    VkExtensionProperties *list = calloc(*count, sizeof(*list));
    if (!list) return NULL;
    if (system_extensions(gpu, NULL, count, list) != VK_SUCCESS) {
        free(list);
        return NULL;
    }
    return list;
}

static int has_extension(const VkExtensionProperties *list, uint32_t count, const char *name) {
    for (uint32_t i = 0; i < count; ++i) {
        if (!strcmp(list[i].extensionName, name)) return 1;
    }
    return 0;
}

static int equivalent_divisor(VkPhysicalDevice gpu, const VkExtensionProperties *list, uint32_t count,
                              VkBool32 divisor, FILE *report) {
    if (has_extension(list, count, VK_EXT_VERTEX_ATTRIBUTE_DIVISOR_EXTENSION_NAME)
            || !has_extension(list, count, VK_KHR_VERTEX_ATTRIBUTE_DIVISOR_EXTENSION_NAME)
            || !system_properties || !divisor) return 0;
    VkPhysicalDeviceVertexAttributeDivisorPropertiesKHR limits = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VERTEX_ATTRIBUTE_DIVISOR_PROPERTIES_KHR,
    };
    VkPhysicalDeviceProperties2 properties = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2, .pNext = &limits,
    };
    system_properties(gpu, &properties);
    if (report) fprintf(report, "KHR divisor supportsNonZeroFirstInstance: %s\n",
                         limits.supportsNonZeroFirstInstance ? "yes" : "no");
    // KHR permits implementations that cannot reproduce the older EXT
    // firstInstance behavior. Only expose the alias on equivalent drivers.
    return limits.supportsNonZeroFirstInstance;
}

static int use_divisor_alias(VkPhysicalDevice gpu) {
    if (!system_features) return 0;
    uint32_t count;
    VkExtensionProperties *list = extensions_for(gpu, &count);
    if (!list) return 0;
    int alias = 0;
    if (has_extension(list, count, VK_KHR_VERTEX_ATTRIBUTE_DIVISOR_EXTENSION_NAME)
            && !has_extension(list, count, VK_EXT_VERTEX_ATTRIBUTE_DIVISOR_EXTENSION_NAME)) {
        VkPhysicalDeviceVertexAttributeDivisorFeaturesKHR divisor = {
            .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VERTEX_ATTRIBUTE_DIVISOR_FEATURES_KHR,
        };
        VkPhysicalDeviceFeatures2 features = {
            .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2, .pNext = &divisor,
        };
        system_features(gpu, &features);
        alias = equivalent_divisor(gpu, list, count, divisor.vertexAttributeInstanceRateDivisor, NULL);
    }
    free(list);
    return alias;
}

static VKAPI_ATTR VkResult VKAPI_CALL enumerate_extensions(VkPhysicalDevice gpu, const char *layer,
                                                           uint32_t *count, VkExtensionProperties *out) {
    if (layer || !use_divisor_alias(gpu)) return system_extensions(gpu, layer, count, out);
    uint32_t capacity = out ? *count : 0;
    VkResult result = system_extensions(gpu, NULL, count, out);
    if (result != VK_SUCCESS) return result;
    if (out) {
        if (*count == capacity) return VK_INCOMPLETE;
        VkExtensionProperties *alias = &out[*count];
        snprintf(alias->extensionName, sizeof(alias->extensionName), "%s",
                 VK_EXT_VERTEX_ATTRIBUTE_DIVISOR_EXTENSION_NAME);
        alias->specVersion = VK_EXT_VERTEX_ATTRIBUTE_DIVISOR_SPEC_VERSION;
    }
    ++*count;
    return VK_SUCCESS;
}

static VKAPI_ATTR VkResult VKAPI_CALL create_device(VkPhysicalDevice gpu, const VkDeviceCreateInfo *info,
                                                   const VkAllocationCallbacks *allocator, VkDevice *device) {
    int needs_alias = 0;
    int has_khr = 0;
    for (uint32_t i = 0; i < info->enabledExtensionCount; ++i) {
        const char *name = info->ppEnabledExtensionNames[i];
        needs_alias |= !strcmp(name, VK_EXT_VERTEX_ATTRIBUTE_DIVISOR_EXTENSION_NAME);
        has_khr |= !strcmp(name, VK_KHR_VERTEX_ATTRIBUTE_DIVISOR_EXTENSION_NAME);
    }
    if (!needs_alias || !use_divisor_alias(gpu)) return system_create_device(gpu, info, allocator, device);
    const char **names = calloc(info->enabledExtensionCount, sizeof(*names));
    if (!names) return VK_ERROR_OUT_OF_HOST_MEMORY;
    VkDeviceCreateInfo mapped = *info;
    mapped.ppEnabledExtensionNames = names;
    mapped.enabledExtensionCount = 0;
    for (uint32_t i = 0; i < info->enabledExtensionCount; ++i) {
        const char *name = info->ppEnabledExtensionNames[i];
        if (!strcmp(name, VK_EXT_VERTEX_ATTRIBUTE_DIVISOR_EXTENSION_NAME)) {
            if (has_khr) continue;
            has_khr = 1;
            name = VK_KHR_VERTEX_ATTRIBUTE_DIVISOR_EXTENSION_NAME;
        }
        names[mapped.enabledExtensionCount++] = name;
    }
    VkResult result = system_create_device(gpu, &mapped, allocator, device);
    free(names);
    return result;
}

/*
 * Minecraft renders an upright desktop image but sets Android's physical
 * rotation as preTransform. Ask Android to do the rotation instead. Keep the
 * actual capabilities visible and scope the fix to the created swapchain.
 */
static VKAPI_ATTR VkResult VKAPI_CALL get_surface_compat(
        VkPhysicalDevice gpu, VkSurfaceKHR surface, VkSurfaceCapabilitiesKHR *caps) {
    VkResult result = system_surface_capabilities(gpu, surface, caps);
    checked_surface = result == VK_SUCCESS ? surface : VK_NULL_HANDLE;
    checked_transforms = result == VK_SUCCESS ? caps->supportedTransforms : 0;
    return result;
}

static int surface_compat_enabled(void);

static VKAPI_ATTR VkResult VKAPI_CALL create_swapchain_compat(
        VkDevice device, const VkSwapchainCreateInfoKHR *info,
        const VkAllocationCallbacks *allocator, VkSwapchainKHR *swapchain) {
    if (!surface_compat_enabled() || info->surface != checked_surface
            || !(checked_transforms & VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR)
            || info->preTransform == VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR) {
        VkResult result = system_create_swapchain(device, info, allocator, swapchain);
        if (result == VK_SUCCESS) compositor_rotated_swapchain = VK_NULL_HANDLE;
        return result;
    }
    VkSwapchainCreateInfoKHR adjusted = *info;
    adjusted.preTransform = VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;
    VkResult result = system_create_swapchain(device, &adjusted, allocator, swapchain);
    if (result == VK_SUCCESS) {
        compositor_rotated_swapchain = *swapchain;
        __android_log_print(ANDROID_LOG_INFO, "ZCLGraphics",
                "SurfaceView swapchain preTransform: 0x%x -> identity (extent %ux%u)",
                (unsigned) info->preTransform, info->imageExtent.width, info->imageExtent.height);
    }
    return result;
}

static VKAPI_ATTR VkResult VKAPI_CALL present_compat(VkQueue queue, const VkPresentInfoKHR *info) {
    int64_t start = monotonic_ns();
    int64_t previous = atomic_exchange(&last_present_start, start);
    VkResult result = system_queue_present(queue, info);
    int64_t end = monotonic_ns();
    if (start >= 0 && previous > 0 && start >= previous)
        atomic_store(&present_interval, start - previous);
    if (start >= 0 && end >= start) atomic_store(&present_duration, end - start);
    // Android reports SUBOPTIMAL for a transform mismatch at presentation.
    // That's intentional here. Do not suppress OUT_OF_DATE or any real error.
    if (result == VK_SUBOPTIMAL_KHR && info->swapchainCount == 1
            && compositor_rotated_swapchain != VK_NULL_HANDLE
            && info->pSwapchains[0] == compositor_rotated_swapchain
            && (!info->pResults || info->pResults[0] == VK_SUBOPTIMAL_KHR)) {
        if (info->pResults) info->pResults[0] = VK_SUCCESS;
        return VK_SUCCESS;
    }
    return result;
}

static int surface_compat_enabled(void) {
    return atomic_load(&surface_view_transform_compat) && system_surface_capabilities
            && system_device_proc && system_create_swapchain && system_queue_present;
}

static PFN_vkVoidFunction surface_device_override(const char *name, PFN_vkVoidFunction driver) {
    if (driver && system_queue_present && system_create_swapchain) {
        if (surface_compat_enabled() && !strcmp(name, "vkCreateSwapchainKHR")) return (PFN_vkVoidFunction) create_swapchain_compat;
        if (!strcmp(name, "vkQueuePresentKHR")) return (PFN_vkVoidFunction) present_compat;
    }
    return driver;
}

VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL vkGetDeviceProcAddr(VkDevice device, const char *name) {
    pthread_once(&loader_once, load_system_vulkan);
    return system_device_proc ? surface_device_override(name, system_device_proc(device, name)) : NULL;
}

JNIEXPORT void JNICALL
Java_com_zcl_client_GameActivity_nativeUseSurfaceViewTransformCompat(JNIEnv *env, jclass cls, jboolean enabled) {
    (void) env;
    (void) cls;
    atomic_store(&surface_view_transform_compat, enabled != JNI_FALSE);
}

VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL vkGetInstanceProcAddr(VkInstance instance, const char *name) {
    pthread_once(&loader_once, load_system_vulkan);
    if (!loader_proc) return NULL;
    PFN_vkVoidFunction driver = loader_proc(instance, name);
    if (!driver) return NULL;
    if (!strcmp(name, "vkGetInstanceProcAddr")) return (PFN_vkVoidFunction) vkGetInstanceProcAddr;
    if (system_extensions && !strcmp(name, "vkEnumerateDeviceExtensionProperties"))
        return (PFN_vkVoidFunction) enumerate_extensions;
    if (system_create_device && !strcmp(name, "vkCreateDevice")) return (PFN_vkVoidFunction) create_device;
    if (surface_compat_enabled()) {
        if (!strcmp(name, "vkGetPhysicalDeviceSurfaceCapabilitiesKHR"))
            return (PFN_vkVoidFunction) get_surface_compat;
        if (!strcmp(name, "vkGetDeviceProcAddr")) return (PFN_vkVoidFunction) vkGetDeviceProcAddr;
    }
    return surface_device_override(name, driver);
}

static int check_gpu(FILE *report, VkPhysicalDevice gpu) {
    uint32_t count;
    VkExtensionProperties *list = extensions_for(gpu, &count);
    if (!list) {
        fputs("Could not enumerate Vulkan device extensions.\n", report);
        return 0;
    }
    VkPhysicalDeviceVertexAttributeDivisorFeaturesKHR divisor = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VERTEX_ATTRIBUTE_DIVISOR_FEATURES_KHR,
    };
    VkPhysicalDeviceDynamicRenderingFeatures rendering = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DYNAMIC_RENDERING_FEATURES, .pNext = &divisor,
    };
    VkPhysicalDeviceSynchronization2Features sync = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SYNCHRONIZATION_2_FEATURES, .pNext = &rendering,
    };
    VkPhysicalDeviceVulkan12Features v12 = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES, .pNext = &sync,
    };
    VkPhysicalDeviceShaderDrawParametersFeatures draw = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_DRAW_PARAMETERS_FEATURES, .pNext = &v12,
    };
    VkPhysicalDeviceFeatures2 features = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2, .pNext = &draw,
    };
    VkPhysicalDeviceProperties2 properties = { .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2 };
    system_properties(gpu, &properties);
    uint32_t api = properties.properties.apiVersion;
    fprintf(report, "\nGPU: %s (vendor 0x%04x), Vulkan %u.%u.%u, driver 0x%08x\n",
            properties.properties.deviceName, properties.properties.vendorID, VK_API_VERSION_MAJOR(api),
            VK_API_VERSION_MINOR(api), VK_API_VERSION_PATCH(api), properties.properties.driverVersion);
    // The promoted feature structs are only available for devices with Vulkan 1.2.
    if (api < VK_API_VERSION_1_2) {
        fputs("Missing: Vulkan 1.2\n", report);
        free(list);
        return 0;
    }
    system_features(gpu, &features);
    int alias = equivalent_divisor(gpu, list, count, divisor.vertexAttributeInstanceRateDivisor, report);
    int missing = 0;
#define CHECK(name, condition) do { if (!(condition)) { fprintf(report, "Missing: %s\n", name); ++missing; } } while (0)
    const char *required[] = {
        VK_KHR_DYNAMIC_RENDERING_EXTENSION_NAME, VK_KHR_PUSH_DESCRIPTOR_EXTENSION_NAME,
        VK_KHR_SYNCHRONIZATION_2_EXTENSION_NAME, VK_KHR_SWAPCHAIN_EXTENSION_NAME,
    };
    for (size_t i = 0; i < sizeof(required) / sizeof(required[0]); ++i) {
        CHECK(required[i], has_extension(list, count, required[i]));
    }
    CHECK("VK_EXT_vertex_attribute_divisor (or equivalent KHR)", alias ||
          has_extension(list, count, VK_EXT_VERTEX_ATTRIBUTE_DIVISOR_EXTENSION_NAME));
    CHECK("multiDrawIndirect", features.features.multiDrawIndirect);
    CHECK("drawIndirectFirstInstance", features.features.drawIndirectFirstInstance);
    CHECK("samplerAnisotropy", features.features.samplerAnisotropy);
    CHECK("shaderDrawParameters", draw.shaderDrawParameters);
    CHECK("timelineSemaphore", v12.timelineSemaphore);
    CHECK("hostQueryReset", v12.hostQueryReset);
    CHECK("synchronization2", sync.synchronization2);
    CHECK("dynamicRendering", rendering.dynamicRendering);
    CHECK("vertexAttributeInstanceRateDivisor", divisor.vertexAttributeInstanceRateDivisor);
#undef CHECK
    fprintf(report, "26.3 Vulkan device feature check: %s\n", missing ? "incomplete" :
            alias ? "pass with KHR divisor alias" : "pass without alias");
    free(list);
    return missing ? 0 : (alias ? 2 : 1);
}

JNIEXPORT jint JNICALL
Java_com_zcl_client_GameActivity_nativeProbeGraphics(JNIEnv *env, jclass cls, jstring path) {
    (void) cls;
    const char *name = (*env)->GetStringUTFChars(env, path, NULL);
    if (!name) return 0;
    FILE *report = fopen(name, "w");
    (*env)->ReleaseStringUTFChars(env, path, name);
    if (!report) return 0;
    fputs("Minecraft Java 26.3 / system Vulkan preflight\n", report);
    fputs("Window-surface compatibility is checked separately by Minecraft.\n", report);
    fputs("OpenGL fallback requests desktop OpenGL 3.3 Core; this APK provides Android system EGL.\n", report);
    pthread_once(&loader_once, load_system_vulkan);
    int result = 0;
    if (loader_proc && system_features && system_properties && system_create_device) {
        PFN_vkCreateInstance create = (PFN_vkCreateInstance) loader_proc(NULL, "vkCreateInstance");
        VkApplicationInfo app = { .sType = VK_STRUCTURE_TYPE_APPLICATION_INFO, .apiVersion = VK_API_VERSION_1_2 };
        VkInstanceCreateInfo config = { .sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO, .pApplicationInfo = &app };
        VkInstance instance;
        VkResult status = create ? create(&config, NULL, &instance) : VK_ERROR_INITIALIZATION_FAILED;
        if (status == VK_SUCCESS) {
            PFN_vkEnumeratePhysicalDevices enumerate =
                (PFN_vkEnumeratePhysicalDevices) loader_proc(instance, "vkEnumeratePhysicalDevices");
            PFN_vkDestroyInstance destroy = (PFN_vkDestroyInstance) loader_proc(instance, "vkDestroyInstance");
            uint32_t count = 0;
            if (enumerate && enumerate(instance, &count, NULL) == VK_SUCCESS && count) {
                VkPhysicalDevice *devices = calloc(count, sizeof(*devices));
                if (devices && enumerate(instance, &count, devices) == VK_SUCCESS) {
                    for (uint32_t i = 0; i < count; ++i) result |= check_gpu(report, devices[i]);
                }
                free(devices);
            } else {
                fputs("No Vulkan physical devices.\n", report);
            }
            if (destroy) destroy(instance, NULL);
        } else {
            fprintf(report, "Vulkan instance creation failed: %d\n", status);
        }
    } else {
        fputs("System Vulkan entry points unavailable.\n", report);
    }
    fclose(report);
    __android_log_print(ANDROID_LOG_INFO, "ZCLGraphics", "Vulkan preflight result=%d", result);
    return result;
}
