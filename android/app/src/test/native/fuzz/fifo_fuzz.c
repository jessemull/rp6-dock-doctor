/*
 * libFuzzer harness for control-fifo line parsing (parse_control_line in control.c).
 * Unity-includes the daemon sources the same way daemon_test.c does.
 */
#include <stdint.h>
#include <string.h>

#define main input_mirror_main
#include "../../main/native/input_mirror.c"
#undef main
#include "../../main/native/args.c"
#include "../../main/native/capture.c"
#include "../../main/native/config.c"
#include "../../main/native/control.c"
#include "../../main/native/evdev.c"
#include "../../main/native/hide_nodes.c"
#include "../../main/native/log_trim.c"
#include "../../main/native/mapping.c"
#include "../../main/native/mouse.c"
#include "../../main/native/multi_pad.c"
#include "../../main/native/restore_plan.c"

int LLVMFuzzerTestOneInput(const uint8_t *data, size_t size) {
    char line[CONTROL_LINE_MAX + 64];
    size_t n = size;
    if (n >= sizeof(line)) {
        n = sizeof(line) - 1;
    }
    memcpy(line, data, n);
    line[n] = '\0';

    char payload[CONTROL_LINE_MAX];
    memset(payload, 0, sizeof(payload));
    (void)parse_control_line(line, payload, sizeof(payload));
    return 0;
}