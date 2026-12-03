#ifndef ZCL_CPU_GROUPS_H
#define ZCL_CPU_GROUPS_H

#include <stddef.h>

/** Disabled entries have group 0. Enabled entries sorted by their capacity have group 1 or 2. */
static inline int zcl_cpu_groups(const unsigned char *allowed, const long *capacity,
                                 unsigned char *groups, size_t count) {
    long minimum = 0;
    for (size_t i = 0; i < count; ++i) {
        groups[i] = 0;
        if (!allowed[i]) continue;
        if (capacity[i] <= 0) return 0;
        if (minimum == 0 || capacity[i] < minimum) minimum = capacity[i];
    }
    int has_performance = 0;
    for (size_t i = 0; i < count; ++i) {
        if (!allowed[i]) continue;
        groups[i] = capacity[i] == minimum ? 1 : 2;
        has_performance |= groups[i] == 2;
    }
    return has_performance;
}

#endif
