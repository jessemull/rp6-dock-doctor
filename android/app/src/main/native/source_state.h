// What a grabbed controller itself reports as held, kept so events the kernel threw away can be
// made good.
//
// The kernel queues only so many events per reader. When the daemon falls behind (a busy handheld,
// a pad that streams its sticks) it empties the queue and leaves SYN_DROPPED in its place: a release
// lost there would keep its button down on the target until the next press of that button.
#ifndef SOURCE_STATE_H
#define SOURCE_STATE_H

#include <linux/input.h>

#include "mapping.h"

struct source_state {
    unsigned char key_down[KEY_CNT];
    int abs[ABS_CNT];
};

/** Handles one event from the controller. Returns 0, or -1 to stop. */
typedef int (*source_event_fn)(void *ctx, const struct input_event *event);

/** Start from what `fd` reports for each axis in `axes` now, with every button up. */
void source_state_init(struct source_state *state, int fd, const struct axis_range *axes);

/** Record one event as read from the controller. Called for every one, before it is acted on. */
void source_state_note(struct source_state *state, const struct input_event *event);

/** Throw away what `fd` still has queued. Bounded, so a pad that never stops reporting cannot hold us. */
void source_drain(int fd);

/** Whether this event says the kernel threw events away. */
int source_events_dropped(const struct input_event *event);

/**
 * After a drop: read what the controller holds now and hand `feed` an event for each difference,
 * releases first, closed by a SYN_REPORT. `feed` must record them with source_state_note, as it does
 * any other event. The caller discards the rest of the batch the drop was read in, and what is still
 * queued is discarded here: all of it is older than the state that is read.
 *
 * A controller that cannot be read is taken as untouched, so nothing stays held. Returns 0, or -1 as
 * soon as `feed` does. `name` says which controller this is in the log.
 */
int source_state_resync(struct source_state *state, int fd, const char *name, const struct axis_range *axes,
                        source_event_fn feed, void *ctx);

#endif  // SOURCE_STATE_H
