#include "evdev.h"

#include <errno.h>
#include <stdio.h>
#include <string.h>
#include <strings.h>
#include <sys/ioctl.h>
#include <time.h>
#include <unistd.h>

#include "mapping.h"

// Transient write errors to the target (the internal controller, which almost never truly
// disappears) are retried this many times before giving up — so a momentary hiccup doesn't tear
// down the whole mirror.
static const int TARGET_WRITE_RETRIES = 3;
static const long long FAILED_WRITE_LOG_MS = 1000;
static const long TARGET_WRITE_BACKOFF_NS = 1000000;  // 1 ms, doubled on each retry

long long now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

int write_full(int fd, const void *buffer, size_t length) {
    const unsigned char *cursor = (const unsigned char *)buffer;
    size_t remaining = length;

    while (remaining > 0) {
        ssize_t written = write(fd, cursor, remaining);
        if (written < 0) {
            if (errno == EINTR) {
                continue;
            }
            return -1;
        }

        if (written == 0) {
            errno = EIO;
            return -1;
        }

        cursor += written;
        remaining -= (size_t)written;
    }

    return 0;
}

// Write one input_event to fd. Used for the uinput mouse and for target neutralisation.
int emit_event(int fd, unsigned short type, unsigned short code, int value) {
    struct input_event event;
    memset(&event, 0, sizeof(event));
    event.type = type;
    event.code = code;
    event.value = value;
    if (write_full(fd, &event, sizeof(event)) == 0) {
        return 0;
    }
    // Most callers cannot act on this, so it is said here: at most once a second, because a dead
    // device fails every frame.
    static long long quiet_until_ms = 0;
    int failed_with = errno;
    if (now_ms() >= quiet_until_ms) {
        fprintf(stderr, "input write failed (type %u code %u): %s\n", type, code, strerror(failed_with));
        quiet_until_ms = now_ms() + FAILED_WRITE_LOG_MS;
    }
    errno = failed_with;
    return -1;
}

// Write one forwarded event to the target, tolerating a transient failure. write_full already
// retries EINTR; here we retry the whole write a few times with a short backoff so a momentary
// target error (the internal controller briefly busy) doesn't break the mirror loop. Gives up —
// returning -1 — only if it keeps failing, at which point the target is likely genuinely gone.
int write_event_tolerant(int fd, const struct input_event *event) {
    for (int attempt = 0; ; attempt++) {
        if (write_full(fd, event, sizeof(*event)) == 0) {
            return 0;
        }
        if (attempt >= TARGET_WRITE_RETRIES) {
            return -1;
        }
        int failed_with = errno;
        struct timespec pause = {0, TARGET_WRITE_BACKOFF_NS << attempt};
        nanosleep(&pause, NULL);
        errno = failed_with;  // the caller reports why the write failed, not the sleep
    }
}

/*
 * Put a stick whose sampled rest sits at one end of its travel back in the middle.
 *
 * The kernel only learns an axis's position from the pad's reports, and a plain HID pad that has not
 * sent one yet (just plugged in, the mirror starting straight away) reads 0 on every axis. On a
 * 0..255 stick that is the far end, not the centre: a binding measuring "how far is this pushed" from
 * there sees the untouched stick at half deflection one way and none of the other, and the mapping
 * wizard sees a stick pushed before anyone touches it. A real stick never rests at its limit, so a
 * stick axis found there is reset to mid-travel. Triggers are left alone: resting at the minimum is
 * exactly what they do. Which codes are sticks depends on the layout: Z/RZ are the right stick only
 * on a pad without RX/RY, and its triggers otherwise.
 */
static void settle_stick_rests(struct axis_range *axes) {
    int z_is_stick = !(axes[ABS_RX].present && axes[ABS_RY].present);
    static const unsigned short sticks[] = { ABS_X, ABS_Y, ABS_RX, ABS_RY, ABS_Z, ABS_RZ };
    for (size_t i = 0; i < sizeof(sticks) / sizeof(sticks[0]); i++) {
        unsigned short code = sticks[i];
        if ((code == ABS_Z || code == ABS_RZ) && !z_is_stick) {
            continue;
        }
        struct axis_range *a = &axes[code];
        if (a->present && (a->rest == a->minimum || a->rest == a->maximum)) {
            a->rest = (int)(((long long)a->minimum + (long long)a->maximum) / 2);
        }
    }
}

