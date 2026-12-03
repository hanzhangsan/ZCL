#include <assert.h>
#include <stdio.h>
#include "../../app/src/main/cpp/src/cpu_groups.h"

int main(void) {
    const long capacities[] = {100, 100, 170, 210};
    const unsigned char all[] = {1, 1, 1, 1};
    const unsigned char small[] = {1, 1, 0, 0};
    const unsigned char restricted[] = {0, 0, 1, 1};
    const unsigned char empty[] = {0, 0, 0, 0};
    const long unknown[] = {100, 0, 170, 210};
    unsigned char result[4];
    assert(zcl_cpu_groups(all, capacities, result, 4));
    assert(result[0] == 1 && result[1] == 1 && result[2] == 2 && result[3] == 2);
    assert(!zcl_cpu_groups(small, capacities, result, 4));
    assert(!zcl_cpu_groups(empty, capacities, result, 4));
    assert(!zcl_cpu_groups(all, unknown, result, 4));
    assert(zcl_cpu_groups(restricted, unknown, result, 4));
    assert(result[0] == 0 && result[1] == 0 && result[2] == 1 && result[3] == 2);
    puts("ZCL CPU topology grouping regression passed");
}
