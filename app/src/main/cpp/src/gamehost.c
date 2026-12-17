#ifndef _GNU_SOURCE
#define _GNU_SOURCE
#endif
#include <jni.h>
#include <pthread.h>
#include <sched.h>
#include <stdatomic.h>
#include <stdint.h>
#include <sys/syscall.h>
#include <sys/eventfd.h>
#include <android/trace.h>
#include <android/log.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include "cpu_groups.h"

#define LOG_TAG "ZCLGameHost"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

typedef jint (*CreateJavaVM_t)(JavaVM **, void **, void *);

static JavaVM *g_vm = NULL;
static atomic_int bridge_ready;
static jmethodID g_menuEventMethod;
static jclass g_probeClass = NULL;
static jmethodID g_mouseButtonMethod = NULL;
static jmethodID g_inputFallbackMethod;
static atomic_int input_event_fd = -1;
static atomic_int input_event_mode;
static atomic_int input_fps;
static atomic_int input_hud_visible;
static atomic_int_fast64_t input_snapshot;
static pthread_mutex_t input_snapshot_lock = PTHREAD_MUTEX_INITIALIZER;
static int input_geometry[5];
static jlong input_touch_state, input_touch_meta;

static int input_notifications(void) {
    int current = atomic_load(&input_event_fd);
    if (current >= 0) return current;
    int created = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
    if (created < 0) return -1;
    if (atomic_compare_exchange_strong(&input_event_fd, &current, created)) return created;
    close(created);
    return current;
}

static void notify_input(void) {
    int fd = atomic_load(&input_event_fd);
    if (fd >= 0) {
        uint64_t one = 1;
        ssize_t result;
        do { result = write(fd, &one, sizeof(one)); } while (result < 0 && errno == EINTR);
    }
}

static void publish_input(JNIEnv *env, jclass cls, jlong state, jint capture,
        jint logical_width, jint logical_height, jint framebuffer_width, jint framebuffer_height) {
    (void) env;
    (void) cls;
    pthread_mutex_lock(&input_snapshot_lock);
    input_geometry[0] = capture;
    input_geometry[1] = logical_width;
    input_geometry[2] = logical_height;
    input_geometry[3] = framebuffer_width;
    input_geometry[4] = framebuffer_height;
    atomic_store(&input_snapshot, state);
    pthread_mutex_unlock(&input_snapshot_lock);
    notify_input();
}

static void publish_touch_meta(JNIEnv *env, jclass cls, jlong state, jlong meta) {
    (void) env;
    (void) cls;
    pthread_mutex_lock(&input_snapshot_lock);
    bool changed = input_touch_state != state || input_touch_meta != meta;
    input_touch_state = state;
    input_touch_meta = meta;
    pthread_mutex_unlock(&input_snapshot_lock);
    if (changed) notify_input();
}

JNIEXPORT jlong JNICALL
Java_com_zcl_client_GameActivity_nativeTouchMeta(JNIEnv *env, jclass cls, jlong state) {
    (void) env;
    (void) cls;
    pthread_mutex_lock(&input_snapshot_lock);
    jlong result = input_touch_state == state ? input_touch_meta : 0;
    pthread_mutex_unlock(&input_snapshot_lock);
    return result;
}

static void publish_fps(JNIEnv *env, jclass cls, jint fps) {
    (void) env;
    (void) cls;
    if (atomic_exchange(&input_fps, fps) != fps) notify_input();
}

static void input_event_mode_changed(JNIEnv *env, jclass cls, jint mode) {
    (void) env;
    (void) cls;
    atomic_store(&input_event_mode, mode);
    notify_input();
}

JNIEXPORT jboolean JNICALL
Java_com_zcl_client_GameActivity_nativeInputEventsAvailable(JNIEnv *env, jclass cls) {
    (void) env;
    (void) cls;
    return input_notifications() >= 0;
}

JNIEXPORT jboolean JNICALL
Java_com_zcl_client_GameActivity_nativeEventInputActive(JNIEnv *env, jclass cls) {
    (void) env;
    (void) cls;
    return atomic_load(&input_event_mode) == 1;
}

JNIEXPORT jint JNICALL
Java_com_zcl_client_GameActivity_nativeOpenInputNotifications(JNIEnv *env, jclass cls) {
    (void) env;
    (void) cls;
    int fd = input_notifications();
    return fd < 0 ? -1 : fcntl(fd, F_DUPFD_CLOEXEC, 0);
}

JNIEXPORT jlongArray JNICALL
Java_com_zcl_client_GameActivity_nativeReadInputNotification(JNIEnv *env, jclass cls) {
    (void) cls;
    uint64_t count;
    int fd = atomic_load(&input_event_fd);
    if (fd >= 0) {
        ssize_t result;
        do { result = read(fd, &count, sizeof(count)); } while (result < 0 && errno == EINTR);
    }
    jlong values[8];
    pthread_mutex_lock(&input_snapshot_lock);
    values[0] = atomic_load(&input_snapshot);
    for (int i = 0; i < 5; ++i) values[i + 1] = input_geometry[i];
    pthread_mutex_unlock(&input_snapshot_lock);
    values[6] = atomic_load(&input_hud_visible) ? atomic_load(&input_fps) : -1;
    values[7] = atomic_load(&input_event_mode);
    jlongArray snapshot = (*env)->NewLongArray(env, 8);
    if (snapshot) (*env)->SetLongArrayRegion(env, snapshot, 0, 8, values);
    return snapshot;
}

JNIEXPORT void JNICALL
Java_com_zcl_client_GameActivity_nativeInputHudVisible(JNIEnv *env, jclass cls, jboolean visible) {
    (void) env;
    (void) cls;
    atomic_store(&input_hud_visible, visible);
}

static jboolean input_hud_visible_now(JNIEnv *env, jclass cls) {
    (void) env;
    (void) cls;
    return atomic_load(&input_hud_visible);
}

// CPU groups are derived from the mask this process is allowed to use.
static pthread_mutex_t affinity_lock = PTHREAD_MUTEX_INITIALIZER;
static cpu_set_t efficiency_cpus;
static cpu_set_t performance_cpus;
static int affinity_enabled;
static const char *affinity_status = "system scheduling";
static int affinity_thermal_block;
static int affinity_session_failed;
static const char *affinity_metric = "unavailable";
static char last_rejected_masks[768];
static atomic_int probe_foreground;

