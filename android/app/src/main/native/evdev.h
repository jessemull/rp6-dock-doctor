#ifndef EVDEV_H
#define EVDEV_H

#include <linux/input.h>
#include <stddef.h>

/*
 * The handful of primitives every part of the daemon needs to put an event somewhere.
 * Both the virtual mouse and the forwarding path write events through these helpers.
 */

/** Milliseconds from a monotonic clock. Never wall time: this measures holds and cadences. */
long long now_ms(void);

/** write(2) that finishes the buffer, retrying only EINTR. Returns 0, or -1 with errno set. */
int write_full(int fd, const void *buffer, size_t length);

/** Build one input_event and write it. Returns 0, or -1. */
int emit_event(int fd, unsigned short type, unsigned short code, int value);

/**
 * Write one event, retrying briefly.
 *
 * For the TARGET specifically — the internal controller, which almost never truly goes away — so a
 * momentary hiccup costs a few milliseconds rather than the whole mirror. Returns 0, or -1 once the
 * retries are spent.
 */
int write_event_tolerant(int fd, const struct input_event *event);

struct axis_range;

/**
 * Record every absolute axis `fd` declares into `out` (indexed by ABS code), with its travel and
 * resting value. Axes it does not declare are left as they were.
 */
void query_axis_ranges(int fd, struct axis_range *out);

/**
 * Confirm the open node is the pad the caller named. `expected_vendor` and `expected_product` of 0
 * mean the caller did not name an identity; the ioctl must still succeed. Returns 0 on a match.
 */
int confirm_source_identity(int fd, unsigned short expected_vendor, unsigned short expected_product,
                            const char *expected_uniq);

#endif  // EVDEV_H
