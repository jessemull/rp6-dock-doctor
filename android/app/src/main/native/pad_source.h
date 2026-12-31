// One physical controller as the daemon holds it: what goes with the controller, not with the player it
// feeds. The player's side (target, mapping, held buttons, capture) lives in mirror_state for Player 1
// and in extra_pad_slot for Players 2–4.
#ifndef PAD_SOURCE_H
#define PAD_SOURCE_H

#include <linux/input.h>

#include "hide_nodes.h"
#include "mapping.h"
#include "source_state.h"

struct pad_source {
    int fd;          // the evdev node, grabbed while it forwards, or -1
    char path[256];  // where it was opened
    // Absolute travel and resting values, read once before the grab: a remapped axis is rescaled from
    // them, and the capture step measures deflection from the rest.
    struct axis_range axes[ABS_CNT];
    int neutral[ABS_CNT];
    // What the controller itself holds, for catching up when the kernel drops events.
    struct source_state now;
    struct hidden_node hidden[MAX_HIDE_NODES];
    int hide_count;
};

#endif  // PAD_SOURCE_H
