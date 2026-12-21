#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/poll.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

#include "capture.h"
#include "config.h"
#include "evdev.h"
#include "hide_nodes.h"
#include "log_trim.h"
#include "mapping.h"
#include "mouse.h"
#include "multi_pad.h"
#include "restore_plan.h"

static volatile sig_atomic_t keep_running = 1;
// Set when the heartbeat watchdog ended the run, as opposed to a signal: only then is the app gone.
static volatile sig_atomic_t owner_gone = 0;
static const long long COMBO_HOLD_KILL_APP_MS = 3000;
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

#define MAX_EXTRA_SOURCE_ARGS 3

// The app ↔ daemon contract this build speaks. PROTOCOL_VERSION in android/protocol must match;
// the golden files both test suites read are what hold the two to it.
#define INPUT_MIRROR_PROTOCOL_VERSION 2

// Exit status for a command line this build does not understand (DAEMON_EXIT_USAGE in the app).
#define EXIT_USAGE 2

struct extra_source_arg {
    char path[256];
    int slot;
    const char *hide_paths[MAX_HIDE_NODES];
    int hide_count;
};

struct daemon_args {
    int heal;
    int keeper;
    // Players 2–4 only: no Player 1 source, and the target is opened only to be protected.
    int no_primary;
    const char *restore_file_path;
    const char *source_path;
    const char *target_path;
    const char *pid_file_path;
    const char *heartbeat_file_path;
    const char *hidden_state_path;
    const char *config_path;
    const char *control_fifo_path;
    const char *capture_file_path;
    int home_as_back;
    int combo_hold_kill_app;
    int virtual_mouse;
    int nintendo_layout;
    const char *hide_paths[MAX_HIDE_NODES];
    int hide_count;
    struct extra_source_arg extra_sources[MAX_EXTRA_SOURCE_ARGS];
    int extra_source_count;
};

struct hide_persist_ctx {
    const char *path;
    struct hidden_node *primary;
    int primary_count;
    const struct multi_pad_state *extras;
};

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
    return write_combined_hidden_state(progress->path, progress->primary, progress->primary_count,
                                       progress->extras) == 0;
}

// Virtual mouse mode (opt-in via --virtual-mouse). Select+R3 held this long toggles the mode; while
// on, the grabbed controller drives a self-created uinput pointer instead of the target node. The
// pointer itself lives in mouse.c; what stays here is the combo that summons it and the shell
// command it occasionally asks for.
static const long long MOUSE_TOGGLE_HOLD_MS = 500;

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
#ifndef BTN_THUMBR
#define BTN_THUMBR 0x13e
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
 * and `dumpsys`/`am` can take hundreds of ms — dropping controller events and, if long enough,
 * starving the heartbeat into a false "dead" state. Forking lets the parent keep polling the source.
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

static int is_start_button(unsigned short code) {
#ifdef BTN_START
    if (code == BTN_START) {
        return 1;
    }
#endif
#ifdef KEY_START
    if (code == KEY_START) {
        return 1;
    }
#endif
    return code == 315;
}

// Where the shell commands go. A pointer only so the host tests can record them instead of forking a
// shell; the daemon itself never changes it.
static void (*run_command)(const char *command) = run_detached;

static void force_stop_foreground_app(void) {
    // Each dumpsys is read once and reused: the activity dump alone can take a few hundred ms, and
    // the old script ran it twice (and the window dump twice more on the fallback path).
    run_command(
        "act=$(dumpsys activity activities 2>/dev/null); "
        "pkg=$(printf '%s\\n' \"$act\" | sed -n 's/.*ResumedActivity: ActivityRecord{[^ ]* [^ ]* \\([^/ ]*\\)\\/.*/\\1/p' | head -n 1); "
        "task=$(printf '%s\\n' \"$act\" | sed -n 's/.*ResumedActivity: ActivityRecord{.* t\\([0-9][0-9]*\\)}.*/\\1/p' | head -n 1); "
        "if [ -z \"$pkg\" ] || [ -z \"$task\" ]; then win=$(dumpsys window 2>/dev/null); fi; "
        "[ -z \"$pkg\" ] && pkg=$(printf '%s\\n' \"$win\" | sed -n 's/.*mFocusedApp=ActivityRecord{[^ ]* [^ ]* \\([^/ ]*\\)\\/.*/\\1/p' | head -n 1); "
        "[ -z \"$task\" ] && task=$(printf '%s\\n' \"$win\" | sed -n 's/.*mFocusedApp=ActivityRecord{.* t\\([0-9][0-9]*\\)}.*/\\1/p' | head -n 1); "
        "case \"$pkg\" in ''|com.jessemull.rp6dockdoctor|com.jessemull.rp6dockdoctor.debug|com.odininputmirror|com.android.systemui|com.android.launcher*|*launcher*) ;; *) [ -n \"$task\" ] && cmd activity stack remove \"$task\" 2>/dev/null; am force-stop \"$pkg\" ;; esac"
    );
}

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
// for the kill-app combo, the heartbeat, and virtual-mouse mode. Grouping it keeps the loop body a
// readable dispatcher and lets each feature live in its own handler.
struct mirror_state {
    int source_fd;
    int target_fd;
    int control_fd; // command fifo the app pokes to ask for a config reload

    // Generation of the config currently in force, echoed in the heartbeat so the app can tell an
    // applied change from one still in flight.
    long long config_generation;

    const char *heartbeat_file_path;
    int heartbeat_fd;  // held open for the whole run; rewritten in place each beat
    int heartbeat_created;  // the opening beat made the file; later reopens must never re-create it
    int heartbeat_missing_beats;  // consecutive beats the heartbeat PATH has been gone
    int beats_since_log_trim;
    int home_as_back;
    int combo_hold_kill_app;
    int virtual_mouse;
    int swap_nintendo_layout;
    // A Home press we swallowed and still owe a release for. Tracked so turning Home-as-Back off
    // mid-hold keeps swallowing that press to completion instead of handing the target a release
    // for a key it never saw go down.
    int home_swallowed;
    long long home_pressed_at_ms;  // when that swallowed press went down

    // Select+Start "close app" combo.
    int select_pressed;
    int start_pressed;
    int thumbr_pressed;
    int combo_triggered;
    long long combo_pressed_at_ms;

    long long last_heartbeat_ms;

    // The pointer, when the user has summoned it. Owned by mouse.c: what is left here is only the
    // combo that toggles it and the one thing it cannot do for itself.
    struct mouse_state mouse;
    int mouse_combo_triggered;
    long long mouse_combo_pressed_at_ms;
    int shade_open;  // our view of whether R1 last opened the notification shade

    // The mapping wizard's capture step, when one is open. While it is, nothing is forwarded.
    struct capture capture;

