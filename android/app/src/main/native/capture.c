#include "capture.h"

#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "evdev.h"

// Capture expires this long after the last command. Long enough that a user reading the prompt is
// never cut off, short enough that a crashed app does not leave the pad mute for a whole session.
// Not const so the host tests can expire a session without waiting for it.
static long long capture_idle_timeout_ms = 30000;

// How far an axis must move from rest to count as pressed, as a fraction of its FULL travel. A stick
// pushed to its limit moves half of it; a trigger pressed fully moves all of it. Anything below this
// is drift or a neighbouring axis twitching, which would otherwise capture the wrong control.
static const double CAPTURE_DEFLECTION = 0.35;

// Press capture: a held axis counts as let go once back under this share of its travel. Lower than
// the deflection, so an axis hovering at the threshold does not flicker down and up.
static const double CAPTURE_RELEASE = 0.25;

// Lines waiting for capture_flush, all for one file. Held back because opening and writing the log for
// every line, ahead of the event it describes, delayed what the game sees. Room for several full
// batches of events.
static char pending[8192];
static size_t pending_length = 0;
static const char *pending_path = NULL;

// The app clears the log by deleting it, so it is opened by name each time: an fd kept open would go
// on writing to the deleted file.
static int open_log(const char *path) {
    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    int fd = open(path, O_WRONLY | O_APPEND | O_CLOEXEC);
    if (fd >= 0 || errno != ENOENT) {
        return fd;
    }
    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    fd = open(path, O_WRONLY | O_CREAT | O_APPEND | O_CLOEXEC, 0644);
    // Explicit, since umask can strip bits off the O_CREAT mode: the app reads this root-owned file.
    if (fd >= 0 && fchmod(fd, 0644) != 0) {
        fprintf(stderr, "capture: chmod %s: %s\n", path, strerror(errno));
    }
    return fd;
}

void capture_flush(void) {
    if (pending_length == 0) {
        return;
    }
    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    int fd = open_log(pending_path);
    if (fd < 0) {
        fprintf(stderr, "capture: cannot open %s: %s\n", pending_path, strerror(errno));
    } else {
        if (write_full(fd, pending, pending_length) != 0) {
            fprintf(stderr, "capture: write %s: %s\n", pending_path, strerror(errno));
        }
        close(fd);
    }
    pending_length = 0;  // dropped if it could not be written: forwarding never waits for the log
}

static void capture_emit(const struct capture *c, const char *line) {
    if (c->log_path == NULL) {
        return;
    }
    size_t length = strlen(line);
    if (pending_path != c->log_path || length > sizeof(pending) - pending_length) {
        capture_flush();
        pending_path = c->log_path;
    }
    memcpy(pending + pending_length, line, length);
    pending_length += length;
}

void capture_begin(struct capture *c, enum capture_want want, long long now_ms) {
    // A capture step swallows events; echoing "what was forwarded" meanwhile would be a lie.
    c->monitoring = 0;
    if (want != CAPTURE_PRESS || c->want != CAPTURE_PRESS) {
        memset(c->held_sign, 0, sizeof(c->held_sign));
    }
    c->want = want;
    c->latched = 0;
    c->first_axis = -1;
    c->first_axis_sign = 0;
    c->last_command_ms = now_ms;
}

void capture_end(struct capture *c) {
    memset(c->held_sign, 0, sizeof(c->held_sign));
    c->want = CAPTURE_OFF;
    c->latched = 0;
    c->first_axis = -1;
    c->first_axis_sign = 0;
}

int capture_expired(const struct capture *c, long long now_ms) {
    return c->want != CAPTURE_OFF && now_ms - c->last_command_ms >= capture_idle_timeout_ms;
}

void monitor_begin(struct capture *c, long long now_ms) {
    capture_end(c);
    c->monitoring = 1;
    c->monitor_command_ms = now_ms;
}

void monitor_end(struct capture *c) {
    c->monitoring = 0;
}

static void monitor_emit(const struct capture *c, const char *kind, const struct input_event *event) {
    if (!c->monitoring || event->type == EV_SYN) {
        return;
    }
    char line[64];
    snprintf(line, sizeof(line), "%s %u %u %d\n", kind, (unsigned)event->type, (unsigned)event->code, event->value);
    capture_emit(c, line);
}

void monitor_note(const struct capture *c, const struct input_event *event) {
    monitor_emit(c, "out", event);
}

int monitor_withholds(const struct capture *c, const struct input_event *event) {
    return c->monitoring && event->type == EV_KEY && event->value != 0 &&
           (event->code == KEY_HOME || event->code == KEY_HOMEPAGE || event->code == BTN_MODE ||
            event->code == KEY_BACK);
}