struct role_binding {
    pid_t tid;
    int role;
    int active;
    cpu_set_t original;
    cpu_set_t applied;
    struct role_binding *next;
};
static struct role_binding *bindings;
static pthread_key_t binding_key;
static pthread_once_t binding_once = PTHREAD_ONCE_INIT;
static int binding_key_error;

static long read_cpu_value(int cpu, const char *entry) {
    char path[160];
    snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/%s", cpu, entry);
    FILE *file = fopen(path, "r");
    if (!file) return 0;
    long value = 0;
    if (fscanf(file, "%ld", &value) != 1) value = 0;
    fclose(file);
    return value;
}

static int read_cpu_group(const cpu_set_t *available, const char *metric) {
    long values[CPU_SETSIZE] = {0};
    unsigned char allowed[CPU_SETSIZE];
    unsigned char groups[CPU_SETSIZE];
    CPU_ZERO(&efficiency_cpus);
    CPU_ZERO(&performance_cpus);
    for (int cpu = 0; cpu < CPU_SETSIZE; ++cpu) {
        allowed[cpu] = CPU_ISSET(cpu, available) != 0;
        if (allowed[cpu]) {
            values[cpu] = read_cpu_value(cpu, metric);
            if (values[cpu] <= 0) return -1;
        }
    }
    if (!zcl_cpu_groups(allowed, values, groups, CPU_SETSIZE)) return 0;
    for (int cpu = 0; cpu < CPU_SETSIZE; ++cpu) {
        if (groups[cpu] == 1) CPU_SET(cpu, &efficiency_cpus);
        if (groups[cpu] == 2) CPU_SET(cpu, &performance_cpus);
    }
    return 1;
}

static int detect_cpu_groups(void) {
    cpu_set_t available;
    CPU_ZERO(&available);
    affinity_metric = "unavailable";
    if (sched_getaffinity(0, sizeof(available), &available) != 0) return 0;
    int groups = read_cpu_group(&available, "cpu_capacity");
    if (groups >= 0) {
        affinity_metric = "cpu_capacity";
        return groups;
    }
    groups = read_cpu_group(&available, "cpufreq/cpuinfo_max_freq");
    if (groups >= 0) {
        affinity_metric = "cpuinfo_max_freq";
        return groups;
    }
    return 0;
}

static void restore_binding(struct role_binding *binding) {
    if (!binding->active) return;
    if (sched_setaffinity(binding->tid, sizeof(cpu_set_t), &binding->original) == 0 || errno == ESRCH) {
        binding->active = 0;
    } else {
        LOGE("affinity restore failed tid=%d errno=%d", binding->tid, errno);
    }
}

static void restore_affinities(void) {
    for (struct role_binding *binding = bindings; binding; binding = binding->next) restore_binding(binding);
}

static void affinity_fallback(const char *reason) {
    affinity_enabled = 0;
    affinity_session_failed = 1;
    affinity_status = reason;
    restore_affinities();
    LOGI("%s", reason);
}

static void remove_binding(struct role_binding *binding) {
    struct role_binding **slot = &bindings;
    while (*slot && *slot != binding) slot = &(*slot)->next;
    if (*slot) *slot = binding->next;
    free(binding);
}

static void end_binding(void *data) {
    pthread_mutex_lock(&affinity_lock);
    struct role_binding *binding = data;
    restore_binding(binding);
    remove_binding(binding);
    pthread_mutex_unlock(&affinity_lock);
}

static void initialize_binding_key(void) {
    binding_key_error = pthread_key_create(&binding_key, end_binding);
}

static void format_cpu_mask(const cpu_set_t *mask, char *out, size_t size) {
    size_t used = 0;
    out[0] = 0;
    for (int cpu = 0; cpu < CPU_SETSIZE && used < size - 1; ++cpu) {
        if (CPU_ISSET(cpu, mask)) {
            int count = snprintf(out + used, size - used, "%s%d", used ? "," : "", cpu);
            if (count < 0) break;
            used += (size_t) count;
        }
    }
}

static int apply_role(int role) {
    pthread_once(&binding_once, initialize_binding_key);
    if (binding_key_error) {
        pthread_mutex_lock(&affinity_lock);
        if (affinity_enabled) affinity_fallback("system: thread binding storage failed");
        pthread_mutex_unlock(&affinity_lock);
        return -1;
    }
    pid_t tid = (pid_t) syscall(SYS_gettid);
    pthread_mutex_lock(&affinity_lock);
    struct role_binding *binding = pthread_getspecific(binding_key);
    if (!role) {
        if (binding) {
            restore_binding(binding);
            if (!binding->active) {
                pthread_setspecific(binding_key, NULL);
                remove_binding(binding);
            }
        }
        pthread_mutex_unlock(&affinity_lock);
        return 0;
    }
    if (!affinity_enabled || affinity_thermal_block) {
        pthread_mutex_unlock(&affinity_lock);
        return 0;
    }
    if (binding && binding->active) {
        pthread_mutex_unlock(&affinity_lock);
        return 1;
    }
    cpu_set_t allowed;
    cpu_set_t requested;
    cpu_set_t actual;
    CPU_ZERO(&allowed);
    CPU_ZERO(&requested);
    CPU_ZERO(&actual);
    int result = -1;
    if (sched_getaffinity(tid, sizeof(allowed), &allowed) == 0) {
        CPU_AND(&requested, &allowed, role == 1 ? &performance_cpus : &efficiency_cpus);
        if (CPU_COUNT(&requested)) {
            if (!binding) {
                binding = calloc(1, sizeof(*binding));
                if (binding && pthread_setspecific(binding_key, binding) == 0) {
                    binding->next = bindings;
                    bindings = binding;
                    binding->tid = tid;
                } else {
                    free(binding);
                    binding = NULL;
                }
            }
            if (binding && sched_setaffinity(tid, sizeof(requested), &requested) == 0) {
                binding->active = 1;
                binding->role = role;
                binding->original = allowed;
                if (sched_getaffinity(tid, sizeof(actual), &actual) == 0 && CPU_EQUAL(&actual, &requested)) {
                    binding->applied = actual;
                    result = 1;
                    LOGI("affinity applied role=%d tid=%d cores=%d", role, tid, CPU_COUNT(&actual));
                } else {
                    restore_binding(binding);
                }
            }
        }
    }
    if (result < 0) {
        char allowed_text[220], requested_text[220], actual_text[220];
        format_cpu_mask(&allowed, allowed_text, sizeof(allowed_text));
        format_cpu_mask(&requested, requested_text, sizeof(requested_text));
        format_cpu_mask(&actual, actual_text, sizeof(actual_text));
        snprintf(last_rejected_masks, sizeof(last_rejected_masks),
                "rejected role=%d tid=%d allowed=[%s] requested=[%s] actual=[%s]\n",
                role, tid, allowed_text, requested_text, actual_text);
        LOGI("%s", last_rejected_masks);
        affinity_fallback("system: thread affinity unavailable or failed verification");
    }
    pthread_mutex_unlock(&affinity_lock);
    return result;
}