    // The mapping in force, copied out of the config so the hot path never walks the document.
    struct mapping_table mapping;

    // Both controllers' absolute travel, read once at startup: a remapped axis is rescaled between
    // them, and the pad is grabbed afterwards so this is the only chance to ask.
    struct axis_range source_axes[ABS_CNT];
    struct axis_range target_axes[ABS_CNT];

    // Everything the TARGET currently believes held/deflected, tracked as events are forwarded, so
    // entering mouse mode can release all of it (see enter_mouse_mode). Indexed by TARGET code: with
    // a mapping, what was forwarded is not necessarily the code that came in.
    unsigned char key_down[KEY_CNT];
    int abs_last[ABS_CNT];

    // Each SOURCE axis's resting value, sampled before the grab. The capture step measures
    // deflection from here; it is the source's own rest, never the target's.
    int abs_neutral[ABS_CNT];
};

#define HEARTBEAT_MAX_BYTES 160

// Layout of the heartbeat body itself, separate from the protocol: lets the app tell a body it
// cannot read from a daemon it cannot talk to.
#define HEARTBEAT_FORMAT 1

// Optional control-fifo commands this build carries out. `rumble` stays out until
// apply_rumble_command drives EV_FF: the app does not send what is not advertised here.
#define INPUT_MIRROR_CAPABILITIES "capture monitor pads-only add-extra slot-capture slot-mapping"

// Line 1 stays exactly the timestamp: the app judges liveness by the file's mtime and
// non-emptiness, and nothing after it may disturb that. `generation` is the config actually in
// force, which is how a reload is acknowledged; `protocol` and `capabilities` are the handshake.
static int format_heartbeat(char *out, size_t size, long long timestamp_ms, long long generation) {
    return snprintf(out, size, "%lld\nformat %d\nprotocol %d\ngeneration %lld\ncapabilities %s\n", timestamp_ms,
                    HEARTBEAT_FORMAT, INPUT_MIRROR_PROTOCOL_VERSION, generation, INPUT_MIRROR_CAPABILITIES);
}

// Stamp the heartbeat by rewriting the held-open file in place. The watchdog on the app side only
// checks that the file is non-empty and its mtime is recent, and a write updates mtime — so this is
// equivalent to the old rewrite-from-scratch, minus an open/close pair per second. A write failure
// drops the fd so the next beat reopens, keeping the old code's self-healing behaviour.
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
        if (s->heartbeat_fd < 0) {
            return;
        }
    }

    char stamp[HEARTBEAT_MAX_BYTES];
    int length = format_heartbeat(stamp, sizeof(stamp), now_ms(), s->config_generation);
    if (length <= 0 || (size_t)length >= sizeof(stamp)) {
        return;
    }

    if (pwrite(s->heartbeat_fd, stamp, (size_t)length, 0) != (ssize_t)length) {
        fprintf(stderr, "Failed to write heartbeat file %s: %s\n", s->heartbeat_file_path, strerror(errno));
        close(s->heartbeat_fd);
        s->heartbeat_fd = -1;
        return;
    }

    // Trim any tail left by a longer previous stamp. now_ms() is monotonic so this never actually
    // shortens in practice; keeping it makes the file exact regardless.
    if (ftruncate(s->heartbeat_fd, (off_t)length) != 0) {
        // Harmless to the reader (mtime + size); still worth logging when it fails.
        fprintf(stderr, "heartbeat: ftruncate %s: %s\n", s->heartbeat_file_path, strerror(errno));
    }
}

/*
 * Release everything the TARGET currently believes held, before the pointer takes over.
 *
 * Mirror-side, not mouse-side: these shadows are what the forwarding path recorded on its way past,
 * and only it knows what it has told the target. Once mouse mode starts nothing is forwarded, so a
 * key still down here — or a stick still deflected — would stay that way for as long as the pointer
 * is up, and the game underneath would sit there holding a direction nobody is pressing.
 */
static void release_target_holds(struct mirror_state *s) {
    for (int code = 0; code < KEY_CNT; code++) {
        if (s->key_down[code]) {
            emit_event(s->target_fd, EV_KEY, (unsigned short)code, 0);
            s->key_down[code] = 0;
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
        }
    }
    emit_event(s->target_fd, EV_SYN, SYN_REPORT, 0);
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
}

static void leave_mouse_mode(struct mirror_state *s) {
    mouse_leave(&s->mouse);
}

// Poll timeout for the next iteration: fast while a hold combo is pending (to catch the threshold
// without new events) or in mouse mode (frame cadence), otherwise idle at 1s (heartbeat rate).
static int compute_loop_timeout(const struct mirror_state *s) {
    int timeout_ms = 1000;
    // Frame cadence only while the pointer has somewhere to go. A pointer at rest used to wake the
    // loop 83 times a second for frames that emitted nothing.
    if (s->mouse.mode && mouse_wants_frames(&s->mouse, now_ms())) {
        timeout_ms = (int)MOUSE_FRAME_INTERVAL_MS;
    } else if (s->combo_hold_kill_app && s->select_pressed && s->start_pressed && !s->combo_triggered) {
        timeout_ms = 50;
    }
    if (s->virtual_mouse && s->select_pressed && s->thumbr_pressed && !s->mouse_combo_triggered && timeout_ms > 50) {
        timeout_ms = 50;
    }
    return timeout_ms;
}