// Record every absolute axis a device declares, with its travel, so a remapped axis can be rescaled
// between the two controllers. Asked once per device at startup: the source is grabbed straight
// afterwards, and neither device's ranges change while it is connected.
void query_axis_ranges(int fd, struct axis_range *out) {
    unsigned long bits[(ABS_CNT + 8 * sizeof(unsigned long) - 1) / (8 * sizeof(unsigned long))];
    memset(bits, 0, sizeof(bits));
    if (ioctl(fd, EVIOCGBIT(EV_ABS, sizeof(bits)), bits) < 0) {
        fprintf(stderr, "query_axis_ranges: EVIOCGBIT failed: %s\n", strerror(errno));
        return;
    }

    for (int code = 0; code < ABS_CNT; code++) {
        size_t word = (size_t)code / (8 * sizeof(unsigned long));
        unsigned long bit = 1UL << ((size_t)code % (8 * sizeof(unsigned long)));
        if (!(bits[word] & bit)) {
            continue;
        }
        struct input_absinfo info;
        if (ioctl(fd, EVIOCGABS(code), &info) != 0) {
            fprintf(stderr, "query_axis_ranges: EVIOCGABS %d failed: %s\n", code, strerror(errno));
            continue;
        }
        if (info.maximum > info.minimum) {
            out[code].present = 1;
            out[code].minimum = info.minimum;
            out[code].maximum = info.maximum;
            // Where the axis sits untouched, asked for rather than assumed: a stick rests mid-travel
            // and a trigger at its minimum, and a binding that pushes an axis one way has to know
            // which end it is pushing from. The clamp only keeps it within the declared travel: a
            // stick or trigger partly held at this instant is still recorded as its rest.
            int resting = info.value;
            if (resting < info.minimum) resting = info.minimum;
            if (resting > info.maximum) resting = info.maximum;
            out[code].rest = resting;
        }
    }
    settle_stick_rests(out);
}

static int ioctl_uniq(int fd, char *buf, size_t size) {
    return ioctl(fd, EVIOCGUNIQ(size), buf);
}

// A pointer only so the host tests can report a unique string, which uinput cannot set.
static int (*read_uniq)(int fd, char *buf, size_t size) = ioctl_uniq;

int confirm_source_identity(int fd, unsigned short expected_vendor, unsigned short expected_product,
                            const char *expected_uniq) {
    struct input_id id;
    memset(&id, 0, sizeof(id));
    if (ioctl(fd, EVIOCGID, &id) != 0) {
        fprintf(stderr, "identity: EVIOCGID failed: %s\n", strerror(errno));
        return -1;
    }
    if (expected_vendor != 0 && (id.vendor != expected_vendor || id.product != expected_product)) {
        fprintf(stderr, "identity: node is %04x:%04x, expected %04x:%04x\n", id.vendor, id.product,
                expected_vendor, expected_product);
        return -1;
    }
    if (expected_uniq != NULL && expected_uniq[0] != '\0') {
        char uniq[128];
        memset(uniq, 0, sizeof(uniq));
        // Success is the number of bytes copied; ENOENT means the node has no unique string at all,
        // as the firmware's copy of a pad does not, and leaves the ids above as its identity.
        if (read_uniq(fd, uniq, sizeof(uniq) - 1) < 0 && errno != ENOENT) {
            fprintf(stderr, "identity: EVIOCGUNIQ failed: %s\n", strerror(errno));
            return -1;
        }
        if (uniq[0] != '\0' && strcasecmp(uniq, expected_uniq) != 0) {
            fprintf(stderr, "identity: uniq does not match the expected pad\n");
            return -1;
        }
    }
    return 0;
}