JNIEXPORT jint JNICALL
Java_com_zcl_client_GameActivity_nativeConfigureAffinity(JNIEnv *env, jclass type, jboolean supported) {
    (void) env;
    (void) type;
    pthread_mutex_lock(&affinity_lock);
    if (!supported) {
        restore_affinities();
        affinity_enabled = 0;
        affinity_session_failed = 0;
        affinity_metric = "unavailable";
        last_rejected_masks[0] = 0;
        if (!affinity_thermal_block) affinity_status = "system scheduling";
    } else if (!affinity_session_failed && !affinity_thermal_block) {
        affinity_enabled = detect_cpu_groups();
        if (affinity_enabled) affinity_status = "experiment active";
        else affinity_fallback("system: CPU topology unavailable");
    }
    int configured = affinity_enabled && !affinity_thermal_block;
    pthread_mutex_unlock(&affinity_lock);
    LOGI("affinity policy configured=%d", configured);
    return configured;
}

JNIEXPORT void JNICALL
Java_com_zcl_client_GameActivity_nativeThermalFallback(JNIEnv *env, jclass type) {
    (void) env;
    (void) type;
    pthread_mutex_lock(&affinity_lock);
    affinity_thermal_block = 1;
    affinity_fallback("system: severe thermal status");
    pthread_mutex_unlock(&affinity_lock);
    LOGI("affinity fallback: severe thermal status");
}

JNIEXPORT jint JNICALL
Java_com_zcl_client_GameActivity_nativeInputRole(JNIEnv *env, jclass type, jint role) {
    (void) env;
    (void) type;
    return apply_role(role);
}

JNIEXPORT void JNICALL
Java_com_zcl_client_GameActivity_nativeProbeForeground(JNIEnv *env, jclass type, jboolean foreground) {
    (void) env;
    (void) type;
    atomic_store(&probe_foreground, foreground);
}

JNIEXPORT jint JNICALL
Java_com_zcl_client_NativeBridge_configureWorkers(JNIEnv *env, jobject instance, jboolean supported) {
    (void) instance;
    return Java_com_zcl_client_GameActivity_nativeConfigureAffinity(env, NULL, supported);
}

JNIEXPORT jint JNICALL
Java_com_zcl_client_NativeBridge_placeWorker(JNIEnv *env, jobject instance, jint role) {
    (void) env;
    (void) instance;
    return apply_role(role);
}

JNIEXPORT void JNICALL
Java_com_zcl_client_NativeBridge_workersThermalFallback(JNIEnv *env, jobject instance) {
    (void) instance;
    Java_com_zcl_client_GameActivity_nativeThermalFallback(env, NULL);
}

JNIEXPORT jstring JNICALL
Java_com_zcl_client_GameActivity_nativeAffinityReport(JNIEnv *env, jclass cls) {
    (void) cls;
    char report[2048];
    pthread_mutex_lock(&affinity_lock);
    char efficiency[220], performance[220];
    format_cpu_mask(&efficiency_cpus, efficiency, sizeof(efficiency));
    format_cpu_mask(&performance_cpus, performance, sizeof(performance));
    int used = snprintf(report, sizeof(report), "%s\ntopology source: %s\n"
            "auxiliary target=[%s] render target=[%s]\n%s",
            affinity_status, affinity_metric, efficiency, performance, last_rejected_masks);
    for (struct role_binding *binding = bindings; binding && used < (int) sizeof(report);
            binding = binding->next) {
        if (!binding->active) continue;
        used += snprintf(report + used, sizeof(report) - (size_t) used, "%s tid=%d CPUs:",
                         binding->role == 1 ? "Minecraft render/client" : "auxiliary", binding->tid);
        for (int cpu = 0; cpu < CPU_SETSIZE && used < (int) sizeof(report); ++cpu) {
            if (CPU_ISSET(cpu, &binding->applied)) {
                used += snprintf(report + used, sizeof(report) - (size_t) used, " %d", cpu);
            }
        }
        if (used < (int) sizeof(report)) {
            used += snprintf(report + used, sizeof(report) - (size_t) used, "\n");
        }
    }
    pthread_mutex_unlock(&affinity_lock);
    return (*env)->NewStringUTF(env, report);
}

static void probe_unidentified_render(JNIEnv *env, jclass cls) {
    (void) env;
    (void) cls;
    pthread_mutex_lock(&affinity_lock);
    if (affinity_enabled && !affinity_thermal_block) {
        affinity_fallback("system: Minecraft render thread could not be identified");
    }
    pthread_mutex_unlock(&affinity_lock);
}

static jint probe_thread_role(JNIEnv *env, jclass type, jint role) {
    (void) env;
    (void) type;
    return apply_role(role);
}

static jboolean probe_is_foreground(JNIEnv *env, jclass type) {
    (void) env;
    (void) type;
    return atomic_load(&probe_foreground);
}