// Release whatever the mapping in force is currently driving on the target: analog→button presses,
// one-way axis drives, and key→key / axis→axis rows that leave state only in key_down / abs_last.
// Called before that mapping is replaced, and when capture opens (nothing is forwarded while it is).
static void release_mapping_holds(struct mirror_state *s) {
    int wrote = 0;
    for (int i = 0; i < s->mapping.count; i++) {
        const struct binding *b = &s->mapping.entries[i];
        if (b->target_kind == BIND_KEY) {
            if (b->target_code >= KEY_CNT) {
                continue;
            }
            // Analog→key uses pressed[]; key→key only marks key_down on the way through.
            int held = s->mapping.pressed[i] ||
                       (b->source_kind == BIND_KEY && s->key_down[b->target_code]);
            if (held) {
                emit_event(s->target_fd, EV_KEY, b->target_code, 0);
                s->key_down[b->target_code] = 0;
                s->mapping.pressed[i] = 0;
                wrote = 1;
            }
            continue;
        }
        if (b->target_code >= ABS_CNT) {
            continue;
        }
        const struct axis_range *axis = &s->target_axes[b->target_code];
        int driven = s->mapping.drive[i] > 0.0f ||
                     (b->source_kind == BIND_AXIS && b->target_kind == BIND_AXIS &&
                      axis->present && s->abs_last[b->target_code] != axis->rest);
        if (driven && axis->present && s->abs_last[b->target_code] != axis->rest) {
            emit_event(s->target_fd, EV_ABS, b->target_code, axis->rest);
            s->abs_last[b->target_code] = axis->rest;
            s->mapping.drive[i] = 0.0f;
            wrote = 1;
        }
    }
    if (wrote) {
        emit_event(s->target_fd, EV_SYN, SYN_REPORT, 0);
    }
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
    if (s->combo_hold_kill_app != next->combo_hold_kill_app) {
        // Drop a hold in progress either way. Turning it off: re-enabling later must not inherit a
        // stale, already-expired timer. Turning it on: Select and Start are tracked even while the
        // combo is off, so both may already read as held with no timer ever armed for them.
        s->combo_triggered = 0;
        s->combo_pressed_at_ms = 0;
    }
    if (!s->virtual_mouse && next->virtual_mouse) {
        // Same reason as above, for Select+R3.
        s->mouse_combo_triggered = 0;
        s->mouse_combo_pressed_at_ms = 0;
    }

    s->home_as_back = next->home_as_back;
    s->combo_hold_kill_app = next->combo_hold_kill_app;
    s->virtual_mouse = next->virtual_mouse;
    s->config_generation = next->generation;

    // Most reloads are a toggle and carry the very table already in force. Loading it again would
    // still wipe the drive state, so a trigger held as a button would lose the press it is holding
    // and the target would never be told to let go.
    if (mapping_same_table(&s->mapping, next->bindings, next->binding_count)) {
        return;
    }
    // A different table: let go of everything the old one is holding first. Its rows mean nothing
    // to the new one, so nothing else would ever release them.
    release_mapping_holds(s);
    mapping_load(&s->mapping, next->bindings, next->binding_count);
}

// Read whatever the app queued on the control fifo and report whether a reload was asked for.
// Commands are one per line and unknown ones are ignored, so a newer app talking to an older daemon
// degrades to "no-op" rather than to a parse error.
enum control_command {
    CONTROL_NONE = 0,
    CONTROL_RELOAD,
    CONTROL_CAPTURE_BUTTON,
    CONTROL_CAPTURE_STICK,
    CONTROL_CAPTURE_OFF,
    CONTROL_MONITOR_ON,
    CONTROL_MONITOR_OFF,
    CONTROL_RUMBLE,
    CONTROL_ADD_EXTRA,
    CONTROL_SLOT_CAPTURE,
    CONTROL_SLOT_MONITOR,
};

// One fifo read is this many bytes. Each rumble line keeps its own copy of that size so two
// rumbles in one read do not share a buffer, and so the copy cannot trip -Wformat-truncation.
#define CONTROL_LINE_MAX 512

struct control_event {
    enum control_command command;
    char payload[CONTROL_LINE_MAX];
};

static void copy_control_line(char *dest, size_t dest_size, const char *line) {
    size_t i = 0;
    if (dest_size == 0) {
        return;
    }
    while (i + 1 < dest_size && line[i] != '\0' && line[i] != '\n' && line[i] != '\r') {
        dest[i] = line[i];
        i++;
    }
    dest[i] = '\0';
}

// Classify one control-fifo line. Unknown lines are CONTROL_NONE so a newer app talking to an older
// daemon degrades to "no-op" rather than to a parse error. Rumble payload is copied into `payload`.
static enum control_command parse_control_line(const char *line, char *payload, size_t payload_size) {
    while (*line == ' ' || *line == '\t') {
        line++;
    }
    if (strncmp(line, "capture button", 14) == 0) {
        return CONTROL_CAPTURE_BUTTON;
    }
    if (strncmp(line, "capture stick", 13) == 0) {
        return CONTROL_CAPTURE_STICK;
    }
    if (strncmp(line, "capture off", 11) == 0) {
        return CONTROL_CAPTURE_OFF;
    }
    if (strncmp(line, "monitor on", 10) == 0) {
        return CONTROL_MONITOR_ON;
    }
    if (strncmp(line, "monitor off", 11) == 0) {
        return CONTROL_MONITOR_OFF;
    }
    if (strncmp(line, "reload", 6) == 0) {
        return CONTROL_RELOAD;
    }
    if (strncmp(line, "rumble", 6) == 0) {
        copy_control_line(payload, payload_size, line);
        return CONTROL_RUMBLE;
    }
    if (strncmp(line, "add-extra ", 10) == 0) {
        copy_control_line(payload, payload_size, line + 10);
        return CONTROL_ADD_EXTRA;
    }
    if (strncmp(line, "slot-capture ", 13) == 0) {
        copy_control_line(payload, payload_size, line + 13);
        return CONTROL_SLOT_CAPTURE;
    }
    if (strncmp(line, "slot-monitor ", 13) == 0) {
        copy_control_line(payload, payload_size, line + 13);
        return CONTROL_SLOT_MONITOR;
    }
    return CONTROL_NONE;
}

// Drain everything currently queued on the control fifo into `out` (one entry per complete line).
// Several commands may arrive between polls; every one must run, not only the last.
static int drain_control(int fd, struct control_event *out, int max) {
    char buffer[CONTROL_LINE_MAX];
    int count = 0;

    for (;;) {
        ssize_t got = read(fd, buffer, sizeof(buffer) - 1);
        if (got <= 0) {
            break;
        }
        buffer[got] = '\0';
        char *cursor = buffer;
        while (*cursor != '\0' && count < max) {
            char *line_end = strchr(cursor, '\n');
            if (line_end != NULL) {
                *line_end = '\0';
            }
            enum control_command cmd = parse_control_line(cursor, out[count].payload, sizeof(out[count].payload));
            if (cmd != CONTROL_NONE) {
                out[count].command = cmd;
                if (cmd != CONTROL_RUMBLE && cmd != CONTROL_ADD_EXTRA && cmd != CONTROL_SLOT_CAPTURE &&
                    cmd != CONTROL_SLOT_MONITOR) {
                    out[count].payload[0] = '\0';
                }
                count++;
            }
            if (line_end == NULL) {
                break;
            }
            cursor = line_end + 1;
        }
    }
    return count;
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
    // TODO: ioctl/write FF events on s->source_fd once on-device spike confirms effect ids.
    (void)s;
}

// Flip mouse mode if Select+R3 has been held past the threshold. Checked every loop because the hold
// may complete on a poll timeout with no new event.
static int parse_extra_slot(const char *text, int *slot_out);

struct add_extra_request {
    int slot;
    char path[64];
    char hide_storage[MAX_HIDE_NODES][64];
    const char *hide_paths[MAX_HIDE_NODES];
    int hide_count;
};

static int is_event_path_text(const char *path) {
    static const char prefix[] = "/dev/input/event";
    if (strncmp(path, prefix, sizeof(prefix) - 1) != 0 || path[sizeof(prefix) - 1] == '\0') {
        return 0;
    }
    for (const char *c = path + sizeof(prefix) - 1; *c != '\0'; c++) {
        if (*c < '0' || *c > '9') {
            return 0;
        }
    }
    return 1;
}

