#include <jni.h>
#include <android/log.h>
#include <SDL3/SDL.h>
#include <SDL3/SDL_vulkan.h>
#include <vulkan/vulkan.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define LOG_TAG "ZCLG1"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static char g_err[1024];

static VkCompositeAlphaFlagBitsKHR pick_composite_alpha(VkCompositeAlphaFlagsKHR flags) {
    const VkCompositeAlphaFlagBitsKHR order[] = {
        VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR,
        VK_COMPOSITE_ALPHA_PRE_MULTIPLIED_BIT_KHR,
        VK_COMPOSITE_ALPHA_POST_MULTIPLIED_BIT_KHR,
        VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR,
    };
    for (size_t i = 0; i < sizeof(order) / sizeof(order[0]); ++i) {
        if (flags & order[i]) return order[i];
    }
    return VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR;
}

static VkPresentModeKHR pick_present_mode(uint32_t count, const VkPresentModeKHR *modes) {
    for (uint32_t i = 0; i < count; ++i) {
        if (modes[i] == VK_PRESENT_MODE_FIFO_KHR) return VK_PRESENT_MODE_FIFO_KHR;
    }
    return count > 0 ? modes[0] : VK_PRESENT_MODE_FIFO_KHR;
}

JNIEXPORT jstring JNICALL
Java_com_zcl_client_GameActivity_nativeRunSdlVulkanDemo(JNIEnv *env, jobject thiz) {
    (void) thiz;
    SDL_Window *window = NULL;
    VkInstance instance = VK_NULL_HANDLE;
    VkSurfaceKHR surface = VK_NULL_HANDLE;
    VkDevice device = VK_NULL_HANDLE;
    VkQueue queue = VK_NULL_HANDLE;
    VkSwapchainKHR swapchain = VK_NULL_HANDLE;
    VkCommandPool commandPool = VK_NULL_HANDLE;
    VkCommandBuffer commandBuffer = VK_NULL_HANDLE;
    VkSemaphore imageAvailable = VK_NULL_HANDLE;
    VkSemaphore renderFinished = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    VkImage *images = NULL;
    uint8_t *initialized = NULL;
    uint32_t imageCount = 0;
    uint32_t queueFamily = UINT32_MAX;
    VkFormat format = VK_FORMAT_UNDEFINED;
    VkColorSpaceKHR colorSpace = VK_COLOR_SPACE_SRGB_NONLINEAR_KHR;
    VkExtent2D extent = {0, 0};
    VkSurfaceTransformFlagBitsKHR preTransform = VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;
    int frames = 0;

    g_err[0] = '\0';

    if (!SDL_Init(SDL_INIT_VIDEO)) {
        snprintf(g_err, sizeof(g_err), "FAIL: SDL_Init: %s", SDL_GetError());
        goto cleanup;
    }

    window = SDL_CreateWindow("ZCL G1", 960, 540, SDL_WINDOW_VULKAN);
    if (!window) {
        snprintf(g_err, sizeof(g_err), "FAIL: SDL_CreateWindow: %s", SDL_GetError());
        goto cleanup;
    }

    if (!SDL_Vulkan_LoadLibrary(NULL)) {
        snprintf(g_err, sizeof(g_err), "FAIL: SDL_Vulkan_LoadLibrary: %s", SDL_GetError());
        goto cleanup;
    }

    Uint32 extCount = 0;
    const char *const *exts = SDL_Vulkan_GetInstanceExtensions(&extCount);
    if (!exts || extCount == 0) {
        snprintf(g_err, sizeof(g_err), "FAIL: SDL_Vulkan_GetInstanceExtensions: %s", SDL_GetError());
        goto cleanup;
    }

    VkApplicationInfo appInfo;
    memset(&appInfo, 0, sizeof(appInfo));
    appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    appInfo.pApplicationName = "ZCL G1";
    appInfo.applicationVersion = VK_MAKE_VERSION(0, 1, 0);
    appInfo.pEngineName = "ZCL";
    appInfo.engineVersion = VK_MAKE_VERSION(0, 1, 0);
    appInfo.apiVersion = VK_API_VERSION_1_3;

    VkInstanceCreateInfo instanceInfo;
    memset(&instanceInfo, 0, sizeof(instanceInfo));
    instanceInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    instanceInfo.pApplicationInfo = &appInfo;
    instanceInfo.enabledExtensionCount = extCount;
    instanceInfo.ppEnabledExtensionNames = exts;

    VkResult vr = vkCreateInstance(&instanceInfo, NULL, &instance);
    if (vr != VK_SUCCESS) {
        snprintf(g_err, sizeof(g_err), "FAIL: vkCreateInstance=%d", (int) vr);
        goto cleanup;
    }

    if (!SDL_Vulkan_CreateSurface(window, instance, NULL, &surface)) {
        snprintf(g_err, sizeof(g_err), "FAIL: SDL_Vulkan_CreateSurface: %s", SDL_GetError());
        goto cleanup;
    }
    LOGI("Vulkan surface created: %p", (void *) surface);

    uint32_t deviceCount = 0;
    vkEnumeratePhysicalDevices(instance, &deviceCount, NULL);
    if (deviceCount == 0) {
        snprintf(g_err, sizeof(g_err), "FAIL: no Vulkan physical devices");
        goto cleanup;
    }
    VkPhysicalDevice *devices = (VkPhysicalDevice *) calloc(deviceCount, sizeof(VkPhysicalDevice));
    if (!devices) {
        snprintf(g_err, sizeof(g_err), "FAIL: calloc devices");
        goto cleanup;
    }
    vkEnumeratePhysicalDevices(instance, &deviceCount, devices);

    VkPhysicalDevice physical = VK_NULL_HANDLE;
    for (uint32_t d = 0; d < deviceCount; ++d) {
        uint32_t familyCount = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(devices[d], &familyCount, NULL);
        VkQueueFamilyProperties *families = (VkQueueFamilyProperties *) calloc(familyCount, sizeof(VkQueueFamilyProperties));
        if (!families) continue;
        vkGetPhysicalDeviceQueueFamilyProperties(devices[d], &familyCount, families);
        for (uint32_t f = 0; f < familyCount; ++f) {
            VkBool32 present = VK_FALSE;
            vkGetPhysicalDeviceSurfaceSupportKHR(devices[d], f, surface, &present);
            if ((families[f].queueFlags & VK_QUEUE_GRAPHICS_BIT) && present) {
                physical = devices[d];
                queueFamily = f;
                break;
            }
        }
        free(families);
        if (physical) break;
    }
    free(devices);
    if (!physical) {
        snprintf(g_err, sizeof(g_err), "FAIL: no graphics+present queue family");
        goto cleanup;
    }

    VkPhysicalDeviceProperties props;
    vkGetPhysicalDeviceProperties(physical, &props);
    LOGI("device: %s api=%u.%u.%u driver=0x%x", props.deviceName,
         VK_API_VERSION_MAJOR(props.apiVersion), VK_API_VERSION_MINOR(props.apiVersion),
         VK_API_VERSION_PATCH(props.apiVersion), props.driverVersion);

    float priority = 1.0f;
    VkDeviceQueueCreateInfo queueInfo;
    memset(&queueInfo, 0, sizeof(queueInfo));
    queueInfo.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
    queueInfo.queueFamilyIndex = queueFamily;
    queueInfo.queueCount = 1;
    queueInfo.pQueuePriorities = &priority;

    const char *deviceExts[] = {VK_KHR_SWAPCHAIN_EXTENSION_NAME};
    VkDeviceCreateInfo deviceInfo;
    memset(&deviceInfo, 0, sizeof(deviceInfo));
    deviceInfo.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
    deviceInfo.queueCreateInfoCount = 1;
    deviceInfo.pQueueCreateInfos = &queueInfo;
    deviceInfo.enabledExtensionCount = 1;
    deviceInfo.ppEnabledExtensionNames = deviceExts;

    vr = vkCreateDevice(physical, &deviceInfo, NULL, &device);
    if (vr != VK_SUCCESS) {
        snprintf(g_err, sizeof(g_err), "FAIL: vkCreateDevice=%d", (int) vr);
        goto cleanup;
    }
    vkGetDeviceQueue(device, queueFamily, 0, &queue);

    VkSurfaceCapabilitiesKHR caps;
    vkGetPhysicalDeviceSurfaceCapabilitiesKHR(physical, surface, &caps);
    preTransform = caps.currentTransform;

    uint32_t formatCount = 0;
    vkGetPhysicalDeviceSurfaceFormatsKHR(physical, surface, &formatCount, NULL);
    VkSurfaceFormatKHR *formats = (VkSurfaceFormatKHR *) calloc(formatCount, sizeof(VkSurfaceFormatKHR));
    if (formatCount > 0 && formats) {
        vkGetPhysicalDeviceSurfaceFormatsKHR(physical, surface, &formatCount, formats);
        format = formats[0].format;
        colorSpace = formats[0].colorSpace;
        for (uint32_t i = 0; i < formatCount; ++i) {
            if (formats[i].format == VK_FORMAT_B8G8R8A8_UNORM) {
                format = formats[i].format;
                colorSpace = formats[i].colorSpace;
                break;
            }
        }
        free(formats);
    }
    if (format == VK_FORMAT_UNDEFINED) {
        snprintf(g_err, sizeof(g_err), "FAIL: no surface format");
        goto cleanup;
    }

    uint32_t modeCount = 0;
    vkGetPhysicalDeviceSurfacePresentModesKHR(physical, surface, &modeCount, NULL);
    VkPresentModeKHR *modes = (VkPresentModeKHR *) calloc(modeCount, sizeof(VkPresentModeKHR));
    VkPresentModeKHR presentMode = VK_PRESENT_MODE_FIFO_KHR;
    if (modeCount > 0 && modes) {
        vkGetPhysicalDeviceSurfacePresentModesKHR(physical, surface, &modeCount, modes);
        presentMode = pick_present_mode(modeCount, modes);
        free(modes);
    }

    extent = caps.currentExtent;
    if (extent.width == UINT32_MAX) {
        int w = 0, h = 0;
        SDL_GetWindowSizeInPixels(window, &w, &h);
        extent.width = (uint32_t) w;
        extent.height = (uint32_t) h;
    }
    if (extent.width == 0 || extent.height == 0) {
        snprintf(g_err, sizeof(g_err), "FAIL: zero swapchain extent");
        goto cleanup;
    }

    uint32_t minImages = caps.minImageCount + 1;
    if (caps.maxImageCount > 0 && minImages > caps.maxImageCount) minImages = caps.maxImageCount;

    VkSwapchainCreateInfoKHR swapInfo;
    memset(&swapInfo, 0, sizeof(swapInfo));
    swapInfo.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR;
    swapInfo.surface = surface;
    swapInfo.minImageCount = minImages;
    swapInfo.imageFormat = format;
    swapInfo.imageColorSpace = colorSpace;
    swapInfo.imageExtent = extent;
    swapInfo.imageArrayLayers = 1;
    swapInfo.imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    swapInfo.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE;
    swapInfo.preTransform = preTransform;
    swapInfo.compositeAlpha = pick_composite_alpha(caps.supportedCompositeAlpha);
    swapInfo.presentMode = presentMode;
    swapInfo.clipped = VK_TRUE;
    swapInfo.oldSwapchain = VK_NULL_HANDLE;

    vr = vkCreateSwapchainKHR(device, &swapInfo, NULL, &swapchain);
    if (vr != VK_SUCCESS) {
        snprintf(g_err, sizeof(g_err), "FAIL: vkCreateSwapchainKHR=%d", (int) vr);
        goto cleanup;
    }

    vkGetSwapchainImagesKHR(device, swapchain, &imageCount, NULL);
    images = (VkImage *) calloc(imageCount, sizeof(VkImage));
    initialized = (uint8_t *) calloc(imageCount, 1);
    if (!images || !initialized) {
        snprintf(g_err, sizeof(g_err), "FAIL: calloc swapchain images");
        goto cleanup;
    }
    vkGetSwapchainImagesKHR(device, swapchain, &imageCount, images);

    VkCommandPoolCreateInfo poolInfo;
    memset(&poolInfo, 0, sizeof(poolInfo));
    poolInfo.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
    poolInfo.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    poolInfo.queueFamilyIndex = queueFamily;
    vr = vkCreateCommandPool(device, &poolInfo, NULL, &commandPool);
    if (vr != VK_SUCCESS) {
        snprintf(g_err, sizeof(g_err), "FAIL: vkCreateCommandPool=%d", (int) vr);
        goto cleanup;
    }

    VkCommandBufferAllocateInfo allocInfo;
    memset(&allocInfo, 0, sizeof(allocInfo));
    allocInfo.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
    allocInfo.commandPool = commandPool;
    allocInfo.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    allocInfo.commandBufferCount = 1;
    vr = vkAllocateCommandBuffers(device, &allocInfo, &commandBuffer);
    if (vr != VK_SUCCESS) {
        snprintf(g_err, sizeof(g_err), "FAIL: vkAllocateCommandBuffers=%d", (int) vr);
        goto cleanup;
    }

    VkSemaphoreCreateInfo semInfo;
    memset(&semInfo, 0, sizeof(semInfo));
    semInfo.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
    VkFenceCreateInfo fenceInfo;
    memset(&fenceInfo, 0, sizeof(fenceInfo));
    fenceInfo.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
    fenceInfo.flags = VK_FENCE_CREATE_SIGNALED_BIT;
    if (vkCreateSemaphore(device, &semInfo, NULL, &imageAvailable) != VK_SUCCESS ||
        vkCreateSemaphore(device, &semInfo, NULL, &renderFinished) != VK_SUCCESS ||
        vkCreateFence(device, &fenceInfo, NULL, &fence) != VK_SUCCESS) {
        snprintf(g_err, sizeof(g_err), "FAIL: create sync objects");
        goto cleanup;
    }

    const VkClearColorValue clear = {{0.05f, 0.35f, 0.20f, 1.0f}};
    const VkImageSubresourceRange range = {
        VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1
    };

    for (frames = 0; frames < 300; ++frames) {
        SDL_Event event;
        while (SDL_PollEvent(&event)) {
            if (event.type == SDL_EVENT_QUIT) goto done;
        }

        vkWaitForFences(device, 1, &fence, VK_TRUE, UINT64_MAX);
        vkResetFences(device, 1, &fence);

        uint32_t imageIndex = 0;
        VkResult acquire = vkAcquireNextImageKHR(device, swapchain, UINT64_MAX,
                                                 imageAvailable, VK_NULL_HANDLE, &imageIndex);
        if (acquire == VK_ERROR_OUT_OF_DATE_KHR) break;
        if (acquire != VK_SUCCESS && acquire != VK_SUBOPTIMAL_KHR) {
            snprintf(g_err, sizeof(g_err), "FAIL: vkAcquireNextImageKHR=%d", (int) acquire);
            goto cleanup;
        }

        vkResetCommandBuffer(commandBuffer, 0);
        VkCommandBufferBeginInfo begin;
        memset(&begin, 0, sizeof(begin));
        begin.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
        begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        if (vkBeginCommandBuffer(commandBuffer, &begin) != VK_SUCCESS) {
            snprintf(g_err, sizeof(g_err), "FAIL: vkBeginCommandBuffer");
            goto cleanup;
        }

        VkImageMemoryBarrier toTransfer;
        memset(&toTransfer, 0, sizeof(toTransfer));
        toTransfer.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
        toTransfer.oldLayout = initialized[imageIndex] ? VK_IMAGE_LAYOUT_PRESENT_SRC_KHR : VK_IMAGE_LAYOUT_UNDEFINED;
        toTransfer.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        toTransfer.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        toTransfer.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        toTransfer.image = images[imageIndex];
        toTransfer.subresourceRange = range;
        toTransfer.srcAccessMask = 0;
        toTransfer.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        vkCmdPipelineBarrier(commandBuffer,
                             VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
                             VK_PIPELINE_STAGE_TRANSFER_BIT,
                             0, 0, NULL, 0, NULL, 1, &toTransfer);

        vkCmdClearColorImage(commandBuffer, images[imageIndex],
                             VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                             &clear, 1, &range);

        VkImageMemoryBarrier toPresent;
        memset(&toPresent, 0, sizeof(toPresent));
        toPresent.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
        toPresent.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        toPresent.newLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
        toPresent.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        toPresent.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        toPresent.image = images[imageIndex];
        toPresent.subresourceRange = range;
        toPresent.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        toPresent.dstAccessMask = 0;
        vkCmdPipelineBarrier(commandBuffer,
                             VK_PIPELINE_STAGE_TRANSFER_BIT,
                             VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,
                             0, 0, NULL, 0, NULL, 1, &toPresent);

        vkEndCommandBuffer(commandBuffer);

        VkPipelineStageFlags waitStage = VK_PIPELINE_STAGE_TRANSFER_BIT;
        VkSubmitInfo submit;
        memset(&submit, 0, sizeof(submit));
        submit.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
        submit.waitSemaphoreCount = 1;
        submit.pWaitSemaphores = &imageAvailable;
        submit.pWaitDstStageMask = &waitStage;
        submit.commandBufferCount = 1;
        submit.pCommandBuffers = &commandBuffer;
        submit.signalSemaphoreCount = 1;
        submit.pSignalSemaphores = &renderFinished;
        if (vkQueueSubmit(queue, 1, &submit, fence) != VK_SUCCESS) {
            snprintf(g_err, sizeof(g_err), "FAIL: vkQueueSubmit");
            goto cleanup;
        }

        VkPresentInfoKHR present;
        memset(&present, 0, sizeof(present));
        present.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
        present.waitSemaphoreCount = 1;
        present.pWaitSemaphores = &renderFinished;
        present.swapchainCount = 1;
        present.pSwapchains = &swapchain;
        present.pImageIndices = &imageIndex;
        VkResult presentResult = vkQueuePresentKHR(queue, &present);
        initialized[imageIndex] = 1;
        if (presentResult == VK_ERROR_OUT_OF_DATE_KHR) break;
        if (presentResult != VK_SUCCESS && presentResult != VK_SUBOPTIMAL_KHR) {
            snprintf(g_err, sizeof(g_err), "FAIL: vkQueuePresentKHR=%d", (int) presentResult);
            goto cleanup;
        }
        SDL_Delay(16);
    }

done:
    if (queue) vkQueueWaitIdle(queue);
    snprintf(g_err, sizeof(g_err),
             "OK: Vulkan clear %d frames, %ux%u, preTransform=0x%x, format=%d",
             frames, extent.width, extent.height, preTransform, (int) format);
    LOGI("%s", g_err);

cleanup:
    if (device) vkDeviceWaitIdle(device);
    if (device) {
        if (fence) vkDestroyFence(device, fence, NULL);
        if (renderFinished) vkDestroySemaphore(device, renderFinished, NULL);
        if (imageAvailable) vkDestroySemaphore(device, imageAvailable, NULL);
        if (commandPool) vkDestroyCommandPool(device, commandPool, NULL);
        if (swapchain) vkDestroySwapchainKHR(device, swapchain, NULL);
        vkDestroyDevice(device, NULL);
    }
    if (instance && surface) SDL_Vulkan_DestroySurface(instance, surface, NULL);
    if (instance) vkDestroyInstance(instance, NULL);
    if (window) SDL_DestroyWindow(window);
    free(images);
    free(initialized);

    if (g_err[0] == '\0') snprintf(g_err, sizeof(g_err), "FAIL: unknown");
    return (*env)->NewStringUTF(env, g_err);
}
