// One physical controller as the daemon holds it: what goes with the controller, not with the player it
// feeds. The player's side (target, mapping, held buttons, capture) lives in mirror_state for Player 1
// and in extra_pad_slot for Players 2–4.
#ifndef PAD_SOURCE_H
#define PAD_SOURCE_H

#include <linux/input.h>
#include <sys/types.h>

#include "hide_nodes.h"
#include "mapping.h"
#include "source_state.h"

struct pad_source {
    int fd;          // the evdev node, grabbed unless it is paused, or -1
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

// What the session allows hide_node to unlink, and how it records it.
struct hide_rules {
    unsigned short vendor;
    dev_t target_rdev;
    hide_persist_fn persist;
    void *persist_ctx;
};

// Set which nodes go with this controller, without hiding them yet.
void pad_source_set_hide_paths(struct pad_source *pad, const char *const *paths, int count);

// Hide every one of them that is not hidden already.
void pad_source_hide(struct pad_source *pad, const struct hide_rules *rules);

// Take an open controller away from Android: grab it, drop what it had queued and hide its nodes.
// Returns 0, or -1 with nothing changed when the grab fails.
int pad_source_take(struct pad_source *pad, const struct hide_rules *rules);

// Hand a taken controller back to Android and keep it open.
void pad_source_give_back(struct pad_source *pad);

// Close it and forget where it was: its event number may go to another controller.
void pad_source_close(struct pad_source *pad);

#endif  // PAD_SOURCE_H