// `add-extra SLOT PATH [HIDE_PATH]...`: a Player 2–4 pad that joined after launch. Every path must
// be a /dev/input/eventN node by name here; multi_pad and hide_node check the device itself.
static int parse_add_extra(const char *payload, struct add_extra_request *out) {
    memset(out, 0, sizeof(*out));
    char copy[CONTROL_LINE_MAX];
    snprintf(copy, sizeof(copy), "%s", payload);
    char *save = NULL;
    char *token = strtok_r(copy, " \t", &save);
    if (token == NULL || parse_extra_slot(token, &out->slot) != 0) {
        return -1;
    }
    token = strtok_r(NULL, " \t", &save);
    if (token == NULL || strlen(token) >= sizeof(out->path) || !is_event_path_text(token)) {
        return -1;
    }
    snprintf(out->path, sizeof(out->path), "%s", token);
    while ((token = strtok_r(NULL, " \t", &save)) != NULL) {
        if (out->hide_count >= MAX_HIDE_NODES || strlen(token) >= sizeof(out->hide_storage[0]) ||
            !is_event_path_text(token)) {
            return -1;
        }
        snprintf(out->hide_storage[out->hide_count], sizeof(out->hide_storage[0]), "%s", token);
        out->hide_paths[out->hide_count] = out->hide_storage[out->hide_count];
        out->hide_count++;
    }
    return 0;
}

static int add_extra_touches(const struct add_extra_request *request, const char *path) {
    if (path == NULL) {
        return 0;
    }
    if (strcmp(request->path, path) == 0) {
        return 1;
    }
    for (int i = 0; i < request->hide_count; i++) {
        if (strcmp(request->hide_paths[i], path) == 0) {
            return 1;
        }
    }
    return 0;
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
                             persist_hidden_progress, progress) != 0) {
        fprintf(stderr, "add-extra: slot %d on %s did not start\n", request.slot, request.path);
    }
    write_combined_hidden_state(hidden_state_path, primary, primary_count, extras);
}

// `slot-capture SLOT button|stick|off` and `slot-monitor SLOT on|off`: the Test and Fix screens for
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

static void maybe_toggle_mouse_mode(struct mirror_state *s) {
    if (!s->virtual_mouse || !s->select_pressed || !s->thumbr_pressed || s->mouse_combo_triggered ||
        s->mouse_combo_pressed_at_ms == 0 || now_ms() - s->mouse_combo_pressed_at_ms < MOUSE_TOGGLE_HOLD_MS) {
        return;
    }
    s->mouse_combo_triggered = 1;
    if (!s->mouse.mode) {
        enter_mouse_mode(s);
    } else {
        leave_mouse_mode(s);
    }
}

// Fire the kill-app combo once it has been held long enough. Checked on EVERY loop, events or not: it
// used to run only on a poll timeout, so a pad streaming events — a jittery stick, a resting thumb, a
// noisy Bluetooth link — never gave it a quiet moment and the combo never fired. A zero timestamp
// means no hold was ever armed (see apply_config and reset_combos), and never counts as an old one.
static void maybe_fire_kill_combo(struct mirror_state *s) {
    if (s->combo_hold_kill_app && s->select_pressed && s->start_pressed && !s->combo_triggered &&
        s->combo_pressed_at_ms != 0 && now_ms() - s->combo_pressed_at_ms >= COMBO_HOLD_KILL_APP_MS) {
        force_stop_foreground_app();
        s->combo_triggered = 1;
    }
}

// Track Select/Start/R3 press state (read by both combos) and (re)arm the mouse-toggle hold. Only a
// combo key's own press may (re)arm the timer, so another button pressed while both are held can't
// reset an in-progress hold. Called for every EV_KEY event.
static void update_combo_tracking(struct mirror_state *s, const struct input_event *ev) {
    if (is_select_button(ev->code)) {
        if (ev->value == 1) s->select_pressed = 1;
        else if (ev->value == 0) s->select_pressed = 0;
    } else if (is_start_button(ev->code)) {
        if (ev->value == 1) s->start_pressed = 1;
        else if (ev->value == 0) s->start_pressed = 0;
    } else if (ev->code == BTN_THUMBR) {
        if (ev->value == 1) s->thumbr_pressed = 1;
        else if (ev->value == 0) s->thumbr_pressed = 0;
    }

    if (s->virtual_mouse) {
        int is_mouse_combo_key = is_select_button(ev->code) || ev->code == BTN_THUMBR;
        if (is_mouse_combo_key && ev->value == 1 && s->select_pressed && s->thumbr_pressed) {
            s->mouse_combo_pressed_at_ms = now_ms();
            s->mouse_combo_triggered = 0;
        }
        if (ev->value == 0 && (!s->select_pressed || !s->thumbr_pressed)) {
            s->mouse_combo_triggered = 0;
        }
    }
}

