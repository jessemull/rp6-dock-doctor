/*
 * libFuzzer harness for the text the root daemon reads from files the app writes, other than the
 * config: control-fifo lines, add-extra and arrange requests, hidden-state lines and the restore plan.
 * Unity-includes the daemon sources the same way daemon_test.c does.
 */
#include <stdint.h>
#include <string.h>

#define main input_mirror_main
#include "../../../main/native/input_mirror.c"
#undef main
#include "../../../main/native/args.c"
#include "../../../main/native/capture.c"
#include "../../../main/native/config.c"
#include "../../../main/native/control.c"
#include "../../../main/native/evdev.c"
#include "../../../main/native/hide_nodes.c"
#include "../../../main/native/log_trim.c"
#include "../../../main/native/mapping.c"
#include "../../../main/native/mouse.c"
#include "../../../main/native/multi_pad.c"
#include "../../../main/native/pad_source.c"
#include "../../../main/native/restore_plan.c"
#include "../../../main/native/source_state.c"

int LLVMFuzzerTestOneInput(const uint8_t *data, size_t size) {
    // Room for a whole restore plan; the line parsers get the same bytes.
    static char text[8192];
    size_t n = size;
    if (n >= sizeof(text)) {
        n = sizeof(text) - 1;
    }
    memcpy(text, data, n);
    text[n] = '\0';

    char payload[CONTROL_LINE_MAX];
    memset(payload, 0, sizeof(payload));
    (void)parse_control_line(text, payload, sizeof(payload));
    struct add_extra_request request;
    (void)parse_add_extra(text, &request);
    struct arrange_request arrange;
    (void)parse_arrange(text, &arrange);
    struct hidden_node node;
    (void)parse_hidden_state_line(text, &node);
    static struct restore_plan plan;
    (void)restore_plan_parse(text, &plan);
    return 0;
}
