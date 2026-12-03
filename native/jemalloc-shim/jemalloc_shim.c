// Minimal libjemalloc ABI shim for the G2 bootstrap.
// LWJGL's JEmalloc binding resolves all je_* symbols at class init; Minecraft
// uses malloc/free on the hot path. Real jemalloc should replace this later.
#include <errno.h>
#include <malloc.h>
#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

void *je_malloc(size_t size) { return malloc(size); }
void *je_calloc(size_t n, size_t size) { return calloc(n, size); }
int je_posix_memalign(void **p, size_t alignment, size_t size) {
    if (!p) return EINVAL;
    *p = memalign(alignment, size);
    return *p ? 0 : ENOMEM;
}
void *je_aligned_alloc(size_t alignment, size_t size) { return memalign(alignment, size); }
void *je_realloc(void *ptr, size_t size) { return realloc(ptr, size); }
void je_free(void *ptr) { free(ptr); }
void je_free_sized(void *ptr, size_t size) { (void) size; free(ptr); }
void je_free_aligned_sized(void *ptr, size_t size, size_t alignment) {
    (void) size; (void) alignment; free(ptr);
}
void *je_mallocx(size_t size, int flags) { (void) flags; return malloc(size); }
void *je_rallocx(void *ptr, size_t size, int flags) { (void) flags; return realloc(ptr, size); }
size_t je_xallocx(void *ptr, size_t size, size_t extra, int flags) {
    (void) ptr; (void) extra; (void) flags; return size;
}
size_t je_sallocx(const void *ptr, int flags) {
    (void) flags;
    return ptr ? malloc_usable_size((void *) ptr) : 0;
}
void je_dallocx(void *ptr, int flags) { (void) flags; free(ptr); }
void je_sdallocx(void *ptr, size_t size, int flags) {
    (void) size; (void) flags; free(ptr);
}
size_t je_nallocx(size_t size, int flags) { (void) flags; return size; }
int je_mallctl(const char *name, void *oldp, size_t *oldlenp, void *newp, size_t newlen) {
    (void) name; (void) oldp; (void) oldlenp; (void) newp; (void) newlen;
    return ENOENT;
}
int je_mallctlnametomib(const char *name, size_t *mib, size_t *miblenp) {
    (void) name; (void) mib; (void) miblenp;
    return ENOENT;
}
int je_mallctlbymib(const size_t *mib, size_t miblen, void *oldp, size_t *oldlenp,
                    void *newp, size_t newlen) {
    (void) mib; (void) miblen; (void) oldp; (void) oldlenp; (void) newp; (void) newlen;
    return ENOENT;
}
void je_malloc_stats_print(void (*write_cb)(void *, const char *), void *cbopaque, const char *opts) {
    (void) write_cb; (void) cbopaque; (void) opts;
}
size_t je_malloc_usable_size(void *ptr) { return ptr ? malloc_usable_size(ptr) : 0; }
void je_malloc_message(void *cbopaque, const char *s) { (void) cbopaque; (void) s; }