// Forget every combo key and hold. Used around a capture step: the step swallows events before the
// combo tracking sees them, so a key released inside it would otherwise stay "held" forever — and a
// later Start alone would complete Select+Start. Failing closed is the safe side: a key still held
// when the step ends simply has to be pressed again to count.
static void reset_combos(struct mirror_state *s) {
    s->select_pressed = 0;
    s->start_pressed = 0;
    s->thumbr_pressed = 0;
    s->combo_triggered = 0;
    s->combo_pressed_at_ms = 0;
    s->mouse_combo_triggered = 0;
    s->mouse_combo_pressed_at_ms = 0;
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

// Advance the Select+Start "close app" combo on a Select/Start event.
static void handle_kill_combo_event(struct mirror_state *s, const struct input_event *ev) {
    if (!s->combo_hold_kill_app || ev->type != EV_KEY ||
        !(is_select_button(ev->code) || is_start_button(ev->code))) {
        return;
    }
    // Only arms the hold; maybe_fire_kill_combo decides when it has lasted long enough.
    if (ev->value == 1 && s->select_pressed && s->start_pressed) {
        s->combo_pressed_at_ms = now_ms();
        s->combo_triggered = 0;
    }
    if (ev->value == 0 && !s->select_pressed && !s->start_pressed) {
        s->combo_triggered = 0;
        s->combo_pressed_at_ms = 0;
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
    int count = mapping_apply(&s->mapping, s->source_axes, s->target_axes, ev,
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

// --slot must be a whole integer in range. "2abc" is not slot 2.
static int parse_extra_slot(const char *text, int *slot_out) {
    if (text == NULL || *text == '\0' || slot_out == NULL) {
        return -1;
    }
    char *end = NULL;
    errno = 0;
    long parsed = strtol(text, &end, 10);
    if (end == text || *end != '\0' || errno == ERANGE || parsed < EXTRA_SLOT_MIN ||
        parsed > EXTRA_SLOT_MAX) {
        return -1;
    }
    *slot_out = (int)parsed;
    return 0;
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
    if (s->source_fd >= 0) {
        close(s->source_fd);
        s->source_fd = -1;
    }
}

static void print_usage(FILE *out, const char *program) {
    fprintf(out,
            "Usage: %s /dev/input/eventSOURCE /dev/input/eventTARGET [--home-as-back] [--combo-hold-kill-app] "
            "[--virtual-mouse] [--nintendo-layout] [--hide-node PATH]... "
            "[--extra-source PATH --slot N [--extra-hide-node PATH]...]... "
            "[--hidden-state-file PATH] [--config-file PATH] [--control-fifo PATH] [--capture-file PATH] "
            "[--pid-file PATH] [--heartbeat-file PATH]\n"
            "       %s --no-primary /dev/input/eventTARGET [--extra-source PATH --slot N [--extra-hide-node PATH]...]... "
            "[--hidden-state-file PATH] [--config-file PATH] [--control-fifo PATH] [--pid-file PATH] "
            "[--heartbeat-file PATH]\n"
            "       %s --heal --hidden-state-file PATH\n"
            "       %s --keeper --restore-file PATH --pid-file PATH --heartbeat-file PATH\n",
            program, program, program, program);
}

// The option at argv[*index] when it is `name` and has a value after it; advances past the value.
static const char *option_value(int argc, char **argv, int *index, const char *name) {
    if (strcmp(argv[*index], name) != 0 || *index + 1 >= argc) {
        return NULL;
    }
    *index += 1;
    return argv[*index];
}

/*
 * Read the command line into `out`. -1 for anything this build does not understand, including an
 * unknown option: skipping one would run the daemon without something the app asked for, and the
 * app only ever sends options of the protocol version it ships the daemon for.
 *
 * Over-capacity repeats (a ninth --hide-node, a fourth --extra-source) are dropped, not refused, and
 * a bad --slot only disables its own extra: neither is worth losing Player 1 over.
 */
static int parse_args(int argc, char **argv, struct daemon_args *out) {
    memset(out, 0, sizeof(*out));
    for (int i = 1; i < argc; i++) {
        if (strcmp(argv[i], "--heal") == 0) {
            out->heal = 1;
        }
    }
    if (out->heal) {
        for (int i = 1; i < argc; i++) {
            const char *value = NULL;
            if (strcmp(argv[i], "--heal") == 0) {
                continue;
            }
            if ((value = option_value(argc, argv, &i, "--hidden-state-file")) != NULL) {
                out->hidden_state_path = value;
                continue;
            }
            fprintf(stderr, "Unknown argument: %s\n", argv[i]);
            return -1;
        }
        return out->hidden_state_path != NULL ? 0 : -1;
    }

    if (argc > 1 && strcmp(argv[1], "--keeper") == 0) {
        out->keeper = 1;
        for (int i = 2; i < argc; i++) {
            const char *value = NULL;
            if ((value = option_value(argc, argv, &i, "--restore-file")) != NULL) {
                out->restore_file_path = value;
            } else if ((value = option_value(argc, argv, &i, "--pid-file")) != NULL) {
                out->pid_file_path = value;
            } else if ((value = option_value(argc, argv, &i, "--heartbeat-file")) != NULL) {
                out->heartbeat_file_path = value;
            } else {
                fprintf(stderr, "Unknown argument: %s\n", argv[i]);
                return -1;
            }
        }
        // Without its heartbeat the keeper could never tell that the app is gone.
        return out->restore_file_path != NULL && out->pid_file_path != NULL && out->heartbeat_file_path != NULL
                   ? 0
                   : -1;
    }

    int first_option = 3;
    if (argc > 1 && strcmp(argv[1], "--no-primary") == 0) {
        if (argc < 3 || argv[2][0] == '-') {
            return -1;
        }
        out->no_primary = 1;
        out->target_path = argv[2];
    } else {
        if (argc < 3 || argv[1][0] == '-' || argv[2][0] == '-') {
            return -1;
        }
        out->source_path = argv[1];
        out->target_path = argv[2];
    }

    for (int index = first_option; index < argc; index++) {
        const char *value = NULL;
        if (strcmp(argv[index], "--home-as-back") == 0) {
            out->home_as_back = 1;
        } else if (strcmp(argv[index], "--combo-hold-kill-app") == 0) {
            out->combo_hold_kill_app = 1;
        } else if (strcmp(argv[index], "--virtual-mouse") == 0) {
            out->virtual_mouse = 1;
        } else if (strcmp(argv[index], "--nintendo-layout") == 0) {
            out->nintendo_layout = 1;
        } else if ((value = option_value(argc, argv, &index, "--hidden-state-file")) != NULL) {
            out->hidden_state_path = value;
        } else if ((value = option_value(argc, argv, &index, "--config-file")) != NULL) {
            out->config_path = value;
        } else if ((value = option_value(argc, argv, &index, "--control-fifo")) != NULL) {
            out->control_fifo_path = value;
        } else if ((value = option_value(argc, argv, &index, "--capture-file")) != NULL) {
            out->capture_file_path = value;
        } else if ((value = option_value(argc, argv, &index, "--pid-file")) != NULL) {
            out->pid_file_path = value;
        } else if ((value = option_value(argc, argv, &index, "--heartbeat-file")) != NULL) {
            out->heartbeat_file_path = value;
        } else if ((value = option_value(argc, argv, &index, "--hide-node")) != NULL) {
            if (out->hide_count < MAX_HIDE_NODES) {
                out->hide_paths[out->hide_count++] = value;
            }
        } else if ((value = option_value(argc, argv, &index, "--extra-source")) != NULL) {
            if (out->extra_source_count < MAX_EXTRA_SOURCE_ARGS) {
                struct extra_source_arg *arg = &out->extra_sources[out->extra_source_count++];
                snprintf(arg->path, sizeof(arg->path), "%s", value);
            }
        } else if ((value = option_value(argc, argv, &index, "--slot")) != NULL) {
            if (out->extra_source_count > 0) {
                int slot = 0;
                if (parse_extra_slot(value, &slot) != 0) {
                    fprintf(stderr, "invalid --slot %s\n", value);
                    slot = -1;
                }
                out->extra_sources[out->extra_source_count - 1].slot = slot;
            }
        } else if ((value = option_value(argc, argv, &index, "--extra-hide-node")) != NULL) {
            // Hide nodes for the most recent --extra-source (P1 uses --hide-node).
            if (out->extra_source_count > 0) {
                struct extra_source_arg *arg = &out->extra_sources[out->extra_source_count - 1];
                if (arg->hide_count < MAX_HIDE_NODES) {
                    arg->hide_paths[arg->hide_count++] = value;
                }
            }
        } else {
            fprintf(stderr, "Unknown argument: %s\n", argv[index]);
            return -1;
        }
    }
    // Options that only mean something with a Player 1 source are refused, not ignored.
    if (out->no_primary && (out->hide_count > 0 || out->home_as_back ||
                            out->combo_hold_kill_app || out->virtual_mouse || out->nintendo_layout)) {
        fprintf(stderr, "--no-primary takes only Player 2-4 and file options\n");
        return -1;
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
    s.source_fd = -1;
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

// Remove the pid and heartbeat files only while they are still ours (see the end of main).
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
    struct stat target_st;
    int have_target_st = fstat(target_fd, &target_st) == 0;
    close(target_fd);
    if (!have_target_st) {
        fprintf(stderr, "Failed to stat target %s\n", args->target_path);
        return EXIT_FAILURE;
    }

    struct mirror_state s;
    memset(&s, 0, sizeof(s));
    s.source_fd = -1;
    s.target_fd = -1;
    s.control_fd = -1;
    s.heartbeat_fd = -1;
    s.heartbeat_file_path = args->heartbeat_file_path;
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
    restore_from_state_file(args->hidden_state_path);

    struct multi_pad_state extras;
    multi_pad_init(&extras, hide_vendor_for_target(have_target_id, target_id.vendor), target_st.st_rdev);
    extras.capture_log_path = args->capture_file_path;
    if (have_initial) {
        apply_extra_tables(&extras, &initial);
    }
    struct hide_persist_ctx progress = {
        .path = args->hidden_state_path,
        .primary = NULL,
        .primary_count = 0,
        .extras = &extras,
    };
    for (int i = 0; i < args->extra_source_count; i++) {
        const struct extra_source_arg *arg = &args->extra_sources[i];
        if (multi_pad_start_slot(&extras, arg->slot, arg->path, arg->hide_paths, arg->hide_count,
                                 persist_hidden_progress, &progress) != 0) {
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
        if (poll(fds, (nfds_t)poll_count, (int)HEARTBEAT_INTERVAL_MS) < 0) {
            if (errno == EINTR) {
                continue;
            }
            fprintf(stderr, "Poll error: %s\n", strerror(errno));
            break;
        }
        if (control_index >= 0 && (fds[control_index].revents & POLLIN)) {
            struct control_event commands[16];
            int command_count = drain_control(s.control_fd, commands, 16);
            for (int ci = 0; ci < command_count; ci++) {
                if (commands[ci].command == CONTROL_ADD_EXTRA) {
                    apply_add_extra(&extras, commands[ci].payload, NULL, args->target_path, args->hidden_state_path,
                                    NULL, 0, &progress);
                } else if (commands[ci].command == CONTROL_SLOT_CAPTURE ||
                           commands[ci].command == CONTROL_SLOT_MONITOR) {
                    apply_slot_session(&extras, commands[ci].command, commands[ci].payload);
                } else if (commands[ci].command == CONTROL_RELOAD && args->config_path != NULL) {
                    // Only the Players 2–4 tables apply here; the Player 1 options are ignored.
                    struct config running;
                    memset(&running, 0, sizeof(running));
                    running.generation = s.config_generation;
                    struct config next = running;
                    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
                    if (parse_config(args->config_path, &running, &next) == 0) {
                        s.config_generation = next.generation;
                        apply_extra_tables(&extras, &next);
                    }
                }
            }
        }
        for (int ei = 0; ei < poll_count - extra_poll_base; ei++) {
            if (multi_pad_on_source_revents(&extras, extra_slot_map[ei], fds[extra_poll_base + ei].revents)) {
                write_combined_hidden_state(args->hidden_state_path, NULL, 0, &extras);
            }
        }
    }

    multi_pad_shutdown(&extras);
    if (args->hidden_state_path != NULL) {
        struct hidden_node left[MAX_HIDDEN_STATE_NODES];
        if (multi_pad_collect_hidden(&extras, left, MAX_HIDDEN_STATE_NODES) > 0) {
            write_combined_hidden_state(args->hidden_state_path, NULL, 0, &extras);
        } else if (unlink(args->hidden_state_path) != 0 && errno != ENOENT) {
            fprintf(stderr, "hidden-state: unlink %s: %s\n", args->hidden_state_path, strerror(errno));
        }
    }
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
        restore_from_state_file(args.hidden_state_path);
        return EXIT_SUCCESS;
    }
    if (args.keeper) {
        return run_keeper(&args);
    }
    if (args.no_primary) {
        return run_pads_only(&args);
    }

    const char *source_path = args.source_path;
    const char *target_path = args.target_path;
    const char *pid_file_path = args.pid_file_path;
    const char *heartbeat_file_path = args.heartbeat_file_path;
    const char *hidden_state_path = args.hidden_state_path;
    const char *config_path = args.config_path;
    const char *control_fifo_path = args.control_fifo_path;
    const char *capture_file_path = args.capture_file_path;
    const int home_as_back = args.home_as_back;
    const int combo_hold_kill_app = args.combo_hold_kill_app;
    const int virtual_mouse = args.virtual_mouse;
    const int nintendo_layout = args.nintendo_layout;
    const char **hide_paths = args.hide_paths;
    const int hide_count = args.hide_count;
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
    s.combo_hold_kill_app = combo_hold_kill_app;
    s.virtual_mouse = virtual_mouse;
    s.swap_nintendo_layout = nintendo_layout;
    s.capture.first_axis = -1;
    s.capture.log_path = capture_file_path;

    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    s.source_fd = open(source_path, O_RDONLY | O_CLOEXEC);
    if (s.source_fd < 0) {
        fprintf(stderr, "Failed to open source %s: %s\n", source_path, strerror(errno));
        return EXIT_FAILURE;
    }

    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    s.target_fd = open(target_path, O_RDWR | O_CLOEXEC);
    if (s.target_fd < 0) {
        fprintf(stderr, "Failed to open target %s: %s\n", target_path, strerror(errno));
        close(s.source_fd);
        return EXIT_FAILURE;
    }

    struct input_id target_id;
    memset(&target_id, 0, sizeof(target_id));
    int have_target_id = ioctl(s.target_fd, EVIOCGID, &target_id) == 0;
    const unsigned short hide_vendor = hide_vendor_for_target(have_target_id, target_id.vendor);

    // Read both devices while the source is still ungrabbed: which source axes drive the pointer, and
    // each side's axis travel and resting value. Done unconditionally, even with the virtual mouse
    // off: the setting can be turned ON at runtime through a config reload, and by then this is the
    // only chance we had — the pad is grabbed and its rest values long since moved.
    //
    // The travel is what lets a remapped axis be rescaled between controllers that disagree about
    // their ranges (a trigger reporting 0..255 into one expecting -32767..32767, say).
    mouse_bind_source_axes(&s.mouse, s.source_fd);
    query_axis_ranges(s.source_fd, s.source_axes);
    query_axis_ranges(s.target_fd, s.target_axes);
    for (int code = 0; code < ABS_CNT; code++) {
        // The capture step measures deflection from the SOURCE's rest; the target side starts out
        // believing its own rest, which is what release_target_holds puts it back to.
        s.abs_neutral[code] = s.source_axes[code].rest;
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
        from_flags.combo_hold_kill_app = s.combo_hold_kill_app;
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

    // Create the touch helper on every mirror start, regardless of the virtual-mouse setting: it is
    // what hides the cursor on mouse-mode exit when enabled, and mouse mode can be switched on live.
    // Created once and kept for the whole session, so it has long been enumerated when it is needed.
    if (mouse_create_touch_device(&s.mouse) != 0) {
        fprintf(stderr, "touch helper: could not create device; cursor hide will be unavailable\n");
    }

    // Refuse to grab the built-in pad. Event numbers are recycled between the app resolving the
    // path and this open, so the source node may now be the target. Device number is the check:
    // a firmware twin shares the target's vendor and must still be grabbable.
    struct stat source_st;
    struct stat target_st;
    if (fstat(s.source_fd, &source_st) != 0 || fstat(s.target_fd, &target_st) != 0) {
        fprintf(stderr, "Failed to stat source or target before grab: %s\n", strerror(errno));
        close_failed_start(&s);
        return EXIT_FAILURE;
    }
    if (source_st.st_rdev == target_st.st_rdev) {
        fprintf(stderr, "Refusing to grab %s: it is the built-in target pad\n", source_path);
        close_failed_start(&s);
        return EXIT_FAILURE;
    }
    dev_t source_rdev = source_st.st_rdev;
    dev_t target_rdev = target_st.st_rdev;

    if (ioctl(s.source_fd, EVIOCGRAB, 1) < 0) {
        fprintf(stderr, "Failed to grab source %s: %s\n", source_path, strerror(errno));
        close_failed_start(&s);
        return EXIT_FAILURE;
    }

    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    write_pid_file(pid_file_path);
    write_heartbeat(&s);

    // Heal anything a previous crashed session left hidden before we hide this session's set —
    // self-cleaning across hard kills, independent of which controller is now connected.
    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    restore_from_state_file(hidden_state_path);

    // Hide requested duplicate nodes now that the mirror is committed (source grabbed). Done after
    // the grab so a failed start never disturbs the framework's device list. Record the hidden set
    // so a crash before clean exit can be healed.
    struct hidden_node hidden[MAX_HIDE_NODES];
    memset(hidden, 0, sizeof(hidden));
    // The grabbed source's device number: a node carrying it is our own source by construction, so it
    // may be hidden whatever its vendor (see hide_node). target_rdev is refused outright: it carries
    // the hide vendor by definition, and hiding it would take the built-in pad away.
    struct multi_pad_state extras;
    multi_pad_init(&extras, hide_vendor, target_rdev);
    extras.capture_log_path = capture_file_path;
    if (have_initial) {
        apply_extra_tables(&extras, &initial);
    }
    struct hide_persist_ctx progress = {
        .path = hidden_state_path,
        .primary = hidden,
        .primary_count = hide_count,
        .extras = &extras,
    };
    for (int i = 0; i < hide_count; i++) {
        // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
        hide_node(hide_paths[i], &hidden[i], hide_vendor, source_rdev, target_rdev, persist_hidden_progress,
                  &progress);
    }
    for (int i = 0; i < extra_source_count; i++) {
        const struct extra_source_arg *arg = &extra_sources[i];
        if (arg->slot < EXTRA_SLOT_MIN || arg->slot > EXTRA_SLOT_MAX) {
            fprintf(stderr, "extra source %s: slot %d out of range\n", arg->path, arg->slot);
            continue;
        }
        if (multi_pad_start_slot(&extras, arg->slot, arg->path, arg->hide_paths, arg->hide_count,
                                 persist_hidden_progress, &progress) != 0) {
            fprintf(stderr, "extra slot %d on %s failed to start; continuing without it\n", arg->slot, arg->path);
        }
    }
    write_combined_hidden_state(hidden_state_path, hidden, hide_count, &extras);

    while (keep_running) {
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

        if (s.mouse.mode) {
            mouse_emit_frame(&s.mouse);
        }

        // Watch the source and the control fifo together. Adding the fifo here rather than checking
        // it on a timer is what keeps a settings change effectively instant while leaving the grab,
        // and the forwarding path, completely untouched.
        struct pollfd fds[2 + MAX_EXTRA_PAD_SLOTS];
        memset(fds, 0, sizeof(fds));
        fds[0].fd = s.source_fd;
        fds[0].events = POLLIN;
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

        int poll_result = poll(fds, (nfds_t)poll_count, timeout_ms);
        if (poll_result < 0) {
            if (errno == EINTR) {
                continue;
            }
            fprintf(stderr, "Poll error from %s: %s\n", source_path, strerror(errno));
            break;
        }

        // Both holds may complete with or without a new event, so check them on every loop.
        maybe_toggle_mouse_mode(&s);
        maybe_fire_kill_combo(&s);

        // Settings first: applying them before this batch of events means the events are handled
        // under the config the user has already asked for, never under the one they just replaced.
        // Every queued line runs — a burst of "reload\ncapture button\n" must not drop the capture.
        struct control_event commands[16];
        int command_count = 0;
        if (control_index >= 0 && (fds[control_index].revents & POLLIN)) {
            command_count = drain_control(s.control_fd, commands, 16);
        }
        for (int ci = 0; ci < command_count; ci++) {
            enum control_command command = commands[ci].command;
            if (command == CONTROL_CAPTURE_BUTTON) {
                release_mapping_holds(&s);
                capture_begin(&s.capture, CAPTURE_BUTTON, now_ms());
                reset_combos(&s);
            } else if (command == CONTROL_CAPTURE_STICK) {
                release_mapping_holds(&s);
                capture_begin(&s.capture, CAPTURE_STICK, now_ms());
                reset_combos(&s);
            } else if (command == CONTROL_CAPTURE_OFF) {
                capture_end(&s.capture);
                reset_combos(&s);
            } else if (command == CONTROL_MONITOR_ON) {
                monitor_begin(&s.capture, now_ms());
            } else if (command == CONTROL_MONITOR_OFF) {
                monitor_end(&s.capture);
            } else if (command == CONTROL_RUMBLE) {
                apply_rumble_command(&s, commands[ci].payload);
            } else if (command == CONTROL_ADD_EXTRA) {
                apply_add_extra(&extras, commands[ci].payload, source_path, target_path, hidden_state_path, hidden,
                                hide_count, &progress);
            } else if (command == CONTROL_SLOT_CAPTURE || command == CONTROL_SLOT_MONITOR) {
                apply_slot_session(&extras, command, commands[ci].payload);
            } else if (command == CONTROL_RELOAD) {
                struct config running;
                memset(&running, 0, sizeof(running));
                running.home_as_back = s.home_as_back;
                running.combo_hold_kill_app = s.combo_hold_kill_app;
                running.virtual_mouse = s.virtual_mouse;
                running.generation = s.config_generation;
                struct config next = running;
                // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
                if (parse_config(config_path, &running, &next) == 0) {
                    apply_config(&s, &next);
                    apply_extra_tables(&extras, &next);
                } else {
                    // Keep running exactly as we were. The app notices because the generation it is
                    // waiting for never shows up in the heartbeat, and can put its toggle back.
                    fprintf(stderr, "reload: keeping the running config\n");
                }
            }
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
                write_combined_hidden_state(hidden_state_path, hidden, hide_count, &extras);
            }
        }

        if (fds[0].revents & (POLLERR | POLLHUP | POLLNVAL)) {
            fprintf(stderr, "source %s went away (revents 0x%x); shutting down\n",
                    source_path, fds[0].revents);
            release_target_holds(&s);
            break;
        }

        if (!(fds[0].revents & POLLIN)) {
            continue;
        }

        // Drain every event the source has queued in one read(). The mode is decided once per
        // batch (maybe_toggle_mouse_mode above); a batch spans microseconds, far below the 500ms
        // toggle hold, so processing it under a single mode matches the old event-at-a-time loop.
        struct input_event events[EVENT_BATCH_SIZE];
        ssize_t bytes_read = read(s.source_fd, events, sizeof(events));
        if (bytes_read == 0) {
            break;
        }
        if (bytes_read < 0) {
            if (errno == EINTR) {
                continue;
            }
            fprintf(stderr, "Read error from %s: %s\n", source_path, strerror(errno));
            break;
        }
        size_t event_count = (size_t)bytes_read / sizeof(struct input_event);
        if (event_count == 0) {
            fprintf(stderr, "Short read from %s: %zd bytes\n", source_path, bytes_read);
            continue;
        }

        int fatal_write_error = 0;
        for (size_t i = 0; i < event_count; i++) {
            struct input_event *event = &events[i];

            // The pointer keeps its own view of the sticks current in every mode. Tracked only while
            // it was up, a stick still deflected when it went down (R3 is half of the toggle combo,
            // and pressing it moves the stick) was remembered that way, and the next time the pointer
            // came up it scrolled or drifted on its own until that stick was touched.
            mouse_observe(&s.mouse, event);

            // Capture first and alone: while the wizard has a step open the controller drives the
            // wizard and nothing else — not the combos, not the mouse, and above all not the target.
            if (capture_feed(&s.capture, event, s.source_axes, s.abs_neutral, now_ms())) {
                continue;
            }

            // Track Select/Start/R3 for both combos, regardless of which feature is enabled.
            if (event->type == EV_KEY) {
                update_combo_tracking(&s, event);
            }

            if (handle_home_as_back(&s, event)) {
                continue;
            }

            handle_kill_combo_event(&s, event);

            if (s.mouse.mode) {
                // The pointer reports back what it cannot do itself. R1 asks for the notification
                // shade because a mouse has no way to drag it down; the commands are idempotent
                // enough that a stale view of it just costs the user one extra press.
                if (mouse_handle_event(&s.mouse, event) == MOUSE_ACTION_TOGGLE_SHADE) {
                    run_command(s.shade_open ? "cmd statusbar collapse"
                                              : "cmd statusbar expand-notifications");
                    s.shade_open = !s.shade_open;
                }
                continue;
            }

            if (forward_event(&s, event) != 0) {
                fprintf(stderr, "Write error to %s: %s\n", target_path, strerror(errno));
                fatal_write_error = 1;
                break;
            }
        }
        if (fatal_write_error) {
            break;
        }
    }

    // Quiesce the target before teardown so a stick/button held at disconnect does not stick.
    release_target_holds(&s);

    multi_pad_shutdown(&extras);

    // Restore the hidden nodes FIRST — highest-priority cleanup, so a KILL escalation racing this
    // shutdown is least likely to leave them orphaned. Then drop the state file only when both the
    // primary set and any extra-slot leftovers have settled; extras that failed restore stay active
    // so the next --heal can finish them.
    restore_hidden_nodes(hidden, hide_count);
    if (hidden_state_path != NULL) {
        int primary_left = count_active_hidden(hidden, hide_count);
        struct hidden_node extra_left[MAX_HIDDEN_STATE_NODES];
        int extras_left = multi_pad_collect_hidden(&extras, extra_left, MAX_HIDDEN_STATE_NODES);
        if (primary_left > 0 || extras_left > 0) {
            write_combined_hidden_state(hidden_state_path, hidden, hide_count, &extras);
        } else if (unlink(hidden_state_path) != 0 && errno != ENOENT) {
            fprintf(stderr, "hidden-state: unlink %s: %s\n", hidden_state_path, strerror(errno));
        }
    }

    if (ioctl(s.source_fd, EVIOCGRAB, 0) < 0) {
        fprintf(stderr, "Failed to release source %s: %s\n", source_path, strerror(errno));
    }

    // Shut mouse mode down the same way the user's own toggle does. Destroying the pointer device
    // is not enough on its own: Android goes on drawing the cursor until it fades, so stopping the
    // mirror from within mouse mode used to strand it on screen. mouse_leave also flushes the touch
    // helper, which is what actually takes it away — hence this runs while that helper is still
    // alive, and before mouse_destroy below (which is then only cleaning up the helper itself).
    if (s.mouse.mode) {
        leave_mouse_mode(&s);
    }
    mouse_destroy(&s.mouse);
    if (s.control_fd >= 0) {
        close(s.control_fd);
    }
    close(s.target_fd);
    close(s.source_fd);
    // Remove only files that are still ours. The app starts a replacement after waiting a bounded
    // time for us to go; if we outlived that wait, these paths may already belong to the new daemon,
    // and deleting its heartbeat would have its own watchdog shut it down five seconds later.
    if (pid_file_path != NULL && pid_file_is_ours(pid_file_path)) {
        unlink(pid_file_path);
    }
    if (heartbeat_file_path != NULL && s.heartbeat_fd >= 0 &&
        same_file(s.heartbeat_fd, heartbeat_file_path)) {
        unlink(heartbeat_file_path);
    }
    if (s.heartbeat_fd >= 0) {
        close(s.heartbeat_fd);
    }
    return EXIT_SUCCESS;
}