static void end_menu_trace(jint cookie, const char *outcome) {
    if (!cookie) return;
    char label[64];
    snprintf(label, sizeof(label), "ZCL menu input #%d", cookie);
    ATrace_endAsyncSection(label, cookie);
    snprintf(label, sizeof(label), "ZCL menu %s #%d", outcome, cookie);
    ATrace_beginSection(label);
    ATrace_endSection();
}

static void probe_trace(JNIEnv *env, jclass type, jboolean begin, jint cookie, jint outcome) {
    (void) env;
    (void) type;
    if (begin) {
        ATrace_beginSection("ZCL input delivery");
    } else {
        ATrace_endSection();
        end_menu_trace(cookie, outcome == 1 ? "accepted" : "rejected");
    }
}

static void *copy_game_output(void *data) {
    int fd = (int) (intptr_t) data;
    FILE *input = fdopen(fd, "r");
    if (!input) { close(fd); return NULL; }
    FILE *output = fopen("jvm-launch.log", "w");
    char line[2048];
    while (fgets(line, sizeof(line), input)) {
        __android_log_print(ANDROID_LOG_INFO, "ZCLJvm", "%s", line);
        if (output) {
            fputs(line, output);
            fflush(output);
        }
    }
    if (output) fclose(output);
    fclose(input);
    return NULL;
}

static void capture_game_output(void) {
    int pipe_fds[2];
    if (pipe(pipe_fds) != 0) return;
    pthread_t reader;
    if (pthread_create(&reader, NULL, copy_game_output, (void *) (intptr_t) pipe_fds[0]) != 0) {
        close(pipe_fds[0]);
        close(pipe_fds[1]);
        return;
    }
    pthread_detach(reader);
    dup2(pipe_fds[1], STDOUT_FILENO);
    dup2(pipe_fds[1], STDERR_FILENO);
    close(pipe_fds[1]);
}

static void bridge_log(JNIEnv *env, jclass cls, jstring message) {
    (void) cls;
    const char *text = (*env)->GetStringUTFChars(env, message, NULL);
    if (text) {
        __android_log_print(ANDROID_LOG_INFO, "ZCLBridge", "%s", text);
        if (strncmp(text, "input events ", 13) == 0) {
            FILE *status = fopen("input-startup.log", "a");
            if (status) {
                fprintf(status, "%s\n", text);
                fclose(status);
            }
        }
        (*env)->ReleaseStringUTFChars(env, message, text);
    }
}

static void find_arg(const char *args, const char *key, char *out, size_t out_size) {
    const char *line = args;
    while (line && *line) {
        const char *end = strchr(line, '\n');
        size_t len = end ? (size_t) (end - line) : strlen(line);
        if (len == strlen(key) && strncmp(line, key, len) == 0) {
            const char *value = end ? end + 1 : line + len;
            const char *value_end = strchr(value, '\n');
            size_t value_len = value_end ? (size_t) (value_end - value) : strlen(value);
            if (value_len >= out_size) value_len = out_size - 1;
            memcpy(out, value, value_len);
            out[value_len] = '\0';
            return;
        }
        if (!end) break;
        line = end + 1;
    }
}

