// Recording which control the user pressed, for the mapping wizard.
//
// The app cannot do this itself: the mirror holds an exclusive grab on the controller and has
// unlinked its /dev/input node, so not one of its events reaches the framework. While a capture step
// is open the daemon stops forwarding and writes what it sees to a log the app reads.
#ifndef CAPTURE_H
#define CAPTURE_H

#include <linux/input.h>

#include "mapping.h"

// What the wizard is asking for. The same physical event means different things depending on this:
// an axis is a button when a button was asked for, and half of a stick when a stick was.
//
// The app's wizard asks only for CAPTURE_PRESS. CAPTURE_BUTTON and CAPTURE_STICK remain because the
// protocol still defines their commands (docs/PROTOCOL.md) and a daemon answers all of them.
enum capture_want {
    CAPTURE_OFF = 0,
    CAPTURE_BUTTON,
    CAPTURE_STICK,
    // Every control going down and coming back up, for the app to decide what counts: what makes
    // mapping on release and holding to pause possible.
    CAPTURE_PRESS,
};

struct capture {
    enum capture_want want;
    int latched;           // this step already produced a result; ignore input until the next one
    int first_axis;        // stick capture: the axis seen first, waiting for a different second
    int first_axis_sign;
    // Press capture: which way each axis is held past the deflection (-1, 1), or 0 at rest.
    int held_sign[ABS_CNT];
    long long last_command_ms;
    const char *log_path;
    // Monitor mode: echo every event forwarded to the target into the same log, for the app's live
    // test view. Unlike capture it forwards normally. Exclusive with capture.
    int monitoring;
    long long monitor_command_ms;
};

/**
 * Open a capture step, clearing the latch and any half-captured stick. Renewing a press capture keeps
 * what is held, so a control held across the renewal still reports coming back up.
 */
void capture_begin(struct capture *c, enum capture_want want, long long now_ms);

/** Close capture and resume normal forwarding. */
void capture_end(struct capture *c);

/**
 * Feed one event from the grabbed controller.
 *
 * Returns 1 when the event was consumed and must NOT be forwarded — which is every event while a
 * step is open, so mapping the A button does not also press A in whatever is on screen.
 *
 * `neutral` is each axis's resting value, sampled before the controller was grabbed. Deflection is
 * measured from there rather than from the middle of the range, which is what lets one rule cover a
 * stick that rests centred and a trigger that rests at its minimum.
 */
int capture_feed(struct capture *c,
                 const struct input_event *event,
                 const struct axis_range *axes,
                 const int *neutral,
                 long long now_ms);

/**
 * True once capture has been idle long enough that its owner is presumably gone. A daemon left
 * capturing forwards nothing, so the controller would go dead with no way to revive it from the
 * controller itself.
 */
int capture_expired(const struct capture *c, long long now_ms);

/**
 * Write the results held back so far to the log. Everything here only buffers its lines, so the main
 * loop calls this before each poll(): nothing may wait there while the daemon sleeps.
 */
void capture_flush(void);

/** Start (or keep alive) echoing forwarded events. Ends any open capture step. */
void monitor_begin(struct capture *c, long long now_ms);

void monitor_end(struct capture *c);

/** Append one forwarded event as `out <type> <code> <value>`; SYN is skipped. No-op when off. */
void monitor_note(const struct capture *c, const struct input_event *event);

/**
 * True for a press of Home (KEY_HOME, KEY_HOMEPAGE, BTN_MODE) or Back (KEY_BACK) made while monitoring.
 * The setup screen is open then: Home would throw the user out of it, which Android lets no app block,
 * and Back would close it. The caller asks only for mapped events, and reports the press without sending
 * it. A release is never withheld, so a press sent before monitoring began still ends.
 */
int monitor_withholds(const struct capture *c, const struct input_event *event);

/**
 * Append one event as read from the controller, before any mapping, as `in <type> <code> <value>`;
 * SYN is skipped. No-op when off. The setup screen navigates from these, so a remap it is editing can
 * never take away the controls that would undo it.
 */
void monitor_source(const struct capture *c, const struct input_event *event);

/**
 * Append each present axis's resting value as `rest <code> <value>`. An axis is only echoed when it
 * changes, so without this the app takes a stick's first movement for its rest. No-op when off.
 */
void monitor_rest(const struct capture *c, const struct axis_range *axes, const int *neutral);

/** True once monitor mode has gone 30 s without a command: its owner is presumably gone. */
int monitor_expired(const struct capture *c, long long now_ms);

#endif  // CAPTURE_H