void monitor_source(const struct capture *c, const struct input_event *event) {
    monitor_emit(c, "in", event);
}

void monitor_rest(const struct capture *c, const struct axis_range *axes, const int *neutral) {
    if (!c->monitoring) {
        return;
    }
    for (int code = 0; code < ABS_CNT; code++) {
        if (!axes[code].present) {
            continue;
        }
        char line[64];
        snprintf(line, sizeof(line), "rest %d %d\n", code, neutral[code]);
        capture_emit(c, line);
    }
}

// Same reasoning as capture: the log grows with every event, so an app that died with the test view
// open must not leave the daemon appending to it for the rest of the session.
int monitor_expired(const struct capture *c, long long now_ms) {
    return c->monitoring && now_ms - c->monitor_command_ms >= capture_idle_timeout_ms;
}

// Press capture: a key reports its press and release (not repeats); an axis reports crossing the
// deflection one way or the other, and coming back under the release share.
static void press_feed(struct capture *c,
                       const struct input_event *event,
                       const struct axis_range *axes,
                       const int *neutral) {
    char line[64];
    if (event->type == EV_KEY) {
        if (event->value == 0 || event->value == 1) {
            snprintf(line, sizeof(line), "%s button %u\n", event->value ? "down" : "up", (unsigned)event->code);
            capture_emit(c, line);
        }
        return;
    }
    if (event->type != EV_ABS || event->code >= ABS_CNT || !axes[event->code].present) {
        return;
    }
    long span = (long)axes[event->code].maximum - (long)axes[event->code].minimum;
    if (span <= 0) {
        return;
    }
    long moved = (long)event->value - (long)neutral[event->code];
    long distance = moved < 0 ? -moved : moved;
    int sign = moved < 0 ? -1 : 1;
    int held = c->held_sign[event->code];
    if (held != 0 && (sign != held || (double)distance < (double)span * CAPTURE_RELEASE)) {
        snprintf(line, sizeof(line), "up axis %u %d\n", (unsigned)event->code, held);
        capture_emit(c, line);
        c->held_sign[event->code] = 0;
        held = 0;
    }
    if (held == 0 && (double)distance >= (double)span * CAPTURE_DEFLECTION) {
        snprintf(line, sizeof(line), "down axis %u %d\n", (unsigned)event->code, sign);
        capture_emit(c, line);
        c->held_sign[event->code] = sign;
    }
}

int capture_feed(struct capture *c,
                 const struct input_event *event,
                 const struct axis_range *axes,
                 const int *neutral,
                 long long now_ms) {
    (void)now_ms;
    if (c->want == CAPTURE_OFF) {
        return 0;
    }
    // Everything is swallowed while a step is open, including the events we ignore below: the point
    // is that the controller drives the wizard and nothing else.
    if (c->want == CAPTURE_PRESS) {
        press_feed(c, event, axes, neutral);
        return 1;
    }
    if (c->latched) {
        return 1;
    }

    if (event->type == EV_KEY) {
        // Only the press. A release would immediately satisfy the following step too.
        if (event->value == 1) {
            char line[64];
            snprintf(line, sizeof(line), "button %u\n", (unsigned)event->code);
            capture_emit(c, line);
            c->latched = 1;
        }
        return 1;
    }

    if (event->type != EV_ABS || event->code >= ABS_CNT) {
        return 1;
    }

    const struct axis_range *range = &axes[event->code];
    if (!range->present) {
        return 1;
    }
    long span = (long)range->maximum - (long)range->minimum;
    if (span <= 0) {
        return 1;
    }
    long moved = (long)event->value - (long)neutral[event->code];
    long distance = moved < 0 ? -moved : moved;
    if ((double)distance < (double)span * CAPTURE_DEFLECTION) {
        return 1;
    }
    int sign = moved < 0 ? -1 : 1;

    if (c->want == CAPTURE_BUTTON) {
        // A trigger the other controller reports as a button still fills a button slot; the sign
        // says which way it had to travel to count as pressed.
        char line[64];
        snprintf(line, sizeof(line), "axis_button %u %d\n", (unsigned)event->code, sign);
        capture_emit(c, line);
        c->latched = 1;
        return 1;
    }

    // Stick: the first axis is remembered in silence and the second, different one completes the
    // pair. The app does not request stick captures today.
    if (c->first_axis < 0) {
        c->first_axis = (int)event->code;
        c->first_axis_sign = sign;
        return 1;
    }
    if (c->first_axis == (int)event->code) {
        return 1;
    }

    char line[96];
    snprintf(line, sizeof(line), "stick %d %u %d %d\n",
             c->first_axis, (unsigned)event->code, c->first_axis_sign, sign);
    capture_emit(c, line);
    c->latched = 1;
    return 1;
}
