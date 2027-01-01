#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/poll.h>
#include <sys/resource.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

#include "args.h"
#include "capture.h"
#include "config.h"
#include "control.h"
#include "evdev.h"
#include "hide_nodes.h"
#include "log_trim.h"
#include "mapping.h"
#include "mouse.h"
#include "multi_pad.h"
#include "pad_source.h"
#include "restore_plan.h"
#include "source_state.h"

static volatile sig_atomic_t keep_running = 1;
// Set when the heartbeat watchdog ended the run, as opposed to a signal: only then is the app gone.
static volatile sig_atomic_t owner_gone = 0;
static const long long HEARTBEAT_INTERVAL_MS = 1000;
// Consecutive beats the heartbeat path may stay missing before we conclude this daemon has no owner
// left and shut down. The app deletes that path exactly when it wants us gone (it was uninstalled,
// its data was cleared, or it is abandoning a duplicate launch), so five seconds of absence is
// decisive without being twitchy.
static const int HEARTBEAT_MISSING_LIMIT = 5;
// Beats between checks of the log's size.
static const int LOG_TRIM_EVERY_BEATS = 60;

// Events pulled from the source in a single read(). evdev returns whole events only, so one read
// coalesces a frame's worth of axis+button+SYN events instead of one syscall each. 32 is ample —
// a single frame rarely exceeds ~10 events; any overflow is drained by the next loop.
#define EVENT_BATCH_SIZE 32

// The app ↔ daemon contract this build speaks. PROTOCOL_VERSION in android/protocol must match;
// the golden files both test suites read are what hold the two to it.
#define INPUT_MIRROR_PROTOCOL_VERSION 7

struct hide_persist_ctx {
    const char *path;
    const struct pad_source *primary;  // Player 1's, or NULL without one
    const struct multi_pad_state *extras;
};

// Nodes an earlier session hid and the heal at this start could not restore. Every write of the state
// file includes them, so this session never drops their only record.
static struct hidden_node carried[MAX_HIDDEN_STATE_NODES - MAX_SESSION_HIDDEN_NODES];
static int carried_count = 0;

static void heal_before_session(const char *path) {
    carried_count = restore_from_state_file(path, carried, (int)(sizeof(carried) / sizeof(carried[0])));
}

// Whether `node` is already among the first `count` entries of `nodes` as still hidden.
static int already_recorded(const struct hidden_node *nodes, int count, const struct hidden_node *node) {
    for (int i = 0; i < count; i++) {
        if (nodes[i].active && nodes[i].rdev == node->rdev && strcmp(nodes[i].path, node->path) == 0) {
            return 1;
        }
    }
    return 0;
}

static int write_combined_hidden_state(const char *path, const struct hidden_node *primary, int primary_count,
                                        const struct multi_pad_state *extras) {
    if (path == NULL) {
        return -1;
    }
    struct hidden_node all[MAX_HIDDEN_STATE_NODES];
    int total = primary_count;
    if (total > MAX_HIDDEN_STATE_NODES) {
        total = MAX_HIDDEN_STATE_NODES;
    }
    if (total > 0 && primary != NULL) {
        memcpy(all, primary, (size_t)total * sizeof(all[0]));
    }
    total += multi_pad_collect_hidden(extras, all + total, MAX_HIDDEN_STATE_NODES - total);
    for (int i = 0; i < carried_count && total < MAX_HIDDEN_STATE_NODES; i++) {
        if (carried[i].active && !already_recorded(all, total, &carried[i])) {
            all[total++] = carried[i];
        }
    }
    // At the cap a further hidden node would have no heal record; hide_node is only reached with
    // room left, so reaching it is worth saying out loud rather than truncating in silence.
    if (total >= MAX_HIDDEN_STATE_NODES) {
        fprintf(stderr, "hidden-state: %d nodes recorded, at the cap of %d\n", total, MAX_HIDDEN_STATE_NODES);
    }
    return write_hidden_state(path, all, total);
}

// hide_node calls this before unlink, so a kill in that window still has a heal record.
static int persist_hidden_progress(void *ctx) {
    struct hide_persist_ctx *progress = ctx;
    const struct pad_source *primary = progress->primary;
    return write_combined_hidden_state(progress->path, primary == NULL ? NULL : primary->hidden,
                                       primary == NULL ? 0 : primary->hide_count, progress->extras) == 0;
}

// The end of a session, after its own nodes were restored: retry what an earlier one left, then keep
// the state file while anything is still hidden and remove it otherwise.
static void settle_hidden_state(const char *path, const struct hidden_node *primary, int primary_count,
                                const struct multi_pad_state *extras) {
    restore_hidden_nodes(carried, carried_count);
    if (path == NULL) {
        return;
    }
    struct hidden_node extra_left[MAX_SESSION_HIDDEN_NODES];
    if ((primary != NULL && count_active_hidden(primary, primary_count) > 0) ||
        multi_pad_collect_hidden(extras, extra_left, MAX_SESSION_HIDDEN_NODES) > 0 ||
        count_active_hidden(carried, carried_count) > 0) {
        write_combined_hidden_state(path, primary, primary_count, extras);
    } else if (unlink(path) != 0 && errno != ENOENT) {
        fprintf(stderr, "hidden-state: unlink %s: %s\n", path, strerror(errno));
    }
}

// Virtual mouse mode (opt-in via --virtual-mouse). L3+R3 held this long toggles the mode; while
// on, the grabbed controller drives a self-created uinput pointer instead of the target node. The
// pointer itself lives in mouse.c; what stays here is the combo that summons it and the shell
// command it occasionally asks for.
static const long long MOUSE_TOGGLE_HOLD_MS = 1000;

// Select+L1 held this long sends Back (opt-in via --select-l1-back), for pads with no Home button.
static const long long BACK_COMBO_HOLD_MS = 1000;
// How long Select+R1 is held before it goes to the home screen.
static const long long HOME_COMBO_HOLD_MS = 1000;

// Home-as-Back sends Back only for a press shorter than this. Holding Home is how many pads power
// off (8BitDo ~3 s), and that hold ends in a release, either the user letting go or the one the
// kernel synthesises as the pad drops off. A tap is well under half a second, so this leaves room
// for a slow tap while staying far below any power-off hold.
static const long long HOME_AS_BACK_MAX_PRESS_MS = 700;

/*
 * When the built-in pad is in a Nintendo-layout mode we remap the four face buttons of a mirrored
 * external controller to match: A and B (south/east) are swapped, and X and Y (north/west) are
 * swapped, so the physically-labelled button acts as its label rather than its Xbox-position
 * equivalent. Which target ids mean "Nintendo layout" is handheld data the app owns; it tells us
 * with --nintendo-layout, and an Xbox-layout target passes through untouched.
 */
#ifndef BTN_SOUTH
#define BTN_SOUTH 0x130
#endif
#ifndef BTN_EAST
#define BTN_EAST 0x131
#endif
#ifndef BTN_NORTH
#define BTN_NORTH 0x133
#endif
#ifndef BTN_WEST
#define BTN_WEST 0x134
#endif
#ifndef BTN_THUMBL
#define BTN_THUMBL 0x13d
#endif
#ifndef BTN_THUMBR
#define BTN_THUMBR 0x13e
#endif
#ifndef BTN_TL
#define BTN_TL 0x136
#endif
#ifndef BTN_TR
#define BTN_TR 0x137
#endif
#ifndef BTN_SELECT
#define BTN_SELECT 0x13a
#endif
#ifndef BTN_START
#define BTN_START 0x13b
#endif
// The vendor a node must carry before hide_node will unlink it. A handheld's firmware republishes
// external pads under its OWN vendor — the one its built-in pad, the mirror target, carries — so the
// target says which vendor marks a firmware twin on this device, with no list of handhelds to keep.
// Zero (the target's id could not be read) lets nothing but the daemon's own source be hidden.
static unsigned short hide_vendor_for_target(int have_target_id, unsigned short target_vendor) {
    return have_target_id ? target_vendor : 0;
}

static unsigned short swap_nintendo_face_button(unsigned short code) {
    switch (code) {
        case BTN_SOUTH:
            return BTN_EAST;
        case BTN_EAST:
            return BTN_SOUTH;
        case BTN_NORTH:
            return BTN_WEST;
        case BTN_WEST:
            return BTN_NORTH;
        default:
            return code;
    }
}

static void handle_signal(int signal_number) {
    (void)signal_number;
    keep_running = 0;
}

/*
 * Run a shell command WITHOUT blocking the mirror loop. A plain system() here would stall input
 * forwarding for the whole duration of the command — `input keyevent` spins up an app_process (JVM)
 * and can take hundreds of ms — dropping controller events and, if long enough, starving the
 * heartbeat into a false "dead" state. Forking lets the parent keep polling the source.
 */
static void run_detached(const char *command) {
    pid_t pid = fork();
    if (pid < 0) {
        fprintf(stderr, "fork failed: %s\n", strerror(errno));
        return;
    }
    if (pid == 0) {
        // Restore default SIGCHLD so system()'s internal waitpid works in the child.
        signal(SIGCHLD, SIG_DFL);
        // The daemon's own priority is for forwarding. Inherited, it would put a JVM starting up on a
        // par with the controllers.
        if (setpriority(PRIO_PROCESS, 0, 0) != 0) {
            fprintf(stderr, "setpriority: %s\n", strerror(errno));
        }
        _exit(system(command) == -1 ? EXIT_FAILURE : EXIT_SUCCESS);
    }
    // Parent: with SIGCHLD ignored (set in main) the child is auto-reaped; never wait on it.
}

static int is_home_button(unsigned short code) {
#ifdef KEY_HOMEPAGE
    if (code == KEY_HOMEPAGE) {
        return 1;
    }
#endif
#ifdef KEY_HOME
    if (code == KEY_HOME) {
        return 1;
    }
#endif
#ifdef BTN_MODE
    if (code == BTN_MODE) {
        return 1;
    }
#endif
    return code == 172;
}

