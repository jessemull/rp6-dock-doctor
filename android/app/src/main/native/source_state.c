#include "source_state.h"

#include <errno.h>
#include <poll.h>
#include <stdio.h>
#include <string.h>
#include <sys/ioctl.h>
#include <unistd.h>

#define BITS_PER_LONG_WORD (8 * sizeof(unsigned long))
#define MAX_DRAIN_READS 64

static int read_axis(int fd, int code, int fallback) {
    struct input_absinfo info;
    if (ioctl(fd, EVIOCGABS(code), &info) == 0) {
        return info.value;
    }
    fprintf(stderr, "source: could not read axis %d (%s); taking it as at rest\n", code, strerror(errno));
    return fallback;
}

void source_state_init(struct source_state *state, int fd, const struct axis_range *axes) {
    memset(state, 0, sizeof(*state));
    for (int code = 0; code < ABS_CNT; code++) {
        // The raw value, not the settled rest: an axis the pad has never reported still reads the
        // same later, and must not look moved.
        state->abs[code] = axes[code].present ? read_axis(fd, code, axes[code].rest) : 0;
    }
}

void source_state_note(struct source_state *state, const struct input_event *event) {
    if (event->type == EV_KEY && event->code < KEY_CNT) {
        state->key_down[event->code] = event->value != 0;
    } else if (event->type == EV_ABS && event->code < ABS_CNT) {
        state->abs[event->code] = event->value;
    }
}

int source_events_dropped(const struct input_event *event) {
    return event->type == EV_SYN && event->code == SYN_DROPPED;
}

// Throw away what is still queued: it is older than the state about to be read, and an axis would
// otherwise step back through it. Bounded, so a pad that never stops reporting cannot hold us here.
static void drain_queue(int fd) {
    struct input_event stale[64];
    struct pollfd p = {.fd = fd, .events = POLLIN};
    for (int i = 0; i < MAX_DRAIN_READS && poll(&p, 1, 0) > 0 && (p.revents & POLLIN); i++) {
        if (read(fd, stale, sizeof(stale)) <= 0) {
            return;
        }
    }
}

static int feed_one(source_event_fn feed, void *ctx, unsigned short type, unsigned short code, int value) {
    struct input_event event;
    memset(&event, 0, sizeof(event));
    event.type = type;
    event.code = code;
    event.value = value;
    return feed(ctx, &event);
}

static int feed_keys(const struct source_state *state, const unsigned long *held, int down, source_event_fn feed,
                     void *ctx) {
    for (int code = 0; code < KEY_CNT; code++) {
        int now_down = (int)((held[(size_t)code / BITS_PER_LONG_WORD] >> ((size_t)code % BITS_PER_LONG_WORD)) & 1UL);
        if (now_down != down || state->key_down[code] == down) {
            continue;
        }
        if (feed_one(feed, ctx, EV_KEY, (unsigned short)code, down) != 0) {
            return -1;
        }
    }
    return 0;
}

int source_state_resync(struct source_state *state, int fd, const char *name, const struct axis_range *axes,
                        source_event_fn feed, void *ctx) {
    drain_queue(fd);
    unsigned long held[(KEY_CNT + BITS_PER_LONG_WORD - 1) / BITS_PER_LONG_WORD];
    memset(held, 0, sizeof(held));
    int readable = ioctl(fd, EVIOCGKEY(sizeof(held)), held) >= 0;
    if (readable) {
        fprintf(stderr, "%s: the kernel dropped events; caught up from its state\n", name);
    } else {
        fprintf(stderr, "%s: the kernel dropped events and its state is unreadable (%s); releasing\n", name,
                strerror(errno));
        memset(held, 0, sizeof(held));
    }

    // Releases first, so a button swapped for another during the gap is never down with it.
    if (feed_keys(state, held, 0, feed, ctx) != 0) {
        return -1;
    }
    for (int code = 0; code < ABS_CNT; code++) {
        if (!axes[code].present) {
            continue;
        }
        int value = readable ? read_axis(fd, code, axes[code].rest) : axes[code].rest;
        if (value != state->abs[code] && feed_one(feed, ctx, EV_ABS, (unsigned short)code, value) != 0) {
            return -1;
        }
    }
    if (feed_keys(state, held, 1, feed, ctx) != 0) {
        return -1;
    }
    // Always, since the frame the drop cut short may have been half forwarded.
    return feed_one(feed, ctx, EV_SYN, SYN_REPORT, 0);
}