static char *dup_opt(const char *fmt, const char *a, const char *b) {
    int n = snprintf(NULL, 0, fmt, a, b);
    if (n < 0) return NULL;
    char *out = (char *) malloc((size_t) n + 1);
    if (!out) return NULL;
    snprintf(out, (size_t) n + 1, fmt, a, b);
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_zcl_client_GameActivity_nativeRunJvmMain(
        JNIEnv *env, jobject thiz,
        jstring jreHome, jstring classPath, jstring nativeLibraryDir, jstring tmpDir,
        jstring mainClass, jstring argsText, jstring workingDir, jstring vulkanLibrary,
        jobjectArray extraOptions, jboolean installer) {
    (void) thiz;

    const char *jre = (*env)->GetStringUTFChars(env, jreHome, NULL);
    const char *cp = (*env)->GetStringUTFChars(env, classPath, NULL);
    const char *libdir = (*env)->GetStringUTFChars(env, nativeLibraryDir, NULL);
    const char *tmp = (*env)->GetStringUTFChars(env, tmpDir, NULL);
    const char *mainCls = (*env)->GetStringUTFChars(env, mainClass, NULL);
    const char *argsStr = (*env)->GetStringUTFChars(env, argsText, NULL);
    const char *workDir = workingDir ? (*env)->GetStringUTFChars(env, workingDir, NULL) : NULL;
    if (!jre || !cp || !libdir || !tmp || !mainCls || !argsStr) {
        return (*env)->NewStringUTF(env, "FAIL: null JNI string");
    }

    char jvmPath[4096];
    snprintf(jvmPath, sizeof(jvmPath), "%s/lib/server/libjvm.so", jre);
    if (access(jvmPath, R_OK) != 0) {
        snprintf(jvmPath, sizeof(jvmPath), "%s/libjvm.so", libdir);
    }
    LOGI("dlopen %s", jvmPath);

    char shadercPath[4096];
    snprintf(shadercPath, sizeof(shadercPath), "%s/libshaderc.so", libdir);
    void *shaderc = dlopen(shadercPath, RTLD_NOW | RTLD_GLOBAL);
    if (!shaderc) {
        char msg[8192];
        snprintf(msg, sizeof(msg), "FAIL: dlopen libshaderc.so: %s", dlerror());
        LOGE("%s", msg);
        return (*env)->NewStringUTF(env, msg);
    }
    LOGI("libshaderc loaded");

    char logPath[4096];
    snprintf(logPath, sizeof(logPath), "%s/jvm.log", tmp);
    int logFd = open(logPath, O_CREAT | O_WRONLY | O_TRUNC, 0600);
    if (logFd >= 0) {
        dup2(logFd, STDOUT_FILENO);
        dup2(logFd, STDERR_FILENO);
        close(logFd);
    }

    void *handle = dlopen(jvmPath, RTLD_NOW | RTLD_GLOBAL);
    if (!handle) {
        char msg[8192];
        snprintf(msg, sizeof(msg), "FAIL: dlopen libjvm.so: %s", dlerror());
        return (*env)->NewStringUTF(env, msg);
    }
    CreateJavaVM_t create = (CreateJavaVM_t) dlsym(handle, "JNI_CreateJavaVM");
    if (!create) return (*env)->NewStringUTF(env, "FAIL: JNI_CreateJavaVM not exported");

    if (workDir && workDir[0]) capture_game_output();

    char *opts[160];
    int n = 0;
    opts[n++] = dup_opt("-Djava.home=%s", jre, NULL);
    opts[n++] = dup_opt("-Djava.class.path=%s", cp, NULL);
    opts[n++] = dup_opt("-Djava.library.path=%s", libdir, NULL);
    opts[n++] = dup_opt("-Dorg.lwjgl.librarypath=%s", libdir, NULL);
    opts[n++] = dup_opt("-Djava.io.tmpdir=%s", tmp, NULL);
    opts[n++] = dup_opt("-Duser.home=%s", tmp, NULL);
    if (workDir) {
        opts[n++] = dup_opt("-Duser.dir=%s", workDir, NULL);
        if (chdir(workDir) != 0) {
            LOGI("chdir(%s) failed", workDir);
        } else {
            LOGI("cwd=%s", workDir);
        }
    }
    // Unified logging rotates at 2 MiB with three retained files. The marker
    // is deliberately scoped to the game directory.
    if (workDir) {
        char marker[4096];
        int length = snprintf(marker, sizeof(marker), "%s/zcl-gc-log", workDir);
        if (length > 0 && (size_t) length < sizeof(marker) && access(marker, F_OK) == 0) {
            opts[n++] = strdup("-Xlog:gc*:file=zcl-gc.log:time,uptime,level,tags:filecount=3,filesize=2M");
        }
    }
    opts[n++] = strdup("-Xrs");
    // The launcher writes the requested JVM heap (MB) to <gameDir>/zcl-xmx.
    // Keep a safe default and clamp malformed values.
    int xmx_mb = 3072;
    if (workDir) {
        char xmx_path[4096];
        snprintf(xmx_path, sizeof(xmx_path), "%s/zcl-xmx", workDir);
        FILE *xmx_file = fopen(xmx_path, "r");
        if (xmx_file) {
            int value = 0;
            if (fscanf(xmx_file, "%d", &value) == 1 && value >= 1024 && value <= 8192) {
                xmx_mb = value;
            }
            fclose(xmx_file);
        }
    }
    char xmx_opt[32];
    snprintf(xmx_opt, sizeof(xmx_opt), "-Xmx%dm", xmx_mb);
    opts[n++] = strdup(xmx_opt);
    opts[n++] = strdup("-Xshare:off");
    opts[n++] = strdup("-XX:+UnlockDiagnosticVMOptions");
    opts[n++] = strdup("-XX:-UseBASE64Intrinsics");
    opts[n++] = strdup("-Djava.awt.headless=true");
    opts[n++] = strdup("-Dorg.lwjgl.opengl.libname=libEGL.so");
    opts[n++] = strdup("-Dorg.lwjgl.egl.libname=libEGL.so");
    const char *vulkan = vulkanLibrary ? (*env)->GetStringUTFChars(env, vulkanLibrary, NULL) : NULL;
    opts[n++] = dup_opt("-Dorg.lwjgl.vulkan.libname=%s", vulkan ? vulkan : "libvulkan.so", NULL);
    if (vulkan) (*env)->ReleaseStringUTFChars(env, vulkanLibrary, vulkan);
#ifdef ZCL_DEBUG_LWJGL
    opts[n++] = strdup("-Dorg.lwjgl.util.Debug=true");
    opts[n++] = strdup("-Dorg.lwjgl.util.DebugLoader=true");
#endif
    opts[n++] = strdup("-Dfile.encoding=UTF-8");
    char game_version[64] = "26.3";
    find_arg(argsStr, "--version", game_version, sizeof(game_version));
    char fabric_version_opt[96];
    snprintf(fabric_version_opt, sizeof(fabric_version_opt),
             "-Dfabric.gameVersion=%s", game_version);
    opts[n++] = strdup(fabric_version_opt);

    int input_agent_option = -1;
    int input_hooks_option = -1;
    jsize extra_count = extraOptions ? (*env)->GetArrayLength(env, extraOptions) : 0;
    if (extra_count > 128) return (*env)->NewStringUTF(env, "FAIL: too many JVM arguments");
    for (jsize index = 0; index < extra_count; ++index) {
        jstring option = (*env)->GetObjectArrayElement(env, extraOptions, index);
        const char *value = (*env)->GetStringUTFChars(env, option, NULL);
        if (!value) return NULL;
        if (strncmp(value, "-agentpath:", 11) == 0 && strstr(value, "/libinstrument.so=")
                && strstr(value, "/zcl-input-agent.jar")) {
            input_agent_option = n;
        } else if (strncmp(value, "-Xbootclasspath/a:", sizeof("-Xbootclasspath/a:") - 1) == 0
                && strstr(value, "/zcl-input-hooks.jar")) {
            input_hooks_option = n;
        }
        opts[n++] = strdup(value);
        (*env)->ReleaseStringUTFChars(env, option, value);
        (*env)->DeleteLocalRef(env, option);
    }
    int event_input_requested = input_agent_option >= 0;
    if (event_input_requested) {
        // The agent loads before HotSpot initializes libjava's platform encoding.
        // Resolve its SONAME to the same staged library HotSpot opens by path.
        char java_path[4096];
        int path_length = snprintf(java_path, sizeof(java_path), "%s/lib/libjava.so", jre);
        if (path_length < 0 || (size_t) path_length >= sizeof(java_path)) {
            LOGE("Input events fallback: staged libjava path too long");
            event_input_requested = 0;
        } else if (!dlopen(java_path, RTLD_NOW | RTLD_GLOBAL)) {
            LOGE("Input events fallback: cannot preload staged libjava: %s", dlerror());
            event_input_requested = 0;
        }
        if (!event_input_requested) input_event_mode_changed(NULL, NULL, -1);
    }

    JavaVMOption options[160];
    int option_count = 0;
    for (int i = 0; i < n; ++i) {
        if (!event_input_requested && (i == input_agent_option || i == input_hooks_option)) {
            free(opts[i]);
            continue;
        }
        options[option_count++] = (JavaVMOption){.optionString = opts[i], .extraInfo = NULL};
        LOGI("jvm option: %s", opts[i]);
    }

    JavaVMInitArgs args;
    args.version = JNI_VERSION_1_6;
    args.nOptions = option_count;
    args.options = options;
    args.ignoreUnrecognized = JNI_FALSE;

    JNIEnv *jenv = NULL;
    jint rc = create(&g_vm, (void **) &jenv, &args);
    if (rc != JNI_OK || !jenv) {
        char msg[512];
        snprintf(msg, sizeof(msg), "FAIL: JNI_CreateJavaVM rc=%d", (int) rc);
        return (*env)->NewStringUTF(env, msg);
    }
    LOGI("JVM created; main=%s", mainCls);

    if (!installer) {
        jclass probeCls = (*jenv)->FindClass(jenv, "com/zcl/gamebridge/GameInputBridge");
        if (probeCls) {
            JNINativeMethod hooks[] = {
                {"nativeThreadRole", "(I)I", (void *) probe_thread_role},
                {"nativeIsForeground", "()Z", (void *) probe_is_foreground},
                {"nativeTraceInput", "(ZII)V", (void *) probe_trace},
                {"nativeUnidentifiedRender", "()V", (void *) probe_unidentified_render},
                {"nativeLog", "(Ljava/lang/String;)V", (void *) bridge_log},
                {"nativePublishState", "(JIIIII)V", (void *) publish_input},
                {"nativePublishFps", "(I)V", (void *) publish_fps},
                {"nativePublishTouchMeta", "(JJ)V", (void *) publish_touch_meta},
                {"nativeEventMode", "(I)V", (void *) input_event_mode_changed},
                {"nativeHudVisible", "()Z", (void *) input_hud_visible_now},
            };
            if ((*jenv)->RegisterNatives(jenv, probeCls, hooks, sizeof(hooks) / sizeof(hooks[0])) == JNI_OK) {
                g_probeClass = (jclass) (*jenv)->NewGlobalRef(jenv, probeCls);
                g_menuEventMethod = (*jenv)->GetStaticMethodID(jenv, probeCls, "menuEvent", "(IJDDIZ)V");
                g_mouseButtonMethod = (*jenv)->GetStaticMethodID(jenv, probeCls, "mouseButton", "(IZJ)V");
                g_inputFallbackMethod = (*jenv)->GetStaticMethodID(jenv, probeCls, "fallback", "(Ljava/lang/String;)V");
                jmethodID start = (*jenv)->GetStaticMethodID(jenv, probeCls, "start", "(ZZ)V");
                if (start && g_probeClass && g_menuEventMethod
                        && g_mouseButtonMethod && g_inputFallbackMethod && !(*jenv)->ExceptionCheck(jenv)) {
                    (*jenv)->CallStaticVoidMethod(jenv, probeCls, start,
                            strstr(mainCls, "KnotClient") != NULL ? JNI_TRUE : JNI_FALSE,
                            event_input_requested ? JNI_TRUE : JNI_FALSE);
                    if (!(*jenv)->ExceptionCheck(jenv)) {
                        atomic_store(&bridge_ready, 1);
                        LOGI("Game input bridge registered");
                    }
                }
            }
            (*jenv)->DeleteLocalRef(jenv, probeCls);
        }
        if (!atomic_load(&bridge_ready)) {
            if ((*jenv)->ExceptionCheck(jenv)) {
                (*jenv)->ExceptionDescribe(jenv);
                (*jenv)->ExceptionClear(jenv);
            }
            atomic_store(&bridge_ready, -1);
            if (event_input_requested) atomic_store(&input_event_mode, -1);
            notify_input();
            LOGE("Game input bridge unavailable: continuing with SDL input");
        }

    }

    char clsName[512];
    snprintf(clsName, sizeof(clsName), "%s", mainCls);
    for (char *p = clsName; *p; ++p) if (*p == '.') *p = '/';

    jclass cls = (*jenv)->FindClass(jenv, clsName);
    if (!cls) {
        (*jenv)->ExceptionDescribe(jenv);
        (*jenv)->ExceptionClear(jenv);
        char msg[512];
        snprintf(msg, sizeof(msg), "FAIL: main class not found: %s", clsName);
        return (*env)->NewStringUTF(env, msg);
    }
    jmethodID mainMethod = (*jenv)->GetStaticMethodID(jenv, cls, "main", "([Ljava/lang/String;)V");
    if (!mainMethod) {
        (*jenv)->ExceptionDescribe(jenv);
        (*jenv)->ExceptionClear(jenv);
        return (*env)->NewStringUTF(env, "FAIL: main([Ljava/lang/String;)V not found");
    }

    char *copy = strdup(argsStr);
    jobjectArray jargs = NULL;
    if (copy && *copy) {
        char *items[128];
        int count = 0;
        char *save = NULL;
        for (char *tok = strtok_r(copy, "\n", &save); tok && count < 128; tok = strtok_r(NULL, "\n", &save)) {
            items[count++] = tok;
        }
        jclass stringCls = (*jenv)->FindClass(jenv, "java/lang/String");
        jargs = (*jenv)->NewObjectArray(jenv, count, stringCls, NULL);
        for (int i = 0; i < count; ++i) {
            jstring s = (*jenv)->NewStringUTF(jenv, items[i]);
            (*jenv)->SetObjectArrayElement(jenv, jargs, i, s);
            (*jenv)->DeleteLocalRef(jenv, s);
        }
        LOGI("main args: %d", count);
    }
    free(copy);

    (*jenv)->CallStaticVoidMethod(jenv, cls, mainMethod, jargs);
    if ((*jenv)->ExceptionCheck(jenv)) {
        (*jenv)->ExceptionDescribe(jenv);
        (*jenv)->ExceptionClear(jenv);
        return (*env)->NewStringUTF(env, "FAIL: main threw");
    }

    return (*env)->NewStringUTF(env, "OK: main returned");
}

JNIEXPORT jstring JNICALL
Java_com_zcl_client_LoaderInstallService_runProcessors(JNIEnv *env, jobject receiver,
        jstring jre, jstring bridge, jstring libraries, jstring cache, jstring root, jstring job) {
    jstring main = (*env)->NewStringUTF(env, "com.zcl.gamebridge.InstallerMain");
    return Java_com_zcl_client_GameActivity_nativeRunJvmMain(env, receiver, jre, bridge, libraries,
            cache, main, job, root, NULL, NULL, JNI_TRUE);
}

JNIEXPORT jstring JNICALL
Java_com_zcl_client_NativeBridge_runJvmSmokeTest(
        JNIEnv *env, jclass clazz,
        jstring jreHome, jstring classPath, jstring nativeLibraryDir, jstring tmpDir) {
    (void) clazz;

    const char *jre = (*env)->GetStringUTFChars(env, jreHome, NULL);
    const char *cp = (*env)->GetStringUTFChars(env, classPath, NULL);
    const char *libdir = (*env)->GetStringUTFChars(env, nativeLibraryDir, NULL);
    const char *tmp = (*env)->GetStringUTFChars(env, tmpDir, NULL);
    if (!jre || !cp || !libdir || !tmp) {
        return (*env)->NewStringUTF(env, "FAIL: null JNI string");
    }

    char jvmPath[4096];
    snprintf(jvmPath, sizeof(jvmPath), "%s/lib/server/libjvm.so", jre);
    if (access(jvmPath, R_OK) != 0) {
        snprintf(jvmPath, sizeof(jvmPath), "%s/libjvm.so", libdir);
    }
    LOGI("dlopen %s", jvmPath);

    // Capture HotSpot's stdout/stderr; JNI_CreateJavaVM can exit(1) before
    // returning, and Android does not surface native stdout in logcat.
    char logPath[4096];
    snprintf(logPath, sizeof(logPath), "%s/jvm.log", tmp);
    int logFd = open(logPath, O_CREAT | O_WRONLY | O_TRUNC, 0600);
    if (logFd >= 0) {
        dup2(logFd, STDOUT_FILENO);
        dup2(logFd, STDERR_FILENO);
        close(logFd);
    }
    LOGI("JVM log: %s", logPath);

    void *handle = dlopen(jvmPath, RTLD_NOW | RTLD_GLOBAL);
    if (!handle) {
        char msg[8192];
        snprintf(msg, sizeof(msg), "FAIL: dlopen libjvm.so: %s", dlerror());
        LOGE("%s", msg);
        return (*env)->NewStringUTF(env, msg);
    }

    CreateJavaVM_t create = (CreateJavaVM_t) dlsym(handle, "JNI_CreateJavaVM");
    if (!create) {
        return (*env)->NewStringUTF(env, "FAIL: JNI_CreateJavaVM not exported");
    }

    char *opts[10];
    int n = 0;
    opts[n++] = dup_opt("-Djava.home=%s", jre, NULL);
    opts[n++] = dup_opt("-Djava.class.path=%s", cp, NULL);
    opts[n++] = dup_opt("-Djava.library.path=%s", libdir, NULL);
    opts[n++] = dup_opt("-Djava.io.tmpdir=%s", tmp, NULL);
    opts[n++] = dup_opt("-Duser.home=%s", tmp, NULL);
    opts[n++] = strdup("-Xrs");
    opts[n++] = strdup("-Xmx512m");
    opts[n++] = strdup("-Xshare:off");
    opts[n++] = strdup("-XX:+UseSerialGC");
    opts[n++] = strdup("-Djava.awt.headless=true");

    JavaVMOption options[10];
    for (int i = 0; i < n; ++i) {
        options[i].optionString = opts[i];
        options[i].extraInfo = NULL;
        LOGI("jvm option: %s", opts[i]);
    }

    JavaVMInitArgs args;
    args.version = JNI_VERSION_1_6;
    args.nOptions = n;
    args.options = options;
    args.ignoreUnrecognized = JNI_FALSE;

    JNIEnv *jenv = NULL;
    jint rc = create(&g_vm, (void **) &jenv, &args);
    if (rc != JNI_OK || !jenv) {
        char msg[512];
        snprintf(msg, sizeof(msg), "FAIL: JNI_CreateJavaVM rc=%d", (int) rc);
        LOGE("%s", msg);
        return (*env)->NewStringUTF(env, msg);
    }
    LOGI("JVM created");

    jclass cls = (*jenv)->FindClass(jenv, "com/zcl/smoke/HelloZcl");
    if (!cls) {
        (*jenv)->ExceptionDescribe(jenv);
        (*jenv)->ExceptionClear(jenv);
        return (*env)->NewStringUTF(env, "FAIL: HelloZcl class not found");
    }
    jmethodID run = (*jenv)->GetStaticMethodID(jenv, cls, "run", "()Ljava/lang/String;");
    if (!run) {
        (*jenv)->ExceptionDescribe(jenv);
        (*jenv)->ExceptionClear(jenv);
        return (*env)->NewStringUTF(env, "FAIL: HelloZcl.run not found");
    }
    jstring result = (jstring) (*jenv)->CallStaticObjectMethod(jenv, cls, run);
    if ((*jenv)->ExceptionCheck(jenv)) {
        (*jenv)->ExceptionDescribe(jenv);
        (*jenv)->ExceptionClear(jenv);
        return (*env)->NewStringUTF(env, "FAIL: HelloZcl.run threw");
    }
    if (!result) {
        return (*env)->NewStringUTF(env, "FAIL: HelloZcl.run returned null");
    }
    const char *utf = (*jenv)->GetStringUTFChars(jenv, result, NULL);
    jstring out = (*env)->NewStringUTF(env, utf ? utf : "FAIL: null result");
    if (utf) (*jenv)->ReleaseStringUTFChars(jenv, result, utf);

    (*env)->ReleaseStringUTFChars(env, jreHome, jre);
    (*env)->ReleaseStringUTFChars(env, classPath, cp);
    (*env)->ReleaseStringUTFChars(env, nativeLibraryDir, libdir);
    (*env)->ReleaseStringUTFChars(env, tmpDir, tmp);
    return out;
}


// ---------------------------------------------------------------------------
// Input bridge (called from the Android UI thread / controls overlay).
// The ScreenProbe class and method IDs are cached at JVM creation time: a
// JNI FindClass from an attached native thread can resolve to a different
// class loader in Fabric mode and miss the probe's static state.
// ---------------------------------------------------------------------------

static JNIEnv *zcl_attach(int *attached) {
    *attached = 0;
    if (atomic_load(&bridge_ready) != 1 || !g_vm) {
        return NULL;
    }
    JNIEnv *jenv = NULL;
    jint getEnv = (*g_vm)->GetEnv(g_vm, (void **) &jenv, JNI_VERSION_1_6);
    if (getEnv == JNI_EDETACHED) {
        if ((*g_vm)->AttachCurrentThread(g_vm, &jenv, NULL) != JNI_OK) {
            return NULL;
        }
        *attached = 1;
    } else if (getEnv != JNI_OK) {
        return NULL;
    }
    return jenv;
}

static void zcl_detach(int attached) {
    if (attached && g_vm) {
        (*g_vm)->DetachCurrentThread(g_vm);
    }
}

static void zcl_clear_exception(JNIEnv *env) {
    if (env && (*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    }
}

JNIEXPORT jboolean JNICALL
Java_com_zcl_client_GameActivity_nativeInputBridgeFailed(JNIEnv *env, jclass cls) {
    (void) env;
    (void) cls;
    return atomic_load(&bridge_ready) < 0;
}

JNIEXPORT jlong JNICALL
Java_com_zcl_client_GameActivity_nativeInputState(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return atomic_load(&input_snapshot);
}

JNIEXPORT void JNICALL
Java_com_zcl_client_GameActivity_nativeMenuEvent(JNIEnv *env, jclass clazz, jint action,
                                                jlong state, jdouble x, jdouble y, jint cookie,
                                                jboolean performance_capture) {
    (void) env;
    (void) clazz;
    int attached;
    JNIEnv *jenv = zcl_attach(&attached);
    if (jenv && g_probeClass && g_menuEventMethod) {
        (*jenv)->CallStaticVoidMethod(jenv, g_probeClass, g_menuEventMethod, action, state, x, y, cookie,
                                      performance_capture);
        zcl_clear_exception(jenv);
    } else if (cookie) {
        end_menu_trace(cookie, "rejected");
    }
    zcl_detach(attached);
}

JNIEXPORT void JNICALL
Java_com_zcl_client_GameActivity_nativeMouseButton(JNIEnv *env, jclass clazz, jint button, jboolean down, jlong state) {
    (void) env;
    (void) clazz;
    int attached = 0;
    JNIEnv *jenv = zcl_attach(&attached);
    if (jenv && g_probeClass && g_mouseButtonMethod) {
        (*jenv)->CallStaticVoidMethod(jenv, g_probeClass, g_mouseButtonMethod, button, down, state);
        zcl_clear_exception(jenv);
    }
    zcl_detach(attached);
}

JNIEXPORT jint JNICALL
Java_com_zcl_client_GameActivity_nativeCurrentFps(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return atomic_load(&input_fps);
}


JNIEXPORT void JNICALL
Java_com_zcl_client_GameActivity_nativeDisableInputEvents(JNIEnv *env, jclass cls) {
    (void) env;
    (void) cls;
    int attached;
    JNIEnv *game = zcl_attach(&attached);
    if (game && g_probeClass && g_inputFallbackMethod) {
        jstring reason = (*game)->NewStringUTF(game, "Android notification channel unavailable");
        if (reason) (*game)->CallStaticVoidMethod(game, g_probeClass, g_inputFallbackMethod, reason);
        if (reason) (*game)->DeleteLocalRef(game, reason);
        zcl_clear_exception(game);
    }
    zcl_detach(attached);
}

// Query only the embedded game VM. Android's JNIEnv belongs to a different VM.
JNIEXPORT jlongArray JNICALL
Java_com_zcl_client_GameActivity_nativePerformanceStats(JNIEnv *env, jclass cls) {
    (void) cls;
    jlong values[4] = {-1, -1, -1, -1};
    int attached = 0;
    JNIEnv *game = zcl_attach(&attached);
    if (game) {
        jclass runtime = (*game)->FindClass(game, "java/lang/Runtime");
        if (runtime) {
            jmethodID get = (*game)->GetStaticMethodID(game, runtime, "getRuntime", "()Ljava/lang/Runtime;");
            jobject instance = get ? (*game)->CallStaticObjectMethod(game, runtime, get) : NULL;
            if (instance && !(*game)->ExceptionCheck(game)) {
                jmethodID total = (*game)->GetMethodID(game, runtime, "totalMemory", "()J");
                jmethodID free_mem = total ? (*game)->GetMethodID(game, runtime, "freeMemory", "()J") : NULL;
                jmethodID max = free_mem ? (*game)->GetMethodID(game, runtime, "maxMemory", "()J") : NULL;
                if (max && !(*game)->ExceptionCheck(game)) {
                    jlong allocated = (*game)->CallLongMethod(game, instance, total);
                    if (!(*game)->ExceptionCheck(game)) {
                        jlong available = (*game)->CallLongMethod(game, instance, free_mem);
                        if (!(*game)->ExceptionCheck(game)) values[0] = allocated - available;
                    }
                    if (!(*game)->ExceptionCheck(game)) values[1] = (*game)->CallLongMethod(game, instance, max);
                }
                (*game)->DeleteLocalRef(game, instance);
            }
            (*game)->DeleteLocalRef(game, runtime);
        }
        zcl_clear_exception(game);
        zcl_detach(attached);
    }
    void *graphics = dlopen("libzclvulkan.so", RTLD_NOW | RTLD_NOLOAD);
    if (graphics) {
        void (*stats)(int64_t *, int64_t *) = dlsym(graphics, "zcl_present_stats");
        if (stats) {
            int64_t interval = -1, duration = -1;
            stats(&interval, &duration);
            values[2] = interval;
            values[3] = duration;
        }
        dlclose(graphics);
    }
    jlongArray result = (*env)->NewLongArray(env, 4);
    if (result) (*env)->SetLongArrayRegion(env, result, 0, 4, values);
    return result;
}
