//
// Created by maks on 19.06.2023.
//

#define _GNU_SOURCE // we are GNU GPLv3

#include <errno.h>
#include <linux/limits.h>
#include <stdbool.h>
#include <unistd.h>
#include <stdio.h>
#include <fcntl.h>
#include <stdlib.h>
#include <sched.h>
#include <string.h>

#define FREQ_MAX 256

/**
 * Number of CPUs this process is allowed to run on, as reported by the kernel.
 *
 * sched_setaffinity() silently ignores bits above the configured CPU count, but the cpu_set_t
 * is a fixed size array, so the index still has to be validated before CPU_SET_S is used.
 */
static unsigned int bigcore_cpu_count() {
    long count = sysconf(_SC_NPROCESSORS_CONF);
    if (count < 1) return 1;
    return (unsigned int) count;
}

static void bigcore_format_cpu_path(char* buffer, size_t buffer_size, unsigned int cpu_core) {
    snprintf(buffer, buffer_size, "/sys/devices/system/cpu/cpu%u/cpufreq/cpuinfo_max_freq", cpu_core);
}

/**
 * Reads the maximum frequency of one CPU, in kHz.
 *
 * @return false when the CPU does not expose its frequency (offline core, kernel without cpufreq)
 */
static bool bigcore_read_max_freq(unsigned int cpu_core, unsigned long* out_freq) {
    char path_buffer[PATH_MAX];
    char freq_buffer[FREQ_MAX];
    char* discard;

    bigcore_format_cpu_path(path_buffer, sizeof(path_buffer), cpu_core);
    int fd = open(path_buffer, O_RDONLY);
    if (fd == -1) return false;

    ssize_t read_count = read(fd, freq_buffer, FREQ_MAX - 1);
    close(fd);
    if (read_count <= 0) return false;

    freq_buffer[read_count] = 0;
    *out_freq = strtoul(freq_buffer, &discard, 10);
    return true;
}

/**
 * Pins the calling thread onto the fastest CPU cluster of the device.
 *
 * The render loop of the game lives on this thread. Letting the scheduler migrate it onto a
 * little core in the middle of a frame is one of the causes of the micro stutter people see
 * while playing, so when the user asks for it we keep the thread on the cores that actually
 * run at the highest frequency.
 *
 * Every core that reaches the highest frequency is included, not just the first one found:
 * pinning to a single core would make the thread compete with whatever else the kernel puts
 * there, which is slower than letting it use the whole big cluster.
 *
 * The function is best effort. A device without cpufreq, or a kernel that refuses the
 * affinity mask, simply keeps the default behaviour.
 */
void bigcore_set_affinity() {
    unsigned int cpu_count = bigcore_cpu_count();
    unsigned int limit = cpu_count;
    if (limit > CPU_SETSIZE) limit = CPU_SETSIZE;

    unsigned long max_freq = 0;
    unsigned int known_cores = 0;

    // First pass: find the highest frequency of the device.
    for (unsigned int core = 0; core < limit; core++) {
        unsigned long freq = 0;
        if (!bigcore_read_max_freq(core, &freq)) continue;
        known_cores++;
        if (freq > max_freq) max_freq = freq;
    }

    if (known_cores == 0 || max_freq == 0) {
        printf("bigcore: no cpufreq information, keeping the default scheduling\n");
        return;
    }

    // Second pass: collect every core that runs at that frequency.
    cpu_set_t bigcore_affinity_set;
    CPU_ZERO(&bigcore_affinity_set);
    unsigned int selected = 0;
    for (unsigned int core = 0; core < limit; core++) {
        unsigned long freq = 0;
        if (!bigcore_read_max_freq(core, &freq)) continue;
        if (freq != max_freq) continue;
        CPU_SET_S(core, sizeof(bigcore_affinity_set), &bigcore_affinity_set);
        selected++;
    }

    if (selected == 0) {
        printf("bigcore: no core matched %lu Hz, keeping the default scheduling\n", max_freq);
        return;
    }

    printf("bigcore: %u fast core(s) at %lu Hz\n", selected, max_freq);

    if (sched_setaffinity(0, sizeof(bigcore_affinity_set), &bigcore_affinity_set) != 0) {
        // strerror(errno), not the return value: sched_setaffinity returns -1 on failure.
        printf("bigcore: setting affinity failed: %s\n", strerror(errno));
        return;
    }

    printf("bigcore: render thread pinned to the fast cluster\n");
}