static int is_select_button(unsigned short code) {
#ifdef BTN_SELECT
    if (code == BTN_SELECT) {
        return 1;
    }
#endif
#ifdef KEY_SELECT
    if (code == KEY_SELECT) {
        return 1;
    }
#endif
    return code == 314;
}

// Where the shell commands go. A pointer only so the host tests can record them instead of forking a
// shell; the daemon itself never changes it.
static void (*run_command)(const char *command) = run_detached;

static int write_pid_file(const char *pid_file_path) {
    if (pid_file_path == NULL) {
        return 0;
    }

    int fd = open(pid_file_path, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
    if (fd < 0) {
        fprintf(stderr, "Failed to open pid file %s: %s\n", pid_file_path, strerror(errno));
        return -1;
    }
    // 644: the app only ever READS these root-owned files back (delete goes through the
    // app-owned parent directory, which needs no write bit on the file itself).
    if (fchmod(fd, 0644) != 0) {
        fprintf(stderr, "Failed to chmod pid file %s: %s\n", pid_file_path, strerror(errno));
    }
    FILE *pid_file = fdopen(fd, "w");
    if (pid_file == NULL) {
        fprintf(stderr, "Failed to open pid file %s: %s\n", pid_file_path, strerror(errno));
        close(fd);
        return -1;
    }
    fprintf(pid_file, "%ld\n", (long)getpid());
    fclose(pid_file);
    return 0;
}

// Whether the pid file still names this process. A replacement daemon rewrites it with its own pid.
static int pid_file_is_ours(const char *pid_file_path) {
    FILE *pid_file = fopen(pid_file_path, "r");
    if (pid_file == NULL) {
        return 0;
    }
    long recorded = -1;
    int parsed = fscanf(pid_file, "%ld", &recorded);
    fclose(pid_file);
    return parsed == 1 && recorded == (long)getpid();
}

// Whether `path` still names the file open on `fd`. A replacement daemon's heartbeat is a new file
// at the same path, so the inode is what tells the two apart.
static int same_file(int fd, const char *path) {
    struct stat held;
    struct stat named;
    if (fstat(fd, &held) != 0 || stat(path, &named) != 0) {
        return 0;
    }
    return held.st_dev == named.st_dev && held.st_ino == named.st_ino;
}

// Open the heartbeat file once, to be rewritten in place for the life of the run. Keeping the fd
// avoids an open/close pair every second in the mirror loop.
//
// `create` is false for every reopen after the first: the file's absence is how the app orders this
// daemon to stop, so only the opening beat may bring it into existence.
static int open_heartbeat_file(const char *heartbeat_file_path, int create) {
    if (heartbeat_file_path == NULL) {
        return -1;
    }

    int flags = O_WRONLY | O_CLOEXEC | (create ? O_CREAT : 0);
    int fd = open(heartbeat_file_path, flags, 0644);
    if (fd < 0) {
        fprintf(stderr, "Failed to open heartbeat file %s: %s\n", heartbeat_file_path, strerror(errno));
        return -1;
    }
    // Explicit, since umask can strip bits off the O_CREAT mode: the app reads this root-owned file.
    if (fchmod(fd, 0644) != 0) {
        fprintf(stderr, "Failed to chmod heartbeat file %s: %s\n", heartbeat_file_path, strerror(errno));
    }
    return fd;
}

// All state carried across mirror-loop iterations: the fds, the option flags, and the runtime state
// for the shortcuts, the heartbeat, and virtual-mouse mode. Grouping it keeps the loop body a
// readable dispatcher and lets each feature live in its own handler.
struct mirror_state {
    struct pad_source pad;  // the controller that plays Player 1
    // Nobody plays Player 1 here: its controller, if there is one, is held open but left to Android.
    int paused;
    struct multi_pad_state *extras;  // Players 2–4, or NULL in the keeper
    int target_fd;
    int control_fd; // command fifo the app pokes to ask for a config reload

    // Generation of the config currently in force, echoed in the heartbeat so the app can tell an
    // applied change from one still in flight.
    long long config_generation;

    const char *heartbeat_file_path;
    int heartbeat_fd;  // held open for the whole run; rewritten in place each beat
    int heartbeat_length;  // bytes the last beat left in the file; 0 when unknown, as after an open
    int heartbeat_created;  // the opening beat made the file; later reopens must never re-create it
    int heartbeat_missing_beats;  // consecutive beats the heartbeat PATH has been gone
    int beats_since_log_trim;
    int home_as_back;
    int select_r1_home;
    int select_l1_back;
    int virtual_mouse;
    int swap_nintendo_layout;
    // A Home press we swallowed and still owe a release for. Tracked so turning Home-as-Back off
    // mid-hold keeps swallowing that press to completion instead of handing the target a release
    // for a key it never saw go down.
    int home_swallowed;
    long long home_pressed_at_ms;  // when that swallowed press went down

    // The keys the shortcuts are made of, as held now.
    int select_pressed;
    int thumbl_pressed;
    int thumbr_pressed;
    int tl_pressed;
    int tr_pressed;

    // Select+R1 Home combo.
    int home_combo_triggered;
    long long home_combo_pressed_at_ms;

    long long last_heartbeat_ms;

    // Select+L1 Back combo.
    int back_combo_triggered;
    long long back_combo_pressed_at_ms;

    // The pointer, when the user has summoned it. Owned by mouse.c: what is left here is only the
    // combo that toggles it and the one thing it cannot do for itself.
    struct mouse_state mouse;
    int mouse_combo_triggered;
    long long mouse_combo_pressed_at_ms;
    int shade_open;  // our view of whether R1 last opened the notification shade
    int shade_pending;  // R1 went down in the mouse without Select; the shade moves on its release

    // The mapping wizard's capture step, when one is open. While it is, nothing is forwarded.
    struct capture capture;

    // The mapping in force, copied out of the config so the hot path never walks the document.
    struct mapping_table mapping;

    // The built-in pad's absolute travel, which a remapped axis is rescaled to.
    struct axis_range target_axes[ABS_CNT];

    // Everything the TARGET currently believes held/deflected, tracked as events are forwarded, so
    // entering mouse mode can release all of it (see enter_mouse_mode). Indexed by TARGET code: with
    // a mapping, what was forwarded is not necessarily the code that came in.
    unsigned char key_down[KEY_CNT];
    int abs_last[ABS_CNT];
};

#define HEARTBEAT_MAX_BYTES 384
#define PLAYERS_LINE_MAX 160

// Layout of the heartbeat body itself, separate from the protocol: lets the app tell a body it
// cannot read from a daemon it cannot talk to.
#define HEARTBEAT_FORMAT 1

// Optional control-fifo commands this build carries out. `rumble` stays out until
// apply_rumble_command drives EV_FF: the app does not send what is not advertised here.
#define INPUT_MIRROR_CAPABILITIES "capture monitor raw-monitor pads-only add-extra slot-capture slot-mapping arrange"

// Line 1 stays exactly the timestamp, from the monotonic clock: the app judges liveness by its age,
// and nothing after it may disturb that. `generation` is the config actually in force, which is how a
// reload is acknowledged; `protocol` and `capabilities` are the handshake. `players` is format_players'
// line, or empty.
static int format_heartbeat(char *out, size_t size, long long timestamp_ms, long long generation,
                            const char *players) {
    return snprintf(out, size, "%lld\nformat %d\nprotocol %d\ngeneration %lld\ncapabilities %s\n%s", timestamp_ms,
                    HEARTBEAT_FORMAT, INPUT_MIRROR_PROTOCOL_VERSION, generation, INPUT_MIRROR_CAPABILITIES, players);
}

// The controller in a player's seat, or NULL while the seat is empty.
static struct pad_source *player_pad(struct mirror_state *s, int player) {
    if (player == 1) {
        return s->pad.fd >= 0 ? &s->pad : NULL;
    }
    return multi_pad_source(s->extras, player);
}

// Who plays which seat, in the form `arrange` takes, which is how one is acknowledged. Left out whole
// when it does not fit: the app must still get its heartbeat.
static void format_players(char *out, size_t size, struct mirror_state *s) {
    out[0] = '\0';
    if (s->extras == NULL) {
        return;
    }
    const char *path[PLAYER_COUNT];
    for (int i = 0; i < PLAYER_COUNT; i++) {
        const struct pad_source *pad = player_pad(s, i + 1);
        path[i] = pad == NULL ? "-" : pad->path;
    }
    int length = snprintf(out, size, "players %s %s %s %s %s\n", s->paused ? "pause" : "forward", path[0], path[1],
                          path[2], path[3]);
    if (length < 0 || (size_t)length >= size) {
        out[0] = '\0';
    }
}

// Stamp the heartbeat by rewriting the held-open file in place, which spares an open/close pair each
// second. The app reads the timestamp on line 1. A write failure drops the fd so the next beat reopens.
static void write_heartbeat(struct mirror_state *s) {
    // A long session with a pad that keeps dropping logs on every reconnect; bound it here, about
    // once a minute, rather than only at the next launch.
    if (++s->beats_since_log_trim >= LOG_TRIM_EVERY_BEATS) {
        s->beats_since_log_trim = 0;
        trim_stderr_log();
    }
    if (s->heartbeat_file_path == NULL) {
        return;
    }
    // Only the FIRST beat is allowed to create the file. After that its absence is the app's way of
    // saying this daemon should be gone, and re-creating it would be us answering our own summons:
    // a write error drops the fd below, and a reopen with O_CREAT on the next beat would put back the
    // very file the app had just deleted, reset the counter, and leave a root daemon holding the
    // user's controller with nothing left to stop it.
    if (s->heartbeat_fd < 0 && !s->heartbeat_created) {
        // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
        s->heartbeat_fd = open_heartbeat_file(s->heartbeat_file_path, 1);
        s->heartbeat_length = 0;
        if (s->heartbeat_fd >= 0) {
            s->heartbeat_created = 1;
        }
    }

    // Owner watchdog. Deliberately tests the PATH, never the fd: unlinking a file does not disturb an
    // open description, so a daemon whose app was uninstalled goes on writing happily to an inode
    // nobody can reach — grabbing the user's controller and keeping its node hidden with no app left
    // to stop or heal it. The app deletes this path only when it wants this daemon gone, so treat a
    // sustained absence as our cue to leave through the normal shutdown, which restores what we hid.
    // Placed after the create above so the first beat makes the file instead of tripping on it.
    if (access(s->heartbeat_file_path, F_OK) != 0) {
        if (++s->heartbeat_missing_beats >= HEARTBEAT_MISSING_LIMIT) {
            fprintf(stderr, "heartbeat file %s missing for %d beats; shutting down\n",
                    s->heartbeat_file_path, s->heartbeat_missing_beats);
            owner_gone = 1;
            keep_running = 0;
        }
        return;
    }
    s->heartbeat_missing_beats = 0;

    // A previous write failed and dropped the fd. The file is still there — the access() above just
    // proved it — so take it back WITHOUT O_CREAT, which keeps the recovery from doubling as a way to
    // resurrect a heartbeat the app deleted between the two checks.
    if (s->heartbeat_fd < 0) {
        // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
        s->heartbeat_fd = open_heartbeat_file(s->heartbeat_file_path, 0);
        s->heartbeat_length = 0;
        if (s->heartbeat_fd < 0) {
            return;
        }
    }

    char stamp[HEARTBEAT_MAX_BYTES];
    char players[PLAYERS_LINE_MAX];
    format_players(players, sizeof(players), s);
    int length = format_heartbeat(stamp, sizeof(stamp), now_ms(), s->config_generation, players);
    if (length <= 0 || (size_t)length >= sizeof(stamp)) {
        return;
    }

    if (pwrite(s->heartbeat_fd, stamp, (size_t)length, 0) != (ssize_t)length) {
        fprintf(stderr, "Failed to write heartbeat file %s: %s\n", s->heartbeat_file_path, strerror(errno));
        close(s->heartbeat_fd);
        s->heartbeat_fd = -1;
        return;
    }

    // Trim the tail of a longer previous body, as when a controller leaves the players line: the app
    // would read it as more lines. Most beats are no shorter, so most skip this. The first after an
    // open never does, since an earlier run may have left the file longer.
    if (s->heartbeat_length == 0 || length < s->heartbeat_length) {
        if (ftruncate(s->heartbeat_fd, (off_t)length) != 0) {
            fprintf(stderr, "heartbeat: ftruncate %s: %s\n", s->heartbeat_file_path, strerror(errno));
            s->heartbeat_length = 0;  // the tail is still there, so the next beat tries again
            return;
        }
    }
    s->heartbeat_length = length;
}

/*
 * Release everything the TARGET currently believes held, and forget what the mapping was driving.
 *
 * For every point where forwarding stops or changes meaning: mouse mode, a capture step, a new
 * mapping table and shutdown. The release of a control held across one of these may never be
 * forwarded, so a key still down here, or a stick still deflected, would stay that way.
 */
static void release_target_holds(struct mirror_state *s) {
    int wrote = 0;
    for (int code = 0; code < KEY_CNT; code++) {
        if (s->key_down[code]) {
            emit_event(s->target_fd, EV_KEY, (unsigned short)code, 0);
            s->key_down[code] = 0;
            wrote = 1;
        }
    }
    // Back to the TARGET's own rest. The source's would be the wrong number whenever the two
    // disagree about an axis — a remapped axis, or a trigger reporting 0..255 into one expecting
    // -32767..32767 — and an axis the mapping writes but the source lacks would never be released.
    for (int code = 0; code < ABS_CNT; code++) {
        const struct axis_range *axis = &s->target_axes[code];
        if (axis->present && s->abs_last[code] != axis->rest) {
            emit_event(s->target_fd, EV_ABS, (unsigned short)code, axis->rest);
            s->abs_last[code] = axis->rest;
            wrote = 1;
        }
    }
    if (wrote) {
        emit_event(s->target_fd, EV_SYN, SYN_REPORT, 0);
    }
    mapping_release(&s->mapping);
}

// Hand control to the pointer, then quiesce the target — in that order, because a pointer that fails
// to come up leaves us in gamepad mode with everything still forwarding, and releasing the user's
// held buttons on the way to not changing anything would be a visible glitch for no reason.
static void enter_mouse_mode(struct mirror_state *s) {
    if (mouse_enter(&s->mouse) != 0) {
        return;
    }
    release_target_holds(s);
    s->shade_open = 0;
    s->shade_pending = 0;
}

static void leave_mouse_mode(struct mirror_state *s) {
    mouse_leave(&s->mouse);
}

// The touch helper is what hides the cursor when mouse mode ends. It is there whenever Player 1 is
// forwarded, whatever the setting: mouse mode can be switched on live, and the helper must long have
// been enumerated by the time it is needed.
static void ensure_touch_helper(struct mirror_state *s) {
    if (s->mouse.touch_fd < 0 && mouse_create_touch_device(&s->mouse) != 0) {
        fprintf(stderr, "touch helper: could not create device; cursor hide will be unavailable\n");
    }
}

// The pointer holds still while a capture step is open: the stick being mapped must not drive it.
static int pointer_is_live(const struct mirror_state *s) {
    return s->mouse.mode && s->capture.want == CAPTURE_OFF;
}

static void drive_pointer(struct mirror_state *s) {
    if (pointer_is_live(s)) {
        mouse_emit_frame(&s->mouse);
    }
}

// R1 in the mouse opens or closes the notification shade, because a mouse has no way to drag it
// down. It acts on release, so that Select pressed after R1 can still claim the press for Home. The
// commands are idempotent enough that a stale view of the shade just costs one extra press.
static void handle_mouse_shade(struct mirror_state *s, const struct input_event *ev, int action) {
    if (action == MOUSE_ACTION_TOGGLE_SHADE) {
        s->shade_pending = !s->select_pressed;
    } else if (ev->type == EV_KEY && ev->code == BTN_TR && ev->value == 0 && s->shade_pending) {
        run_command(s->shade_open ? "cmd statusbar collapse" : "cmd statusbar expand-notifications");
        s->shade_open = !s->shade_open;
        s->shade_pending = 0;
    }
}

// Poll timeout for the next iteration: fast while a hold combo is pending (to catch the threshold
// without new events) or in mouse mode (frame cadence), otherwise idle at 1s (heartbeat rate). Never
// past the end of the touch that hides the cursor.
static int compute_loop_timeout(const struct mirror_state *s) {
    int timeout_ms = 1000;
    // Frame cadence only while the pointer has somewhere to go. A pointer at rest emits nothing.
    if (pointer_is_live(s) && mouse_wants_frames(&s->mouse, now_ms())) {
        timeout_ms = (int)MOUSE_FRAME_INTERVAL_MS;
    } else if (s->select_r1_home && s->select_pressed && s->tr_pressed && !s->home_combo_triggered) {
        timeout_ms = 50;
    }
    if (s->virtual_mouse && s->thumbl_pressed && s->thumbr_pressed && !s->mouse_combo_triggered && timeout_ms > 50) {
        timeout_ms = 50;
    }
    if (s->select_l1_back && s->select_pressed && s->tl_pressed && !s->back_combo_triggered && timeout_ms > 50) {
        timeout_ms = 50;
    }
    if (s->mouse.touch_cancel_at_ms != 0) {
        long long left = s->mouse.touch_cancel_at_ms - now_ms();
        if (left < timeout_ms) {
            timeout_ms = left > 0 ? (int)left : 0;
        }
    }
    return timeout_ms;
}

/*
 * Adopt a freshly parsed config.
 *
 * The reason this is not `*current = *next` is that a flag turning OFF may own live state only the
 * old value knows how to unwind. Mouse mode is the clear case: dropping --virtual-mouse while the
 * pointer exists would strand a uinput device and a visible cursor with nothing left that would ever
 * destroy them. So unwind first against the OLD values, then adopt.
 *
 * Turning a flag ON needs no such care — every feature here starts from an idle state.
 */
static void apply_config(struct mirror_state *s, const struct config *next) {
    if (s->virtual_mouse && !next->virtual_mouse) {
        if (s->mouse.mode) {
            leave_mouse_mode(s);
        }
        s->mouse_combo_triggered = 0;
        s->mouse_combo_pressed_at_ms = 0;
    }
    if (s->select_r1_home != next->select_r1_home) {
        // Drop a hold in progress either way. Turning it off: re-enabling later must not inherit a
        // stale, already-expired timer. Turning it on: Select and R1 are tracked even while the
        // combo is off, so both may already read as held with no timer ever armed for them.
        s->home_combo_triggered = 0;
        s->home_combo_pressed_at_ms = 0;
    }
    if (s->select_l1_back != next->select_l1_back) {
        // As for Select+R1: a hold in progress is dropped whichever way the setting went.
        s->back_combo_triggered = 0;
        s->back_combo_pressed_at_ms = 0;
    }
    if (!s->virtual_mouse && next->virtual_mouse) {
        // Same reason as above, for L3+R3.
        s->mouse_combo_triggered = 0;
        s->mouse_combo_pressed_at_ms = 0;
    }

    s->home_as_back = next->home_as_back;
    s->select_r1_home = next->select_r1_home;
    s->select_l1_back = next->select_l1_back;
    s->virtual_mouse = next->virtual_mouse;
    s->config_generation = next->generation;

    // Most reloads are a toggle and carry the very table already in force. Loading it again would
    // still wipe the drive state, so a trigger held as a button would lose the press it is holding
    // and the target would never be told to let go.
    if (mapping_same_table(&s->mapping, next->bindings, next->binding_count)) {
        return;
    }
    // A different table: let go of everything held first. The old rows mean nothing to the new one,
    // and a held control the new table claims would never have its release forwarded as itself.
    release_target_holds(s);
    mapping_load(&s->mapping, next->bindings, next->binding_count);
}

// A stub: it only logs. Rumble is not a shipped feature, `rumble` is not advertised in the
// capabilities, and the app never sends it; EV_FF forwarding is planned work.
static void apply_rumble_command(struct mirror_state *s, const char *buffer) {
    int slot = 0;
    int strong = 0;
    int weak = 0;
    int duration_ms = 0;
    if (sscanf(buffer, "rumble %d %d %d %d", &slot, &strong, &weak, &duration_ms) < 4) {
        fprintf(stderr, "rumble: ignored malformed command\n");
        return;
    }
    (void)duration_ms;
    fprintf(stderr, "rumble: slot=%d strong=%d weak=%d ms=%d (EV_FF stub)\n", slot, strong, weak, duration_ms);
    // EV_FF upload stays unimplemented; docs/ROADMAP.md tracks rumble on external controllers.
    (void)s;
}

static void apply_add_extra(struct multi_pad_state *extras, const char *payload, const char *source_path,
                            const char *target_path, const char *hidden_state_path, const struct hidden_node *primary,
                            int primary_count, struct hide_persist_ctx *progress) {
    struct add_extra_request request;
    if (parse_add_extra(payload, &request) != 0) {
        fprintf(stderr, "add-extra: refusing malformed request\n");
        return;
    }
    if (add_extra_touches(&request, source_path) || add_extra_touches(&request, target_path)) {
        fprintf(stderr, "add-extra: refusing the Player 1 or built-in pad node\n");
        return;
    }
    if (multi_pad_start_slot(extras, request.slot, request.path, request.hide_paths, request.hide_count,
                             request.vendor, request.product, request.uniq, persist_hidden_progress,
                             progress) != 0) {
        fprintf(stderr, "add-extra: slot %d on %s did not start\n", request.slot, request.path);
    }
    write_combined_hidden_state(hidden_state_path, primary, primary_count, extras);
}

// `slot-capture SLOT button|press|stick|off` and `slot-monitor SLOT on|off`: Test and Press to Map for
// Players 2–4. Anything else is ignored.
static void apply_slot_session(struct multi_pad_state *extras, enum control_command command, const char *payload) {
    char slot_text[8];
    char word[8];
    if (sscanf(payload, "%7s %7s", slot_text, word) != 2) {
        return;
    }
    int slot = 0;
    if (parse_extra_slot(slot_text, &slot) != 0) {
        return;
    }
    long long now = now_ms();
    if (command == CONTROL_SLOT_CAPTURE) {
        if (strcmp(word, "button") == 0) {
            multi_pad_capture(extras, slot, CAPTURE_BUTTON, now);
        } else if (strcmp(word, "stick") == 0) {
            multi_pad_capture(extras, slot, CAPTURE_STICK, now);
        } else if (strcmp(word, "press") == 0) {
            multi_pad_capture(extras, slot, CAPTURE_PRESS, now);
        } else if (strcmp(word, "off") == 0) {
            multi_pad_capture(extras, slot, CAPTURE_OFF, now);
        }
    } else if (command == CONTROL_SLOT_MONITOR) {
        if (strcmp(word, "on") == 0) {
            multi_pad_monitor(extras, slot, 1, now);
        } else if (strcmp(word, "off") == 0) {
            multi_pad_monitor(extras, slot, 0, now);
        }
    }
}

static void apply_extra_tables(struct multi_pad_state *extras, const struct config *config) {
    for (int i = 0; i < CONFIG_EXTRA_TABLES; i++) {
        multi_pad_set_mapping(extras, CONFIG_FIRST_EXTRA_SLOT + i, config->extra_bindings[i],
                              config->extra_binding_count[i]);
    }
}

// Whether the controller has events still to be read, a release perhaps among them: a hold that looks
// complete waits for them. Asked only after the hold's time was read, so a release made before then
// cannot be missed, however long the daemon was stalled in between.
static int input_waiting(const struct mirror_state *s) {
    struct pollfd source = {.fd = s->pad.fd, .events = POLLIN};
    return poll(&source, 1, 0) > 0 && (source.revents & POLLIN) != 0;
}

// Flip mouse mode if L3+R3 has been held past the threshold. Checked every loop because the hold
// may complete on a poll timeout with no new event.
static void maybe_toggle_mouse_mode(struct mirror_state *s) {
    if (!s->virtual_mouse || !s->thumbl_pressed || !s->thumbr_pressed || s->mouse_combo_triggered ||
        s->mouse_combo_pressed_at_ms == 0 || now_ms() - s->mouse_combo_pressed_at_ms < MOUSE_TOGGLE_HOLD_MS ||
        input_waiting(s)) {
        return;
    }
    s->mouse_combo_triggered = 1;
    if (!s->mouse.mode) {
        enter_mouse_mode(s);
    } else {
        leave_mouse_mode(s);
    }
}

// Send Back once Select+L1 has been held long enough. Checked every loop, like the other holds, and
// once per hold: a zero timestamp means none was armed.
static void maybe_fire_back_combo(struct mirror_state *s) {
    if (s->select_l1_back && s->select_pressed && s->tl_pressed && !s->back_combo_triggered &&
        s->back_combo_pressed_at_ms != 0 && now_ms() - s->back_combo_pressed_at_ms >= BACK_COMBO_HOLD_MS &&
        !input_waiting(s)) {
        run_command("input keyevent 4");
        s->back_combo_triggered = 1;
    }
}

// Go Home once Select+R1 has been held long enough. Checked on EVERY loop, events or not,
// so a pad that keeps streaming events still reaches the hold threshold. A zero timestamp means no
// hold was ever armed (see apply_config and reset_combos), and never counts as an old one.
//
// While monitoring, Test or the setup screen is open and the user is trying buttons: going Home would
// throw them out of it. Such a hold is spent, so it cannot fire once monitoring ends either.
static void maybe_fire_home_combo(struct mirror_state *s) {
    if (s->capture.monitoring) {
        if (s->select_pressed && s->tr_pressed) {
            s->home_combo_triggered = 1;
        }
        return;
    }
    if (s->select_r1_home && s->select_pressed && s->tr_pressed && !s->home_combo_triggered &&
        s->home_combo_pressed_at_ms != 0 && now_ms() - s->home_combo_pressed_at_ms >= HOME_COMBO_HOLD_MS &&
        !input_waiting(s)) {
        run_command("input keyevent 3");
        s->home_combo_triggered = 1;
    }
}

static void check_holds(struct mirror_state *s) {
    maybe_toggle_mouse_mode(s);
    maybe_fire_home_combo(s);
    maybe_fire_back_combo(s);
}

// Track Select/L1/R1/L3/R3 press state (read by the three combos) and (re)arm the two one-second holds.
// Only a combo key's own press may (re)arm a timer, so another button pressed while both are held
// can't reset an in-progress hold. Called for every EV_KEY event.
static void update_combo_tracking(struct mirror_state *s, const struct input_event *ev) {
    if (is_select_button(ev->code)) {
        if (ev->value == 1) s->select_pressed = 1;
        else if (ev->value == 0) s->select_pressed = 0;
    } else if (ev->code == BTN_THUMBL) {
        if (ev->value == 1) s->thumbl_pressed = 1;
        else if (ev->value == 0) s->thumbl_pressed = 0;
    } else if (ev->code == BTN_THUMBR) {
        if (ev->value == 1) s->thumbr_pressed = 1;
        else if (ev->value == 0) s->thumbr_pressed = 0;
    } else if (ev->code == BTN_TL) {
        if (ev->value == 1) s->tl_pressed = 1;
        else if (ev->value == 0) s->tl_pressed = 0;
    } else if (ev->code == BTN_TR) {
        if (ev->value == 1) s->tr_pressed = 1;
        else if (ev->value == 0) s->tr_pressed = 0;
    }

    if (s->select_l1_back) {
        int is_back_combo_key = is_select_button(ev->code) || ev->code == BTN_TL;
        if (is_back_combo_key && ev->value == 1 && s->select_pressed && s->tl_pressed) {
            s->back_combo_pressed_at_ms = now_ms();
            s->back_combo_triggered = 0;
        }
        if (ev->value == 0 && (!s->select_pressed || !s->tl_pressed)) {
            s->back_combo_triggered = 0;
            s->back_combo_pressed_at_ms = 0;
        }
    }

    if (s->virtual_mouse) {
        int is_mouse_combo_key = ev->code == BTN_THUMBL || ev->code == BTN_THUMBR;
        if (is_mouse_combo_key && ev->value == 1 && s->thumbl_pressed && s->thumbr_pressed) {
            s->mouse_combo_pressed_at_ms = now_ms();
            s->mouse_combo_triggered = 0;
        }
        if (ev->value == 0 && (!s->thumbl_pressed || !s->thumbr_pressed)) {
            s->mouse_combo_triggered = 0;
        }
    }

    // Select at any point of an R1 press makes it the Home shortcut, not a shade request.
    if (s->select_pressed) {
        s->shade_pending = 0;
    }

    // With Select, L1 and R1 all down the user's intent is unclear: drop both holds. Only a fresh
    // press arms one again.
    if (s->select_pressed && s->tl_pressed && s->tr_pressed) {
        s->back_combo_pressed_at_ms = 0;
        s->home_combo_pressed_at_ms = 0;
    }
}

// Forget every combo key, hold and swallowed Home press. Used around a capture step: the step swallows events before the
// combo tracking sees them, so a key released inside it would otherwise stay "held" forever — and a
// later R1 alone would complete Select+R1. Failing closed is the safe side: a key still held
// when the step ends simply has to be pressed again to count.
static void reset_combos(struct mirror_state *s) {
    s->select_pressed = 0;
    s->thumbl_pressed = 0;
    s->thumbr_pressed = 0;
    s->tl_pressed = 0;
    s->tr_pressed = 0;
    s->shade_pending = 0;
    s->back_combo_triggered = 0;
    s->back_combo_pressed_at_ms = 0;
    s->home_combo_triggered = 0;
    s->home_combo_pressed_at_ms = 0;
    s->mouse_combo_triggered = 0;
    s->mouse_combo_pressed_at_ms = 0;
    s->home_swallowed = 0;
}

// Home-as-Back: swallow the Home button entirely (press, repeat and release) so the target never
// sees a Home-down without its up, and inject Back once, on the release of a short press. A long
// hold (powering the pad off) sends nothing. Returns 1 if the event was consumed (must not be
// forwarded).
static int handle_home_as_back(struct mirror_state *s, const struct input_event *ev) {
    if (ev->type != EV_KEY || !is_home_button(ev->code)) {
        return 0;
    }
    // Keep swallowing a press we already swallowed even if the setting was turned off mid-hold: the
    // target never saw that key go down, so letting its release through would be a release out of
    // nowhere. The press finishes under the rules it started with.
    if (!s->home_as_back && !s->home_swallowed) {
        return 0;
    }
    // The mirror image: a press the target already saw (the setting came on mid-hold) must reach
    // the target's release too, or Home stays stuck down there.
    if (!s->home_swallowed && ev->value != 1) {
        return 0;
    }
    if (ev->value == 1) {
        s->home_swallowed = 1;
        s->home_pressed_at_ms = now_ms();
    } else if (ev->value == 0) {
        int short_press = now_ms() - s->home_pressed_at_ms < HOME_AS_BACK_MAX_PRESS_MS;
        s->home_swallowed = 0;
        if (short_press) {
            run_command("input keyevent 4");
        }
    }
    return 1;
}

// Advance the Select+R1 Home combo on a Select/R1 event.
static void handle_home_combo_event(struct mirror_state *s, const struct input_event *ev) {
    if (!s->select_r1_home || ev->type != EV_KEY ||
        !(is_select_button(ev->code) || ev->code == BTN_TR)) {
        return;
    }
    // Only arms the hold; maybe_fire_home_combo decides when it has lasted long enough.
    if (ev->value == 1 && s->select_pressed && s->tr_pressed && !s->tl_pressed) {
        s->home_combo_pressed_at_ms = now_ms();
        s->home_combo_triggered = 0;
    }
    if (ev->value == 0 && !s->select_pressed && !s->tr_pressed) {
        s->home_combo_triggered = 0;
        s->home_combo_pressed_at_ms = 0;
    }
}

// Forward one event to the target: apply the Nintendo face-button swap, record what the target now
// believes held/deflected (for mouse-mode entry), and write it tolerantly. Returns 0, or -1 if the
// target write kept failing.
static int forward_event(struct mirror_state *s, const struct input_event *ev) {
    // One event in, several possibly out: a mapping may change an event's very type, and more than
    // one binding may name the same source.
    struct input_event mapped[MAX_MAPPED_EVENTS];
    int bound = 0;
    int count = mapping_apply(&s->mapping, s->pad.axes, s->target_axes, ev,
                              mapped, MAX_MAPPED_EVENTS, &bound);

    // The face-button swap corrects a pad whose layout we had to GUESS at. A binding is the user
    // telling us, so it wins: swapping on top of one would invert exactly what they just set, which
    // is maddening precisely because the editor shows the binding they wanted, working, and the pad
    // does the opposite.
    int swap = s->swap_nintendo_layout && !bound;

    for (int i = 0; i < count; i++) {
        struct input_event *out = &mapped[i];
        if (swap && out->type == EV_KEY) {
            out->code = swap_nintendo_face_button(out->code);
        }
        // Another control may still be holding this button down.
        if (!mapping_hold_key(&s->mapping, i, out)) {
            continue;
        }
        if (bound && monitor_withholds(&s->capture, out)) {
            mapping_press_withheld(&s->mapping, i, out);
            monitor_note(&s->capture, out);
            continue;
        }
        // Post-swap: this is what the TARGET believes.
        if (out->type == EV_KEY && out->code < KEY_CNT) {
            s->key_down[out->code] = out->value != 0;
        } else if (out->type == EV_ABS && out->code < ABS_CNT) {
            s->abs_last[out->code] = out->value;
        }
        if (write_event_tolerant(s->target_fd, out) != 0) {
            return -1;
        }
        monitor_note(&s->capture, out);
    }
    return 0;
}

// One event from the main controller: the wizard, the shortcuts, the pointer, then the target.
// Returns 0, or -1 if the target write kept failing.
static int handle_source_event(void *ctx, const struct input_event *event) {
    struct mirror_state *s = ctx;
    source_state_note(&s->pad.now, event);
    monitor_source(&s->capture, event);

    // The pointer keeps its own view of the sticks current in every mode. Tracked only while
    // it was up, a stick still deflected when it went down (R3 is half of the toggle combo,
    // and pressing it moves the stick) was remembered that way, and the next time the pointer
    // came up it scrolled or drifted on its own until that stick was touched.
    mouse_observe(&s->mouse, event);

    // Capture first and alone: while the wizard has a step open the controller drives the
    // wizard and nothing else — not the combos, not the mouse, and above all not the target.
    if (capture_feed(&s->capture, event, s->pad.axes, s->pad.neutral, now_ms())) {
        return 0;
    }

    // Track the combo buttons, regardless of which feature is enabled.
    if (event->type == EV_KEY) {
        update_combo_tracking(s, event);
    }

    if (handle_home_as_back(s, event)) {
        return 0;
    }

    handle_home_combo_event(s, event);

    if (s->mouse.mode) {
        // The pointer reports back what it cannot do itself.
        handle_mouse_shade(s, event, mouse_handle_event(&s->mouse, event));
        return 0;
    }

    return forward_event(s, event);
}

// Read the config file, keeping the running value of any option it leaves out. Returns 0 on success.
static int read_config(const struct mirror_state *s, const char *config_path, struct config *next) {
    struct config running;
    memset(&running, 0, sizeof(running));
    running.home_as_back = s->home_as_back;
    running.select_r1_home = s->select_r1_home;
    running.select_l1_back = s->select_l1_back;
    running.virtual_mouse = s->virtual_mouse;
    running.generation = s->config_generation;
    *next = running;
    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    return config_path == NULL ? -1 : parse_config(config_path, &running, next);
}

// With no Player 1 its options are adopted all the same, and act on nothing.
static void adopt_config(struct mirror_state *s, const struct config *next) {
    apply_config(s, next);
    apply_extra_tables(s->extras, next);
}

static void reload_config(struct mirror_state *s, const char *config_path) {
    struct config next;
    if (read_config(s, config_path, &next) == 0) {
        adopt_config(s, &next);
    } else {
        // Keep running exactly as we were. The app notices because the generation it is waiting for
        // never shows up in the heartbeat, and can put its toggle back.
        fprintf(stderr, "reload: keeping the running config\n");
    }
}

// Find where each seat's requested controller sits now. -1 unless the request only rearranges the
// controllers held, among the seats they fill.
static int plan_seats(struct mirror_state *s, const struct arrange_request *request, int from[PLAYER_COUNT]) {
    for (int seat = 0; seat < PLAYER_COUNT; seat++) {
        from[seat] = seat;
        if ((player_pad(s, seat + 1) == NULL) != (request->paths[seat][0] == '\0')) {
            return -1;
        }
        if (request->paths[seat][0] == '\0') {
            continue;
        }
        from[seat] = -1;
        for (int held = 0; held < PLAYER_COUNT; held++) {
            const struct pad_source *pad = player_pad(s, held + 1);
            if (pad != NULL && strcmp(pad->path, request->paths[seat]) == 0) {
                from[seat] = held;
            }
        }
        if (from[seat] < 0) {
            return -1;
        }
    }
    return 0;
}

// Leave nothing of Player 1's in progress: held buttons, a shortcut, the pointer or a capture step.
static void quiet_player_one(struct mirror_state *s) {
    release_target_holds(s);
    if (s->mouse.mode) {
        leave_mouse_mode(s);
    }
    capture_end(&s->capture);
    monitor_end(&s->capture);
    reset_combos(s);
}

// Move each controller to its new seat. Every Dock Pad and the built-in pad stay as they are, so no
// game sees a controller disconnect.
static void exchange_seats(struct mirror_state *s, const int from[PLAYER_COUNT]) {
    struct pad_source held[PLAYER_COUNT];
    for (int seat = 0; seat < PLAYER_COUNT; seat++) {
        const struct pad_source *pad = player_pad(s, seat + 1);
        if (pad != NULL) {
            held[seat] = *pad;
        }
        if (seat > 0 && from[seat] != seat) {
            multi_pad_quiet(s->extras, seat + 1);
        }
    }
    for (int seat = 0; seat < PLAYER_COUNT; seat++) {
        if (from[seat] != seat) {
            *player_pad(s, seat + 1) = held[from[seat]];
        }
    }
}

/*
 * Carry out `arrange`: move controllers between players, and pause or resume Player 1's. All of it or
 * none: a request that does not fit what is held, a config that does not read or a grab that fails
 * leaves everything as it was. Returns 1 when it was carried out.
 */
static int apply_arrange(struct mirror_state *s, const char *payload, const char *config_path,
                         struct hide_persist_ctx *progress) {
    struct arrange_request request;
    int from[PLAYER_COUNT];
    if (parse_arrange(payload, &request) != 0 || plan_seats(s, &request, from) != 0 ||
        (!request.pause && s->pad.fd < 0)) {
        fprintf(stderr, "arrange: refusing \"%s\"\n", payload);
        return 0;
    }
    // Read first: a controller must not change seats without the mapping that goes with it.
    struct config next;
    if (read_config(s, config_path, &next) != 0) {
        fprintf(stderr, "arrange: the config does not read; nothing moved\n");
        return 0;
    }
    const int moves_primary = from[0] != 0;
    const int switches = moves_primary || request.pause != s->paused;
    if (s->paused && s->pad.fd >= 0 && switches) {
        const struct hide_rules rules = {s->extras->hide_vendor, s->extras->target_rdev, persist_hidden_progress,
                                         progress};
        if (pad_source_take(&s->pad, &rules) != 0) {
            return 0;
        }
        s->paused = 0;
    }
    if (switches) {
        quiet_player_one(s);
    }
    exchange_seats(s, from);
    if (request.pause && !s->paused) {
        pad_source_give_back(&s->pad);
        s->paused = 1;
    } else if (switches) {
        mouse_bind_source_axes(&s->mouse, s->pad.fd);
        ensure_touch_helper(s);
    }
    adopt_config(s, &next);
    persist_hidden_progress(progress);
    write_heartbeat(s);
    fprintf(stderr, "arrange: now %s\n", payload);
    return 1;
}

// A paused controller that goes away costs Players 2–4 nothing.
static void drop_paused_source(struct mirror_state *s) {
    fprintf(stderr, "paused source %s went away\n", s->pad.path);
    pad_source_close(&s->pad);
}

static int is_player_one_session(enum control_command command) {
    return command == CONTROL_CAPTURE_BUTTON || command == CONTROL_CAPTURE_STICK || command == CONTROL_CAPTURE_PRESS ||
           command == CONTROL_MONITOR_ON;
}

static void close_failed_start(struct mirror_state *s) {
    mouse_destroy(&s->mouse);
    if (s->control_fd >= 0) {
        close(s->control_fd);
        s->control_fd = -1;
    }
    if (s->target_fd >= 0) {
        close(s->target_fd);
        s->target_fd = -1;
    }
    pad_source_close(&s->pad);
}

/*
 * Open Player 1's controller and read it while it is still ungrabbed: which axes drive the pointer, and
 * each axis's travel and resting value. The travel is what lets a remapped axis be rescaled between
 * controllers that disagree about their ranges. Returns 0, or -1 with the controller closed again when
 * it cannot be opened or is not the one the app meant.
 *
 * Event numbers are recycled between the app resolving the path and this open, so the node may now be
 * the target. The device number is the check: a firmware twin shares the target's vendor and must still
 * be grabbable.
 */
static int open_player_one(struct mirror_state *s, const struct daemon_args *args, dev_t target_rdev) {
    struct pad_source *pad = &s->pad;
    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    pad->fd = open(args->source_path, O_RDONLY | O_CLOEXEC);
    if (pad->fd < 0) {
        fprintf(stderr, "Failed to open source %s: %s\n", args->source_path, strerror(errno));
        return -1;
    }
    snprintf(pad->path, sizeof(pad->path), "%s", args->source_path);
    struct stat source_st;
    if (fstat(pad->fd, &source_st) != 0) {
        fprintf(stderr, "Failed to stat source %s: %s\n", pad->path, strerror(errno));
        pad_source_close(pad);
        return -1;
    }
    if (source_st.st_rdev == target_rdev) {
        fprintf(stderr, "Refusing to grab %s: it is the built-in target pad\n", pad->path);
        pad_source_close(pad);
        return -1;
    }
    if (confirm_source_identity(pad->fd, args->source_vendor, args->source_product, args->source_uniq) != 0) {
        fprintf(stderr, "Refusing to grab %s: identity check failed\n", pad->path);
        pad_source_close(pad);
        return -1;
    }
    mouse_bind_source_axes(&s->mouse, pad->fd);
    query_axis_ranges(pad->fd, pad->axes);
    source_state_init(&pad->now, pad->fd, pad->axes);
    for (int code = 0; code < ABS_CNT; code++) {
        // The capture step measures deflection from the source's rest.
        pad->neutral[code] = pad->axes[code].rest;
    }
    return 0;
}

// Pointers only so the host tests can record the replay and run the keeper at test speed.
static int (*restore_runner)(char *const argv[]) = restore_run_command;
static useconds_t keeper_beat_us = 1000000;

/*
 * Keeper mode: hold no devices, just beat and watch the app's restore plan. If the app's data
 * disappears (uninstall, Clear storage) the heartbeat goes with it, and the keeper puts back the
 * dock extras the app had changed — the one cleanup an uninstalled app cannot do for itself.
 *
 * A signal is the app stopping us on purpose, so it never replays. Neither does a watchdog exit
 * while the plan file is still there: the app is alive and restores its own extras.
 */
static int run_keeper(const struct daemon_args *args) {
    signal(SIGINT, handle_signal);
    signal(SIGTERM, handle_signal);
    signal(SIGHUP, handle_signal);

    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    if (write_pid_file(args->pid_file_path) != 0) {
        return EXIT_FAILURE;
    }
    struct restore_watch watch;
    restore_watch_init(&watch, args->restore_file_path);
    restore_watch_poll(&watch);

    struct mirror_state s;
    memset(&s, 0, sizeof(s));
    s.pad.fd = -1;
    s.target_fd = -1;
    s.control_fd = -1;
    s.heartbeat_fd = -1;
    s.heartbeat_file_path = args->heartbeat_file_path;

    while (keep_running) {
        restore_watch_poll(&watch);
        write_heartbeat(&s);
        if (keep_running) {
            usleep(keeper_beat_us);
        }
    }

    if (owner_gone && access(args->restore_file_path, F_OK) != 0 && watch.plan.count > 0) {
        fprintf(stderr, "app data is gone; putting back %d dock extra value(s)\n", watch.plan.count);
        restore_plan_replay(&watch.plan, restore_runner);
        // The firmware sets the fan itself a moment after the performance mode changes, so what the
        // first pass wrote may be gone again.
        usleep(keeper_beat_us);
        restore_plan_replay(&watch.plan, restore_runner);
    }

    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    if (pid_file_is_ours(args->pid_file_path)) {
        unlink(args->pid_file_path);
    }
    if (s.heartbeat_fd >= 0) {
        if (same_file(s.heartbeat_fd, args->heartbeat_file_path)) {
            unlink(args->heartbeat_file_path);
        }
        close(s.heartbeat_fd);
    }
    return EXIT_SUCCESS;
}

// Remove the pid and heartbeat files only while they are still ours. The app starts a replacement
// after waiting a bounded time for us to go; if we outlived that wait, these paths may already belong
// to the new daemon, and deleting its heartbeat would have its own watchdog shut it down.
static void remove_own_files(const struct mirror_state *s, const char *pid_file_path) {
    if (pid_file_path != NULL && pid_file_is_ours(pid_file_path)) {
        unlink(pid_file_path);
    }
    if (s->heartbeat_file_path != NULL && s->heartbeat_fd >= 0 && same_file(s->heartbeat_fd, s->heartbeat_file_path)) {
        unlink(s->heartbeat_file_path);
    }
}

/*
 * Players 2–4 with no Player 1: Dock Pads only. The built-in pad is opened read-only for its id and
 * device number, so it can never be grabbed or hidden, and is closed again. Nothing is written to
 * it, and the Player 1 features (its mapping, mouse, combos and capture) do not exist here.
 */
static int run_pads_only(const struct daemon_args *args) {
    signal(SIGINT, handle_signal);
    signal(SIGTERM, handle_signal);
    signal(SIGHUP, handle_signal);
    signal(SIGCHLD, SIG_IGN);

    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    int target_fd = open(args->target_path, O_RDONLY | O_CLOEXEC);
    if (target_fd < 0) {
        fprintf(stderr, "Failed to open target %s: %s\n", args->target_path, strerror(errno));
        return EXIT_FAILURE;
    }
    struct input_id target_id;
    memset(&target_id, 0, sizeof(target_id));
    int have_target_id = ioctl(target_fd, EVIOCGID, &target_id) == 0;
    if (!have_target_id) {
        fprintf(stderr, "EVIOCGID on the target: %s\n", strerror(errno));
    }
    struct stat target_st;
    int have_target_st = fstat(target_fd, &target_st) == 0;
    close(target_fd);
    if (!have_target_st) {
        fprintf(stderr, "Failed to stat target %s\n", args->target_path);
        return EXIT_FAILURE;
    }

    struct mirror_state s;
    memset(&s, 0, sizeof(s));
    s.pad.fd = -1;
    s.paused = 1;
    s.target_fd = -1;
    s.control_fd = -1;
    s.heartbeat_fd = -1;
    s.heartbeat_file_path = args->heartbeat_file_path;
    struct multi_pad_state extras;
    multi_pad_init(&extras, hide_vendor_for_target(have_target_id, target_id.vendor), target_st.st_rdev);
    extras.capture_log_path = args->capture_file_path;
    s.extras = &extras;
    struct config initial;
    memset(&initial, 0, sizeof(initial));
    int have_initial = 0;
    if (args->config_path != NULL) {
        struct config none;
        memset(&none, 0, sizeof(none));
        // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
        if (parse_config(args->config_path, &none, &initial) == 0) {
            s.config_generation = initial.generation;
            have_initial = 1;
        }
    }
    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    s.control_fd = open_control_fifo(args->control_fifo_path);

    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    write_pid_file(args->pid_file_path);
    write_heartbeat(&s);
    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    heal_before_session(args->hidden_state_path);

    if (have_initial) {
        apply_extra_tables(&extras, &initial);
    }
    struct hide_persist_ctx progress = {
        .path = args->hidden_state_path,
        .primary = NULL,
        .extras = &extras,
    };
    for (int i = 0; i < args->extra_source_count; i++) {
        const struct extra_source_arg *arg = &args->extra_sources[i];
        if (multi_pad_start_slot(&extras, arg->slot, arg->path, arg->hide_paths, arg->hide_count, arg->vendor,
                                 arg->product, arg->uniq, persist_hidden_progress, &progress) != 0) {
            fprintf(stderr, "extra slot %d on %s failed to start; continuing without it\n", arg->slot, arg->path);
        }
    }
    write_combined_hidden_state(args->hidden_state_path, NULL, 0, &extras);

    while (keep_running) {
        long long now = now_ms();
        multi_pad_expire_sessions(&extras, now);
        if (now - s.last_heartbeat_ms >= HEARTBEAT_INTERVAL_MS) {
            write_heartbeat(&s);
            s.last_heartbeat_ms = now;
        }
        struct pollfd fds[1 + MAX_EXTRA_PAD_SLOTS];
        memset(fds, 0, sizeof(fds));
        int poll_count = 0;
        int control_index = -1;
        if (s.control_fd >= 0) {
            fds[0].fd = s.control_fd;
            fds[0].events = POLLIN;
            control_index = 0;
            poll_count = 1;
        }
        int extra_slot_map[MAX_EXTRA_PAD_SLOTS];
        int extra_poll_base = poll_count;
        poll_count += multi_pad_poll_sources(&extras, fds, extra_poll_base, extra_slot_map);
        capture_flush();
        int queued = control_has_queued_line();
        if (poll(fds, (nfds_t)poll_count, queued ? 0 : (int)HEARTBEAT_INTERVAL_MS) < 0) {
            if (errno == EINTR) {
                continue;
            }
            fprintf(stderr, "Poll error: %s\n", strerror(errno));
            break;
        }
        int rearranged = 0;
        if (control_index >= 0 && (queued || (fds[control_index].revents & POLLIN))) {
            struct control_event commands[16];
            int command_count = drain_control(s.control_fd, commands, 16);
            for (int ci = 0; ci < command_count; ci++) {
                if (commands[ci].command == CONTROL_ADD_EXTRA) {
                    apply_add_extra(&extras, commands[ci].payload, NULL, args->target_path, args->hidden_state_path,
                                    NULL, 0, &progress);
                } else if (commands[ci].command == CONTROL_SLOT_CAPTURE ||
                           commands[ci].command == CONTROL_SLOT_MONITOR) {
                    apply_slot_session(&extras, commands[ci].command, commands[ci].payload);
                } else if (commands[ci].command == CONTROL_ARRANGE) {
                    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
                    rearranged |= apply_arrange(&s, commands[ci].payload, args->config_path, &progress);
                } else if (commands[ci].command == CONTROL_RELOAD) {
                    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
                    reload_config(&s, args->config_path);
                }
            }
        }
        if (rearranged) {
            continue;  // what poll() reported was about the seats as they were
        }
        for (int ei = 0; ei < poll_count - extra_poll_base; ei++) {
            if (multi_pad_on_source_revents(&extras, extra_slot_map[ei], fds[extra_poll_base + ei].revents)) {
                write_combined_hidden_state(args->hidden_state_path, NULL, 0, &extras);
            }
        }
    }

    capture_flush();
    multi_pad_shutdown(&extras);
    settle_hidden_state(args->hidden_state_path, NULL, 0, &extras);
    if (s.control_fd >= 0) {
        close(s.control_fd);
    }
    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    remove_own_files(&s, args->pid_file_path);
    if (s.heartbeat_fd >= 0) {
        close(s.heartbeat_fd);
    }
    return EXIT_SUCCESS;
}

int main(int argc, char **argv) {
    struct daemon_args args;
    if (parse_args(argc, argv, &args) != 0) {
        print_usage(stderr, argv[0]);
        return EXIT_USAGE;
    }

    // Heal mode (no mirroring): restore nodes a crashed session left hidden, then exit.
    if (args.heal) {
        // A heal takes milliseconds, but its middle — a node staged outside /dev/input and not yet
        // linked in — must not be cut short: the app stops every input_mirror by name, a heal
        // included. Ignoring the polite signals lets it finish; SIGKILL still ends it.
        signal(SIGTERM, SIG_IGN);
        signal(SIGINT, SIG_IGN);
        signal(SIGHUP, SIG_IGN);
        // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
        restore_from_state_file(args.hidden_state_path, NULL, 0);
        return EXIT_SUCCESS;
    }
    if (args.keeper) {
        return run_keeper(&args);
    }
    if (args.no_primary) {
        return run_pads_only(&args);
    }

    const char *target_path = args.target_path;
    const char *pid_file_path = args.pid_file_path;
    const char *heartbeat_file_path = args.heartbeat_file_path;
    const char *hidden_state_path = args.hidden_state_path;
    const char *config_path = args.config_path;
    const char *control_fifo_path = args.control_fifo_path;
    const char *capture_file_path = args.capture_file_path;
    const int home_as_back = args.home_as_back;
    const int select_r1_home = args.select_r1_home;
    const int select_l1_back = args.select_l1_back;
    const int virtual_mouse = args.virtual_mouse;
    const int nintendo_layout = args.nintendo_layout;
    const struct extra_source_arg *extra_sources = args.extra_sources;
    const int extra_source_count = args.extra_source_count;

    signal(SIGINT, handle_signal);
    signal(SIGTERM, handle_signal);
    signal(SIGHUP, handle_signal);
    // Auto-reap the short-lived children spawned by run_detached so they never linger as zombies.
    signal(SIGCHLD, SIG_IGN);

    struct mirror_state s;
    memset(&s, 0, sizeof(s));
    mouse_init(&s.mouse);
    s.control_fd = -1;
    s.heartbeat_fd = -1;
    s.heartbeat_file_path = heartbeat_file_path;
    s.home_as_back = home_as_back;
    s.select_r1_home = select_r1_home;
    s.select_l1_back = select_l1_back;
    s.virtual_mouse = virtual_mouse;
    s.swap_nintendo_layout = nintendo_layout;
    s.capture.first_axis = -1;
    s.capture.log_path = capture_file_path;

    s.pad.fd = -1;
    s.paused = args.primary_paused;

    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    s.target_fd = open(target_path, O_RDWR | O_CLOEXEC);
    if (s.target_fd < 0) {
        fprintf(stderr, "Failed to open target %s: %s\n", target_path, strerror(errno));
        return EXIT_FAILURE;
    }

    struct input_id target_id;
    memset(&target_id, 0, sizeof(target_id));
    int have_target_id = ioctl(s.target_fd, EVIOCGID, &target_id) == 0;
    if (!have_target_id) {
        fprintf(stderr, "EVIOCGID on the target: %s\n", strerror(errno));
    }
    const unsigned short hide_vendor = hide_vendor_for_target(have_target_id, target_id.vendor);

    struct stat target_st;
    if (fstat(s.target_fd, &target_st) != 0) {
        fprintf(stderr, "Failed to stat target %s: %s\n", target_path, strerror(errno));
        close_failed_start(&s);
        return EXIT_FAILURE;
    }
    if (open_player_one(&s, &args, target_st.st_rdev) != 0 && !s.paused) {
        close_failed_start(&s);
        return EXIT_FAILURE;
    }
    query_axis_ranges(s.target_fd, s.target_axes);
    for (int code = 0; code < ABS_CNT; code++) {
        // The target starts out believing its own rest, which is what release_target_holds puts it
        // back to.
        s.abs_last[code] = s.target_axes[code].rest;
    }

    // A config file, when present, is the authority; the command-line flags are only what to start
    // from if it is missing or unreadable. Reading it here also means a daemon restarted for an
    // unrelated reason (a reconnect, a crash) comes back with whatever the user last chose rather
    // than with the flags of whichever launch happened to create it.
    struct config initial;
    memset(&initial, 0, sizeof(initial));
    int have_initial = 0;
    if (config_path != NULL) {
        struct config from_flags;
        memset(&from_flags, 0, sizeof(from_flags));
        from_flags.home_as_back = s.home_as_back;
        from_flags.select_r1_home = s.select_r1_home;
        from_flags.select_l1_back = s.select_l1_back;
        from_flags.virtual_mouse = s.virtual_mouse;
        initial = from_flags;
        // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
        if (parse_config(config_path, &from_flags, &initial) == 0) {
            apply_config(&s, &initial);
            have_initial = 1;
        }
    }

    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    s.control_fd = open_control_fifo(control_fifo_path);

    struct multi_pad_state extras;
    multi_pad_init(&extras, hide_vendor, target_st.st_rdev);
    extras.capture_log_path = capture_file_path;
    s.extras = &extras;

    if (!s.paused) {
        ensure_touch_helper(&s);
    }

    if (!s.paused && ioctl(s.pad.fd, EVIOCGRAB, 1) < 0) {
        fprintf(stderr, "Failed to grab source %s: %s\n", s.pad.path, strerror(errno));
        close_failed_start(&s);
        return EXIT_FAILURE;
    }

    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    write_pid_file(pid_file_path);
    write_heartbeat(&s);

    // Heal anything a previous crashed session left hidden before we hide this session's set —
    // self-cleaning across hard kills, independent of which controller is now connected.
    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    heal_before_session(hidden_state_path);

    if (have_initial) {
        apply_extra_tables(&extras, &initial);
    }
    // Hide requested duplicate nodes now that the mirror is committed (source grabbed). Done after
    // the grab so a failed start never disturbs the framework's device list. Record the hidden set
    // so a crash before clean exit can be healed.
    struct hide_persist_ctx progress = {
        .path = hidden_state_path,
        .primary = &s.pad,
        .extras = &extras,
    };
    pad_source_set_hide_paths(&s.pad, args.hide_paths, args.hide_count);
    if (!s.paused) {
        const struct hide_rules rules = {hide_vendor, target_st.st_rdev, persist_hidden_progress, &progress};
        pad_source_hide(&s.pad, &rules);
    }
    for (int i = 0; i < extra_source_count; i++) {
        const struct extra_source_arg *arg = &extra_sources[i];
        if (arg->slot < EXTRA_SLOT_MIN || arg->slot > EXTRA_SLOT_MAX) {
            fprintf(stderr, "extra source %s: slot %d out of range\n", arg->path, arg->slot);
            continue;
        }
        if (multi_pad_start_slot(&extras, arg->slot, arg->path, arg->hide_paths, arg->hide_count, arg->vendor,
                                 arg->product, arg->uniq, persist_hidden_progress, &progress) != 0) {
            fprintf(stderr, "extra slot %d on %s failed to start; continuing without it\n", arg->slot, arg->path);
        }
    }
    write_combined_hidden_state(hidden_state_path, s.pad.hidden, s.pad.hide_count, &extras);

    while (keep_running) {
        // Up here because a pass may end early: paused, rearranged, or nothing to read.
        mouse_cancel_due_touch(&s.mouse, now_ms());
        int timeout_ms = compute_loop_timeout(&s);

        long long heartbeat_now_ms = now_ms();
        // A daemon left capturing forwards nothing, so an app that died mid-wizard would leave the
        // controller mute with no way to revive it from the controller itself.
        if (capture_expired(&s.capture, heartbeat_now_ms)) {
            fprintf(stderr, "capture: no command in 30s; resuming forwarding\n");
            capture_end(&s.capture);
            reset_combos(&s);
        }
        if (monitor_expired(&s.capture, heartbeat_now_ms)) {
            fprintf(stderr, "monitor: no command in 30s; stopping the echo\n");
            monitor_end(&s.capture);
        }
        multi_pad_expire_sessions(&extras, heartbeat_now_ms);
        if (heartbeat_now_ms - s.last_heartbeat_ms >= HEARTBEAT_INTERVAL_MS) {
            write_heartbeat(&s);
            s.last_heartbeat_ms = heartbeat_now_ms;
        }

        drive_pointer(&s);

        // Watch the source and the control fifo together. Adding the fifo here rather than checking
        // it on a timer is what keeps a settings change effectively instant while leaving the grab,
        // and the forwarding path, completely untouched.
        struct pollfd fds[2 + MAX_EXTRA_PAD_SLOTS];
        memset(fds, 0, sizeof(fds));
        fds[0].fd = s.pad.fd;
        // A paused controller's input belongs to Android, and is drained before it plays again. Only its
        // going away, which poll() always reports, is of interest until then.
        fds[0].events = s.paused ? 0 : POLLIN;
        int poll_count = 1;
        int control_index = -1;
        if (s.control_fd >= 0) {
            fds[1].fd = s.control_fd;
            fds[1].events = POLLIN;
            control_index = 1;
            poll_count = 2;
        }
        int extra_slot_map[MAX_EXTRA_PAD_SLOTS];
        int extra_poll_base = poll_count;
        poll_count += multi_pad_poll_sources(&extras, fds, extra_poll_base, extra_slot_map);

        capture_flush();
        int queued = control_has_queued_line();
        int poll_result = poll(fds, (nfds_t)poll_count, queued ? 0 : timeout_ms);
        if (poll_result < 0) {
            if (errno == EINTR) {
                continue;
            }
            fprintf(stderr, "Poll error from %s: %s\n", s.pad.path, strerror(errno));
            break;
        }

        // A hold may complete with or without a new event, so check them on every loop.
        check_holds(&s);

        // Settings first: applying them before this batch of events means the events are handled
        // under the config the user has already asked for, never under the one they just replaced.
        // Every queued line runs — a burst of "reload\ncapture button\n" must not drop the capture.
        struct control_event commands[16];
        int command_count = 0;
        int rearranged = 0;
        if (control_index >= 0 && (queued || (fds[control_index].revents & POLLIN))) {
            command_count = drain_control(s.control_fd, commands, 16);
        }
        for (int ci = 0; ci < command_count; ci++) {
            enum control_command command = commands[ci].command;
            if (s.paused && is_player_one_session(command)) {
                continue;
            }
            if (command == CONTROL_CAPTURE_BUTTON) {
                release_target_holds(&s);
                capture_begin(&s.capture, CAPTURE_BUTTON, now_ms());
                reset_combos(&s);
            } else if (command == CONTROL_CAPTURE_STICK) {
                release_target_holds(&s);
                capture_begin(&s.capture, CAPTURE_STICK, now_ms());
                reset_combos(&s);
            } else if (command == CONTROL_CAPTURE_PRESS) {
                release_target_holds(&s);
                capture_begin(&s.capture, CAPTURE_PRESS, now_ms());
                reset_combos(&s);
            } else if (command == CONTROL_CAPTURE_OFF) {
                capture_end(&s.capture);
                reset_combos(&s);
            } else if (command == CONTROL_MONITOR_ON) {
                monitor_begin(&s.capture, now_ms());
                monitor_rest(&s.capture, s.pad.axes, s.pad.neutral);
            } else if (command == CONTROL_MONITOR_OFF) {
                monitor_end(&s.capture);
            } else if (command == CONTROL_RUMBLE) {
                apply_rumble_command(&s, commands[ci].payload);
            } else if (command == CONTROL_ADD_EXTRA) {
                apply_add_extra(&extras, commands[ci].payload, s.pad.path, target_path, hidden_state_path, s.pad.hidden,
                                s.pad.hide_count, &progress);
            } else if (command == CONTROL_SLOT_CAPTURE || command == CONTROL_SLOT_MONITOR) {
                apply_slot_session(&extras, command, commands[ci].payload);
            } else if (command == CONTROL_ARRANGE) {
                // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
                rearranged |= apply_arrange(&s, commands[ci].payload, config_path, &progress);
            } else if (command == CONTROL_RELOAD) {
                // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
                reload_config(&s, config_path);
            }
        }
        if (rearranged) {
            continue;  // what poll() reported was about the seats as they were
        }

        // The controller went away: unplugged, powered off, or dropped its Bluetooth link.
        //
        // This has to end the run rather than be waited out. A dead source never reports POLLIN
        // again, only POLLERR/POLLHUP, so treating "not readable" as "nothing to do" left the daemon
        // spinning forever — alive, still beating its heartbeat, still holding the node hidden, and
        // forwarding nothing. The app read that heartbeat and reported a healthy mirror, which is the
        // worst possible answer: the user sees "on" and the pad does nothing. Leaving through the
        // normal shutdown puts the hidden node back and lets the supervisor start a fresh daemon on
        // whatever node the controller comes back as.
        for (int ei = 0; ei < poll_count - extra_poll_base; ei++) {
            if (multi_pad_on_source_revents(&extras, extra_slot_map[ei], fds[extra_poll_base + ei].revents)) {
                write_combined_hidden_state(hidden_state_path, s.pad.hidden, s.pad.hide_count, &extras);
            }
        }

        if (s.paused) {
            if (fds[0].revents != 0) {
                drop_paused_source(&s);
            }
            continue;
        }

        if (fds[0].revents & (POLLERR | POLLHUP | POLLNVAL)) {
            fprintf(stderr, "source %s went away (revents 0x%x); shutting down\n",
                    s.pad.path, fds[0].revents);
            release_target_holds(&s);
            break;
        }

        if ((fds[0].revents & POLLIN) == 0) {
            continue;
        }

        // Take up to a batch of what the source has queued in one read(). The holds are checked, and
        // so the mode changes, only between batches.
        struct input_event events[EVENT_BATCH_SIZE];
        ssize_t bytes_read = read(s.pad.fd, events, sizeof(events));
        if (bytes_read == 0) {
            fprintf(stderr, "source %s closed; shutting down\n", s.pad.path);
            break;
        }
        if (bytes_read < 0) {
            if (errno == EINTR) {
                continue;
            }
            fprintf(stderr, "Read error from %s: %s\n", s.pad.path, strerror(errno));
            break;
        }
        size_t event_count = (size_t)bytes_read / sizeof(struct input_event);
        if (event_count == 0) {
            fprintf(stderr, "Short read from %s: %zd bytes\n", s.pad.path, bytes_read);
            continue;
        }

        int fatal_write_error = 0;
        for (size_t i = 0; i < event_count && !fatal_write_error; i++) {
            if (source_events_dropped(&events[i])) {
                // The rest of this batch is older than what the resync reads.
                fatal_write_error = source_state_resync(&s.pad.now, s.pad.fd, s.pad.path, s.pad.axes,
                                                        handle_source_event, &s) != 0;
                break;
            }
            fatal_write_error = handle_source_event(&s, &events[i]) != 0;
        }
        if (fatal_write_error) {
            fprintf(stderr, "Write error to %s: %s\n", target_path, strerror(errno));
            break;
        }
        check_holds(&s);
    }

    capture_flush();

    // Quiesce the target before teardown so a stick/button held at disconnect does not stick.
    release_target_holds(&s);

    multi_pad_shutdown(&extras);

    // Restore the hidden nodes FIRST — highest-priority cleanup, so a KILL escalation racing this
    // shutdown is least likely to leave them orphaned. Then drop the state file only when the
    // primary set, any extra-slot leftovers and anything carried from before have all settled; what
    // failed to restore stays recorded so the next --heal can finish it.
    restore_hidden_nodes(s.pad.hidden, s.pad.hide_count);
    settle_hidden_state(hidden_state_path, s.pad.hidden, s.pad.hide_count, &extras);

    if (!s.paused && ioctl(s.pad.fd, EVIOCGRAB, 0) < 0) {
        fprintf(stderr, "Failed to release source %s: %s\n", s.pad.path, strerror(errno));
    }

    // Shut mouse mode down the same way the user's own toggle does. Destroying the pointer device
    // is not enough on its own: Android goes on drawing the cursor until it fades. mouse_leave also
    // puts a touch down, which is what actually takes it away, so this runs while the touch helper is
    // still alive, and the touch gets its full time before mouse_destroy below.
    if (s.mouse.mode) {
        leave_mouse_mode(&s);
    }
    mouse_finish_touch(&s.mouse);
    mouse_destroy(&s.mouse);
    if (s.control_fd >= 0) {
        close(s.control_fd);
    }
    close(s.target_fd);
    pad_source_close(&s.pad);
    remove_own_files(&s, pid_file_path);
    if (s.heartbeat_fd >= 0) {
        close(s.heartbeat_fd);
    }
    return EXIT_SUCCESS;
}
