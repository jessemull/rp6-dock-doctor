/*
 * Host tests for the mirror daemon's pure logic.
 *
 * Everything that needs a real handheld — grabs, node lifetimes, SELinux labels — belongs to the
 * on-device hardware checks. What is here is the decision logic in between,
 * which a desktop compiler can check in a second: the combos, what is released on the way into mouse
 * mode, when a reload may keep the mapping state, and which files a daemon may delete on exit.
 *
 * Built as ONE translation unit that includes the daemon's sources, so the tests can reach its static
 * helpers without the daemon exporting anything for them. Run it with ./run.sh. The unity build
 * includes linux/input.h and linux/uinput.h, so it needs Linux, WSL, or Docker — not stock macOS.
 * It also needs root and /dev/uinput: tests create uinput devices, mknod under /dev/input and drop to
 * another user. CONTRIBUTING.md has the `docker run --privileged` command CI uses. No handheld and no
 * NDK.
 */
#define main input_mirror_main
#include "../../main/native/input_mirror.c"
#undef main
#include "../../main/native/args.c"
#include "../../main/native/capture.c"
#include "../../main/native/config.c"
#include "../../main/native/control.c"
#include "../../main/native/evdev.c"
// Counted, so a test can tell that recording a node never waits on the disk.
static int fsyncs = 0;
static int count_fsync(int fd) {
    fsyncs++;
    return fsync(fd);
}
#define fsync count_fsync
#include "../../main/native/hide_nodes.c"
#undef fsync
#include "../../main/native/log_trim.c"
#include "../../main/native/mapping.c"
#include <sys/wait.h>
#include <pwd.h>
#include "../../main/native/mouse.c"
#include "../../main/native/multi_pad.c"
#include "../../main/native/pad_source.c"
#include "../../main/native/restore_plan.c"
#include "../../main/native/source_state.c"
#include <dirent.h>
#include <linux/uinput.h>

static int failures = 0;
#define CHECK(cond)                                                              \
    do {                                                                         \
        if (!(cond)) {                                                           \
            fprintf(stderr, "  FAIL %s:%d: %s\n", __FILE__, __LINE__, #cond);    \
            failures++;                                                          \
        }                                                                        \
    } while (0)

static int commands_run = 0;
static char last_command[4096];
static void record_command(const char *command) {
    commands_run++;
    snprintf(last_command, sizeof(last_command), "%s", command == NULL ? "" : command);
}

// How long a test waits for a child or the kernel before giving up.
#define TEST_WAIT_MS 10000

static void wait_for_path(const char *path) {
    long long deadline = now_ms() + TEST_WAIT_MS;
    while (access(path, F_OK) != 0 && now_ms() < deadline) {
        usleep(1000);
    }
}

static int make_input_node(const char *path, int minor) {
    if (mkdir("/dev/input", 0755) != 0 && errno != EEXIST) {
        return -1;
    }
    // Never replaces an existing node: the numbers used are far above any a machine hands out, so
    // one that is there is not this test's to remove.
    return mknod(path, S_IFCHR | 0660, makedev(13, (unsigned)minor));
}

static void key(struct mirror_state *s, unsigned short code, int value) {
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = EV_KEY;
    ev.code = code;
    ev.value = value;
    update_combo_tracking(s, &ev);
    handle_home_combo_event(s, &ev);
}

// A fresh state whose target writes land in a pipe the test can read back.
static int target_read_fd = -1;
static void fresh_state(struct mirror_state *s) {
    memset(s, 0, sizeof(*s));
    mouse_init(&s->mouse);
    int fds[2];
    if (pipe(fds) != 0) {
        perror("pipe");
        exit(2);
    }
    fcntl(fds[0], F_SETFL, O_NONBLOCK);
    if (target_read_fd >= 0) close(target_read_fd);
    target_read_fd = fds[0];
    s->target_fd = fds[1];
    s->pad.fd = -1;  // no controller, so nothing waiting to be read
}

static int read_target(struct input_event *out, int max) {
    ssize_t got = read(target_read_fd, out, sizeof(*out) * (size_t)max);
    return got <= 0 ? 0 : (int)(got / (ssize_t)sizeof(*out));
}

// The value of the last write of `code` since the last drain, or -1 if it was not written.
static int last_written(const struct input_event *out, int n, unsigned short code) {
    int value = -1;
    for (int i = 0; i < n; i++) {
        if (out[i].type == EV_KEY && out[i].code == code) value = out[i].value;
    }
    return value;
}

static void home_combo_fires_once_held_long_enough(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.select_r1_home = 1;
    commands_run = 0;

    key(&s, BTN_SELECT, 1);
    key(&s, BTN_TR, 1);
    maybe_fire_home_combo(&s);
    CHECK(commands_run == 0);  // just pressed

    // Held past the threshold. The main loop checks this on every pass, events or not.
    s.home_combo_pressed_at_ms -= HOME_COMBO_HOLD_MS + 1;
    maybe_fire_home_combo(&s);
    CHECK(commands_run == 1);
    CHECK(strcmp(last_command, "input keyevent 3") == 0);
    maybe_fire_home_combo(&s);
    CHECK(commands_run == 1);  // once per hold
}

static void back_combo_sends_back_once_per_hold(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.select_l1_back = 1;
    commands_run = 0;

    key(&s, BTN_SELECT, 1);
    key(&s, BTN_TL, 1);
    maybe_fire_back_combo(&s);
    CHECK(commands_run == 0);  // just pressed

    s.back_combo_pressed_at_ms -= BACK_COMBO_HOLD_MS + 1;
    maybe_fire_back_combo(&s);
    CHECK(commands_run == 1);
    CHECK(strcmp(last_command, "input keyevent 4") == 0);
    maybe_fire_back_combo(&s);
    CHECK(commands_run == 1);  // once per hold

    // Letting go of one button and pressing it again starts a new hold.
    key(&s, BTN_TL, 0);
    key(&s, BTN_TL, 1);
    s.back_combo_pressed_at_ms -= BACK_COMBO_HOLD_MS + 1;
    maybe_fire_back_combo(&s);
    CHECK(commands_run == 2);
}

static void back_combo_stays_quiet_when_off_or_released_early(void) {
    struct mirror_state s;
    fresh_state(&s);
    commands_run = 0;

    // Off: held buttons arm nothing, and turning it on mid-hold does not fire.
    key(&s, BTN_SELECT, 1);
    key(&s, BTN_TL, 1);
    struct config next = {.select_l1_back = 1, .generation = 1};
    apply_config(&s, &next);
    CHECK(s.select_l1_back == 1);
    maybe_fire_back_combo(&s);
    CHECK(commands_run == 0);

    key(&s, BTN_TL, 0);
    key(&s, BTN_TL, 1);
    key(&s, BTN_TL, 0);
    maybe_fire_back_combo(&s);
    CHECK(commands_run == 0);
    CHECK(s.back_combo_pressed_at_ms == 0);
}

static void holding_all_three_shortcut_keys_does_nothing(void) {
    const unsigned short orders[][3] = {
        {BTN_SELECT, BTN_TL, BTN_TR},
        {BTN_SELECT, BTN_TR, BTN_TL},
        {BTN_TL, BTN_TR, BTN_SELECT},
    };
    for (int i = 0; i < 3; i++) {
        struct mirror_state s;
        fresh_state(&s);
        s.select_l1_back = 1;
        s.select_r1_home = 1;
        commands_run = 0;

        for (int k = 0; k < 3; k++) key(&s, orders[i][k], 1);
        CHECK(s.back_combo_pressed_at_ms == 0);
        CHECK(s.home_combo_pressed_at_ms == 0);
        maybe_fire_home_combo(&s);
        maybe_fire_back_combo(&s);
        CHECK(commands_run == 0);

        // Letting one go arms nothing: the holds need a fresh press.
        key(&s, orders[i][2], 0);
        CHECK(s.back_combo_pressed_at_ms == 0);
        CHECK(s.home_combo_pressed_at_ms == 0);
    }
}

static void changing_a_setting_or_capturing_drops_a_hold(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.select_l1_back = 1;
    commands_run = 0;

    key(&s, BTN_SELECT, 1);
    key(&s, BTN_TL, 1);
    s.back_combo_pressed_at_ms -= BACK_COMBO_HOLD_MS + 1;
    struct config off = {.generation = 1};
    apply_config(&s, &off);
    struct config on = {.select_l1_back = 1, .generation = 2};
    apply_config(&s, &on);
    maybe_fire_back_combo(&s);
    CHECK(commands_run == 0);

    key(&s, BTN_TL, 0);
    key(&s, BTN_TL, 1);
    CHECK(s.back_combo_pressed_at_ms != 0);
    key(&s, BTN_TR, 1);
    key(&s, BTN_THUMBL, 1);
    key(&s, BTN_THUMBR, 1);
    reset_combos(&s);
    CHECK(s.back_combo_pressed_at_ms == 0);
    CHECK(!s.select_pressed && !s.thumbl_pressed && !s.thumbr_pressed);
    CHECK(!s.tl_pressed && !s.tr_pressed);
}

static void a_pending_hold_wakes_the_loop_quickly(void) {
    const unsigned short buttons[] = {BTN_TL, BTN_TR};
    for (int i = 0; i < 2; i++) {
        struct mirror_state s;
        fresh_state(&s);
        s.select_l1_back = 1;
        s.select_r1_home = 1;
        CHECK(compute_loop_timeout(&s) == 1000);
        key(&s, BTN_SELECT, 1);
        key(&s, buttons[i], 1);
        CHECK(compute_loop_timeout(&s) == 50);
        key(&s, buttons[i], 0);
        CHECK(compute_loop_timeout(&s) == 1000);
    }
}

static void hold_times_are_as_documented(void) {
    CHECK(BACK_COMBO_HOLD_MS == 1000);
    CHECK(MOUSE_TOGGLE_HOLD_MS == 1000);
    CHECK(HOME_COMBO_HOLD_MS == 1000);
}

static void home_combo_never_fires_without_an_armed_hold(void) {
    struct mirror_state s;
    fresh_state(&s);
    commands_run = 0;

    // Both held while the combo is OFF: tracked, but no timer armed.
    key(&s, BTN_SELECT, 1);
    key(&s, BTN_TR, 1);
    struct config next = {.select_r1_home = 1, .generation = 1};
    apply_config(&s, &next);
    maybe_fire_home_combo(&s);
    CHECK(commands_run == 0);
}

static void home_combo_released_early_does_nothing(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.select_r1_home = 1;
    commands_run = 0;
    key(&s, BTN_SELECT, 1);
    key(&s, BTN_TR, 1);
    s.home_combo_pressed_at_ms -= HOME_COMBO_HOLD_MS / 2;
    maybe_fire_home_combo(&s);
    key(&s, BTN_TR, 0);
    s.home_combo_pressed_at_ms -= HOME_COMBO_HOLD_MS;
    maybe_fire_home_combo(&s);
    CHECK(commands_run == 0);
}

static void select_r1_does_not_go_home_while_monitoring(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.select_r1_home = 1;
    commands_run = 0;
    monitor_begin(&s.capture, now_ms());
    key(&s, BTN_SELECT, 1);
    key(&s, BTN_TR, 1);
    s.home_combo_pressed_at_ms -= HOME_COMBO_HOLD_MS + 1;
    maybe_fire_home_combo(&s);
    CHECK(commands_run == 0);
    CHECK(compute_loop_timeout(&s) == 1000);  // spent, so nothing is left to wait for

    // The same hold does not go Home once Test closes; a fresh one does.
    monitor_end(&s.capture);
    maybe_fire_home_combo(&s);
    CHECK(commands_run == 0);
    key(&s, BTN_TR, 0);
    key(&s, BTN_TR, 1);
    s.home_combo_pressed_at_ms -= HOME_COMBO_HOLD_MS + 1;
    maybe_fire_home_combo(&s);
    CHECK(commands_run == 1);
}

// Select mapped to Home and Start to Back, as the app writes them for the built-in pad.
static void mapped_home_and_back_are_held_back_only_while_monitoring(void) {
    struct mirror_state s;
    fresh_state(&s);
    const struct binding rows[] = {{BIND_KEY, BTN_SELECT, 0, BIND_KEY, KEY_HOME, 0},
                                   {BIND_KEY, BTN_START, 0, BIND_KEY, KEY_BACK, 0}};
    mapping_load(&s.mapping, rows, 2);
    const unsigned short from[] = {BTN_SELECT, BTN_START};
    const unsigned short to[] = {KEY_HOME, KEY_BACK};
    struct input_event out[8];
    for (int i = 0; i < 2; i++) {
        struct input_event down = {.type = EV_KEY, .code = from[i], .value = 1};
        struct input_event up = {.type = EV_KEY, .code = from[i], .value = 0};

        CHECK(forward_event(&s, &down) == 0);
        CHECK(last_written(out, read_target(out, 8), to[i]) == 1);
        // Monitoring starts while it is held: the release still reaches the target.
        monitor_begin(&s.capture, now_ms());
        CHECK(forward_event(&s, &up) == 0);
        CHECK(last_written(out, read_target(out, 8), to[i]) == 0);
        CHECK(!s.key_down[to[i]]);

        // A press made while monitoring never reaches it.
        CHECK(forward_event(&s, &down) == 0);
        CHECK(read_target(out, 8) == 0 && !s.key_down[to[i]]);
        monitor_end(&s.capture);
        CHECK(forward_event(&s, &up) == 0);
        CHECK(last_written(out, read_target(out, 8), to[i]) != 1);
        CHECK(forward_event(&s, &down) == 0);
        CHECK(last_written(out, read_target(out, 8), to[i]) == 1);
        CHECK(forward_event(&s, &up) == 0);
        read_target(out, 8);
    }

    // A controller's own Home, mapped to nothing, is not held back.
    monitor_begin(&s.capture, now_ms());
    struct input_event own = {.type = EV_KEY, .code = BTN_MODE, .value = 1};
    CHECK(forward_event(&s, &own) == 0);
    CHECK(last_written(out, read_target(out, 8), BTN_MODE) == 1);
}

// Every code Android may read as Home or Back, and only their presses and repeats.
static void only_home_and_back_presses_are_withheld(void) {
    struct capture c;
    memset(&c, 0, sizeof(c));
    const unsigned short codes[] = {KEY_HOME, KEY_HOMEPAGE, BTN_MODE, KEY_BACK};
    for (size_t i = 0; i < sizeof(codes) / sizeof(codes[0]); i++) {
        struct input_event ev = {.type = EV_KEY, .code = codes[i], .value = 1};
        c.monitoring = 0;
        CHECK(!monitor_withholds(&c, &ev));
        c.monitoring = 1;
        CHECK(monitor_withholds(&c, &ev));
        ev.value = 2;
        CHECK(monitor_withholds(&c, &ev));
        ev.value = 0;
        CHECK(!monitor_withholds(&c, &ev));
    }
    struct input_event other = {.type = EV_KEY, .code = BTN_SOUTH, .value = 1};
    CHECK(!monitor_withholds(&c, &other));
}

// L2 and D-pad up both mapped to Home: an axis source is withheld like a button.
static void a_trigger_and_the_dpad_mapped_to_home_are_withheld(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.pad.axes[ABS_Z] = (struct axis_range){1, 0, 255, 0};
    s.pad.axes[ABS_HAT0Y] = (struct axis_range){1, -1, 1, 0};
    const struct binding rows[] = {{BIND_HALF, ABS_Z, 1, BIND_KEY, KEY_HOME, 0},
                                   {BIND_HALF, ABS_HAT0Y, -1, BIND_KEY, KEY_HOME, 0}};
    mapping_load(&s.mapping, rows, 2);
    const unsigned short codes[] = {ABS_Z, ABS_HAT0Y};
    const int pulled[] = {255, -1};
    struct input_event out[8];
    for (int i = 0; i < 2; i++) {
        struct input_event down = {.type = EV_ABS, .code = codes[i], .value = pulled[i]};
        struct input_event up = {.type = EV_ABS, .code = codes[i], .value = 0};
        monitor_begin(&s.capture, now_ms());
        CHECK(forward_event(&s, &down) == 0);
        CHECK(last_written(out, read_target(out, 8), KEY_HOME) != 1);
        CHECK(forward_event(&s, &up) == 0);
        read_target(out, 8);
        monitor_end(&s.capture);
        CHECK(forward_event(&s, &down) == 0);
        CHECK(last_written(out, read_target(out, 8), KEY_HOME) == 1);
        CHECK(forward_event(&s, &up) == 0);
        CHECK(last_written(out, read_target(out, 8), KEY_HOME) == 0);
    }
}

static void two_controls_on_home_release_it_once(void) {
    struct mirror_state s;
    fresh_state(&s);
    const struct binding rows[] = {{BIND_KEY, BTN_SELECT, 0, BIND_KEY, KEY_HOME, 0},
                                   {BIND_KEY, BTN_START, 0, BIND_KEY, KEY_HOME, 0}};
    mapping_load(&s.mapping, rows, 2);
    struct input_event a = {.type = EV_KEY, .code = BTN_SELECT, .value = 1};
    struct input_event b = {.type = EV_KEY, .code = BTN_START, .value = 1};
    struct input_event out[8];

    // Both sent: the first release waits for the second.
    CHECK(forward_event(&s, &a) == 0 && forward_event(&s, &b) == 0);
    read_target(out, 8);
    a.value = 0;
    CHECK(forward_event(&s, &a) == 0);
    CHECK(read_target(out, 8) == 0);
    b.value = 0;
    CHECK(forward_event(&s, &b) == 0);
    CHECK(last_written(out, read_target(out, 8), KEY_HOME) == 0);

    // One withheld and still held: it is not holding Home, so the other's release goes out.
    monitor_begin(&s.capture, now_ms());
    a.value = 1;
    CHECK(forward_event(&s, &a) == 0);
    CHECK(read_target(out, 8) == 0);
    monitor_end(&s.capture);
    b.value = 1;
    CHECK(forward_event(&s, &b) == 0);
    CHECK(last_written(out, read_target(out, 8), KEY_HOME) == 1);
    b.value = 0;
    CHECK(forward_event(&s, &b) == 0);
    CHECK(last_written(out, read_target(out, 8), KEY_HOME) == 0);
    CHECK(!s.key_down[KEY_HOME]);
}

static void a_capture_does_not_leave_combo_keys_held(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.select_r1_home = 1;
    commands_run = 0;

    key(&s, BTN_SELECT, 1);
    // The capture step opens: the app's handler resets the combos (its release is never seen).
    reset_combos(&s);
    // Later, R1 alone, held well past the threshold.
    key(&s, BTN_TR, 1);
    s.home_combo_pressed_at_ms = now_ms() - HOME_COMBO_HOLD_MS - 1;
    maybe_fire_home_combo(&s);
    CHECK(commands_run == 0);
}

static void mouse_entry_releases_axes_to_the_targets_rest(void) {
    struct mirror_state s;
    fresh_state(&s);
    // The target's ABS_Z rests at 0 (a trigger); the mapping last drove it to 900.
    s.target_axes[ABS_Z] = (struct axis_range){.present = 1, .minimum = 0, .maximum = 1023, .rest = 0};
    s.abs_last[ABS_Z] = 900;
    // A source axis the target lacks must not be "released" onto the target.
    s.pad.neutral[ABS_RX] = 128;
    s.abs_last[ABS_RX] = 200;

    release_target_holds(&s);

    struct input_event out[8];
    int n = read_target(out, 8);
    CHECK(n == 2);
    CHECK(out[0].type == EV_ABS && out[0].code == ABS_Z && out[0].value == 0);
    CHECK(out[1].type == EV_SYN);
    CHECK(s.abs_last[ABS_Z] == 0);
}

static struct binding trigger_to_button(void) {
    return (struct binding){.source_kind = BIND_HALF, .source_code = ABS_Z, .source_dir = 1,
                            .target_kind = BIND_KEY, .target_code = BTN_TR, .target_dir = 0};
}

static void a_reload_with_the_same_table_keeps_a_held_trigger(void) {
    struct mirror_state s;
    fresh_state(&s);
    struct binding b = trigger_to_button();
    mapping_load(&s.mapping, &b, 1);
    s.mapping.pressed[0] = 1;  // the trigger is holding the button down

    struct config next = {.home_as_back = 1, .generation = 2, .binding_count = 1};
    next.bindings[0] = b;
    apply_config(&s, &next);

    CHECK(s.mapping.pressed[0] == 1);
    struct input_event out[4];
    CHECK(read_target(out, 4) == 0);
}

static void a_new_table_releases_what_the_old_one_held(void) {
    struct mirror_state s;
    fresh_state(&s);
    struct binding b = trigger_to_button();
    mapping_load(&s.mapping, &b, 1);
    s.mapping.pressed[0] = 1;
    s.key_down[BTN_TR] = 1;

    struct config next = {.generation = 2, .binding_count = 0};
    apply_config(&s, &next);

    struct input_event out[4];
    int n = read_target(out, 4);
    CHECK(n == 2);
    CHECK(out[0].type == EV_KEY && out[0].code == BTN_TR && out[0].value == 0);
    CHECK(s.key_down[BTN_TR] == 0);
    CHECK(s.mapping.count == 0);
}

static void the_pointer_tracks_sticks_while_it_is_down(void) {
    struct mouse_state m;
    mouse_init(&m);
    m.right_y = (struct axis){.code = ABS_RY, .present = 1, .center = 0, .half_range = 32767, .raw = 0};

    struct input_event ev = {.type = EV_ABS, .code = ABS_RY, .value = 30000};
    mouse_observe(&m, &ev);  // deflected while mouse mode is off
    CHECK(m.right_y.raw == 30000);
    ev.value = 0;
    mouse_observe(&m, &ev);  // and back to centre, still off

    m.mode = 1;
    m.cursor_nudge_until_ms = 0;
    CHECK(m.right_y.raw == 0);
    CHECK(!mouse_wants_frames(&m, now_ms()));  // at rest: the loop may idle

    ev.value = 30000;
    mouse_observe(&m, &ev);
    CHECK(mouse_wants_frames(&m, now_ms()));

    int fds[2];
    CHECK(pipe(fds) == 0);
    fcntl(fds[0], F_SETFL, O_NONBLOCK);
    m.uinput_fd = fds[1];
    m.last_frame_ms = 0;
    m.right_y.present = 1;
    m.right_y.raw = 30000;
    m.left_x = (struct axis){.code = ABS_X, .present = 1, .center = 0, .half_range = 32767, .raw = 30000};
    for (int i = 0; i < 4; i++) {
        m.last_frame_ms = 0;
        mouse_emit_frame(&m);
    }
    struct input_event out[32];
    ssize_t got = read(fds[0], out, sizeof(out));
    int n = got <= 0 ? 0 : (int)(got / (ssize_t)sizeof(*out));
    int saw_motion = 0;
    for (int i = 0; i < n; i++) {
        if (out[i].type == EV_REL && (out[i].code == REL_X || out[i].code == REL_WHEEL) && out[i].value != 0) {
            saw_motion = 1;
        }
    }
    CHECK(saw_motion);
    close(fds[0]);
    close(fds[1]);
}

static void write_file_text(const char *path, const char *text);

static void exit_removes_only_its_own_files(void) {
    char dir[] = "/tmp/daemon_test.XXXXXX";
    if (mkdtemp(dir) == NULL) {
        perror("mkdtemp");
        exit(2);
    }
    char pid_path[64];
    char beat_path[64];
    snprintf(pid_path, sizeof(pid_path), "%s/pid", dir);
    snprintf(beat_path, sizeof(beat_path), "%s/beat", dir);

    write_pid_file(pid_path);
    CHECK(pid_file_is_ours(pid_path));
    FILE *f = fopen(pid_path, "w");
    fprintf(f, "%ld\n", (long)getpid() + 1);  // a replacement daemon wrote its own
    fclose(f);
    CHECK(!pid_file_is_ours(pid_path));

    int fd = open(beat_path, O_WRONLY | O_CREAT, 0644);
    CHECK(same_file(fd, beat_path));
    unlink(beat_path);
    int replacement = open(beat_path, O_WRONLY | O_CREAT, 0644);  // same path, new file
    CHECK(!same_file(fd, beat_path));

    close(fd);
    close(replacement);
    unlink(beat_path);
    unlink(pid_path);
    rmdir(dir);

    char again[] = "/tmp/daemon_test.XXXXXX";
    CHECK(mkdtemp(again) != NULL);
    snprintf(pid_path, sizeof(pid_path), "%s/pid", again);
    snprintf(beat_path, sizeof(beat_path), "%s/beat", again);
    write_pid_file(pid_path);
    int beat = open(beat_path, O_WRONLY | O_CREAT, 0644);
    CHECK(beat >= 0);
    struct mirror_state s;
    memset(&s, 0, sizeof(s));
    s.heartbeat_file_path = beat_path;
    s.heartbeat_fd = beat;
    remove_own_files(&s, pid_path);
    CHECK(access(pid_path, F_OK) != 0);
    CHECK(access(beat_path, F_OK) != 0);
    close(beat);

    // A replacement daemon owns both paths by now: neither is this one's to remove.
    write_file_text(pid_path, "1\n");
    beat = open(beat_path, O_WRONLY | O_CREAT, 0644);
    CHECK(unlink(beat_path) == 0);
    write_file_text(beat_path, "replacement");
    s.heartbeat_fd = beat;
    remove_own_files(&s, pid_path);
    CHECK(access(pid_path, F_OK) == 0);
    CHECK(access(beat_path, F_OK) == 0);
    close(beat);
    unlink(pid_path);
    unlink(beat_path);
    rmdir(again);
}

static void heal_restores_only_evdev_nodes(void) {
    CHECK(is_restorable_input_node("/dev/input/event12", 13));
    CHECK(!is_restorable_input_node("/dev/input/event12", 1));
    CHECK(!is_restorable_input_node("/dev/mem", 13));
    CHECK(!is_restorable_input_node("/dev/input/event", 13));
    CHECK(!is_restorable_input_node("/dev/input/event1/../../x", 13));
    CHECK(is_evdev_event_node("/dev/input/event3", 13));
    CHECK(!is_evdev_event_node("/dev/input/mice", 13));
    CHECK(!is_evdev_event_node("/dev/input/event3", 1));

    const char *path = "/dev/input/event9198";
    CHECK(make_input_node(path, 198) == 0);
    struct hidden_node node;
    memset(&node, 0, sizeof(node));
    snprintf(node.path, sizeof(node.path), "%s", path);
    node.rdev = makedev(13, 198);
    node.mode = 0660;
    node.active = 1;
    CHECK(unlink(path) == 0);
    restore_test_assume_device_present = 1;
    restore_hidden_nodes(&node, 1);
    restore_test_assume_device_present = 0;
    CHECK(access(path, F_OK) == 0);
    struct stat st;
    CHECK(stat(path, &st) == 0);
    CHECK(S_ISCHR(st.st_mode) && st.st_rdev == makedev(13, 198));
    CHECK((st.st_mode & 0777) == 0660 && st.st_uid == 0 && st.st_gid == 0);

    // The recorded owner and mode, not a default.
    node.mode = 0640;
    node.uid = 1000;
    node.gid = 1005;
    node.active = 1;
    CHECK(unlink(path) == 0);
    restore_test_assume_device_present = 1;
    restore_hidden_nodes(&node, 1);
    CHECK(stat(path, &st) == 0);
    CHECK((st.st_mode & 0777) == 0640 && st.st_uid == 1000 && st.st_gid == 1005);
    CHECK(node.active == 0);

    // A record from before they were written: root:input 0660, never world-writable.
    node.mode = 0;
    node.uid = 0;
    node.gid = 0;
    node.active = 1;
    CHECK(unlink(path) == 0);
    restore_hidden_nodes(&node, 1);
    restore_test_assume_device_present = 0;
    CHECK(stat(path, &st) == 0);
    CHECK((st.st_mode & 0777) == 0660 && st.st_uid == 0 && st.st_gid == 1004);
    unlink(path);
}

// A pad read from its raw HID node reports the vendor's ranges. Copied raw into the internal pad,
// full deflection landed under 1% of its travel: buttons worked, sticks and triggers looked dead.
static void unbound_axes_are_rescaled_to_the_target(void) {
    struct axis_range src[ABS_CNT];
    struct axis_range tgt[ABS_CNT];
    memset(src, 0, sizeof(src));
    memset(tgt, 0, sizeof(tgt));
    src[ABS_X] = (struct axis_range){1, 0, 255, 128};
    tgt[ABS_X] = (struct axis_range){1, -32768, 32767, 0};
    src[ABS_GAS] = (struct axis_range){1, 0, 255, 0};
    tgt[ABS_GAS] = (struct axis_range){1, 0, 1023, 0};
    src[ABS_HAT0X] = (struct axis_range){1, -1, 1, 0};
    tgt[ABS_HAT0X] = (struct axis_range){1, -1, 1, 0};
    src[ABS_Y] = (struct axis_range){1, -32768, 32767, 0};
    tgt[ABS_Y] = (struct axis_range){1, -32768, 32767, 0};

    struct mapping_table table;
    memset(&table, 0, sizeof(table));
    mapping_load(&table, NULL, 0);
    struct input_event in;
    struct input_event out[MAX_MAPPED_EVENTS];
    int bound = 0;
    memset(&in, 0, sizeof(in));
    in.type = EV_ABS;

#define APPLY(code_, value_) \
    (in.code = (code_), in.value = (value_), \
     mapping_apply(&table, src, tgt, &in, out, MAX_MAPPED_EVENTS, &bound))

    CHECK(APPLY(ABS_X, 255) == 1 && out[0].code == ABS_X && out[0].value == 32767);
    CHECK(APPLY(ABS_X, 0) == 1 && out[0].value == -32768);
    APPLY(ABS_X, 128);
    CHECK(out[0].value > -300 && out[0].value < 300);
    CHECK(APPLY(ABS_GAS, 255) == 1 && out[0].value == 1023);
    CHECK(APPLY(ABS_GAS, 0) == 1 && out[0].value == 0);
    // Equal ranges are an exact identity: the firmware's republished twin behaves as before.
    for (int v = -1; v <= 1; v++) {
        APPLY(ABS_HAT0X, v);
        CHECK(out[0].value == v);
    }
    APPLY(ABS_Y, 12345);
    CHECK(out[0].value == 12345);
    // An axis neither side declares has nothing to scale against and goes through raw.
    CHECK(APPLY(ABS_RX, 77) == 1 && out[0].value == 77);

    // A loaded table that does not name the axis must not change that.
    struct binding swap = {BIND_KEY, BTN_SOUTH, 0, BIND_KEY, BTN_EAST, 0};
    mapping_load(&table, &swap, 1);
    CHECK(APPLY(ABS_X, 255) == 1 && out[0].value == 32767 && bound == 0);
#undef APPLY
}

// An xpad or a DualShock read from its own node uses the kernel layout (right stick RX/RY, triggers
// Z/RZ); the built-in pad uses the HID one (right stick Z/RZ, triggers BRAKE/GAS). Copied code for
// code, the right stick went nowhere and the triggers drove the right stick.
static void a_kernel_layout_pad_is_bridged_to_a_hid_target(void) {
    struct axis_range src[ABS_CNT];
    struct axis_range tgt[ABS_CNT];
    memset(src, 0, sizeof(src));
    memset(tgt, 0, sizeof(tgt));
    src[ABS_X] = (struct axis_range){1, -32768, 32767, 0};
    src[ABS_RX] = (struct axis_range){1, -32768, 32767, 0};
    src[ABS_RY] = (struct axis_range){1, -32768, 32767, 0};
    src[ABS_Z] = (struct axis_range){1, 0, 255, 0};
    src[ABS_RZ] = (struct axis_range){1, 0, 255, 0};
    tgt[ABS_X] = (struct axis_range){1, -32767, 32767, 0};
    tgt[ABS_Z] = (struct axis_range){1, -32767, 32767, 0};
    tgt[ABS_RZ] = (struct axis_range){1, -32767, 32767, 0};
    tgt[ABS_BRAKE] = (struct axis_range){1, 0, 32767, 0};
    tgt[ABS_GAS] = (struct axis_range){1, 0, 32767, 0};

    struct mapping_table table;
    memset(&table, 0, sizeof(table));
    struct input_event in;
    struct input_event out[MAX_MAPPED_EVENTS];
    int bound = 0;
    memset(&in, 0, sizeof(in));
    in.type = EV_ABS;
#define APPLY(code_, value_) \
    (in.code = (code_), in.value = (value_), \
     mapping_apply(&table, src, tgt, &in, out, MAX_MAPPED_EVENTS, &bound))

    CHECK(APPLY(ABS_RX, 32767) == 1 && out[0].code == ABS_Z && out[0].value == 32767);
    CHECK(APPLY(ABS_RY, -32768) == 1 && out[0].code == ABS_RZ && out[0].value == -32767);
    CHECK(APPLY(ABS_Z, 255) == 1 && out[0].code == ABS_BRAKE && out[0].value == 32767);
    CHECK(APPLY(ABS_RZ, 255) == 1 && out[0].code == ABS_GAS && out[0].value == 32767);
    CHECK(APPLY(ABS_X, 1000) == 1 && out[0].code == ABS_X);

    // The other way round: a HID pad into a kernel-layout target.
    CHECK(mapping_unbound_axis_route(tgt, src, ABS_Z) == ABS_RX);
    CHECK(mapping_unbound_axis_route(tgt, src, ABS_GAS) == ABS_RZ);
    // Same layout on both sides: identity, which is the republished twin's case.
    CHECK(mapping_unbound_axis_route(tgt, tgt, ABS_Z) == ABS_Z);
    CHECK(mapping_unbound_axis_route(src, src, ABS_RX) == ABS_RX);
    // A trigger with no home on the target is dropped, never landed on the right stick.
    tgt[ABS_BRAKE].present = 0;
    CHECK(APPLY(ABS_Z, 255) == 0);
#undef APPLY
}

// A HID pad that has not sent a report yet reads 0 on every axis: the far end of a 0..255 stick.
static void a_stick_sampled_at_its_limit_rests_in_the_middle(void) {
    struct axis_range hid[ABS_CNT];
    memset(hid, 0, sizeof(hid));
    hid[ABS_X] = (struct axis_range){1, 0, 255, 0};
    hid[ABS_Y] = (struct axis_range){1, 0, 255, 128};
    hid[ABS_Z] = (struct axis_range){1, 0, 255, 0};     // right stick on a HID pad
    hid[ABS_RZ] = (struct axis_range){1, 0, 255, 0};
    hid[ABS_GAS] = (struct axis_range){1, 0, 255, 0};   // trigger: its minimum IS its rest
    settle_stick_rests(hid);
    CHECK(hid[ABS_X].rest == 127);
    CHECK(hid[ABS_Y].rest == 128);
    CHECK(hid[ABS_Z].rest == 127 && hid[ABS_RZ].rest == 127);
    CHECK(hid[ABS_GAS].rest == 0);

    struct axis_range xpad[ABS_CNT];
    memset(xpad, 0, sizeof(xpad));
    xpad[ABS_RX] = (struct axis_range){1, -32768, 32767, -32768};
    xpad[ABS_RY] = (struct axis_range){1, -32768, 32767, 0};
    xpad[ABS_Z] = (struct axis_range){1, 0, 255, 0};    // trigger on a kernel-layout pad
    settle_stick_rests(xpad);
    CHECK(xpad[ABS_RX].rest == 0);
    CHECK(xpad[ABS_Z].rest == 0);
}

static char monitor_path[64];
static void monitored_state(struct mirror_state *s) {
    fresh_state(s);
    strcpy(monitor_path, "/tmp/monitor_test_XXXXXX");
    int fd = mkstemp(monitor_path);
    close(fd);
    s->capture.log_path = monitor_path;
    s->capture.first_axis = -1;
}

static void read_monitor(char *out, size_t size) {
    capture_flush();
    memset(out, 0, size);
    int fd = open(monitor_path, O_RDONLY);
    if (fd >= 0) {
        (void)!read(fd, out, size - 1);
        close(fd);
    }
}

static void forward(struct mirror_state *s, unsigned short type, unsigned short code, int value) {
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = type;
    ev.code = code;
    ev.value = value;
    forward_event(s, &ev);
}

static void monitor_echoes_forwarded_events(void) {
    struct mirror_state s;
    monitored_state(&s);
    char log[512];

    forward(&s, EV_KEY, BTN_SOUTH, 1);
    read_monitor(log, sizeof(log));
    CHECK(log[0] == '\0');  // off: nothing echoed

    monitor_begin(&s.capture, now_ms());
    forward(&s, EV_KEY, BTN_EAST, 1);
    forward(&s, EV_SYN, SYN_REPORT, 0);
    forward(&s, EV_ABS, ABS_X, 42);
    read_monitor(log, sizeof(log));
    CHECK(strcmp(log, "out 1 305 1\nout 3 0 42\n") == 0);  // SYN is not echoed

    struct input_event sent[8];
    CHECK(read_target(sent, 8) == 4);  // forwarding went on as normal

    monitor_end(&s.capture);
    forward(&s, EV_KEY, BTN_EAST, 0);
    read_monitor(log, sizeof(log));
    CHECK(strcmp(log, "out 1 305 1\nout 3 0 42\n") == 0);
    unlink(monitor_path);
}

// Test and the setup screen light from this log, so a press kept from the target must still be in it.
static void a_withheld_press_is_still_reported(void) {
    struct mirror_state s;
    monitored_state(&s);
    const struct binding row = {BIND_KEY, BTN_SELECT, 0, BIND_KEY, KEY_HOME, 0};
    mapping_load(&s.mapping, &row, 1);
    monitor_begin(&s.capture, now_ms());
    forward(&s, EV_KEY, BTN_SELECT, 1);
    char log[128];
    read_monitor(log, sizeof(log));
    CHECK(strcmp(log, "out 1 102 1\n") == 0);
    struct input_event sent[4];
    CHECK(read_target(sent, 4) == 0);
    unlink(monitor_path);
}

static void monitor_reports_where_each_axis_rests(void) {
    struct mirror_state s;
    monitored_state(&s);
    struct axis_range axes[ABS_CNT] = {0};
    int neutral[ABS_CNT] = {0};
    axes[ABS_X].present = 1;
    neutral[ABS_X] = 127;
    char log[256];

    monitor_rest(&s.capture, axes, neutral);
    read_monitor(log, sizeof(log));
    CHECK(log[0] == '\0');

    monitor_begin(&s.capture, now_ms());
    monitor_rest(&s.capture, axes, neutral);
    read_monitor(log, sizeof(log));
    CHECK(strcmp(log, "rest 0 127\n") == 0);

    unlink(monitor_path);
}

static void monitor_writes_source_events_before_mapping(void) {
    struct mirror_state s;
    monitored_state(&s);
    char log[512];
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = EV_KEY;
    ev.code = BTN_SOUTH;
    ev.value = 1;

    monitor_source(&s.capture, &ev);
    read_monitor(log, sizeof(log));
    CHECK(log[0] == '\0');  // off: nothing written

    monitor_begin(&s.capture, now_ms());
    monitor_source(&s.capture, &ev);
    ev.type = EV_SYN;
    ev.code = SYN_REPORT;
    ev.value = 0;
    monitor_source(&s.capture, &ev);
    ev.type = EV_ABS;
    ev.code = ABS_HAT0Y;
    ev.value = -1;
    monitor_source(&s.capture, &ev);
    read_monitor(log, sizeof(log));
    CHECK(strcmp(log, "in 1 304 1\nin 3 17 -1\n") == 0);  // SYN is not written

    // A capture step closes monitoring, so the step's presses are never also navigation.
    capture_begin(&s.capture, CAPTURE_BUTTON, now_ms());
    monitor_source(&s.capture, &ev);
    read_monitor(log, sizeof(log));
    CHECK(strcmp(log, "in 1 304 1\nin 3 17 -1\n") == 0);
    unlink(monitor_path);
}

static void press_capture_reports_down_and_up(void) {
    struct mirror_state s;
    monitored_state(&s);
    struct axis_range axes[ABS_CNT];
    int neutral[ABS_CNT];
    memset(axes, 0, sizeof(axes));
    memset(neutral, 0, sizeof(neutral));
    axes[ABS_X].present = 1;
    axes[ABS_X].minimum = -100;
    axes[ABS_X].maximum = 100;
    char log[512];
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));

    capture_begin(&s.capture, CAPTURE_PRESS, now_ms());
    ev.type = EV_KEY;
    ev.code = BTN_THUMBL;
    ev.value = 1;
    CHECK(capture_feed(&s.capture, &ev, axes, neutral, now_ms()) == 1);  // swallowed
    ev.value = 2;
    capture_feed(&s.capture, &ev, axes, neutral, now_ms());  // a repeat is not a press
    ev.value = 0;
    capture_feed(&s.capture, &ev, axes, neutral, now_ms());
    ev.type = EV_ABS;
    ev.code = ABS_X;
    ev.value = 60;  // under 35% of the travel: a click's wobble
    capture_feed(&s.capture, &ev, axes, neutral, now_ms());
    ev.value = 80;
    capture_feed(&s.capture, &ev, axes, neutral, now_ms());
    // Renewing keeps what is held, so the axis still reports letting go.
    capture_begin(&s.capture, CAPTURE_PRESS, now_ms());
    ev.value = 55;  // still over the 25% release share
    capture_feed(&s.capture, &ev, axes, neutral, now_ms());
    ev.value = 10;
    capture_feed(&s.capture, &ev, axes, neutral, now_ms());
    ev.value = -90;
    capture_feed(&s.capture, &ev, axes, neutral, now_ms());
    read_monitor(log, sizeof(log));
    CHECK(strcmp(log, "down button 317\nup button 317\ndown axis 0 1\nup axis 0 1\ndown axis 0 -1\n") == 0);

    char payload[CONTROL_LINE_MAX];
    CHECK(parse_control_line("capture press", payload, sizeof(payload)) == CONTROL_CAPTURE_PRESS);
    unlink(monitor_path);
}

static long size_of(const char *path) {
    struct stat st;
    return stat(path, &st) == 0 ? (long)st.st_size : -1;
}

static void results_are_held_back_until_the_flush(void) {
    struct mirror_state s;
    monitored_state(&s);
    monitor_begin(&s.capture, now_ms());
    forward(&s, EV_KEY, BTN_EAST, 1);
    forward(&s, EV_KEY, BTN_EAST, 0);
    CHECK(size_of(monitor_path) == 0);
    struct input_event sent[4];
    CHECK(read_target(sent, 4) == 2);  // the game did not wait for the log
    capture_flush();
    long flushed = size_of(monitor_path);
    CHECK(flushed > 0);
    capture_flush();
    CHECK(size_of(monitor_path) == flushed);  // once

    // An existing log keeps its mode: only a new one has it set.
    CHECK(chmod(monitor_path, 0600) == 0);
    forward(&s, EV_KEY, BTN_EAST, 1);
    char log[128];
    read_monitor(log, sizeof(log));
    CHECK(strcmp(log, "out 1 305 1\nout 1 305 0\nout 1 305 1\n") == 0);
    struct stat st;
    CHECK(stat(monitor_path, &st) == 0 && (st.st_mode & 0777) == 0600);

    // The app clears the log by deleting it. The next results start a new one, which it can read.
    CHECK(unlink(monitor_path) == 0);
    mode_t mask = umask(077);
    forward(&s, EV_KEY, BTN_EAST, 0);
    read_monitor(log, sizeof(log));
    umask(mask);
    CHECK(strcmp(log, "out 1 305 0\n") == 0);
    CHECK(stat(monitor_path, &st) == 0 && (st.st_mode & 0777) == 0644);
    unlink(monitor_path);
}

static void results_past_the_buffer_keep_their_order(void) {
    struct mirror_state s;
    monitored_state(&s);
    monitor_begin(&s.capture, now_ms());
    const int lines = 2000;  // several buffers' worth
    for (int i = 0; i < lines; i++) {
        struct input_event ev = {.type = EV_ABS, .code = ABS_X, .value = i};
        monitor_source(&s.capture, &ev);
    }
    CHECK(size_of(monitor_path) > 0);
    capture_flush();
    FILE *log = fopen(monitor_path, "r");
    CHECK(log != NULL);
    int next = 0;
    int value = 0;
    while (log != NULL && fscanf(log, "in 3 0 %d\n", &value) == 1 && value == next) {
        next++;
    }
    CHECK(next == lines);
    if (log != NULL) fclose(log);
    unlink(monitor_path);
}

static void monitor_expires_and_yields_to_capture(void) {
    struct capture c;
    memset(&c, 0, sizeof(c));
    c.first_axis = -1;
    monitor_begin(&c, 1000);
    CHECK(!monitor_expired(&c, 1000 + 29999));
    CHECK(monitor_expired(&c, 1000 + 30000));
    capture_begin(&c, CAPTURE_BUTTON, 2000);
    CHECK(!c.monitoring);
}

static void control_parses_monitor_commands(void) {
    int fds[2];
    CHECK(pipe(fds) == 0);
    fcntl(fds[0], F_SETFL, O_NONBLOCK);
    struct control_event cmds[8];
    (void)!write(fds[1], "monitor on\n", 11);
    CHECK(drain_control(fds[0], cmds, 8) == 1);
    CHECK(cmds[0].command == CONTROL_MONITOR_ON);
    (void)!write(fds[1], "monitor off\n", 12);
    CHECK(drain_control(fds[0], cmds, 8) == 1);
    CHECK(cmds[0].command == CONTROL_MONITOR_OFF);
    close(fds[0]);
    close(fds[1]);
}

static void only_whole_commands_are_taken(void) {
    char payload[CONTROL_LINE_MAX];
    static const char *const longer[] = {"reloadxyz", "monitor once", "monitor offline", "capture buttons",
                                         "capture stick 2", "capture pressed", "capture offset", "rumbles 1"};
    for (size_t i = 0; i < sizeof(longer) / sizeof(longer[0]); i++) {
        CHECK(parse_control_line(longer[i], payload, sizeof(payload)) == CONTROL_NONE);
    }
    CHECK(parse_control_line(" reload \r\n", payload, sizeof(payload)) == CONTROL_RELOAD);
}

static void control_drains_every_queued_line(void) {
    int fds[2];
    CHECK(pipe(fds) == 0);
    fcntl(fds[0], F_SETFL, O_NONBLOCK);
    struct control_event cmds[8];
    (void)!write(fds[1], "reload\ncapture button\nmonitor on\n", 33);
    CHECK(drain_control(fds[0], cmds, 8) == 3);
    CHECK(cmds[0].command == CONTROL_RELOAD);
    CHECK(cmds[1].command == CONTROL_CAPTURE_BUTTON);
    CHECK(cmds[2].command == CONTROL_MONITOR_ON);
    for (int i = 0; i < 17; i++) {
        CHECK(write(fds[1], "reload\n", 7) == 7);
    }
    CHECK(drain_control(fds[0], cmds, 8) == 8);
    CHECK(drain_control(fds[0], cmds, 8) == 8);
    CHECK(drain_control(fds[0], cmds, 8) == 1);
    close(fds[0]);
    close(fds[1]);
}

static void config_refuses_an_oversized_file(void) {
    char path[] = "/tmp/daemon_cfg_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    // A valid document up front, so only the size check can refuse it.
    const char *head = "{\"generation\":5}";
    CHECK(write(fd, head, strlen(head)) == (ssize_t)strlen(head));
    char chunk[1024];
    memset(chunk, ' ', sizeof(chunk));
    for (int i = 0; i < CONFIG_MAX_BYTES / (int)sizeof(chunk); i++) {
        CHECK(write(fd, chunk, sizeof(chunk)) == (ssize_t)sizeof(chunk));
    }
    close(fd);
    struct config current = {.generation = 1};
    struct config out = current;
    CHECK(parse_config(path, &current, &out) != 0);
    unlink(path);
}

static void config_parses_a_valid_document(void) {
    char path[] = "/tmp/daemon_cfg_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    const char *json =
        "{\"generation\":7,\"home_as_back\":true,\"select_r1_home\":false,"
        "\"virtual_mouse\":1,\"bindings\":[[0,304,0,0,305,0],[1,0,1,1,1,-1]]}";
    CHECK(write(fd, json, strlen(json)) == (ssize_t)strlen(json));
    close(fd);
    struct config current = {0};
    struct config out = {0};
    CHECK(parse_config(path, &current, &out) == 0);
    CHECK(out.generation == 7);
    CHECK(out.home_as_back == 1);
    CHECK(out.select_r1_home == 0);
    CHECK(out.virtual_mouse == 1);
    CHECK(out.binding_count == 2);
    CHECK(out.bindings[0].source_code == 304 && out.bindings[0].target_code == 305);
    CHECK(out.bindings[1].source_dir == 1 && out.bindings[1].target_dir == -1);
    unlink(path);
}

static void config_drops_a_bad_binding_and_keeps_the_rest(void) {
    char path[] = "/tmp/daemon_cfg_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    const char *json =
        "{\"generation\":3,\"bindings\":[[9,1,0,0,1,0],[0,304,0,0,305,0]]}";
    CHECK(write(fd, json, strlen(json)) == (ssize_t)strlen(json));
    close(fd);
    struct config current = {0};
    struct config out = {0};
    CHECK(parse_config(path, &current, &out) == 0);
    CHECK(out.binding_count == 1);
    CHECK(out.bindings[0].source_code == 304);
    CHECK(out.bindings[0].target_code == 305);
    unlink(path);
}

static void config_drops_bindings_with_out_of_range_codes(void) {
    char path[] = "/tmp/daemon_cfg_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    char json[512];
    snprintf(json, sizeof(json),
             "{\"generation\":3,\"bindings\":[[0,%d,0,0,305,0],[0,304,0,0,%d,0],[1,%d,1,1,0,1],"
             "[1,0,1,2,%d,1],[0,-1,0,0,305,0],[0,304,0,1,-1,1],[0,%d,0,0,%d,0]]}",
             KEY_CNT, KEY_CNT, ABS_CNT, ABS_CNT, KEY_CNT - 1, KEY_CNT - 1);
    CHECK(write(fd, json, strlen(json)) == (ssize_t)strlen(json));
    close(fd);
    struct config current = {0};
    struct config out = {0};
    CHECK(parse_config(path, &current, &out) == 0);
    CHECK(out.binding_count == 1);
    CHECK(out.bindings[0].source_code == KEY_CNT - 1 && out.bindings[0].target_code == KEY_CNT - 1);
    unlink(path);
}

static void config_rejects_a_missing_or_junk_generation(void) {
    char path[] = "/tmp/daemon_cfg_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    const char *missing = "{\"home_as_back\":true}";
    CHECK(write(fd, missing, strlen(missing)) == (ssize_t)strlen(missing));
    close(fd);
    struct config current = {.generation = 4, .virtual_mouse = 1};
    struct config out = current;
    CHECK(parse_config(path, &current, &out) != 0);

    fd = open(path, O_WRONLY | O_TRUNC);
    CHECK(fd >= 0);
    const char *junk = "{\"generation\":7abc,\"virtual_mouse\":10}";
    CHECK(write(fd, junk, strlen(junk)) == (ssize_t)strlen(junk));
    close(fd);
    out = current;
    CHECK(parse_config(path, &current, &out) != 0);

    fd = open(path, O_WRONLY | O_TRUNC);
    CHECK(fd >= 0);
    const char *overflow = "{\"generation\":999999999999999999999}";
    CHECK(write(fd, overflow, strlen(overflow)) == (ssize_t)strlen(overflow));
    close(fd);
    CHECK(parse_config(path, &current, &out) != 0);

    fd = open(path, O_WRONLY | O_TRUNC);
    CHECK(fd >= 0);
    const char *ten = "{\"generation\":1,\"virtual_mouse\":10}";
    CHECK(write(fd, ten, strlen(ten)) == (ssize_t)strlen(ten));
    close(fd);
    current.virtual_mouse = 0;
    out = current;
    CHECK(parse_config(path, &current, &out) == 0);
    CHECK(out.virtual_mouse == 0);
    unlink(path);
}

static void extra_slot_rejects_a_partial_number(void) {
    int slot = 0;
    CHECK(parse_extra_slot("2", &slot) == 0 && slot == 2);
    CHECK(parse_extra_slot("4", &slot) == 0 && slot == 4);
    CHECK(parse_extra_slot("2abc", &slot) != 0);
    CHECK(parse_extra_slot("1", &slot) != 0);
    CHECK(parse_extra_slot("5", &slot) != 0);
    CHECK(parse_extra_slot("", &slot) != 0);
}

static void a_key_to_key_mapping_releases_on_replace(void) {
    struct mirror_state s;
    fresh_state(&s);
    struct binding b = {BIND_KEY, BTN_SOUTH, 0, BIND_KEY, BTN_EAST, 0};
    mapping_load(&s.mapping, &b, 1);
    s.key_down[BTN_EAST] = 1;

    struct config next = {.generation = 2, .binding_count = 0};
    apply_config(&s, &next);

    struct input_event out[4];
    int n = read_target(out, 4);
    CHECK(n == 2);
    CHECK(out[0].type == EV_KEY && out[0].code == BTN_EAST && out[0].value == 0);
    CHECK(s.key_down[BTN_EAST] == 0);
}

static void capture_releases_mapping_holds(void) {
    struct mirror_state s;
    fresh_state(&s);
    struct binding b = trigger_to_button();
    mapping_load(&s.mapping, &b, 1);
    s.mapping.pressed[0] = 1;
    s.key_down[BTN_TR] = 1;

    char payload[CONTROL_LINE_MAX];
    CHECK(parse_control_line("capture button", payload, sizeof(payload)) == CONTROL_CAPTURE_BUTTON);
    release_target_holds(&s);
    capture_begin(&s.capture, CAPTURE_BUTTON, now_ms());

    struct input_event out[4];
    int n = read_target(out, 4);
    CHECK(n == 2);
    CHECK(out[0].type == EV_KEY && out[0].code == BTN_TR && out[0].value == 0);
    CHECK(s.key_down[BTN_TR] == 0);
    CHECK(s.mapping.pressed[0] == 0);  // the next pull presses again
    CHECK(s.capture.want == CAPTURE_BUTTON);
}

static void write_file_text(const char *path, const char *text);

static int persist_always_fail(void *ctx) {
    (void)ctx;
    return 0;
}

// A mknod'd /dev/input/eventN is not an input device, so open fails with ENXIO. Hide identity
// checks need a node the kernel will open, which a uinput device provides.
struct test_uinput {
    int fd;
    char path[64];
};

static void destroy_test_uinput(struct test_uinput *dev) {
    if (dev->fd >= 0) {
        ioctl(dev->fd, UI_DEV_DESTROY);
        close(dev->fd);
        dev->fd = -1;
    }
    dev->path[0] = '\0';
}

// The gcc image has no udev, so a new uinput device appears in sysfs and not under /dev/input.
static int ensure_event_node(const char *event_name, char *path, size_t path_size) {
    snprintf(path, path_size, "/dev/input/%.16s", event_name);
    if (access(path, F_OK) == 0) {
        return 0;
    }
    char devfile[64];
    snprintf(devfile, sizeof(devfile), "/sys/class/input/%.16s/dev", event_name);
    FILE *file = fopen(devfile, "r");
    unsigned major_id = 0;
    unsigned minor_id = 0;
    if (file == NULL || fscanf(file, "%u:%u", &major_id, &minor_id) != 2) {
        if (file != NULL) {
            fclose(file);
        }
        return -1;
    }
    fclose(file);
    if (mkdir("/dev/input", 0755) != 0 && errno != EEXIST) {
        return -1;
    }
    if (mknod(path, S_IFCHR | 0660, makedev(major_id, minor_id)) != 0 && errno != EEXIST) {
        return -1;
    }
    return 0;
}

static int find_uinput_event(const char *sysname, char *path, size_t path_size) {
    char dir[128];
    snprintf(dir, sizeof(dir), "/sys/devices/virtual/input/%s", sysname);
    long long deadline = now_ms() + TEST_WAIT_MS;
    while (now_ms() < deadline) {
        DIR *entries = opendir(dir);
        if (entries != NULL) {
            struct dirent *entry;
            while ((entry = readdir(entries)) != NULL) {
                if (strncmp(entry->d_name, "event", 5) != 0 || entry->d_name[5] == '\0') {
                    continue;
                }
                int digits_only = 1;
                for (const char *digit = entry->d_name + 5; *digit != '\0'; digit++) {
                    if (*digit < '0' || *digit > '9') {
                        digits_only = 0;
                        break;
                    }
                }
                if (!digits_only || strlen(entry->d_name) > 16) {
                    continue;
                }
                if (ensure_event_node(entry->d_name, path, path_size) != 0) {
                    continue;
                }
                int probe = open(path, O_RDONLY | O_CLOEXEC);
                if (probe >= 0) {
                    close(probe);
                    closedir(entries);
                    return 0;
                }
            }
            closedir(entries);
        }
        usleep(1000);
    }
    return -1;
}

static int create_named_test_uinput(struct test_uinput *dev, unsigned short vendor, const char *name) {
    dev->fd = -1;
    dev->path[0] = '\0';
    dev->fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if (dev->fd < 0) {
        return -1;
    }
    static const int keys[] = {BTN_SOUTH, BTN_TL, BTN_TR, BTN_SELECT, BTN_THUMBL, BTN_THUMBR};
    int ok = ioctl(dev->fd, UI_SET_EVBIT, EV_KEY) == 0;
    for (size_t i = 0; i < sizeof(keys) / sizeof(keys[0]); i++) {
        ok = ok && ioctl(dev->fd, UI_SET_KEYBIT, keys[i]) == 0;
    }
    if (!ok) {
        destroy_test_uinput(dev);
        return -1;
    }
    struct uinput_setup setup;
    memset(&setup, 0, sizeof(setup));
    setup.id.bustype = BUS_USB;
    setup.id.vendor = vendor;
    setup.id.product = 0x3001;
    setup.id.version = 1;
    snprintf(setup.name, sizeof(setup.name), "%s", name);
    if (ioctl(dev->fd, UI_DEV_SETUP, &setup) != 0 || ioctl(dev->fd, UI_DEV_CREATE) != 0) {
        destroy_test_uinput(dev);
        return -1;
    }
    char sysname[64];
    memset(sysname, 0, sizeof(sysname));
    // UI_GET_SYSNAME returns the name length, not 0.
    if (ioctl(dev->fd, UI_GET_SYSNAME(sizeof(sysname)), sysname) < 0 ||
        find_uinput_event(sysname, dev->path, sizeof(dev->path)) != 0) {
        destroy_test_uinput(dev);
        return -1;
    }
    return 0;
}

static int create_test_uinput(struct test_uinput *dev, unsigned short vendor) {
    return create_named_test_uinput(dev, vendor, "rp6-host-test-pad");
}

static int count_copies(const char *dir, const char *base, const char *suffix);

static void write_hidden_state_reports_failure(void) {
    CHECK(write_hidden_state(NULL, NULL, 0) != 0);
}

static void hide_node_skips_unlink_when_persist_fails(void) {
    struct test_uinput dev;
    CHECK(create_test_uinput(&dev, 0x045e) == 0);
    struct stat st;
    CHECK(stat(dev.path, &st) == 0);
    struct hidden_node slot;
    hide_node(dev.path, &slot, 0, st.st_rdev, 0, persist_always_fail, NULL);
    CHECK(access(dev.path, F_OK) == 0);
    CHECK(slot.active == 0);
    destroy_test_uinput(&dev);
}

struct recorded_hide {
    const char *state_path;
    struct hidden_node *slot;
    int recorded;  // the state file named the node while it was still there
};

static int record_before_unlink(void *ctx) {
    struct recorded_hide *hide = ctx;
    CHECK(write_hidden_state(hide->state_path, hide->slot, 1) == 0);
    char text[512] = {0};
    FILE *f = fopen(hide->state_path, "r");
    if (f != NULL) {
        (void)!fread(text, 1, sizeof(text) - 1, f);
        fclose(f);
    }
    hide->recorded = strstr(text, hide->slot->path) != NULL && access(hide->slot->path, F_OK) == 0;
    return 1;
}

static void a_node_is_on_record_before_it_is_hidden(void) {
    char dir[] = "/tmp/daemon_hide_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    char path[300];
    snprintf(path, sizeof(path), "%s/hidden", dir);
    struct test_uinput dev;
    CHECK(create_test_uinput(&dev, 0x045e) == 0);
    struct stat st;
    CHECK(stat(dev.path, &st) == 0);
    struct hidden_node slot;
    struct recorded_hide hide = {.state_path = path, .slot = &slot};
    fsyncs = 0;
    hide_node(dev.path, &slot, 0, st.st_rdev, 0, record_before_unlink, &hide);
    CHECK(hide.recorded);
    CHECK(access(dev.path, F_OK) != 0);
    CHECK(fsyncs == 0);  // every controller waits while this runs

    // Killed here, the record alone brings it back.
    restore_from_state_file_in(path, dir, NULL, 0);
    CHECK(access(dev.path, F_OK) == 0);
    unlink(path);
    rmdir(dir);
    destroy_test_uinput(&dev);
}

// What a power loss may leave of a record that never reached the disk.
static void heal_drops_an_empty_or_zeroed_file(void) {
    static const char zeros[4096];
    const size_t sizes[] = {0, 1, 100, sizeof(zeros)};
    for (size_t i = 0; i < sizeof(sizes) / sizeof(sizes[0]); i++) {
        char dir[] = "/tmp/daemon_heal_XXXXXX";
        CHECK(mkdtemp(dir) != NULL);
        char path[300];
        snprintf(path, sizeof(path), "%s/hidden", dir);
        FILE *f = fopen(path, "w");
        CHECK(f != NULL && fwrite(zeros, 1, sizes[i], f) == sizes[i]);
        fclose(f);

        struct hidden_node left[1];
        CHECK(restore_from_state_file_in(path, dir, left, 1) == 0);

        CHECK(access(path, F_OK) != 0);
        CHECK(count_copies(dir, "hidden", "corrupt") == 0);
        CHECK(rmdir(dir) == 0);
    }
}

static void hide_node_refuses_a_failed_identity_check(void) {
    struct test_uinput dev;
    CHECK(create_test_uinput(&dev, 0x045e) == 0);
    int probe = open(dev.path, O_RDONLY | O_CLOEXEC);
    CHECK(probe >= 0);
    struct input_id id;
    CHECK(probe >= 0 && ioctl(probe, EVIOCGID, &id) == 0);
    CHECK(id.vendor == 0x045e);
    if (probe >= 0) {
        close(probe);
    }
    struct hidden_node slot;
    hide_node(dev.path, &slot, 0x1234, 0, 0, NULL, NULL);
    CHECK(access(dev.path, F_OK) == 0);
    CHECK(slot.active == 0);
    destroy_test_uinput(&dev);
}

static void restore_keeps_a_node_whose_path_is_occupied(void) {
    const char *path = "/dev/input/event9196";
    CHECK(make_input_node(path, 196) == 0);
    struct hidden_node node;
    memset(&node, 0, sizeof(node));
    snprintf(node.path, sizeof(node.path), "%s", path);
    node.rdev = makedev(13, 196);
    node.mode = 0660;
    node.active = 1;
    CHECK(unlink(path) == 0);
    CHECK(make_input_node(path, 195) == 0);  // another device now has the path
    restore_test_assume_device_present = 1;
    restore_hidden_nodes(&node, 1);
    restore_test_assume_device_present = 0;
    CHECK(node.active == 1);
    unlink(path);
}

static void hidden_state_round_trips_mode_fields(void) {
    char path[] = "/tmp/daemon_hidden_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    close(fd);
    unlink(path);

    struct hidden_node nodes[1];
    memset(nodes, 0, sizeof(nodes));
    snprintf(nodes[0].path, sizeof(nodes[0].path), "/dev/input/event9");
    nodes[0].rdev = makedev(13, 9);
    nodes[0].twin_vendor = 0x18d1;
    nodes[0].mode = 0660;
    nodes[0].uid = 0;
    nodes[0].gid = 1004;
    snprintf(nodes[0].selinux, sizeof(nodes[0].selinux), "u:object_r:input_device:s0");
    nodes[0].active = 1;
    CHECK(write_hidden_state(path, nodes, 1) == 0);

    FILE *f = fopen(path, "r");
    CHECK(f != NULL);
    char line[320];
    CHECK(fgets(line, sizeof(line), f) != NULL);
    CHECK(hidden_state_header_version(line) == HIDDEN_STATE_VERSION);
    CHECK(fgets(line, sizeof(line), f) != NULL);
    fclose(f);
    CHECK(strstr(line, "/dev/input/event9") != NULL);
    CHECK(strstr(line, "660") != NULL);
    CHECK(strstr(line, "u:object_r:input_device:s0") != NULL);
    unlink(path);
}

static void multi_pad_keeps_active_hidden_after_teardown_restore(void) {
    // teardown_slot restores, then keeps a record restore could not settle. Clearing hidden[]
    // inside teardown would drop that pad from the next heal file.
    struct multi_pad_state state;
    multi_pad_init(&state, 0x18d1, 0);
    state.configured_count = 1;
    state.slots[0].slot = 2;
    state.slots[0].pad.fd = -1;
    state.slots[0].uinput_fd = -1;
    state.slots[0].active = 1;
    state.slots[0].pad.hide_count = 1;
    snprintf(state.slots[0].pad.hidden[0].path, sizeof(state.slots[0].pad.hidden[0].path),
             "/dev/input/event3");
    state.slots[0].pad.hidden[0].rdev = makedev(13, 3);
    state.slots[0].pad.hidden[0].active = 1;

    restore_test_leave_active = 1;
    teardown_slot(&state.slots[0]);
    restore_test_leave_active = 0;

    CHECK(state.slots[0].active == 0);
    CHECK(state.slots[0].pad.hide_count == 1);
    struct hidden_node out[4];
    CHECK(multi_pad_collect_hidden(&state, out, 4) == 1);
    CHECK(out[0].active == 1);
    CHECK(strcmp(out[0].path, "/dev/input/event3") == 0);
}

static void control_keeps_each_rumble_payload(void) {
    int fds[2];
    CHECK(pipe(fds) == 0);
    fcntl(fds[0], F_SETFL, O_NONBLOCK);
    struct control_event cmds[8];
    const char *lines = "rumble 1 10 20 30\nrumble 2 40 50 60\n";
    (void)!write(fds[1], lines, strlen(lines));
    CHECK(drain_control(fds[0], cmds, 8) == 2);
    CHECK(cmds[0].command == CONTROL_RUMBLE);
    CHECK(cmds[1].command == CONTROL_RUMBLE);
    CHECK(strcmp(cmds[0].payload, "rumble 1 10 20 30") == 0);
    CHECK(strcmp(cmds[1].payload, "rumble 2 40 50 60") == 0);
    close(fds[0]);
    close(fds[1]);
}

static void heal_sweeps_only_staging_nodes_of_dead_processes(void) {
    char dir[] = "/tmp/daemon_staging_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    pid_t child = fork();
    if (child == 0) {
        _exit(0);
    }
    waitpid(child, NULL, 0);  // reaped, so its pid is gone
    char dead[300], live[300], other[300];
    snprintf(dead, sizeof(dead), "%s/" RESTORE_STAGING_PREFIX "%d", dir, (int)child);
    snprintf(live, sizeof(live), "%s/" RESTORE_STAGING_PREFIX "%d", dir, (int)getpid());
    snprintf(other, sizeof(other), "%s/.something_else.%d", dir, (int)child);
    fclose(fopen(dead, "w"));
    fclose(fopen(live, "w"));
    fclose(fopen(other, "w"));

    sweep_restore_staging(dir);

    CHECK(access(dead, F_OK) != 0);
    CHECK(access(live, F_OK) == 0);
    CHECK(access(other, F_OK) == 0);
    unlink(live);
    unlink(other);
    rmdir(dir);
}

static int count_copies(const char *dir, const char *base, const char *suffix) {
    DIR *d = opendir(dir);
    int found = 0;
    struct dirent *entry;
    char prefix[300];
    snprintf(prefix, sizeof(prefix), "%s.%s-", base, suffix);
    while (d != NULL && (entry = readdir(d)) != NULL) {
        if (strncmp(entry->d_name, prefix, strlen(prefix)) == 0) {
            char path[600];
            snprintf(path, sizeof(path), "%s/%s", dir, entry->d_name);
            unlink(path);
            found++;
        }
    }
    if (d != NULL) closedir(d);
    return found;
}

static void heal_keeps_a_file_it_could_not_read(void) {
    char dir[] = "/tmp/daemon_heal_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    char path[300];
    snprintf(path, sizeof(path), "%s/hidden", dir);
    FILE *f = fopen(path, "w");
    CHECK(f != NULL);
    fputs("# input_mirror hidden-state 1\n", f);
    fclose(f);
    CHECK(chmod(path, 0) == 0);
    // The child could delete or rename it: only the daemon's own logic keeps it.
    CHECK(chmod(dir, 0777) == 0);

    pid_t child = fork();
    CHECK(child >= 0);
    if (child == 0) {
        struct passwd *nobody = getpwnam("nobody");
        if (nobody == NULL || setgid(nobody->pw_gid) != 0 || setuid(nobody->pw_uid) != 0) {
            _exit(2);
        }
        restore_from_state_file_in(path, dir, NULL, 0);
        _exit(access(path, F_OK) == 0 ? 0 : 1);
    }
    int status = 0;
    waitpid(child, &status, 0);
    CHECK(WIFEXITED(status) && WEXITSTATUS(status) == 0);
    CHECK(chmod(path, 0644) == 0);
    unlink(path);
    rmdir(dir);
}

static void heal_keeps_lines_past_the_cap(void) {
    char dir[] = "/tmp/daemon_heal_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    char path[300];
    snprintf(path, sizeof(path), "%s/hidden", dir);
    FILE *f = fopen(path, "w");
    for (int i = 0; i < MAX_HIDDEN_STATE_NODES + 1; i++) {
        fprintf(f, "/dev/input/event%d 13 %d 18d1 660 0 1004 -\n", 200 + i, 4000 + i);
    }
    fclose(f);

    restore_from_state_file_in(path, dir, NULL, 0);

    CHECK(count_copies(dir, "hidden", "corrupt") == 1);
    rmdir(dir);
}

static void heal_drops_a_clean_settled_file(void) {
    char dir[] = "/tmp/daemon_heal_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    char path[300];
    snprintf(path, sizeof(path), "%s/hidden", dir);
    FILE *f = fopen(path, "w");
    fputs("/dev/input/event250 13 4000 18d1 660 0 1004 -\n", f);
    fclose(f);

    restore_from_state_file_in(path, dir, NULL, 0);

    CHECK(access(path, F_OK) != 0);
    CHECK(count_copies(dir, "hidden", "corrupt") == 0);
    rmdir(dir);
}

static void heal_reads_a_current_header_and_drops_the_settled_file(void) {
    char dir[] = "/tmp/daemon_heal_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    char path[300];
    snprintf(path, sizeof(path), "%s/hidden", dir);
    FILE *f = fopen(path, "w");
    fputs(HIDDEN_STATE_HEADER " 1\n/dev/input/event250 13 4000 18d1 660 0 1004 -\n", f);
    fclose(f);

    restore_from_state_file_in(path, dir, NULL, 0);

    CHECK(access(path, F_OK) != 0);
    CHECK(count_copies(dir, "hidden", "corrupt") == 0);
    CHECK(count_copies(dir, "hidden", "future") == 0);
    rmdir(dir);
}

static void heal_keeps_but_never_acts_on_a_future_version(void) {
    char dir[] = "/tmp/daemon_heal_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    char path[300];
    snprintf(path, sizeof(path), "%s/hidden", dir);
    FILE *f = fopen(path, "w");
    fputs(HIDDEN_STATE_HEADER " 2\n/dev/input/event250 13 4000 18d1 660 0 1004 -\n", f);
    fclose(f);

    restore_from_state_file_in(path, dir, NULL, 0);

    CHECK(access(path, F_OK) != 0);
    CHECK(count_copies(dir, "hidden", "future") == 1);
    CHECK(count_copies(dir, "hidden", "corrupt") == 0);
    rmdir(dir);
}

static void hidden_state_header_is_recognised(void) {
    CHECK(hidden_state_header_version(HIDDEN_STATE_HEADER " 1\n") == 1);
    CHECK(hidden_state_header_version(HIDDEN_STATE_HEADER " 7\n") == 7);
    CHECK(hidden_state_header_version(HIDDEN_STATE_HEADER " x\n") == -1);
    CHECK(hidden_state_header_version(HIDDEN_STATE_HEADER "s 1\n") == 0);
    CHECK(hidden_state_header_version("/dev/input/event9 13 73\n") == 0);
}

static void log_trim_keeps_the_newest_whole_lines(void) {
    char path[] = "/tmp/daemon_log_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    const char *body = "old line one\nold line two\nnewest line\n";
    CHECK(write(fd, body, strlen(body)) == (ssize_t)strlen(body));

    CHECK(trim_log_fd(fd, 1000, 20) == 0);  // under the threshold
    CHECK(trim_log_fd(fd, 10, 20) == 1);

    char got[200] = {0};
    CHECK(pread(fd, got, sizeof(got) - 1, 0) > 0);
    CHECK(strcmp(got, "--- earlier output trimmed ---\nnewest line\n") == 0);

    // An appending writer, like the daemon's stderr, carries on at the new end.
    int appender = open(path, O_WRONLY | O_APPEND);
    CHECK(write(appender, "next\n", 5) == 5);
    close(appender);
    memset(got, 0, sizeof(got));
    CHECK(pread(fd, got, sizeof(got) - 1, 0) > 0);
    CHECK(strcmp(got, "--- earlier output trimmed ---\nnewest line\nnext\n") == 0);
    close(fd);
    unlink(path);
}

static int file_gets(const char *path, const char *text);

static int home(struct mirror_state *s, int value) {
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = EV_KEY;
    ev.code = BTN_MODE;
    ev.value = value;
    return handle_home_as_back(s, &ev);
}

static void a_short_home_press_sends_back(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.home_as_back = 1;
    commands_run = 0;

    CHECK(home(&s, 1) == 1);
    CHECK(commands_run == 0);  // nothing on the way down
    CHECK(home(&s, 0) == 1);
    CHECK(commands_run == 1);
    CHECK(strcmp(last_command, "input keyevent 4") == 0);
}

// Holding Home is how many pads power off (8BitDo: ~3 s). The release that ends that hold, or the one
// the kernel synthesises when the pad drops off, must not turn into a Back.
static void a_long_home_hold_sends_nothing(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.home_as_back = 1;
    commands_run = 0;

    CHECK(home(&s, 1) == 1);
    s.home_pressed_at_ms -= HOME_AS_BACK_MAX_PRESS_MS + 1;
    CHECK(home(&s, 2) == 1);  // autorepeat while held is swallowed too
    CHECK(home(&s, 0) == 1);
    CHECK(commands_run == 0);
    CHECK(s.home_swallowed == 0);

    // The next tap is a fresh press, not tainted by the hold before it.
    CHECK(home(&s, 1) == 1);
    CHECK(home(&s, 0) == 1);
    CHECK(commands_run == 1);
}

static void home_passes_through_when_the_setting_is_off(void) {
    struct mirror_state s;
    fresh_state(&s);
    commands_run = 0;

    CHECK(home(&s, 1) == 0);
    CHECK(home(&s, 0) == 0);
    CHECK(commands_run == 0);
}

// Turned on mid-hold: the target saw Home go down, so it must see it come up, and no Back follows.
static void a_home_press_the_target_saw_is_released_there(void) {
    struct mirror_state s;
    fresh_state(&s);
    commands_run = 0;

    CHECK(home(&s, 1) == 0);
    s.home_as_back = 1;
    CHECK(home(&s, 2) == 0);
    CHECK(home(&s, 0) == 0);
    CHECK(commands_run == 0);
}

// The protocol module's golden files, shared with its Kotlin tests. run.sh starts us at the repo root.
#define GOLDEN_DIR "android/protocol/src/test/resources/golden/"

static char *read_golden(const char *name) {
    char path[256];
    snprintf(path, sizeof(path), GOLDEN_DIR "%s", name);
    FILE *f = fopen(path, "rb");
    if (f == NULL) {
        fprintf(stderr, "  missing golden file %s: %s\n", path, strerror(errno));
        exit(2);
    }
    static char buffer[8192];
    size_t got = fread(buffer, 1, sizeof(buffer) - 1, f);
    fclose(f);
    CHECK(got < sizeof(buffer) - 1);  // a full buffer means the rest was not read
    buffer[got] = '\0';
    return buffer;
}

// Split a golden file into lines, in place. Returns the count.
static int golden_lines(char *text, char **lines, int max) {
    int count = 0;
    char *save = NULL;
    for (char *line = strtok_r(text, "\n", &save); line != NULL && count < max;
         line = strtok_r(NULL, "\n", &save)) {
        lines[count++] = line;
    }
    return count;
}

static void golden_launch_args_parse(void) {
    char *argv[64];
    argv[0] = "input_mirror";
    int argc = 1 + golden_lines(read_golden("launch-args.txt"), argv + 1, 63);
    struct daemon_args args;
    CHECK(parse_args(argc, argv, &args) == 0);
    CHECK(!args.heal);
    CHECK(strcmp(args.source_path, "/dev/input/event9") == 0);
    CHECK(strcmp(args.target_path, "/dev/input/event2") == 0);
    CHECK(args.home_as_back && args.select_r1_home && args.select_l1_back && args.virtual_mouse &&
          args.nintendo_layout);
    CHECK(args.hide_count == 1 && strcmp(args.hide_paths[0], "/dev/input/event11") == 0);
    CHECK(args.extra_source_count == 1);
    CHECK(strcmp(args.extra_sources[0].path, "/dev/input/event12") == 0);
    CHECK(args.extra_sources[0].slot == 2);
    CHECK(args.extra_sources[0].hide_count == 1 &&
          strcmp(args.extra_sources[0].hide_paths[0], "/dev/input/event13") == 0);
    CHECK(args.hidden_state_path != NULL && strstr(args.hidden_state_path, "input_mirror.hidden") != NULL);
    CHECK(args.config_path != NULL && strstr(args.config_path, "input_mirror.config.json") != NULL);
    CHECK(args.control_fifo_path != NULL && strstr(args.control_fifo_path, "input_mirror.ctl") != NULL);
    CHECK(args.capture_file_path != NULL && strstr(args.capture_file_path, "input_mirror.capture") != NULL);
    CHECK(args.pid_file_path != NULL && strstr(args.pid_file_path, "input_mirror.pid") != NULL);
    CHECK(args.heartbeat_file_path != NULL && strstr(args.heartbeat_file_path, "input_mirror.heartbeat") != NULL);
}

static void golden_pads_only_args_parse(void) {
    char *argv[32];
    argv[0] = "input_mirror";
    int argc = 1 + golden_lines(read_golden("pads-only-args.txt"), argv + 1, 31);
    struct daemon_args args;
    CHECK(parse_args(argc, argv, &args) == 0);
    CHECK(args.no_primary);
    CHECK(args.source_path == NULL);
    CHECK(strcmp(args.target_path, "/dev/input/event2") == 0);
    CHECK(args.extra_source_count == 1 && args.extra_sources[0].slot == 2);
    CHECK(strcmp(args.extra_sources[0].path, "/dev/input/event12") == 0);
    CHECK(args.extra_sources[0].hide_count == 1);
    CHECK(strcmp(args.extra_sources[0].hide_paths[0], "/dev/input/event13") == 0);
    CHECK(args.hidden_state_path != NULL && strstr(args.hidden_state_path, "input_mirror.hidden") != NULL);
    CHECK(args.config_path != NULL && strstr(args.config_path, "input_mirror.config.json") != NULL);
    CHECK(args.heartbeat_file_path != NULL && args.pid_file_path != NULL && args.control_fifo_path != NULL);
    CHECK(args.capture_file_path != NULL && strstr(args.capture_file_path, "input_mirror.capture") != NULL);
}

static void pads_only_refuses_player_one_options(void) {
    struct daemon_args args;
    char *no_target[] = {"input_mirror", "--no-primary"};
    CHECK(parse_args(2, no_target, &args) != 0);
    char *hide[] = {"input_mirror", "--no-primary", "/dev/input/event2", "--hide-node", "/dev/input/event9"};
    CHECK(parse_args(5, hide, &args) != 0);
    char *mouse[] = {"input_mirror", "--no-primary", "/dev/input/event2", "--virtual-mouse"};
    CHECK(parse_args(4, mouse, &args) != 0);
    char *home[] = {"input_mirror", "--no-primary", "/dev/input/event2", "--home-as-back"};
    CHECK(parse_args(4, home, &args) != 0);
    char *combo[] = {"input_mirror", "--no-primary", "/dev/input/event2", "--select-r1-home"};
    CHECK(parse_args(4, combo, &args) != 0);
    char *back[] = {"input_mirror", "--no-primary", "/dev/input/event2", "--select-l1-back"};
    CHECK(parse_args(4, back, &args) != 0);
    char *nintendo[] = {"input_mirror", "--no-primary", "/dev/input/event2", "--nintendo-layout"};
    CHECK(parse_args(4, nintendo, &args) != 0);
    char *paused[] = {"input_mirror", "--no-primary", "/dev/input/event2", "--primary-paused"};
    CHECK(parse_args(4, paused, &args) != 0);
    char *full[] = {"input_mirror", "/dev/input/event9", "/dev/input/event2", "--primary-paused"};
    CHECK(parse_args(4, full, &args) == 0 && args.primary_paused);
    char *capture[] = {"input_mirror", "--no-primary", "/dev/input/event2", "--capture-file", "/tmp/c"};
    CHECK(parse_args(5, capture, &args) == 0 && strcmp(args.capture_file_path, "/tmp/c") == 0);
}

static void add_extra_requests_are_checked(void) {
    struct add_extra_request request;
    CHECK(parse_add_extra("3 /dev/input/event14 /dev/input/event15", &request) == 0);
    CHECK(request.slot == 3 && strcmp(request.path, "/dev/input/event14") == 0);
    CHECK(request.hide_count == 1 && strcmp(request.hide_paths[0], "/dev/input/event15") == 0);
    CHECK(parse_add_extra("2 /dev/input/event9", &request) == 0 && request.hide_count == 0);

    CHECK(parse_add_extra("1 /dev/input/event9", &request) != 0);
    CHECK(parse_add_extra("5 /dev/input/event9", &request) != 0);
    CHECK(parse_add_extra("2", &request) != 0);
    CHECK(parse_add_extra("2 /dev/input/mice", &request) != 0);
    CHECK(parse_add_extra("2 /data/local/tmp/event9", &request) != 0);
    CHECK(parse_add_extra("2 /dev/input/event9;reboot", &request) != 0);
    CHECK(parse_add_extra("2 /dev/input/event9 /dev/input/../block/sda", &request) != 0);
    char many[CONTROL_LINE_MAX] = "2 /dev/input/event9";
    for (int i = 0; i <= MAX_HIDE_NODES; i++) {
        strcat(many, " /dev/input/event20");
    }
    CHECK(parse_add_extra(many, &request) != 0);

    CHECK(parse_add_extra("3 /dev/input/event14 /dev/input/event15", &request) == 0);
    CHECK(add_extra_touches(&request, "/dev/input/event14"));
    CHECK(add_extra_touches(&request, "/dev/input/event15"));
    CHECK(!add_extra_touches(&request, "/dev/input/event2"));
    CHECK(!add_extra_touches(&request, NULL));
}

static void arrange_requests_are_checked(void) {
    struct arrange_request request;
    CHECK(parse_arrange("pause - /dev/input/event9 - -", &request) == 0 && request.pause);
    CHECK(parse_arrange("", &request) != 0);
    CHECK(parse_arrange("swap /dev/input/event9 - - -", &request) != 0);
    CHECK(parse_arrange("forward /dev/input/event9 - -", &request) != 0);
    CHECK(parse_arrange("forward /dev/input/event9 - - - -", &request) != 0);
    CHECK(parse_arrange("forward /dev/input/event9 /dev/input/event9 - -", &request) != 0);
    CHECK(parse_arrange("forward /dev/input/mice - - -", &request) != 0);
    CHECK(parse_arrange("forward /dev/input/event9;reboot - - -", &request) != 0);
}

static void the_players_line_is_left_out_when_it_does_not_fit(void) {
    struct multi_pad_state extras;
    multi_pad_init(&extras, 0, 0);
    struct mirror_state s;
    memset(&s, 0, sizeof(s));
    s.extras = &extras;
    snprintf(s.pad.path, sizeof(s.pad.path), "/dev/input/event9");
    char line[PLAYERS_LINE_MAX];
    format_players(line, sizeof(line), &s);
    CHECK(strcmp(line, "players forward /dev/input/event9 - - -\n") == 0);
    memset(s.pad.path, 'x', sizeof(s.pad.path) - 1);
    format_players(line, sizeof(line), &s);
    CHECK(line[0] == '\0');
    s.extras = NULL;
    format_players(line, sizeof(line), &s);
    CHECK(line[0] == '\0');
}

static void a_dropped_slot_can_start_again_once_restored(void) {
    struct multi_pad_state state;
    multi_pad_init(&state, 0x18d1, 0);
    CHECK(multi_pad_slot_available(&state, 2));
    state.slots[0].slot = 2;
    state.slots[0].active = 1;
    state.configured_count = 1;
    CHECK(!multi_pad_slot_available(&state, 2));
    state.slots[0].active = 0;
    state.slots[0].pad.hide_count = 1;
    state.slots[0].pad.hidden[0].active = 1;
    CHECK(!multi_pad_slot_available(&state, 2));
    state.slots[0].pad.hidden[0].active = 0;
    CHECK(multi_pad_slot_available(&state, 2));
    state.slots[1].slot = 3;
    state.slots[2].slot = 4;
    state.configured_count = 3;
    CHECK(multi_pad_slot_available(&state, 2));
}

static void golden_heal_args_parse(void) {
    char *argv[8];
    argv[0] = "input_mirror";
    int argc = 1 + golden_lines(read_golden("heal-args.txt"), argv + 1, 7);
    struct daemon_args args;
    CHECK(parse_args(argc, argv, &args) == 0);
    CHECK(args.heal);
    CHECK(args.hidden_state_path != NULL && strstr(args.hidden_state_path, "input_mirror.hidden") != NULL);
}

static void unknown_arguments_are_refused(void) {
    struct daemon_args args;
    char *unknown[] = {"input_mirror", "/dev/input/event9", "/dev/input/event2", "--rumble-ff"};
    CHECK(parse_args(4, unknown, &args) != 0);
    char *missing_value[] = {"input_mirror", "/dev/input/event9", "/dev/input/event2", "--pid-file"};
    CHECK(parse_args(4, missing_value, &args) != 0);
    char *no_target[] = {"input_mirror", "/dev/input/event9"};
    CHECK(parse_args(2, no_target, &args) != 0);
    char *heal_extra[] = {"input_mirror", "--heal", "--hidden-state-file", "/tmp/x", "--virtual-mouse"};
    CHECK(parse_args(5, heal_extra, &args) != 0);
    char *heal_without_file[] = {"input_mirror", "--heal"};
    CHECK(parse_args(2, heal_without_file, &args) != 0);
}

static void golden_usage_text(void) {
    char *printed = NULL;
    size_t length = 0;
    FILE *out = open_memstream(&printed, &length);
    print_usage(out, "input_mirror");
    fclose(out);
    CHECK(strcmp(printed, read_golden("usage.txt")) == 0);
    free(printed);
}

static void stick_capture_waits_for_a_second_axis(void) {
    struct mirror_state s;
    monitored_state(&s);
    struct axis_range axes[ABS_CNT];
    int neutral[ABS_CNT];
    memset(axes, 0, sizeof(axes));
    memset(neutral, 0, sizeof(neutral));
    axes[ABS_X].present = 1;
    axes[ABS_X].minimum = -100;
    axes[ABS_X].maximum = 100;
    axes[ABS_Y].present = 1;
    axes[ABS_Y].minimum = -100;
    axes[ABS_Y].maximum = 100;
    capture_begin(&s.capture, CAPTURE_STICK, now_ms());
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = EV_ABS;
    ev.code = ABS_X;
    ev.value = 90;
    CHECK(capture_feed(&s.capture, &ev, axes, neutral, now_ms()) == 1);
    CHECK(s.capture.latched == 0);
    ev.code = ABS_Y;
    ev.value = -90;
    CHECK(capture_feed(&s.capture, &ev, axes, neutral, now_ms()) == 1);
    CHECK(s.capture.latched == 1);
    char log[128];
    read_monitor(log, sizeof(log));
    CHECK(strcmp(log, "stick 0 1 1 -1\n") == 0);
    unlink(monitor_path);
}

static void nintendo_face_buttons_swap(void) {
    CHECK(swap_nintendo_face_button(BTN_SOUTH) == BTN_EAST);
    CHECK(swap_nintendo_face_button(BTN_EAST) == BTN_SOUTH);
    CHECK(swap_nintendo_face_button(BTN_NORTH) == BTN_WEST);
    CHECK(swap_nintendo_face_button(BTN_WEST) == BTN_NORTH);
    CHECK(swap_nintendo_face_button(BTN_TL) == BTN_TL);
}

static void heartbeat_self_exit_after_missing_beats(void) {
    char path[] = "/tmp/daemon_beat_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    close(fd);
    struct mirror_state s;
    memset(&s, 0, sizeof(s));
    s.heartbeat_file_path = path;
    s.heartbeat_fd = -1;
    keep_running = 1;
    owner_gone = 0;
    write_heartbeat(&s);
    CHECK(s.heartbeat_created == 1);
    unlink(path);
    for (int i = 0; i < HEARTBEAT_MISSING_LIMIT - 1; i++) {
        write_heartbeat(&s);
    }
    CHECK(keep_running == 1);
    // A failed write drops the fd; reopening must not bring the deleted file back either.
    if (s.heartbeat_fd >= 0) {
        close(s.heartbeat_fd);
        s.heartbeat_fd = -1;
    }
    CHECK(access(path, F_OK) != 0);
    write_heartbeat(&s);
    CHECK(access(path, F_OK) != 0);
    CHECK(keep_running == 0);
    CHECK(owner_gone == 1);
    if (s.heartbeat_fd >= 0) {
        close(s.heartbeat_fd);
    }
    keep_running = 1;
    owner_gone = 0;
}

// One beat, then whether the file is exactly what it wrote: nothing of an older body after it.
static int beat_is_exact(struct mirror_state *s) {
    write_heartbeat(s);
    char body[1024] = {0};
    FILE *f = fopen(s->heartbeat_file_path, "r");
    size_t length = f != NULL ? fread(body, 1, sizeof(body) - 1, f) : 0;
    if (f != NULL) fclose(f);
    char players[PLAYERS_LINE_MAX];
    format_players(players, sizeof(players), s);
    char expected[HEARTBEAT_MAX_BYTES];
    format_heartbeat(expected, sizeof(expected), atoll(body), s->config_generation, players);
    return length == strlen(expected) && strcmp(body, expected) == 0;
}

static void a_beat_is_trimmed_only_when_it_gets_shorter(void) {
    char path[] = "/tmp/daemon_beat_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    close(fd);
    // A longer body from an earlier run.
    char old[700];
    memset(old, 'x', sizeof(old) - 1);
    old[sizeof(old) - 1] = '\0';
    write_file_text(path, old);

    struct mirror_state s;
    memset(&s, 0, sizeof(s));
    struct multi_pad_state extras;
    multi_pad_init(&extras, 0x18d1, 0);
    s.extras = &extras;
    s.heartbeat_file_path = path;
    s.heartbeat_fd = -1;
    s.pad.fd = 0;
    snprintf(s.pad.path, sizeof(s.pad.path), "/dev/input/event12");
    CHECK(beat_is_exact(&s));

    // The controller leaves the players line, and comes back.
    s.pad.fd = -1;
    CHECK(beat_is_exact(&s));
    s.pad.fd = 0;
    CHECK(beat_is_exact(&s));

    // A beat as long as the last leaves the file's size alone, which a marker past its end shows.
    FILE *f = fopen(path, "a");
    CHECK(f != NULL);
    fputs("marker", f);
    fclose(f);
    struct stat before, after;
    CHECK(stat(path, &before) == 0);
    write_heartbeat(&s);
    CHECK(stat(path, &after) == 0 && after.st_size == before.st_size);

    // Reopened after a failed write, the file's length is unknown again.
    close(s.heartbeat_fd);
    s.heartbeat_fd = -1;
    CHECK(beat_is_exact(&s));
    close(s.heartbeat_fd);
    unlink(path);
}

static void dropped_extra_does_not_rewrite_the_last_kept_extra(void) {
    struct daemon_args args;
    char *argv[] = {
        "input_mirror", "/dev/input/event9", "/dev/input/event2",
        "--extra-source", "/dev/input/event10", "--slot", "2",
        "--extra-source", "/dev/input/event11", "--slot", "3",
        "--extra-source", "/dev/input/event12", "--slot", "4",
        "--extra-source", "/dev/input/event13", "--slot", "2",
        "--extra-hide-node", "/dev/input/event14",
    };
    CHECK(parse_args((int)(sizeof(argv) / sizeof(argv[0])), argv, &args) == 0);
    CHECK(args.extra_source_count == 3);
    CHECK(args.extra_sources[2].slot == 4);
    CHECK(args.extra_sources[2].hide_count == 0);
    char long_path[320];
    memset(long_path, 'a', sizeof(long_path) - 1);
    long_path[sizeof(long_path) - 1] = '\0';
    char *too_long[] = {"input_mirror", "/dev/input/event9", "/dev/input/event2", "--extra-source", long_path};
    CHECK(parse_args(5, too_long, &args) != 0);
}

static void golden_control_commands_parse(void) {
    char *lines[16];
    int count = golden_lines(read_golden("control-commands.txt"), lines, 16);
    static const enum control_command expected[] = {
        CONTROL_RELOAD, CONTROL_CAPTURE_BUTTON, CONTROL_CAPTURE_STICK, CONTROL_CAPTURE_OFF,
        CONTROL_MONITOR_ON, CONTROL_MONITOR_OFF, CONTROL_RUMBLE, CONTROL_ADD_EXTRA,
        CONTROL_SLOT_CAPTURE, CONTROL_SLOT_MONITOR, CONTROL_CAPTURE_PRESS, CONTROL_ARRANGE,
    };
    CHECK(count == (int)(sizeof(expected) / sizeof(expected[0])));
    for (int i = 0; i < count && i < (int)(sizeof(expected) / sizeof(expected[0])); i++) {
        char payload[CONTROL_LINE_MAX];
        CHECK(parse_control_line(lines[i], payload, sizeof(payload)) == expected[i]);
        if (expected[i] == CONTROL_RUMBLE) {
            CHECK(strcmp(payload, "rumble 1 65535 0 250") == 0);
        } else if (expected[i] == CONTROL_ADD_EXTRA) {
            CHECK(strcmp(payload, "3 /dev/input/event14 /dev/input/event15") == 0);
        } else if (expected[i] == CONTROL_SLOT_CAPTURE) {
            CHECK(strcmp(payload, "2 button") == 0);
        } else if (expected[i] == CONTROL_SLOT_MONITOR) {
            CHECK(strcmp(payload, "3 on") == 0);
        } else if (expected[i] == CONTROL_ARRANGE) {
            struct arrange_request request;
            CHECK(parse_arrange(payload, &request) == 0 && !request.pause);
            CHECK(strcmp(request.paths[0], "/dev/input/event12") == 0);
            CHECK(strcmp(request.paths[1], "/dev/input/event9") == 0);
            CHECK(request.paths[2][0] == '\0' && request.paths[3][0] == '\0');
        }
    }
}

static void a_config_without_the_back_key_keeps_the_running_value(void) {
    char path[] = "/tmp/daemon_partial_cfg_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    const char *json = "{\"generation\": 3}";
    CHECK(write(fd, json, strlen(json)) == (ssize_t)strlen(json));
    close(fd);
    for (int running = 0; running <= 1; running++) {
        struct config current = {.select_l1_back = running};
        struct config out = {0};
        CHECK(parse_config(path, &current, &out) == 0);
        CHECK(out.select_l1_back == running);
    }
    unlink(path);
}

static void golden_config_parses(void) {
    char path[] = "/tmp/daemon_golden_cfg_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    const char *json = read_golden("config.json");
    CHECK(write(fd, json, strlen(json)) == (ssize_t)strlen(json));
    close(fd);
    struct config current = {0};
    struct config out = {0};
    CHECK(parse_config(path, &current, &out) == 0);
    CHECK(out.generation == 7);
    CHECK(out.home_as_back == 1 && out.select_r1_home == 0 && out.virtual_mouse == 1);
    CHECK(out.select_l1_back == 1);
    CHECK(out.binding_count == 2);
    CHECK(out.bindings[0].source_kind == BIND_KEY && out.bindings[0].source_code == 304);
    CHECK(out.bindings[0].target_code == 305);
    CHECK(out.bindings[1].source_kind == BIND_AXIS && out.bindings[1].target_code == 3);
    CHECK(out.bindings[1].target_dir == -1);
    CHECK(out.extra_binding_count[0] == 1 && out.extra_bindings[0][0].source_kind == BIND_AXIS);
    CHECK(out.extra_bindings[0][0].source_code == 3 && out.extra_bindings[0][0].target_code == 2);
    CHECK(out.extra_binding_count[1] == 0);
    CHECK(out.extra_binding_count[2] == 1 && out.extra_bindings[2][0].target_code == 308);
    unlink(path);
}

static void golden_heartbeat_format(void) {
    char stamp[HEARTBEAT_MAX_BYTES];
    int length = format_heartbeat(stamp, sizeof(stamp), 123456, 7,
                                  "players forward /dev/input/event9 /dev/input/event12 - -\n");
    CHECK(length > 0 && (size_t)length < sizeof(stamp));
    CHECK(strcmp(stamp, read_golden("heartbeat.txt")) == 0);
}

static struct hidden_node golden_hidden_node(const char *path, unsigned int minor_number, const char *label) {
    struct hidden_node node;
    memset(&node, 0, sizeof(node));
    snprintf(node.path, sizeof(node.path), "%s", path);
    node.rdev = makedev(13, minor_number);
    node.twin_vendor = 0x2022;
    node.mode = 0660;
    node.gid = 1004;
    snprintf(node.selinux, sizeof(node.selinux), "%s", label);
    node.active = 1;
    return node;
}

static void golden_hidden_state_round_trips(void) {
    struct hidden_node nodes[2] = {
        golden_hidden_node("/dev/input/event9", 73, "u:object_r:input_device:s0"),
        golden_hidden_node("/dev/input/event11", 75, ""),
    };
    char path[] = "/tmp/daemon_golden_hidden_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    close(fd);
    CHECK(write_hidden_state(path, nodes, 2) == 0);
    char written[1024] = {0};
    FILE *f = fopen(path, "r");
    CHECK(f != NULL && fread(written, 1, sizeof(written) - 1, f) > 0);
    fclose(f);
    unlink(path);
    char *golden = read_golden("hidden-state.txt");
    CHECK(strcmp(written, golden) == 0);

    char *lines[4];
    CHECK(golden_lines(golden, lines, 4) == 3);
    CHECK(hidden_state_header_version(lines[0]) == HIDDEN_STATE_VERSION);
    struct hidden_node parsed;
    CHECK(parse_hidden_state_line(lines[1], &parsed));
    CHECK(strcmp(parsed.path, "/dev/input/event9") == 0 && parsed.rdev == makedev(13, 73));
    CHECK(parsed.twin_vendor == 0x2022 && parsed.mode == 0660 && parsed.gid == 1004);
    CHECK(strcmp(parsed.selinux, "u:object_r:input_device:s0") == 0);
    CHECK(parse_hidden_state_line(lines[2], &parsed));
    CHECK(parsed.selinux[0] == '\0');
}

static void golden_keeper_args_parse(void) {
    char *argv[16];
    argv[0] = "input_mirror";
    int argc = 1 + golden_lines(read_golden("keeper-args.txt"), argv + 1, 15);
    struct daemon_args args;
    CHECK(parse_args(argc, argv, &args) == 0);
    CHECK(args.keeper && !args.heal);
    CHECK(args.restore_file_path != NULL && strstr(args.restore_file_path, "input_mirror.restore") != NULL);
    CHECK(args.pid_file_path != NULL && strstr(args.pid_file_path, "rp6dd_keeper.pid") != NULL);
    CHECK(args.heartbeat_file_path != NULL && strstr(args.heartbeat_file_path, "rp6dd_keeper.heartbeat") != NULL);
}

static void keeper_needs_all_three_files(void) {
    struct daemon_args args;
    char *no_heartbeat[] = {"input_mirror", "--keeper", "--restore-file", "/tmp/r", "--pid-file", "/tmp/p"};
    CHECK(parse_args(6, no_heartbeat, &args) != 0);
    char *extra[] = {"input_mirror", "--keeper", "--restore-file", "/tmp/r", "--pid-file", "/tmp/p",
                     "--heartbeat-file", "/tmp/h", "--virtual-mouse"};
    CHECK(parse_args(9, extra, &args) != 0);
}

static void golden_restore_plan_parses(void) {
    struct restore_plan plan;
    CHECK(restore_plan_parse(read_golden("restore-plan.txt"), &plan) == RESTORE_LOADED);
    CHECK(plan.count == 4);
    CHECK(plan.entries[0].kind == RESTORE_SETPROP);
    CHECK(strcmp(plan.entries[0].key, "persist.vendor.fan.mode") == 0 && strcmp(plan.entries[0].value, "2") == 0);
    CHECK(plan.entries[1].kind == RESTORE_SETTINGS_PUT);
    CHECK(strcmp(plan.entries[1].namespace_name, "system") == 0);
    CHECK(strcmp(plan.entries[1].key, "screen_brightness_mode") == 0 && strcmp(plan.entries[1].value, "1") == 0);
    CHECK(plan.entries[2].kind == RESTORE_SETTINGS_DELETE);
    CHECK(strcmp(plan.entries[2].namespace_name, "global") == 0);
    CHECK(plan.entries[3].kind == RESTORE_DND_OFF);
}

static void a_restore_plan_with_any_bad_line_is_rejected(void) {
    struct restore_plan plan;
    CHECK(restore_plan_parse("rp6dd-restore 1\n", &plan) == RESTORE_LOADED && plan.count == 0);
    CHECK(restore_plan_parse("rp6dd-restore 2\nsetprop\ta.b\t1\n", &plan) == RESTORE_REJECTED);
    CHECK(restore_plan_parse("", &plan) == RESTORE_REJECTED);
    CHECK(restore_plan_parse("rp6dd-restore 1\nsetprop\ta;b\t1\n", &plan) == RESTORE_REJECTED);
    CHECK(restore_plan_parse("rp6dd-restore 1\nsetprop\t-a\t1\n", &plan) == RESTORE_REJECTED);
    CHECK(restore_plan_parse("rp6dd-restore 1\nsettings\tvendor\tk\t1\n", &plan) == RESTORE_REJECTED);
    CHECK(restore_plan_parse("rp6dd-restore 1\nsettings\tsystem\tk\t1\x1b\n", &plan) == RESTORE_REJECTED);
    CHECK(restore_plan_parse("rp6dd-restore 1\nsetprop\ta.b\t1\textra\n", &plan) == RESTORE_REJECTED);
    CHECK(restore_plan_parse("rp6dd-restore 1\ndnd\tpriority\n", &plan) == RESTORE_REJECTED);
    CHECK(restore_plan_parse("rp6dd-restore 1\ndnd\toff\t1\n", &plan) == RESTORE_REJECTED);
    CHECK(restore_plan_parse("rp6dd-restore 1\ndnd\n", &plan) == RESTORE_REJECTED);
    CHECK(restore_plan_parse("rp6dd-restore 1\nsetprop\tok.key\t1\nrm\t-rf\t/\n", &plan) == RESTORE_REJECTED);
    CHECK(plan.count == 0);
}

static void write_file_text(const char *path, const char *text) {
    FILE *f = fopen(path, "w");
    CHECK(f != NULL);
    if (f != NULL) {
        fputs(text, f);
        fclose(f);
    }
}

static void the_watch_keeps_its_plan_when_the_file_goes(void) {
    char dir[] = "/tmp/daemon_restore_watch_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    char path[300];
    snprintf(path, sizeof(path), "%s/plan", dir);
    struct restore_watch watch;
    restore_watch_init(&watch, path);
    CHECK(restore_watch_poll(&watch) == 0 && watch.plan.count == 0);

    write_file_text(path, "rp6dd-restore 1\nsetprop\ta.b\t1\n");
    CHECK(restore_watch_poll(&watch) == 1 && watch.plan.count == 1);
    unlink(path);
    CHECK(restore_watch_poll(&watch) == 0 && watch.plan.count == 1);

    // A header with nothing under it is the app saying everything is already put back.
    write_file_text(path, "rp6dd-restore 1\n");
    CHECK(restore_watch_poll(&watch) == 1 && watch.plan.count == 0);

    write_file_text(path, "rp6dd-restore 9\nsetprop\ta.b\t1\n");
    restore_watch_poll(&watch);
    CHECK(watch.plan.count == 0);
    unlink(path);
    rmdir(dir);
}

static char recorded_argv[4][256];
static int recorded_count = 0;
static int record_restore(char *const argv[]) {
    if (recorded_count < 4) {
        char *out = recorded_argv[recorded_count];
        out[0] = '\0';
        for (int i = 0; argv[i] != NULL; i++) {
            strncat(out, argv[i], 255 - strlen(out));
            strncat(out, "|", 255 - strlen(out));
        }
    }
    recorded_count++;
    return 0;
}

static void replay_runs_each_entry_without_a_shell(void) {
    struct restore_plan plan;
    CHECK(restore_plan_parse(read_golden("restore-plan.txt"), &plan) == RESTORE_LOADED);
    recorded_count = 0;
    CHECK(restore_plan_replay(&plan, record_restore) == 0);
    CHECK(recorded_count == 4);
    CHECK(strcmp(recorded_argv[0], "/system/bin/setprop|persist.vendor.fan.mode|2|") == 0);
    CHECK(strcmp(recorded_argv[1], "/system/bin/settings|put|system|screen_brightness_mode|1|") == 0);
    CHECK(strcmp(recorded_argv[2], "/system/bin/settings|delete|global|stay_on_while_plugged_in|") == 0);
    CHECK(strcmp(recorded_argv[3], "/system/bin/cmd|notification|set_dnd|off|") == 0);
}

// The keeper runs in a child at test speed; each replayed command is appended to this file.
static char keeper_log_path[300];
static int log_restore(char *const argv[]) {
    FILE *f = fopen(keeper_log_path, "a");
    if (f != NULL) {
        struct timespec now;
        clock_gettime(CLOCK_MONOTONIC, &now);
        fprintf(f, "%lld %s %s\n", now.tv_sec * 1000000LL + now.tv_nsec / 1000, argv[0], argv[1]);
        fclose(f);
    }
    return 0;
}

enum keeper_ending { APP_DATA_GONE, HEARTBEAT_ONLY_GONE, STOPPED_BY_SIGNAL };

#define KEEPER_TEST_BEAT_US 50000

// Between the last command of the first replay and the first of the second.
static long long keeper_replay_gap_us;

// Returns the number of commands the keeper replayed.
static int run_keeper_until(enum keeper_ending ending) {
    char dir[] = "/tmp/daemon_keeper_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    char plan_path[300];
    char pid_path[300];
    char heartbeat_path[300];
    snprintf(plan_path, sizeof(plan_path), "%s/plan", dir);
    snprintf(pid_path, sizeof(pid_path), "%s/pid", dir);
    snprintf(heartbeat_path, sizeof(heartbeat_path), "%s/heartbeat", dir);
    snprintf(keeper_log_path, sizeof(keeper_log_path), "%s/log", dir);
    write_file_text(plan_path, read_golden("restore-plan.txt"));

    pid_t child = fork();
    if (child == 0) {
        keep_running = 1;
        owner_gone = 0;
        restore_runner = log_restore;
        keeper_beat_us = KEEPER_TEST_BEAT_US;
        struct daemon_args args;
        memset(&args, 0, sizeof(args));
        args.keeper = 1;
        args.restore_file_path = plan_path;
        args.pid_file_path = pid_path;
        args.heartbeat_file_path = heartbeat_path;
        _exit(run_keeper(&args));
    }
    wait_for_path(heartbeat_path);
    CHECK(access(heartbeat_path, F_OK) == 0);
    CHECK(access(pid_path, F_OK) == 0);
    if (ending == STOPPED_BY_SIGNAL) {
        unlink(plan_path);
        kill(child, SIGTERM);
    } else {
        unlink(heartbeat_path);
        if (ending == APP_DATA_GONE) {
            unlink(plan_path);
        }
    }
    int status = 0;
    waitpid(child, &status, 0);
    CHECK(WIFEXITED(status) && WEXITSTATUS(status) == 0);
    CHECK(access(pid_path, F_OK) != 0);

    int replayed = 0;
    FILE *f = fopen(keeper_log_path, "r");
    if (f != NULL) {
        char line[512];
        long long previous = 0;
        while (fgets(line, sizeof(line), f) != NULL) {
            long long at = atoll(line);
            if (replayed == 4) {
                keeper_replay_gap_us = at - previous;
            }
            previous = at;
            replayed++;
        }
        fclose(f);
    }
    unlink(keeper_log_path);
    unlink(plan_path);
    unlink(heartbeat_path);
    rmdir(dir);
    return replayed;
}

static void the_keeper_puts_extras_back_twice_when_the_app_data_is_gone(void) {
    keeper_replay_gap_us = 0;
    CHECK(run_keeper_until(APP_DATA_GONE) == 8);
    // The firmware needs that time to answer the first replay.
    CHECK(keeper_replay_gap_us >= KEEPER_TEST_BEAT_US);
}

static void the_keeper_replays_nothing_while_the_app_is_alive(void) {
    CHECK(run_keeper_until(HEARTBEAT_ONLY_GONE) == 0);
    CHECK(run_keeper_until(STOPPED_BY_SIGNAL) == 0);
}

// A Dock Pad slot fed from one pipe and writing into another, with a kernel-layout source.
struct dock_pad_rig {
    struct multi_pad_state state;
    int source[2];
    int sink[2];
};

static void dock_pad_rig_open(struct dock_pad_rig *rig, const char *log_path) {
    multi_pad_init(&rig->state, 0x18d1, 0);
    CHECK(pipe(rig->source) == 0 && pipe(rig->sink) == 0);
    fcntl(rig->sink[0], F_SETFL, O_NONBLOCK);
    rig->state.capture_log_path = log_path;
    struct extra_pad_slot *slot = &rig->state.slots[0];
    slot->slot = 2;
    slot->active = 1;
    slot->pad.fd = rig->source[0];
    slot->uinput_fd = rig->sink[1];
    slot->capture.log_path = log_path;
    rig->state.configured_count = 1;
    static const unsigned short sticks[] = {ABS_X, ABS_Y, ABS_RX, ABS_RY};
    for (size_t i = 0; i < sizeof(sticks) / sizeof(sticks[0]); i++) {
        slot->pad.axes[sticks[i]] = (struct axis_range){1, -32768, 32767, 0};
    }
    slot->pad.axes[ABS_Z] = (struct axis_range){1, 0, 255, 0};
    slot->pad.axes[ABS_RZ] = (struct axis_range){1, 0, 255, 0};
    dock_pad_target_axes(slot->target_axes, -32768, 32767);
    for (int code = 0; code < ABS_CNT; code++) {
        slot->pad.neutral[code] = slot->pad.axes[code].rest;
        slot->abs_last[code] = slot->target_axes[code].rest;
    }
}

static void dock_pad_rig_close(struct dock_pad_rig *rig) {
    close(rig->source[0]);
    close(rig->source[1]);
    close(rig->sink[0]);
    close(rig->sink[1]);
}

static void dock_pad_feed(struct dock_pad_rig *rig, unsigned short type, unsigned short code, int value) {
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = type;
    ev.code = code;
    ev.value = value;
    CHECK(write(rig->source[1], &ev, sizeof(ev)) == (ssize_t)sizeof(ev));
    CHECK(multi_pad_on_source_revents(&rig->state, 0, POLLIN) == 0);
}

static int dock_pad_drain(struct dock_pad_rig *rig, struct input_event *out, int max) {
    ssize_t got = read(rig->sink[0], out, sizeof(struct input_event) * (size_t)max);
    return got <= 0 ? 0 : (int)(got / (ssize_t)sizeof(struct input_event));
}

static void a_dock_pad_applies_its_own_table(void) {
    struct dock_pad_rig rig;
    dock_pad_rig_open(&rig, NULL);
    struct binding swap = {BIND_KEY, BTN_SOUTH, 0, BIND_KEY, BTN_EAST, 0};
    multi_pad_set_mapping(&rig.state, 2, &swap, 1);
    multi_pad_set_mapping(&rig.state, 3, NULL, 0);

    dock_pad_feed(&rig, EV_KEY, BTN_SOUTH, 1);
    struct input_event out[8];
    int n = dock_pad_drain(&rig, out, 8);
    CHECK(n == 1 && out[0].type == EV_KEY && out[0].code == BTN_EAST && out[0].value == 1);

    dock_pad_feed(&rig, EV_KEY, BTN_NORTH, 1);
    n = dock_pad_drain(&rig, out, 8);
    CHECK(n == 1 && out[0].code == BTN_NORTH);
    dock_pad_rig_close(&rig);
}

static void a_kernel_layout_pad_reaches_a_dock_pad_in_its_layout(void) {
    struct dock_pad_rig rig;
    dock_pad_rig_open(&rig, NULL);
    dock_pad_feed(&rig, EV_ABS, ABS_RX, 1000);
    dock_pad_feed(&rig, EV_ABS, ABS_Z, 255);
    struct input_event out[8];
    int n = dock_pad_drain(&rig, out, 8);
    CHECK(n == 2);
    CHECK(out[0].type == EV_ABS && out[0].code == ABS_Z && out[0].value == 1000);
    CHECK(out[1].type == EV_ABS && out[1].code == ABS_BRAKE && out[1].value == 1023);
    dock_pad_rig_close(&rig);
}

static void a_dock_pad_holds_a_shared_button_until_both_let_go(void) {
    struct dock_pad_rig rig;
    dock_pad_rig_open(&rig, NULL);
    struct binding onto_a = {BIND_KEY, BTN_EAST, 0, BIND_KEY, BTN_SOUTH, 0};
    multi_pad_set_mapping(&rig.state, 2, &onto_a, 1);
    struct input_event out[8];

    dock_pad_feed(&rig, EV_KEY, BTN_SOUTH, 1);
    dock_pad_feed(&rig, EV_KEY, BTN_EAST, 1);
    CHECK(last_written(out, dock_pad_drain(&rig, out, 8), BTN_SOUTH) == 1);
    dock_pad_feed(&rig, EV_KEY, BTN_EAST, 0);
    CHECK(dock_pad_drain(&rig, out, 8) == 0);
    dock_pad_feed(&rig, EV_KEY, BTN_SOUTH, 0);
    CHECK(last_written(out, dock_pad_drain(&rig, out, 8), BTN_SOUTH) == 0);
    dock_pad_rig_close(&rig);
}

static void a_new_dock_pad_table_lets_go_of_held_buttons(void) {
    struct dock_pad_rig rig;
    dock_pad_rig_open(&rig, NULL);
    dock_pad_feed(&rig, EV_KEY, BTN_SOUTH, 1);
    struct input_event out[8];
    CHECK(dock_pad_drain(&rig, out, 8) == 1);

    struct binding swap = {BIND_KEY, BTN_SOUTH, 0, BIND_KEY, BTN_EAST, 0};
    multi_pad_set_mapping(&rig.state, 2, &swap, 1);
    int n = dock_pad_drain(&rig, out, 8);
    CHECK(n == 2 && out[0].code == BTN_SOUTH && out[0].value == 0 && out[1].type == EV_SYN);

    multi_pad_set_mapping(&rig.state, 2, &swap, 1);
    CHECK(dock_pad_drain(&rig, out, 8) == 0);
    dock_pad_rig_close(&rig);
}

static void a_dock_pad_capture_swallows_and_records_the_press(void) {
    char log_path[] = "/tmp/dock_pad_capture_XXXXXX";
    int fd = mkstemp(log_path);
    CHECK(fd >= 0);
    close(fd);
    struct dock_pad_rig rig;
    dock_pad_rig_open(&rig, log_path);

    struct input_event out[8];
    dock_pad_feed(&rig, EV_KEY, BTN_SOUTH, 1);
    CHECK(dock_pad_drain(&rig, out, 8) == 1);
    multi_pad_capture(&rig.state, 2, CAPTURE_BUTTON, now_ms());
    CHECK(dock_pad_drain(&rig, out, 8) == 2 && out[0].code == BTN_SOUTH && out[0].value == 0 &&
          out[1].type == EV_SYN);
    dock_pad_feed(&rig, EV_KEY, BTN_WEST, 1);
    CHECK(dock_pad_drain(&rig, out, 8) == 0);
    char text[128] = {0};
    capture_flush();
    FILE *log = fopen(log_path, "r");
    CHECK(log != NULL);
    if (log != NULL) {
        CHECK(fread(text, 1, sizeof(text) - 1, log) > 0);
        fclose(log);
    }
    CHECK(strstr(text, "button 308") != NULL);

    multi_pad_capture(&rig.state, 2, CAPTURE_OFF, now_ms());
    multi_pad_monitor(&rig.state, 2, 1, now_ms());
    dock_pad_feed(&rig, EV_KEY, BTN_WEST, 0);
    CHECK(dock_pad_drain(&rig, out, 8) == 1);
    capture_flush();
    log = fopen(log_path, "r");
    memset(text, 0, sizeof(text));
    if (log != NULL) {
        CHECK(fread(text, 1, sizeof(text) - 1, log) > 0);
        fclose(log);
    }
    CHECK(strstr(text, "out 1 308 0") != NULL);

    multi_pad_capture(&rig.state, 3, CAPTURE_BUTTON, now_ms());
    CHECK(rig.state.slots[0].capture.want == CAPTURE_OFF);
    dock_pad_rig_close(&rig);
    unlink(log_path);
}

static void a_dock_pad_sends_mapped_home_and_back_except_while_monitoring(void) {
    int declares_home = 0;
    int declares_back = 0;
    for (size_t i = 0; i < sizeof(GAMEPAD_KEYS) / sizeof(GAMEPAD_KEYS[0]); i++) {
        declares_home |= GAMEPAD_KEYS[i] == KEY_HOMEPAGE;
        declares_back |= GAMEPAD_KEYS[i] == KEY_BACK;
    }
    CHECK(declares_home && declares_back);

    int declares_rear = 0;
    for (size_t i = 0; i < sizeof(GAMEPAD_KEYS) / sizeof(GAMEPAD_KEYS[0]); i++) {
        declares_rear += GAMEPAD_KEYS[i] == BTN_C || GAMEPAD_KEYS[i] == BTN_Z;
    }
    CHECK(declares_rear == 2);

    char log_path[] = "/tmp/dock_pad_system_keys_XXXXXX";
    int fd = mkstemp(log_path);
    CHECK(fd >= 0);
    close(fd);
    struct dock_pad_rig rig;
    dock_pad_rig_open(&rig, log_path);
    const struct binding rows[] = {{BIND_KEY, BTN_SELECT, 0, BIND_KEY, KEY_HOMEPAGE, 0},
                                   {BIND_KEY, BTN_START, 0, BIND_KEY, KEY_BACK, 0}};
    multi_pad_set_mapping(&rig.state, 2, rows, 2);
    const unsigned short from[] = {BTN_SELECT, BTN_START};
    const unsigned short to[] = {KEY_HOMEPAGE, KEY_BACK};
    struct input_event out[8];
    for (int i = 0; i < 2; i++) {
        dock_pad_feed(&rig, EV_KEY, from[i], 1);
        CHECK(last_written(out, dock_pad_drain(&rig, out, 8), to[i]) == 1);
        multi_pad_monitor(&rig.state, 2, 1, now_ms());
        dock_pad_feed(&rig, EV_KEY, from[i], 0);
        CHECK(last_written(out, dock_pad_drain(&rig, out, 8), to[i]) == 0);
        dock_pad_feed(&rig, EV_KEY, from[i], 1);
        CHECK(dock_pad_drain(&rig, out, 8) == 0);
        dock_pad_feed(&rig, EV_KEY, from[i], 0);
        dock_pad_drain(&rig, out, 8);
        multi_pad_monitor(&rig.state, 2, 0, now_ms());
    }
    // The withheld presses were reported all the same.
    char text[256] = {0};
    capture_flush();
    FILE *log = fopen(log_path, "r");
    CHECK(log != NULL);
    if (log != NULL) {
        CHECK(fread(text, 1, sizeof(text) - 1, log) > 0);
        fclose(log);
    }
    CHECK(strstr(text, "out 1 172 1") != NULL && strstr(text, "out 1 158 1") != NULL);

    // A pad's own Home button, mapped to nothing, is not held back.
    multi_pad_monitor(&rig.state, 2, 1, now_ms());
    dock_pad_feed(&rig, EV_KEY, BTN_MODE, 1);
    CHECK(last_written(out, dock_pad_drain(&rig, out, 8), BTN_MODE) == 1);
    multi_pad_monitor(&rig.state, 2, 0, now_ms());
    capture_flush();
    unlink(log_path);
    dock_pad_rig_close(&rig);
}

static void a_dock_pad_drops_an_unmapped_home_key(void) {
    struct dock_pad_rig rig;
    dock_pad_rig_open(&rig, NULL);
    struct input_event out[8];
    dock_pad_feed(&rig, EV_KEY, KEY_HOMEPAGE, 1);
    dock_pad_feed(&rig, EV_KEY, KEY_HOMEPAGE, 0);
    CHECK(dock_pad_drain(&rig, out, 8) == 0);
    // Its own Back key still works, and a mapped logo button does what it was mapped to.
    dock_pad_feed(&rig, EV_KEY, KEY_BACK, 1);
    CHECK(last_written(out, dock_pad_drain(&rig, out, 8), KEY_BACK) == 1);
    const struct binding row = {BIND_KEY, KEY_HOMEPAGE, 0, BIND_KEY, KEY_HOMEPAGE, 0};
    multi_pad_set_mapping(&rig.state, 2, &row, 1);
    dock_pad_drain(&rig, out, 8);
    dock_pad_feed(&rig, EV_KEY, KEY_HOMEPAGE, 1);
    CHECK(last_written(out, dock_pad_drain(&rig, out, 8), KEY_HOMEPAGE) == 1);
    dock_pad_rig_close(&rig);
}

static void pads_only_runs_and_stops_cleanly_without_player_one(void) {
    char dir[] = "/tmp/pads_only_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    char target[128], pid_path[128], heartbeat_path[128], hidden_path[128];
    snprintf(target, sizeof(target), "%s/target", dir);
    snprintf(pid_path, sizeof(pid_path), "%s/pid", dir);
    snprintf(heartbeat_path, sizeof(heartbeat_path), "%s/heartbeat", dir);
    snprintf(hidden_path, sizeof(hidden_path), "%s/hidden", dir);
    FILE *f = fopen(target, "w");
    CHECK(f != NULL);
    if (f != NULL) {
        fclose(f);
    }
    pid_t child = fork();
    CHECK(child >= 0);
    if (child == 0) {
        keep_running = 1;
        owner_gone = 0;
        struct daemon_args args;
        memset(&args, 0, sizeof(args));
        args.no_primary = 1;
        args.target_path = target;
        args.pid_file_path = pid_path;
        args.heartbeat_file_path = heartbeat_path;
        args.hidden_state_path = hidden_path;
        _exit(run_pads_only(&args));
    }
    wait_for_path(heartbeat_path);
    CHECK(access(heartbeat_path, F_OK) == 0);
    CHECK(access(pid_path, F_OK) == 0);
    kill(child, SIGTERM);
    int status = 0;
    waitpid(child, &status, 0);
    CHECK(WIFEXITED(status) && WEXITSTATUS(status) == 0);
    CHECK(access(pid_path, F_OK) != 0);
    CHECK(access(heartbeat_path, F_OK) != 0);
    CHECK(access(hidden_path, F_OK) != 0);
    unlink(target);
    rmdir(dir);
}

static void multi_pad_shutdown_keeps_unrestored_nodes_collectable(void) {
    struct multi_pad_state state;
    multi_pad_init(&state, 0x18d1, 0);
    state.configured_count = 2;
    for (int i = 0; i < 2; i++) {
        state.slots[i].slot = 2 + i;
        state.slots[i].pad.hide_count = 1;
        snprintf(state.slots[i].pad.hidden[0].path, sizeof(state.slots[i].pad.hidden[0].path), "/dev/input/event%d", 3 + i);
        state.slots[i].pad.hidden[0].rdev = makedev(13, 3 + i);
        state.slots[i].pad.hidden[0].active = 1;
    }
    state.slots[0].active = 1;  // running at shutdown; slot 3 disconnected earlier

    restore_test_leave_active = 1;
    multi_pad_shutdown(&state);
    restore_test_leave_active = 0;

    struct hidden_node out[4];
    CHECK(multi_pad_collect_hidden(&state, out, 4) == 2);
}

static void an_unrestored_node_survives_the_next_session(void) {
    char dir[] = "/tmp/daemon_heal_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    char path[300];
    snprintf(path, sizeof(path), "%s/hidden", dir);
    write_file_text(path, "# input_mirror hidden-state 1\n/dev/input/event9 13 73 18d1 660 0 1004 -\n");

    struct multi_pad_state extras;
    multi_pad_init(&extras, 0x18d1, 0);
    struct hidden_node primary;
    memset(&primary, 0, sizeof(primary));
    snprintf(primary.path, sizeof(primary.path), "/dev/input/event11");
    primary.rdev = makedev(13, 75);
    primary.active = 1;

    restore_test_leave_active = 1;
    heal_before_session(path);
    CHECK(carried_count == 1);
    CHECK(write_combined_hidden_state(path, &primary, 1, &extras) == 0);
    primary.active = 0;  // this session's own node came back
    settle_hidden_state(path, &primary, 1, &extras);
    restore_test_leave_active = 0;

    char text[512] = {0};
    FILE *f = fopen(path, "r");
    CHECK(f != NULL);
    if (f != NULL) {
        CHECK(fread(text, 1, sizeof(text) - 1, f) > 0);
        fclose(f);
    }
    CHECK(strstr(text, "/dev/input/event9 ") != NULL);
    CHECK(strstr(text, "/dev/input/event11 ") == NULL);

    // Once it can be restored (here: its device is gone) the record is dropped.
    settle_hidden_state(path, NULL, 0, &extras);
    CHECK(access(path, F_OK) != 0);
    carried_count = 0;
    rmdir(dir);
}

static void a_failing_target_write_backs_off_before_giving_up(void) {
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    long long start = now_ms();
    CHECK(write_event_tolerant(-1, &ev) == -1);
    CHECK(errno == EBADF);
    CHECK(now_ms() - start >= 6);  // 1 + 2 + 4 ms, less clock rounding
}

static void releasing_holds_covers_controls_no_binding_names(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.target_axes[ABS_X] = (struct axis_range){.present = 1, .minimum = -100, .maximum = 100, .rest = 0};
    s.key_down[BTN_SOUTH] = 1;
    s.abs_last[ABS_X] = 100;

    // A new table that claims the held button: it is let go under the old meaning.
    struct config next = {.generation = 2, .binding_count = 1};
    next.bindings[0] = (struct binding){BIND_KEY, BTN_SOUTH, 0, BIND_KEY, BTN_EAST, 0};
    apply_config(&s, &next);

    struct input_event out[8];
    CHECK(read_target(out, 8) == 3);
    CHECK(s.key_down[BTN_SOUTH] == 0 && s.abs_last[ABS_X] == 0);
    release_target_holds(&s);
    CHECK(read_target(out, 8) == 0);  // nothing held, nothing written
}

static void a_capture_forgets_a_swallowed_home_press(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.home_swallowed = 1;
    reset_combos(&s);
    CHECK(s.home_swallowed == 0);
}

static void a_dock_pad_capture_resets_the_mapping_drive(void) {
    struct dock_pad_rig rig;
    dock_pad_rig_open(&rig, "/tmp/dock_pad_drive");
    struct binding pull = trigger_to_button();
    multi_pad_set_mapping(&rig.state, 2, &pull, 1);
    struct input_event out[8];
    dock_pad_feed(&rig, EV_ABS, ABS_Z, 255);
    CHECK(dock_pad_drain(&rig, out, 8) == 1 && out[0].code == BTN_TR && out[0].value == 1);

    multi_pad_capture(&rig.state, 2, CAPTURE_BUTTON, now_ms());
    multi_pad_capture(&rig.state, 2, CAPTURE_OFF, now_ms());
    dock_pad_drain(&rig, out, 8);

    dock_pad_feed(&rig, EV_ABS, ABS_Z, 255);
    CHECK(dock_pad_drain(&rig, out, 8) == 1 && out[0].code == BTN_TR && out[0].value == 1);
    dock_pad_rig_close(&rig);
    unlink("/tmp/dock_pad_drive");
}

static void control_reports_and_runs_lines_left_by_a_full_drain(void) {
    int fds[2];
    CHECK(pipe(fds) == 0);
    fcntl(fds[0], F_SETFL, O_NONBLOCK);
    struct control_event cmds[2];
    const char *lines = "reload\nreload\ncapture off\n";
    CHECK(write(fds[1], lines, strlen(lines)) == (ssize_t)strlen(lines));
    CHECK(drain_control(fds[0], cmds, 2) == 2);
    CHECK(control_has_queued_line());
    CHECK(drain_control(fds[0], cmds, 2) == 1 && cmds[0].command == CONTROL_CAPTURE_OFF);
    CHECK(!control_has_queued_line());
    close(fds[0]);
    close(fds[1]);
}

static void control_drops_an_over_long_line_and_keeps_going(void) {
    int fds[2];
    CHECK(pipe(fds) == 0);
    fcntl(fds[0], F_SETFL, O_NONBLOCK);
    char junk[CONTROL_LINE_MAX * 6];
    memset(junk, 'x', sizeof(junk));
    CHECK(write(fds[1], junk, sizeof(junk)) == (ssize_t)sizeof(junk));
    struct control_event cmds[4];
    CHECK(drain_control(fds[0], cmds, 4) == 0);
    // The tail of the long line, then a real command.
    const char *rest = "capture off\nreload\n";
    CHECK(write(fds[1], rest, strlen(rest)) == (ssize_t)strlen(rest));
    CHECK(drain_control(fds[0], cmds, 4) == 1 && cmds[0].command == CONTROL_RELOAD);
    close(fds[0]);
    close(fds[1]);
}

static void a_restore_plan_that_cannot_be_read_is_retried(void) {
    char dir[] = "/tmp/restore_unreadable_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    // A directory opens and then fails in read().
    struct restore_plan plan;
    CHECK(restore_plan_load(dir, &plan) == RESTORE_UNREADABLE);
    CHECK(plan.count == 0);
    struct restore_watch watch;
    restore_watch_init(&watch, dir);
    restore_watch_poll(&watch);
    CHECK(!watch.have_stat);
    rmdir(dir);
}

static void a_hidden_state_line_with_out_of_range_fields_is_refused(void) {
    struct hidden_node node;
    CHECK(parse_hidden_state_line("/dev/input/event9 13 73 18d1 660 0 1004 -", &node));
    CHECK(!parse_hidden_state_line("/dev/input/event9 13 1048576 18d1 660 0 1004 -", &node));
    CHECK(!parse_hidden_state_line("/dev/input/event9 13 -1 18d1 660 0 1004 -", &node));
    CHECK(!parse_hidden_state_line("/dev/input/event9 13 73 18d1 4660 0 1004 -", &node));
    CHECK(!parse_hidden_state_line("/dev/input/event9 13 73 18d1 660 10123 1004 -", &node));
    CHECK(!parse_hidden_state_line("/dev/input/event9 13 73 18d1 660 0 10123 -", &node));
    CHECK(parse_hidden_state_line("/dev/input/event9 13 73 18d1 666 0 1004 -", &node));
    CHECK(node.mode == 0664);
}

static void heal_sweeps_temp_state_files_of_dead_processes(void) {
    char dir[] = "/tmp/daemon_temp_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    pid_t child = fork();
    if (child == 0) {
        _exit(0);
    }
    waitpid(child, NULL, 0);
    char path[300], dead[340], live[340];
    snprintf(path, sizeof(path), "%s/hidden", dir);
    snprintf(dead, sizeof(dead), "%s.tmp.%d", path, (int)child);
    snprintf(live, sizeof(live), "%s.tmp.%d", path, (int)getpid());
    write_file_text(dead, "x");
    write_file_text(live, "x");
    restore_from_state_file_in(path, dir, NULL, 0);
    CHECK(access(dead, F_OK) != 0);
    CHECK(access(live, F_OK) == 0);
    unlink(live);
    rmdir(dir);
}

static void only_the_targets_vendor_marks_a_twin(void) {
    CHECK(hide_vendor_for_target(1, 0x18d1) == 0x18d1);
    CHECK(hide_vendor_for_target(0, 0x18d1) == 0);
}

static void hide_node_never_unlinks_the_target(void) {
    struct test_uinput dev;
    CHECK(create_test_uinput(&dev, 0x18d1) == 0);
    struct stat st;
    CHECK(stat(dev.path, &st) == 0);
    struct hidden_node slot;
    // It passes both other checks (own source, right vendor) and is still refused.
    hide_node(dev.path, &slot, 0x18d1, st.st_rdev, st.st_rdev, NULL, NULL);
    CHECK(access(dev.path, F_OK) == 0);
    CHECK(slot.active == 0);
    destroy_test_uinput(&dev);
}

static void a_dock_pad_never_grabs_the_built_in_pad(void) {
    struct test_uinput dev;
    CHECK(create_test_uinput(&dev, 0x18d1) == 0);
    struct stat st;
    CHECK(stat(dev.path, &st) == 0);
    struct multi_pad_state state;
    multi_pad_init(&state, 0x18d1, st.st_rdev);
    CHECK(multi_pad_start_slot(&state, 2, dev.path, NULL, 0, 0, 0, "", NULL, NULL) != 0);
    CHECK(state.configured_count == 0);
    int probe = open(dev.path, O_RDONLY | O_CLOEXEC);
    CHECK(probe >= 0 && ioctl(probe, EVIOCGRAB, 1) == 0);  // nobody holds it
    close(probe);
    destroy_test_uinput(&dev);
}

static void a_dock_pad_starts_hides_and_shuts_down(void) {
    struct test_uinput source;
    struct test_uinput twin;
    CHECK(create_test_uinput(&source, 0x045e) == 0);
    CHECK(create_test_uinput(&twin, 0x18d1) == 0);
    struct multi_pad_state state;
    multi_pad_init(&state, 0x18d1, 0);
    const char *hide[] = {twin.path};
    CHECK(multi_pad_start_slot(&state, 2, source.path, hide, 1, 0x045e, 0x3001, "", NULL, NULL) == 0);
    CHECK(state.slots[0].active && state.slots[0].uinput_fd >= 0);
    CHECK(access(twin.path, F_OK) != 0);
    CHECK(!multi_pad_slot_available(&state, 2));

    multi_pad_shutdown(&state);
    CHECK(state.slots[0].pad.fd == -1 && state.slots[0].uinput_fd == -1);
    CHECK(access(twin.path, F_OK) == 0);
    int probe = open(source.path, O_RDONLY | O_CLOEXEC);
    CHECK(probe >= 0 && ioctl(probe, EVIOCGRAB, 1) == 0);  // the grab was released
    close(probe);
    destroy_test_uinput(&source);
    destroy_test_uinput(&twin);
}

static void a_disconnected_dock_pad_source_frees_its_slot(void) {
    struct dock_pad_rig rig;
    dock_pad_rig_open(&rig, NULL);
    CHECK(multi_pad_on_source_revents(&rig.state, 0, POLLHUP) == 1);
    CHECK(!rig.state.slots[0].active);
    CHECK(rig.state.slots[0].pad.fd == -1 && rig.state.slots[0].uinput_fd == -1);
    CHECK(multi_pad_slot_available(&rig.state, 2));
    close(rig.source[1]);
    close(rig.sink[0]);
}

static int read_events(int fd, struct input_event *out, int max) {
    ssize_t got = read(fd, out, sizeof(*out) * (size_t)max);
    return got <= 0 ? 0 : (int)(got / (ssize_t)sizeof(*out));
}

static void the_pointer_clicks_and_releases_on_leaving(void) {
    int fds[2];
    CHECK(pipe(fds) == 0);
    fcntl(fds[0], F_SETFL, O_NONBLOCK);
    struct mouse_state m;
    mouse_init(&m);
    m.mode = 1;
    m.uinput_fd = fds[1];
    struct input_event ev = {.type = EV_KEY, .code = BTN_SOUTH, .value = 1};
    struct input_event out[8];
    CHECK(mouse_handle_event(&m, &ev) == MOUSE_ACTION_NONE);
    CHECK(read_events(fds[0], out, 8) == 2 && out[0].code == BTN_LEFT && out[0].value == 1);
    ev.code = BTN_EAST;
    mouse_handle_event(&m, &ev);
    CHECK(read_events(fds[0], out, 8) == 2 && out[0].code == BTN_RIGHT && out[0].value == 1);
    ev.code = BTN_TR;
    CHECK(mouse_handle_event(&m, &ev) == MOUSE_ACTION_TOGGLE_SHADE);
    ev.value = 0;
    CHECK(mouse_handle_event(&m, &ev) == MOUSE_ACTION_NONE);  // the press only
    CHECK(read_events(fds[0], out, 8) == 0);

    mouse_leave(&m);  // both buttons still held
    CHECK(read_events(fds[0], out, 8) == 3);
    CHECK(out[0].code == BTN_LEFT && out[0].value == 0);
    CHECK(out[1].code == BTN_RIGHT && out[1].value == 0);
    CHECK(!m.mode && m.uinput_fd == -1 && !m.left_click_down && !m.right_click_down);
    close(fds[0]);
}

// The last value written for BTN_TOUCH, or -1 if it was not written.
static int touch_written(int fd) {
    struct input_event out[16];
    return last_written(out, read_events(fd, out, 16), BTN_TOUCH);
}

static void leaving_the_mouse_does_not_wait_for_the_touch_to_end(void) {
    struct mirror_state s;
    fresh_state(&s);
    int fds[2];
    CHECK(pipe(fds) == 0);
    fcntl(fds[0], F_SETFL, O_NONBLOCK);
    s.mouse.touch_fd = fds[1];
    CHECK(compute_loop_timeout(&s) == 1000);

    // Only the touch goes out, and the loop is asked to wake when it is due to end.
    long long before = now_ms();
    mouse_leave(&s.mouse);
    CHECK(touch_written(fds[0]) == 1);
    long long due = s.mouse.touch_cancel_at_ms;
    CHECK(due >= before + 40);
    CHECK(compute_loop_timeout(&s) <= 41);
    mouse_cancel_due_touch(&s.mouse, due - 1);
    CHECK(touch_written(fds[0]) == -1);
    mouse_cancel_due_touch(&s.mouse, due);
    CHECK(touch_written(fds[0]) == 0);
    mouse_cancel_due_touch(&s.mouse, due + 1);
    CHECK(touch_written(fds[0]) == -1);  // once
    CHECK(compute_loop_timeout(&s) == 1000);

    // An overdue one is not slept past.
    mouse_leave(&s.mouse);
    s.mouse.touch_cancel_at_ms = now_ms() - 5;
    CHECK(compute_loop_timeout(&s) == 0);
    mouse_cancel_due_touch(&s.mouse, now_ms());
    CHECK(touch_written(fds[0]) == 0);

    // Shutdown waits for it.
    mouse_leave(&s.mouse);
    due = s.mouse.touch_cancel_at_ms;
    mouse_finish_touch(&s.mouse);
    CHECK(now_ms() >= due);
    CHECK(touch_written(fds[0]) == 0);

    // Coming back to the mouse ends it first.
    mouse_leave(&s.mouse);
    CHECK(touch_written(fds[0]) == 1);
    CHECK(mouse_enter(&s.mouse) == 0);
    CHECK(s.mouse.touch_cancel_at_ms == 0);
    CHECK(touch_written(fds[0]) == 0);
    mouse_destroy(&s.mouse);
    close(fds[0]);
}

static void the_restore_plan_limits_are_enforced(void) {
    static char text[16384];
    static struct restore_plan plan;
    size_t used = (size_t)snprintf(text, sizeof(text), "rp6dd-restore 1\n");
    for (int i = 0; i < RESTORE_PLAN_MAX_ENTRIES; i++) {
        used += (size_t)snprintf(text + used, sizeof(text) - used, "setprop\tk%d\t1\n", i);
    }
    CHECK(restore_plan_parse(text, &plan) == RESTORE_LOADED && plan.count == RESTORE_PLAN_MAX_ENTRIES);
    snprintf(text + used, sizeof(text) - used, "setprop\tone.more\t1\n");
    CHECK(restore_plan_parse(text, &plan) == RESTORE_REJECTED && plan.count == 0);

    char key[RESTORE_KEY_MAX + 2];
    char value[RESTORE_VALUE_MAX + 2];
    memset(key, 'k', sizeof(key));
    memset(value, 'v', sizeof(value));
    key[RESTORE_KEY_MAX] = '\0';
    value[RESTORE_VALUE_MAX] = '\0';
    snprintf(text, sizeof(text), "rp6dd-restore 1\nsetprop\t%s\t%s\n", key, value);
    CHECK(restore_plan_parse(text, &plan) == RESTORE_LOADED);
    snprintf(text, sizeof(text), "rp6dd-restore 1\nsetprop\t%sk\t1\n", key);
    CHECK(restore_plan_parse(text, &plan) == RESTORE_REJECTED);
    snprintf(text, sizeof(text), "rp6dd-restore 1\nsetprop\tk\t%sv\n", value);
    CHECK(restore_plan_parse(text, &plan) == RESTORE_REJECTED);

    char path[] = "/tmp/restore_limits_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    static const char with_nul[] = "rp6dd-restore 1\n\0setprop\tk\t1\n";
    CHECK(write(fd, with_nul, sizeof(with_nul) - 1) == (ssize_t)(sizeof(with_nul) - 1));
    CHECK(restore_plan_load(path, &plan) == RESTORE_REJECTED);
    memset(text, '\n', sizeof(text));
    memcpy(text, "rp6dd-restore 1\n", 16);
    CHECK(ftruncate(fd, 0) == 0 && pwrite(fd, text, 9000, 0) == 9000);
    CHECK(restore_plan_load(path, &plan) == RESTORE_REJECTED);
    close(fd);
    unlink(path);
}

static void golden_source_identity_parses(void) {
    char *argv[64];
    argv[0] = "input_mirror";
    int argc = 1 + golden_lines(read_golden("launch-args-identity.txt"), argv + 1, 63);
    struct daemon_args args;
    CHECK(parse_args(argc, argv, &args) == 0);
    CHECK(args.source_vendor == 0x2dc8 && args.source_product == 0x3106);
    CHECK(strcmp(args.source_uniq, "built-in") == 0);
    CHECK(args.extra_source_count == 1);
    CHECK(args.extra_sources[0].vendor == 0x045e && args.extra_sources[0].product == 0x028e);
    CHECK(strcmp(args.extra_sources[0].uniq, "pad-2") == 0);
    CHECK(args.extra_sources[0].hide_count == 1);

    char *lines[2];
    CHECK(golden_lines(read_golden("add-extra-identity.txt"), lines, 2) == 1);
    char payload[CONTROL_LINE_MAX];
    CHECK(parse_control_line(lines[0], payload, sizeof(payload)) == CONTROL_ADD_EXTRA);
    struct add_extra_request request;
    CHECK(parse_add_extra(payload, &request) == 0);
    CHECK(request.slot == 3 && request.vendor == 0x045e && request.product == 0x028e);
    CHECK(strcmp(request.uniq, "pad-3") == 0);
    CHECK(request.hide_count == 1 && strcmp(request.hide_paths[0], "/dev/input/event15") == 0);
}

// What the kernel does for EVIOCGUNIQ: the bytes copied on success, -1 and errno otherwise.
static const char *fake_uniq = NULL;
static int fake_uniq_errno = 0;
static int report_fake_uniq(int fd, char *buf, size_t size) {
    (void)fd;
    if (fake_uniq == NULL) {
        errno = fake_uniq_errno;
        return -1;
    }
    snprintf(buf, size, "%s", fake_uniq);
    errno = EBADF;  // stale on success: only the return value may be read
    return (int)strlen(buf) + 1;
}

static void source_identity_checks_the_unique_string(void) {
    struct test_uinput dev;
    CHECK(create_test_uinput(&dev, 0x045e) == 0);
    int fd = open(dev.path, O_RDONLY | O_CLOEXEC);
    CHECK(fd >= 0);

    // A uinput device has no unique string, like the firmware's copy of a pad.
    CHECK(confirm_source_identity(fd, 0x045e, 0x3001, "aa:bb:cc:01:02:03") == 0);
    CHECK(confirm_source_identity(fd, 0x045e, 0x0001, "aa:bb:cc:01:02:03") != 0);

    read_uniq = report_fake_uniq;
    fake_uniq = "AA:BB:CC:01:02:03";
    CHECK(confirm_source_identity(fd, 0x045e, 0x3001, "aa:bb:cc:01:02:03") == 0);
    CHECK(confirm_source_identity(fd, 0x045e, 0x3001, "aa:bb:cc:ff:ff:ff") != 0);
    fake_uniq = NULL;
    fake_uniq_errno = EFAULT;
    CHECK(confirm_source_identity(fd, 0x045e, 0x3001, "aa:bb:cc:01:02:03") != 0);
    read_uniq = ioctl_uniq;

    close(fd);
    destroy_test_uinput(&dev);
}

#define TWIN_TEST_PAD "rp6-host-test-twins"
#define TWIN_VENDOR 0x18d1

// Hide a real pad's own node, as the daemon does when the firmware has not twinned it.
static void hide_real_pad(const struct test_uinput *dev, struct hidden_node *slot) {
    struct stat st;
    CHECK(stat(dev->path, &st) == 0);
    hide_node(dev->path, slot, TWIN_VENDOR, st.st_rdev, 0, NULL, NULL);
    CHECK(slot->active == 1);
    CHECK(access(dev->path, F_OK) != 0);
}

static void another_pads_twin_does_not_keep_a_pad_hidden(void) {
    struct test_uinput first;
    struct test_uinput twin;
    struct test_uinput second;
    CHECK(create_named_test_uinput(&first, 0x045e, TWIN_TEST_PAD) == 0);
    CHECK(create_named_test_uinput(&twin, TWIN_VENDOR, TWIN_TEST_PAD) == 0);
    CHECK(create_named_test_uinput(&second, 0x045e, TWIN_TEST_PAD) == 0);

    struct hidden_node slot;
    hide_real_pad(&second, &slot);
    restore_hidden_nodes(&slot, 1);
    CHECK(access(second.path, F_OK) == 0);
    CHECK(slot.active == 0);

    destroy_test_uinput(&second);
    destroy_test_uinput(&twin);
    destroy_test_uinput(&first);
}

static void a_pad_the_firmware_republished_stays_hidden(void) {
    struct test_uinput pad;
    struct test_uinput other;
    struct test_uinput other_twin;
    struct test_uinput twin;
    CHECK(create_named_test_uinput(&pad, 0x045e, TWIN_TEST_PAD) == 0);
    CHECK(create_named_test_uinput(&other, 0x045e, TWIN_TEST_PAD) == 0);
    CHECK(create_named_test_uinput(&other_twin, TWIN_VENDOR, TWIN_TEST_PAD) == 0);

    struct hidden_node slot;
    hide_real_pad(&pad, &slot);
    // Twinned after it was hidden; the later pad already has its own.
    CHECK(create_named_test_uinput(&twin, TWIN_VENDOR, TWIN_TEST_PAD) == 0);
    restore_hidden_nodes(&slot, 1);
    CHECK(access(pad.path, F_OK) != 0);
    CHECK(slot.active == 0);

    destroy_test_uinput(&twin);
    destroy_test_uinput(&other_twin);
    destroy_test_uinput(&other);
    destroy_test_uinput(&pad);
}

static void capture_and_monitor_sessions_expire(void) {
    struct capture c;
    memset(&c, 0, sizeof(c));
    CHECK(!capture_expired(&c, 100000));  // nothing open
    capture_begin(&c, CAPTURE_PRESS, 1000);
    CHECK(!capture_expired(&c, 1000 + 29999));
    CHECK(capture_expired(&c, 1000 + 30000));

    struct multi_pad_state state;
    multi_pad_init(&state, 0x18d1, 0);
    state.configured_count = 2;
    capture_begin(&state.slots[0].capture, CAPTURE_PRESS, 1000);
    monitor_begin(&state.slots[1].capture, 1000);
    multi_pad_expire_sessions(&state, 1000 + 29999);
    CHECK(state.slots[0].capture.want == CAPTURE_PRESS && state.slots[1].capture.monitoring);
    multi_pad_expire_sessions(&state, 1000 + 30000);
    CHECK(state.slots[0].capture.want == CAPTURE_OFF && !state.slots[1].capture.monitoring);
}

static void only_a_fifo_is_taken_as_the_control_channel(void) {
    char dir[] = "/tmp/daemon_fifo_XXXXXX";
    CHECK(mkdtemp(dir) != NULL);
    char plain[128], fifo[128];
    snprintf(plain, sizeof(plain), "%s/plain", dir);
    snprintf(fifo, sizeof(fifo), "%s/fifo", dir);
    write_file_text(plain, "reload\n");
    CHECK(open_control_fifo(plain) == -1);
    CHECK(mkfifo(fifo, 0600) == 0);
    int fd = open_control_fifo(fifo);
    CHECK(fd >= 0);
    close(fd);
    unlink(plain);
    unlink(fifo);
    rmdir(dir);
}

static void a_capture_step_holds_the_pointer_still(void) {
    struct mirror_state s;
    fresh_state(&s);
    int fds[2];
    CHECK(pipe(fds) == 0);
    fcntl(fds[0], F_SETFL, O_NONBLOCK);
    s.mouse.mode = 1;
    s.mouse.uinput_fd = fds[1];
    s.mouse.left_x = (struct axis){.code = ABS_X, .present = 1, .center = 0, .half_range = 32767, .raw = 32767};
    struct input_event out[32];

    capture_begin(&s.capture, CAPTURE_PRESS, now_ms());
    drive_pointer(&s);
    CHECK(read(fds[0], out, sizeof(out)) < 0);
    CHECK(compute_loop_timeout(&s) == 1000);  // nothing to draw, so the loop may idle

    capture_end(&s.capture);
    CHECK(compute_loop_timeout(&s) == (int)MOUSE_FRAME_INTERVAL_MS);
    for (int i = 0; i < 4; i++) {  // a frame moves a fraction of a pixel at first
        s.mouse.last_frame_ms = 0;
        drive_pointer(&s);
    }
    CHECK(read(fds[0], out, sizeof(out)) > 0);
    close(fds[0]);
    close(fds[1]);
}

static int apply_one(struct mapping_table *table, const struct axis_range *source, const struct axis_range *target,
                     unsigned short type, unsigned short code, int value, struct input_event *out) {
    struct input_event in = {.type = type, .code = code, .value = value};
    return mapping_apply(table, source, target, &in, out, MAX_MAPPED_EVENTS, NULL);
}

static void a_trigger_as_a_button_has_hysteresis(void) {
    struct axis_range axes[ABS_CNT];
    memset(axes, 0, sizeof(axes));
    axes[ABS_Z] = (struct axis_range){1, 0, 100, 0};
    struct mapping_table table;
    memset(&table, 0, sizeof(table));
    struct binding pull = trigger_to_button();
    mapping_load(&table, &pull, 1);
    struct input_event out[MAX_MAPPED_EVENTS];

    CHECK(apply_one(&table, axes, axes, EV_ABS, ABS_Z, 54, out) == 0);
    CHECK(apply_one(&table, axes, axes, EV_ABS, ABS_Z, 55, out) == 1 && out[0].type == EV_KEY && out[0].value == 1);
    CHECK(apply_one(&table, axes, axes, EV_ABS, ABS_Z, 46, out) == 0);  // between the two thresholds
    CHECK(apply_one(&table, axes, axes, EV_ABS, ABS_Z, 45, out) == 1 && out[0].code == BTN_TR && out[0].value == 0);
    CHECK(apply_one(&table, axes, axes, EV_ABS, ABS_Z, 0, out) == 0);
}

static int written_for(struct mirror_state *s, unsigned short type, unsigned short code, int value) {
    struct input_event out[8];
    forward(s, type, code, value);
    return last_written(out, read_target(out, 8), BTN_SOUTH);
}

static void a_shared_button_stays_down_until_every_control_lets_go(void) {
    struct mirror_state s;
    fresh_state(&s);
    struct binding onto_a = {BIND_KEY, BTN_EAST, 0, BIND_KEY, BTN_SOUTH, 0};
    mapping_load(&s.mapping, &onto_a, 1);

    // The remapped button lets go first, then the button's own.
    CHECK(written_for(&s, EV_KEY, BTN_SOUTH, 1) == 1);
    CHECK(written_for(&s, EV_KEY, BTN_EAST, 1) == 1);
    CHECK(written_for(&s, EV_KEY, BTN_EAST, 0) == -1);
    CHECK(s.key_down[BTN_SOUTH] == 1);
    CHECK(written_for(&s, EV_KEY, BTN_SOUTH, 0) == 0);

    // And the other way round.
    written_for(&s, EV_KEY, BTN_SOUTH, 1);
    written_for(&s, EV_KEY, BTN_EAST, 1);
    CHECK(written_for(&s, EV_KEY, BTN_SOUTH, 0) == -1);
    CHECK(written_for(&s, EV_KEY, BTN_EAST, 0) == 0);

    // A release that never arrived is cleared by that control's next press and release.
    CHECK(written_for(&s, EV_KEY, BTN_EAST, 1) == 1);
    CHECK(written_for(&s, EV_KEY, BTN_EAST, 1) == 1);
    CHECK(written_for(&s, EV_KEY, BTN_EAST, 0) == 0);

    // Entering mouse mode or a capture lets go of everything and remembers none of it.
    written_for(&s, EV_KEY, BTN_SOUTH, 1);
    written_for(&s, EV_KEY, BTN_EAST, 1);
    release_target_holds(&s);
    struct input_event out[8];
    CHECK(last_written(out, read_target(out, 8), BTN_SOUTH) == 0);
    CHECK(written_for(&s, EV_KEY, BTN_EAST, 1) == 1);
    CHECK(written_for(&s, EV_KEY, BTN_EAST, 0) == 0);
}

static void a_repeat_does_not_let_a_shared_button_go(void) {
    struct mirror_state s;
    fresh_state(&s);
    struct binding onto_a = {BIND_KEY, BTN_EAST, 0, BIND_KEY, BTN_SOUTH, 0};
    mapping_load(&s.mapping, &onto_a, 1);

    written_for(&s, EV_KEY, BTN_SOUTH, 1);
    written_for(&s, EV_KEY, BTN_EAST, 1);
    written_for(&s, EV_KEY, BTN_EAST, 2);
    CHECK(written_for(&s, EV_KEY, BTN_SOUTH, 0) == -1);
    CHECK(written_for(&s, EV_KEY, BTN_EAST, 0) == 0);
}

static void a_stick_held_at_start_still_centres_when_a_remap_shares_it(void) {
    struct axis_range source[ABS_CNT];
    struct axis_range target[ABS_CNT];
    memset(source, 0, sizeof(source));
    memset(target, 0, sizeof(target));
    // Held well to the right when the daemon read its rest.
    source[ABS_X] = (struct axis_range){1, -32767, 32767, 20000};
    target[ABS_X] = (struct axis_range){1, -32767, 32767, 0};
    struct binding halves[2] = {{BIND_HALF, ABS_X, -1, BIND_HALF, ABS_X, -1},
                                {BIND_HALF, ABS_X, 1, BIND_HALF, ABS_X, 1}};
    struct mapping_table table;
    memset(&table, 0, sizeof(table));
    mapping_load(&table, halves, 2);

    struct input_event in = {.type = EV_ABS, .code = ABS_X, .value = 0};
    struct input_event out[MAX_MAPPED_EVENTS];
    int bound = 0;
    int n = mapping_apply(&table, source, target, &in, out, MAX_MAPPED_EVENTS, &bound);
    CHECK(n > 0);
    CHECK(out[n - 1].value == 0);
}

static void two_remaps_and_a_trigger_share_a_button(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.pad.axes[ABS_Z] = (struct axis_range){1, 0, 255, 0};
    struct binding onto_a[] = {{BIND_KEY, BTN_NORTH, 0, BIND_KEY, BTN_SOUTH, 0},
                               {BIND_KEY, BTN_WEST, 0, BIND_KEY, BTN_SOUTH, 0},
                               {BIND_HALF, ABS_Z, 1, BIND_KEY, BTN_SOUTH, 0}};
    mapping_load(&s.mapping, onto_a, 3);

    CHECK(written_for(&s, EV_KEY, BTN_NORTH, 1) == 1);
    CHECK(written_for(&s, EV_KEY, BTN_WEST, 1) == 1);
    CHECK(written_for(&s, EV_ABS, ABS_Z, 255) == 1);
    CHECK(written_for(&s, EV_KEY, BTN_NORTH, 0) == -1);
    CHECK(written_for(&s, EV_ABS, ABS_Z, 0) == -1);
    CHECK(written_for(&s, EV_KEY, BTN_WEST, 0) == 0);
}

static void the_face_button_swap_shares_buttons_too(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.swap_nintendo_layout = 1;
    // Unbound EAST is swapped onto SOUTH; NORTH is remapped there.
    struct binding onto_a = {BIND_KEY, BTN_NORTH, 0, BIND_KEY, BTN_SOUTH, 0};
    mapping_load(&s.mapping, &onto_a, 1);

    CHECK(written_for(&s, EV_KEY, BTN_EAST, 1) == 1);
    CHECK(written_for(&s, EV_KEY, BTN_NORTH, 1) == 1);
    CHECK(written_for(&s, EV_KEY, BTN_EAST, 0) == -1);
    CHECK(written_for(&s, EV_KEY, BTN_NORTH, 0) == 0);
}

static void analog_bindings_flip_and_combine(void) {
    struct axis_range axes[ABS_CNT];
    memset(axes, 0, sizeof(axes));
    axes[ABS_X] = (struct axis_range){1, -100, 100, 0};
    axes[ABS_Y] = (struct axis_range){1, -100, 100, 0};
    axes[ABS_Z] = (struct axis_range){1, 0, 100, 0};
    axes[ABS_RZ] = (struct axis_range){1, 0, 100, 0};
    struct mapping_table table;
    memset(&table, 0, sizeof(table));
    struct input_event out[MAX_MAPPED_EVENTS];

    struct binding flipped = {BIND_AXIS, ABS_Y, 1, BIND_AXIS, ABS_X, -1};
    mapping_load(&table, &flipped, 1);
    CHECK(apply_one(&table, axes, axes, EV_ABS, ABS_Y, 60, out) == 1 && out[0].code == ABS_X && out[0].value == -60);

    // Two triggers on the two halves of one stick axis meet in the middle.
    struct binding halves[] = {{BIND_HALF, ABS_Z, 1, BIND_HALF, ABS_X, -1},
                               {BIND_HALF, ABS_RZ, 1, BIND_HALF, ABS_X, 1}};
    mapping_load(&table, halves, 2);
    CHECK(apply_one(&table, axes, axes, EV_ABS, ABS_Z, 100, out) == 1 && out[0].value == -100);
    CHECK(apply_one(&table, axes, axes, EV_ABS, ABS_RZ, 100, out) == 1 && out[0].value == 0);
    CHECK(apply_one(&table, axes, axes, EV_ABS, ABS_Z, 0, out) == 1 && out[0].value == 100);
}

static void a_binding_wins_over_the_face_button_swap(void) {
    struct mirror_state s;
    fresh_state(&s);
    s.swap_nintendo_layout = 1;
    struct input_event out[4];
    forward(&s, EV_KEY, BTN_SOUTH, 1);
    CHECK(read_target(out, 4) == 1 && out[0].code == BTN_EAST);

    struct binding own = {BIND_KEY, BTN_SOUTH, 0, BIND_KEY, BTN_NORTH, 0};
    mapping_load(&s.mapping, &own, 1);
    forward(&s, EV_KEY, BTN_SOUTH, 1);
    CHECK(read_target(out, 4) == 1 && out[0].code == BTN_NORTH);
}

static void the_keeper_runs_a_command_and_reports_its_exit(void) {
    char *succeeds[] = {"/bin/true", NULL};
    char *fails[] = {"/bin/false", NULL};
    char *missing[] = {"/nonexistent/settings", NULL};
    CHECK(restore_run_command(succeeds) == 0);
    CHECK(restore_run_command(fails) == -1);
    CHECK(restore_run_command(missing) == -1);
}

static void a_shell_command_runs_at_normal_priority(void) {
    char path[] = "/tmp/daemon_nice_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    close(fd);
    pid_t child = fork();
    CHECK(child >= 0);
    if (child == 0) {
        // The daemon's own -20 where that is allowed, or any other value that is not normal.
        int daemon_nice = -20;
        if (setpriority(PRIO_PROCESS, 0, daemon_nice) != 0) {
            daemon_nice = 5;
            if (setpriority(PRIO_PROCESS, 0, daemon_nice) != 0) _exit(2);
        }
        char command[128];
        snprintf(command, sizeof(command), "echo \"nice $(nice).\" > %s", path);
        run_detached(command);
        _exit(getpriority(PRIO_PROCESS, 0) == daemon_nice ? 0 : 1);  // its own stays
    }
    int status = 0;
    waitpid(child, &status, 0);
    CHECK(WIFEXITED(status) && WEXITSTATUS(status) == 0);
    CHECK(file_gets(path, "nice 0."));
    unlink(path);
}

static void control_refuses_a_line_its_payload_cannot_hold(void) {
    int fds[2];
    CHECK(pipe(fds) == 0);
    fcntl(fds[0], F_SETFL, O_NONBLOCK);
    struct control_event cmds[8];
    char line[CONTROL_LINE_MAX + 16];
    memset(line, ' ', sizeof(line));
    memcpy(line, "add-extra 2", 11);
    // One byte too long, with the path at the end: cut to fit, it would name another node.
    const char *path = "/dev/input/event12";
    memcpy(line + CONTROL_LINE_MAX - strlen(path), path, strlen(path));
    line[CONTROL_LINE_MAX] = '\n';
    CHECK(write(fds[1], line, CONTROL_LINE_MAX + 1) == CONTROL_LINE_MAX + 1);
    CHECK(write(fds[1], "reload\n", 7) == 7);
    CHECK(drain_control(fds[0], cmds, 8) == 1);
    CHECK(cmds[0].command == CONTROL_RELOAD);
    close(fds[0]);
    close(fds[1]);
}

// --- The daemon itself, run in a child and driven as the app and the pads drive it. ---

struct e2e {
    char dir[64];
    char pid[96], heartbeat[96], hidden[96], fifo[96], capture[96], config[96], commands[96];
    struct test_uinput source, target, twin, extra;
    int target_reader;
    int control;
    pid_t child;
};

static char e2e_command_log[96];
static void log_command(const char *command) {
    write_file_text(e2e_command_log, command);
}

static void e2e_open(struct e2e *e) {
    memset(e, 0, sizeof(*e));
    strcpy(e->dir, "/tmp/daemon_e2e_XXXXXX");
    CHECK(mkdtemp(e->dir) != NULL);
    snprintf(e->pid, sizeof(e->pid), "%s/pid", e->dir);
    snprintf(e->heartbeat, sizeof(e->heartbeat), "%s/heartbeat", e->dir);
    snprintf(e->hidden, sizeof(e->hidden), "%s/hidden", e->dir);
    snprintf(e->fifo, sizeof(e->fifo), "%s/control", e->dir);
    snprintf(e->capture, sizeof(e->capture), "%s/capture", e->dir);
    snprintf(e->config, sizeof(e->config), "%s/config", e->dir);
    snprintf(e->commands, sizeof(e->commands), "%s/commands", e->dir);
    CHECK(mkfifo(e->fifo, 0600) == 0);
    CHECK(create_test_uinput(&e->source, 0x045e) == 0);
    CHECK(create_test_uinput(&e->target, 0x18d1) == 0);
    CHECK(create_test_uinput(&e->twin, 0x18d1) == 0);
    CHECK(create_test_uinput(&e->extra, 0x054c) == 0);
    e->target_reader = open(e->target.path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
    CHECK(e->target_reader >= 0);
    e->control = -1;
}

// Run main() with the given source and target plus [more], a NULL-terminated list.
static void e2e_start(struct e2e *e, const char *source, const char *const *more) {
    const char *argv[32] = {"input_mirror", source, e->target.path, "--pid-file", e->pid,
                            "--heartbeat-file", e->heartbeat, "--hidden-state-file", e->hidden,
                            "--control-fifo", e->fifo, "--capture-file", e->capture,
                            "--hide-node", e->twin.path};
    int argc = 15;
    for (int i = 0; more != NULL && more[i] != NULL; i++) {
        argv[argc++] = more[i];
    }
    fflush(NULL);
    e->child = fork();
    CHECK(e->child >= 0);
    if (e->child == 0) {
        keep_running = 1;
        owner_gone = 0;
        capture_idle_timeout_ms = 1500;
        snprintf(e2e_command_log, sizeof(e2e_command_log), "%s", e->commands);
        run_command = log_command;
        _exit(input_mirror_main(argc, (char **)argv));
    }
}

// The child's exit status, or -1 if it had to be killed.
static int e2e_wait(struct e2e *e) {
    long long deadline = now_ms() + TEST_WAIT_MS;
    int status = 0;
    while (waitpid(e->child, &status, WNOHANG) == 0) {
        if (now_ms() >= deadline) {
            kill(e->child, SIGKILL);
            waitpid(e->child, &status, 0);
            return -1;
        }
        usleep(1000);
    }
    return WIFEXITED(status) ? WEXITSTATUS(status) : -1;
}

static void e2e_close(struct e2e *e) {
    close(e->target_reader);
    if (e->control >= 0) close(e->control);
    destroy_test_uinput(&e->source);
    destroy_test_uinput(&e->target);
    destroy_test_uinput(&e->twin);
    destroy_test_uinput(&e->extra);
    const char *files[] = {e->pid, e->heartbeat, e->hidden, e->fifo, e->capture, e->config, e->commands};
    for (size_t i = 0; i < sizeof(files) / sizeof(files[0]); i++) {
        unlink(files[i]);
    }
    rmdir(e->dir);
}

static void press(const struct test_uinput *dev, unsigned short code, int value) {
    struct input_event ev[2];
    memset(ev, 0, sizeof(ev));
    ev[0].type = EV_KEY;
    ev[0].code = code;
    ev[0].value = value;
    ev[1].type = EV_SYN;
    ev[1].code = SYN_REPORT;
    CHECK(write(dev->fd, ev, sizeof(ev)) == (ssize_t)sizeof(ev));
}

// Wait up to [ms] for the next button change `reader` receives.
static int reader_saw(int reader, unsigned short code, int value, int ms) {
    long long deadline = now_ms() + ms;
    while (now_ms() < deadline) {
        struct input_event ev;
        if (read(reader, &ev, sizeof(ev)) != (ssize_t)sizeof(ev)) {
            usleep(1000);
        } else if (ev.type == EV_KEY) {
            return ev.code == code && ev.value == value;
        }
    }
    return 0;
}

static int target_saw(struct e2e *e, unsigned short code, int value, int ms) {
    return reader_saw(e->target_reader, code, value, ms);
}

static void send_line(struct e2e *e, const char *line) {
    if (e->control < 0) {
        e->control = open(e->fifo, O_WRONLY | O_CLOEXEC);
    }
    CHECK(write(e->control, line, strlen(line)) == (ssize_t)strlen(line));
}

static int file_gets(const char *path, const char *text) {
    long long deadline = now_ms() + TEST_WAIT_MS;
    while (now_ms() < deadline) {
        char body[1024] = {0};
        int fd = open(path, O_RDONLY);
        if (fd >= 0) {
            (void)!read(fd, body, sizeof(body) - 1);
            close(fd);
            if (strstr(body, text) != NULL) return 1;
        }
        usleep(1000);
    }
    return 0;
}

static int is_grabbed(const char *path) {
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return 0;
    int grabbed = ioctl(fd, EVIOCGRAB, 1) != 0 && errno == EBUSY;
    close(fd);  // releases a grab this took
    return grabbed;
}

static int gone_within(const char *path, int ms) {
    long long deadline = now_ms() + ms;
    while (access(path, F_OK) == 0 && now_ms() < deadline) {
        usleep(1000);
    }
    return access(path, F_OK) != 0;
}

static void the_daemon_runs_a_session_from_grab_to_exit(void) {
    struct e2e e;
    e2e_open(&e);
    const char *more[] = {"--select-r1-home", "--select-l1-back", "--virtual-mouse", NULL};
    e2e_start(&e, e.source.path, more);
    wait_for_path(e.heartbeat);
    CHECK(gone_within(e.twin.path, TEST_WAIT_MS));
    CHECK(file_gets(e.hidden, e.twin.path));
    CHECK(is_grabbed(e.source.path));

    press(&e.source, BTN_TR, 1);
    CHECK(target_saw(&e, BTN_TR, 1, TEST_WAIT_MS));

    // Opening a step lets go of what the built-in pad holds, then records instead of forwarding.
    send_line(&e, "capture button\n");
    CHECK(target_saw(&e, BTN_TR, 0, TEST_WAIT_MS));
    press(&e.source, BTN_TR, 0);
    press(&e.source, BTN_SOUTH, 1);
    CHECK(file_gets(e.capture, "button 304"));
    press(&e.source, BTN_SOUTH, 0);
    CHECK(!target_saw(&e, BTN_SOUTH, 1, 100));

    // Nothing renews it, so it expires and forwarding resumes.
    usleep(2800 * 1000);
    press(&e.source, BTN_SOUTH, 1);
    CHECK(target_saw(&e, BTN_SOUTH, 1, TEST_WAIT_MS));
    press(&e.source, BTN_SOUTH, 0);
    CHECK(target_saw(&e, BTN_SOUTH, 0, TEST_WAIT_MS));

    // A Select held into a step is forgotten: R1 afterwards is not the Home shortcut.
    press(&e.source, BTN_SELECT, 1);
    CHECK(target_saw(&e, BTN_SELECT, 1, TEST_WAIT_MS));
    send_line(&e, "capture press\n");
    CHECK(target_saw(&e, BTN_SELECT, 0, TEST_WAIT_MS));
    send_line(&e, "capture off\n");
    usleep(100 * 1000);
    press(&e.source, BTN_TR, 1);
    CHECK(target_saw(&e, BTN_TR, 1, TEST_WAIT_MS));
    usleep((useconds_t)(HOME_COMBO_HOLD_MS + 300) * 1000);
    CHECK(access(e.commands, F_OK) != 0);
    press(&e.source, BTN_TR, 0);
    CHECK(target_saw(&e, BTN_TR, 0, TEST_WAIT_MS));
    press(&e.source, BTN_SELECT, 0);  // the target already saw it released

    // Select+L1 held sends Back: the flag reaches the daemon and the main loop runs the hold.
    press(&e.source, BTN_SELECT, 1);
    CHECK(target_saw(&e, BTN_SELECT, 1, TEST_WAIT_MS));
    press(&e.source, BTN_TL, 1);
    CHECK(target_saw(&e, BTN_TL, 1, TEST_WAIT_MS));
    CHECK(file_gets(e.commands, "input keyevent 4"));
    press(&e.source, BTN_TL, 0);
    CHECK(target_saw(&e, BTN_TL, 0, TEST_WAIT_MS));

    // Then R1 with Select still held goes Home.
    press(&e.source, BTN_TR, 1);
    CHECK(target_saw(&e, BTN_TR, 1, TEST_WAIT_MS));
    CHECK(file_gets(e.commands, "input keyevent 3"));
    press(&e.source, BTN_TR, 0);
    CHECK(target_saw(&e, BTN_TR, 0, TEST_WAIT_MS));
    press(&e.source, BTN_SELECT, 0);
    CHECK(target_saw(&e, BTN_SELECT, 0, TEST_WAIT_MS));

    // Entering mouse mode releases held buttons; leaving it resumes forwarding.
    press(&e.source, BTN_TR, 1);
    CHECK(target_saw(&e, BTN_TR, 1, TEST_WAIT_MS));
    press(&e.source, BTN_THUMBL, 1);
    CHECK(target_saw(&e, BTN_THUMBL, 1, TEST_WAIT_MS));
    press(&e.source, BTN_THUMBR, 1);
    CHECK(target_saw(&e, BTN_THUMBR, 1, TEST_WAIT_MS));
    int released = 0;
    long long deadline = now_ms() + TEST_WAIT_MS;
    while (released < 3 && now_ms() < deadline) {
        struct input_event ev;
        if (read(e.target_reader, &ev, sizeof(ev)) == (ssize_t)sizeof(ev)) {
            released += ev.type == EV_KEY && ev.value == 0;
        }
    }
    CHECK(released == 3);

    // In the mouse, R1 with Select held is the Home shortcut and leaves the shade alone.
    press(&e.source, BTN_TR, 0);
    press(&e.source, BTN_SELECT, 1);
    press(&e.source, BTN_TR, 1);
    press(&e.source, BTN_TR, 0);
    press(&e.source, BTN_SELECT, 0);
    // The same when R1 goes down first.
    press(&e.source, BTN_TR, 1);
    press(&e.source, BTN_SELECT, 1);
    press(&e.source, BTN_SELECT, 0);
    press(&e.source, BTN_TR, 0);
    CHECK(!file_gets(e.commands, "cmd statusbar"));
    press(&e.source, BTN_TR, 1);
    press(&e.source, BTN_TR, 0);
    CHECK(file_gets(e.commands, "cmd statusbar expand-notifications"));

    // A pad that joins later gets its own Dock Pad and capture session.
    char line[160];
    snprintf(line, sizeof(line), "add-extra 2 %s\n", e.extra.path);
    send_line(&e, line);
    send_line(&e, "slot-capture 2 button\n");
    deadline = now_ms() + TEST_WAIT_MS;
    while (!is_grabbed(e.extra.path) && now_ms() < deadline) {
        usleep(10 * 1000);
    }
    CHECK(is_grabbed(e.extra.path));
    CHECK(unlink(e.capture) == 0);
    usleep(100 * 1000);
    press(&e.extra, BTN_SOUTH, 1);
    CHECK(file_gets(e.capture, "button 304"));

    // The pad goes away: the daemon leaves and puts everything back.
    destroy_test_uinput(&e.source);
    CHECK(e2e_wait(&e) == 0);
    CHECK(access(e.twin.path, F_OK) == 0);
    CHECK(access(e.pid, F_OK) != 0);
    CHECK(access(e.heartbeat, F_OK) != 0);
    CHECK(access(e.hidden, F_OK) != 0);
    CHECK(!is_grabbed(e.extra.path));
    e2e_close(&e);
}

static void the_daemon_refuses_the_built_in_pad_and_a_stranger(void) {
    struct e2e e;
    e2e_open(&e);
    e2e_start(&e, e.target.path, NULL);
    CHECK(e2e_wait(&e) == EXIT_FAILURE);
    CHECK(access(e.twin.path, F_OK) == 0);

    const char *other[] = {"--source-vendor", "1234", "--source-product", "5678", NULL};
    e2e_start(&e, e.source.path, other);
    CHECK(e2e_wait(&e) == EXIT_FAILURE);
    CHECK(access(e.twin.path, F_OK) == 0);
    CHECK(access(e.pid, F_OK) != 0);
    e2e_close(&e);
}

// Open "Dock Pad [slot]" as a game does, and note its event name. -1 while there is none.
static int open_named_device(const char *wanted, char *event_name, size_t size) {
    long long deadline = now_ms() + TEST_WAIT_MS;
    while (now_ms() < deadline) {
        DIR *dir = opendir("/sys/class/input");
        struct dirent *entry;
        while (dir != NULL && (entry = readdir(dir)) != NULL) {
            char name_path[300];
            char name[64];
            char path[64];
            snprintf(name_path, sizeof(name_path), "/sys/class/input/%.200s/device/name", entry->d_name);
            if (strncmp(entry->d_name, "event", 5) == 0 && read_sys_line(name_path, name, sizeof(name)) == 0 &&
                strcmp(name, wanted) == 0 && ensure_event_node(entry->d_name, path, sizeof(path)) == 0) {
                snprintf(event_name, size, "%.31s", entry->d_name);
                closedir(dir);
                return open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
            }
        }
        if (dir != NULL) closedir(dir);
        usleep(1000);
    }
    return -1;
}

static int open_dock_pad(int slot, char *event_name, size_t size) {
    char wanted[32];
    snprintf(wanted, sizeof(wanted), "Dock Pad %d", slot);
    return open_named_device(wanted, event_name, size);
}

static void send_arrange(struct e2e *e, const char *mode, const char *one, const char *two, const char *three) {
    char line[256];
    snprintf(line, sizeof(line), "arrange %s %s %s %s -\n", mode, one, two, three);
    send_line(e, line);
}

static int players_are(struct e2e *e, const char *mode, const char *one, const char *two, const char *three) {
    char line[256];
    snprintf(line, sizeof(line), "players %s %s %s %s -\n", mode, one, two, three);
    return file_gets(e->heartbeat, line);
}

// A press of the A button on `pad` arrives as `code` at `reader`.
static int press_arrives(const struct test_uinput *pad, int reader, unsigned short code) {
    press(pad, BTN_SOUTH, 1);
    int down = reader_saw(reader, code, 1, TEST_WAIT_MS);
    press(pad, BTN_SOUTH, 0);
    return down && reader_saw(reader, code, 0, TEST_WAIT_MS);
}

// Three players: the source hides itself and its twin, Player 2 hides itself, Player 3 hides nothing.
struct three_players {
    struct e2e e;
    struct test_uinput third;
    int pads[2];
    char names[2][32];
};

static void three_players_open(struct three_players *t, const char *flag) {
    e2e_open(&t->e);
    // Named apart from the built-in pad: under its name they would pass for pads the firmware copied,
    // which stay hidden.
    destroy_test_uinput(&t->e.source);
    destroy_test_uinput(&t->e.extra);
    CHECK(create_named_test_uinput(&t->e.source, 0x045e, "Pad A") == 0);
    CHECK(create_named_test_uinput(&t->e.extra, 0x054c, "Pad B") == 0);
    CHECK(create_named_test_uinput(&t->third, 0x057e, "Pad C") == 0);
    write_file_text(t->e.config, "{\"generation\": 1, \"mapping\": {\"bindings_2\": [[0, 304, 0, 0, 305, 0]]}}");
    const char *more[] = {"--hide-node", t->e.source.path, "--config-file", t->e.config,
                          "--extra-source", t->e.extra.path, "--slot", "2", "--extra-hide-node", t->e.extra.path,
                          "--extra-source", t->third.path, "--slot", "3", flag, NULL};
    e2e_start(&t->e, t->e.source.path, more);
    for (int i = 0; i < 2; i++) {
        t->pads[i] = open_dock_pad(2 + i, t->names[i], sizeof(t->names[i]));
        CHECK(t->pads[i] >= 0);
    }
    CHECK(players_are(&t->e, flag != NULL && strcmp(flag, "--primary-paused") == 0 ? "pause" : "forward", t->e.source.path, t->e.extra.path, t->third.path));
}

static void three_players_close(struct three_players *t) {
    close(t->pads[0]);
    close(t->pads[1]);
    destroy_test_uinput(&t->third);
    e2e_close(&t->e);
}

static void dock_pads_are_the_same(const struct three_players *t) {
    for (int i = 0; i < 2; i++) {
        char name[32] = {0};
        int fd = open_dock_pad(2 + i, name, sizeof(name));
        CHECK(fd >= 0 && strcmp(name, t->names[i]) == 0);
        if (fd >= 0) close(fd);
    }
}

static void controllers_change_seats_without_new_dock_pads(void) {
    struct three_players t;
    three_players_open(&t, NULL);
    struct e2e *e = &t.e;
    const char *a = e->source.path, *b = e->extra.path, *c = t.third.path;
    CHECK(press_arrives(&e->source, e->target_reader, BTN_SOUTH));
    CHECK(press_arrives(&e->extra, t.pads[0], BTN_EAST));

    // Players 1 and 2 swap with a button held on each: both players let go, and the mapping stays with
    // the seat the new config gives it to.
    press(&e->source, BTN_TR, 1);
    CHECK(target_saw(e, BTN_TR, 1, TEST_WAIT_MS));
    press(&e->extra, BTN_TL, 1);
    CHECK(reader_saw(t.pads[0], BTN_TL, 1, TEST_WAIT_MS));
    write_file_text(e->config, "{\"generation\": 2, \"mapping\": {\"bindings\": [[0, 304, 0, 0, 317, 0]]}}");
    send_arrange(e, "forward", b, a, c);
    CHECK(target_saw(e, BTN_TR, 0, TEST_WAIT_MS));
    CHECK(reader_saw(t.pads[0], BTN_TL, 0, TEST_WAIT_MS));
    CHECK(players_are(e, "forward", b, a, c));
    CHECK(file_gets(e->heartbeat, "generation 2\n"));
    press(&e->source, BTN_TR, 0);
    press(&e->extra, BTN_TL, 0);
    while (reader_saw(t.pads[0], BTN_TR, 0, 50) || target_saw(e, BTN_TL, 0, 50)) {
    }
    CHECK(press_arrives(&e->extra, e->target_reader, BTN_THUMBL));
    CHECK(press_arrives(&e->source, t.pads[0], BTN_SOUTH));

    // All three move at once.
    send_arrange(e, "forward", c, b, a);
    CHECK(players_are(e, "forward", c, b, a));
    CHECK(press_arrives(&t.third, e->target_reader, BTN_THUMBL));
    CHECK(press_arrives(&e->extra, t.pads[0], BTN_SOUTH));
    CHECK(press_arrives(&e->source, t.pads[1], BTN_SOUTH));

    // Anything but a rearrangement, or a config that does not read, changes nothing.
    send_arrange(e, "forward", c, b, "-");
    send_arrange(e, "forward", c, b, e->target.path);
    char fills_a_seat[256];
    snprintf(fills_a_seat, sizeof(fills_a_seat), "arrange forward %s %s - %s\n", c, b, a);
    send_line(e, fills_a_seat);
    // Seen before the config breaks, which would refuse them all by itself.
    CHECK(press_arrives(&e->source, t.pads[1], BTN_SOUTH));
    CHECK(players_are(e, "forward", c, b, a));
    write_file_text(e->config, "{");
    send_arrange(e, "forward", a, b, c);
    CHECK(press_arrives(&t.third, e->target_reader, BTN_THUMBL));
    CHECK(players_are(e, "forward", c, b, a));
    dock_pads_are_the_same(&t);

    // Whoever plays Player 1 ends the session, and every node comes back.
    destroy_test_uinput(&t.third);
    CHECK(e2e_wait(e) == 0);
    CHECK(access(a, F_OK) == 0 && access(b, F_OK) == 0 && access(e->twin.path, F_OK) == 0);
    CHECK(access(e->hidden, F_OK) != 0);
    three_players_close(&t);
}

// Whatever a player has open ends when its controller moves: none of it follows to the next one.
static void a_move_ends_open_sessions(void) {
    struct three_players t;
    three_players_open(&t, "--virtual-mouse");
    struct e2e *e = &t.e;
    const char *a = e->source.path, *b = e->extra.path, *c = t.third.path;
    write_file_text(e->config, "{\"generation\": 2}");

    // A capture step on Players 1 and 2 would swallow their presses.
    send_line(e, "capture button\nslot-capture 2 button\n");
    send_arrange(e, "forward", b, a, c);
    CHECK(players_are(e, "forward", b, a, c));
    CHECK(press_arrives(&e->extra, e->target_reader, BTN_SOUTH));
    CHECK(press_arrives(&e->source, t.pads[0], BTN_SOUTH));

    // A monitor would go on recording them.
    send_line(e, "monitor on\nslot-monitor 2 on\n");
    CHECK(press_arrives(&e->extra, e->target_reader, BTN_SOUTH));
    CHECK(file_gets(e->capture, " 304 1"));
    send_arrange(e, "forward", a, b, c);
    CHECK(players_are(e, "forward", a, b, c));
    write_file_text(e->capture, "");
    CHECK(press_arrives(&e->source, e->target_reader, BTN_SOUTH));
    CHECK(press_arrives(&e->extra, t.pads[0], BTN_SOUTH));
    struct stat recorded;
    CHECK(stat(e->capture, &recorded) == 0 && recorded.st_size == 0);

    // The pointer would take the next controller's presses as clicks.
    press(&e->source, BTN_THUMBL, 1);
    CHECK(target_saw(e, BTN_THUMBL, 1, TEST_WAIT_MS));
    press(&e->source, BTN_THUMBR, 1);
    CHECK(target_saw(e, BTN_THUMBR, 1, TEST_WAIT_MS));
    usleep((useconds_t)(MOUSE_TOGGLE_HOLD_MS + 300) * 1000);
    while (target_saw(e, BTN_THUMBL, 0, 50) || target_saw(e, BTN_THUMBR, 0, 50)) {
    }
    press(&e->source, BTN_SOUTH, 1);
    CHECK(!target_saw(e, BTN_SOUTH, 1, 100));
    press(&e->source, BTN_SOUTH, 0);
    send_arrange(e, "forward", c, b, a);
    CHECK(players_are(e, "forward", c, b, a));
    CHECK(press_arrives(&t.third, e->target_reader, BTN_SOUTH));
    dock_pads_are_the_same(&t);
    kill(e->child, SIGTERM);
    CHECK(e2e_wait(e) == 0);
    three_players_close(&t);
}

static void hold_into_mouse_mode(struct e2e *e) {
    press(&e->source, BTN_THUMBL, 1);
    CHECK(target_saw(e, BTN_THUMBL, 1, TEST_WAIT_MS));
    press(&e->source, BTN_THUMBR, 1);
    CHECK(target_saw(e, BTN_THUMBR, 1, TEST_WAIT_MS));
    CHECK(target_saw(e, BTN_THUMBL, 0, TEST_WAIT_MS));  // let go of on the way in
    CHECK(target_saw(e, BTN_THUMBR, 0, TEST_WAIT_MS));
    press(&e->source, BTN_THUMBL, 0);
    press(&e->source, BTN_THUMBR, 0);
}

// When BTN_TOUCH next becomes `value`, or -1. With `value` -1, when the device goes away.
static long long touch_time(int reader, int value) {
    long long deadline = now_ms() + TEST_WAIT_MS;
    while (now_ms() < deadline) {
        struct input_event ev;
        ssize_t got = read(reader, &ev, sizeof(ev));
        if (got < 0 && errno == ENODEV) {
            return value == -1 ? now_ms() : -1;
        }
        if (got != (ssize_t)sizeof(ev)) {
            usleep(500);
        } else if (ev.type == EV_KEY && ev.code == BTN_TOUCH && ev.value == value) {
            return (long long)ev.input_event_sec * 1000 + ev.input_event_usec / 1000;
        }
    }
    return -1;
}

// Android hides the cursor only if it sees the touch for 40 ms, however the mouse was left.
static void the_touch_that_hides_the_cursor_lasts_long_enough(void) {
    struct three_players t;
    three_players_open(&t, "--virtual-mouse");
    struct e2e *e = &t.e;
    const char *a = e->source.path, *b = e->extra.path, *c = t.third.path;
    char name[32];
    int touch = open_named_device("Wireless Controller Touchpad", name, sizeof(name));
    int clock = CLOCK_MONOTONIC;
    CHECK(touch >= 0 && ioctl(touch, EVIOCSCLOCKID, &clock) == 0);

    // Paused right after: no pass of the loop reaches Player 1's input again.
    hold_into_mouse_mode(e);
    send_arrange(e, "pause", a, b, c);
    long long down = touch_time(touch, 1);
    long long up = touch_time(touch, 0);
    CHECK(down > 0 && up - down >= 40);
    CHECK(up - down < 500);  // not left to the next heartbeat
    CHECK(players_are(e, "pause", a, b, c));

    send_arrange(e, "forward", a, b, c);
    CHECK(players_are(e, "forward", a, b, c));
    hold_into_mouse_mode(e);
    kill(e->child, SIGTERM);
    down = touch_time(touch, 1);
    long long gone = touch_time(touch, -1);
    CHECK(down > 0 && gone - down >= 40);
    CHECK(e2e_wait(e) == 0);
    close(touch);
    three_players_close(&t);
}

// How often a process has gone to sleep, and so been woken. -1 when it cannot be read.
static long times_slept(pid_t pid) {
    char path[64], line[128];
    long count = -1;
    snprintf(path, sizeof(path), "/proc/%d/status", (int)pid);
    FILE *file = fopen(path, "r");
    while (file != NULL && fgets(line, sizeof(line), file) != NULL) {
        if (sscanf(line, "voluntary_ctxt_switches: %ld", &count) == 1) {
            break;
        }
    }
    if (file != NULL) {
        fclose(file);
    }
    return count;
}

static void player_one_pauses_and_resumes(void) {
    struct three_players t;
    three_players_open(&t, NULL);
    struct e2e *e = &t.e;
    const char *a = e->source.path, *b = e->extra.path, *c = t.third.path;
    press(&e->source, BTN_TR, 1);
    CHECK(target_saw(e, BTN_TR, 1, TEST_WAIT_MS));
    CHECK(access(a, F_OK) != 0);

    // Paused, the controller is Android's again and the others play on.
    send_arrange(e, "pause", a, b, c);
    CHECK(target_saw(e, BTN_TR, 0, TEST_WAIT_MS));
    CHECK(players_are(e, "pause", a, b, c));
    CHECK(access(a, F_OK) == 0 && access(e->twin.path, F_OK) == 0 && !is_grabbed(a));
    press(&e->source, BTN_TR, 0);
    press(&e->source, BTN_SOUTH, 1);
    press(&e->source, BTN_SOUTH, 0);
    CHECK(!target_saw(e, BTN_SOUTH, 1, 100));
    CHECK(press_arrives(&e->extra, t.pads[0], BTN_EAST));

    // Its input is Android's, so it does not wake the daemon.
    const int presses = 100;
    const long slept = times_slept(e->child);
    for (int i = 0; i < presses; i++) {
        press(&e->source, BTN_SOUTH, i % 2 == 0);
        usleep(2000);
    }
    CHECK(slept > 0 && times_slept(e->child) - slept < presses / 2);

    // A swap while paused: the controller that leaves the seat plays, the one that takes it does not.
    send_arrange(e, "pause", b, a, c);
    CHECK(players_are(e, "pause", b, a, c));
    CHECK(access(b, F_OK) == 0 && !is_grabbed(b) && access(a, F_OK) != 0);
    CHECK(press_arrives(&e->source, t.pads[0], BTN_EAST));

    // Another program holds the controller, so it cannot be taken: nothing changes until it lets go.
    int rival = open(b, O_RDONLY | O_CLOEXEC);
    CHECK(rival >= 0 && ioctl(rival, EVIOCGRAB, 1) == 0);
    send_arrange(e, "forward", b, a, c);
    CHECK(press_arrives(&e->source, t.pads[0], BTN_EAST));
    CHECK(players_are(e, "pause", b, a, c));
    close(rival);

    send_arrange(e, "forward", b, a, c);
    CHECK(players_are(e, "forward", b, a, c));
    CHECK(access(b, F_OK) != 0);
    CHECK(press_arrives(&e->extra, e->target_reader, BTN_SOUTH));
    dock_pads_are_the_same(&t);

    // Lost while paused, it costs the others nothing, and they can still swap.
    send_arrange(e, "pause", b, a, c);
    CHECK(players_are(e, "pause", b, a, c));
    destroy_test_uinput(&e->extra);
    CHECK(players_are(e, "pause", "-", a, c));
    send_arrange(e, "pause", "-", c, a);
    CHECK(players_are(e, "pause", "-", c, a));
    CHECK(press_arrives(&t.third, t.pads[0], BTN_EAST));
    kill(e->child, SIGTERM);
    CHECK(e2e_wait(e) == 0);
    three_players_close(&t);
}

static void the_daemon_starts_with_player_one_paused(void) {
    struct three_players t;
    three_players_open(&t, "--primary-paused");
    struct e2e *e = &t.e;
    const char *a = e->source.path, *b = e->extra.path, *c = t.third.path;
    CHECK(access(a, F_OK) == 0 && !is_grabbed(a));
    CHECK(press_arrives(&e->extra, t.pads[0], BTN_EAST));
    send_arrange(e, "forward", a, b, c);
    CHECK(players_are(e, "forward", a, b, c));
    CHECK(access(a, F_OK) != 0 && access(e->twin.path, F_OK) != 0);
    CHECK(press_arrives(&e->source, e->target_reader, BTN_SOUTH));
    kill(e->child, SIGTERM);
    CHECK(e2e_wait(e) == 0);
    CHECK(access(a, F_OK) == 0 && access(b, F_OK) == 0);
    three_players_close(&t);
}

static void a_paused_player_one_that_is_gone_is_done_without(void) {
    struct e2e e;
    e2e_open(&e);
    write_file_text(e.config, "{\"generation\": 1}");
    const char *more[] = {"--config-file", e.config, "--primary-paused", "--extra-source", e.extra.path, "--slot", "2",
                          NULL};
    e2e_start(&e, "/dev/input/event99999", more);
    CHECK(players_are(&e, "pause", "-", e.extra.path, "-"));
    CHECK(is_grabbed(e.extra.path));
    send_arrange(&e, "forward", "-", e.extra.path, "-");
    usleep(100 * 1000);
    CHECK(players_are(&e, "pause", "-", e.extra.path, "-"));
    kill(e.child, SIGTERM);
    CHECK(e2e_wait(&e) == 0);
    e2e_close(&e);
}

// The mapping cases shared with BindingSimulator's Kotlin test; mapping-cases.txt explains the format.
struct mapping_case {
    char name[96];
    struct axis_range source[ABS_CNT];
    struct axis_range target[ABS_CNT];
    struct binding entries[MAX_BINDINGS];
    int count;
    int events;
    struct mapping_table table;
};

static void case_axes(struct axis_range *axes, char **save) {
    for (char *word = strtok_r(NULL, " ", save); word != NULL; word = strtok_r(NULL, " ", save)) {
        char *end = word;
        long code = strtol(end, &end, 0);
        long minimum = strtol(end + 1, &end, 0);
        long maximum = strtol(end + 1, &end, 0);
        long rest = strtol(end + 1, &end, 0);
        CHECK(*end == '\0' && code >= 0 && code < ABS_CNT);
        if (code >= 0 && code < ABS_CNT) {
            axes[code] = (struct axis_range){1, (int)minimum, (int)maximum, (int)rest};
        }
    }
}

static void case_end(const char *word, unsigned char *kind, unsigned short *code, signed char *dir) {
    const char *value = strchr(word, ':');
    CHECK(value != NULL);
    if (value == NULL) {
        return;
    }
    *kind = strncmp(word, "button:", 7) == 0 ? BIND_KEY
            : strncmp(word, "axis:", 5) == 0 ? BIND_AXIS
                                             : BIND_HALF;
    CHECK(*kind != BIND_HALF || strncmp(word, "half:", 5) == 0);
    char *end = NULL;
    *code = (unsigned short)strtol(value + 1, &end, 0);
    *dir = *end == ':' ? (signed char)strtol(end + 1, NULL, 0) : 0;
}

// "key CODE VALUE" or "abs CODE VALUE". Returns 0 when `text` is not one.
static int case_event(const char *text, struct input_event *event) {
    char type[4];
    int code = 0;
    int value = 0;
    memset(event, 0, sizeof(*event));
    if (sscanf(text, " %3s %i %i", type, &code, &value) != 3 ||
        (strcmp(type, "key") != 0 && strcmp(type, "abs") != 0)) {
        return 0;
    }
    event->type = strcmp(type, "key") == 0 ? EV_KEY : EV_ABS;
    event->code = (unsigned short)code;
    event->value = value;
    return 1;
}

// One `in` line: apply the event, drop what a shared button holds back, compare with what follows "->".
static void case_input(struct mapping_case *c, char *text, int line_number) {
    char *arrow = strstr(text, "->");
    struct input_event in;
    CHECK(arrow != NULL && case_event(text, &in));
    if (arrow == NULL) {
        return;
    }
    if (c->events++ == 0) {
        mapping_load(&c->table, c->entries, c->count);
    }
    struct input_event out[MAX_MAPPED_EVENTS];
    int produced = mapping_apply(&c->table, c->source, c->target, &in, out, MAX_MAPPED_EVENTS, NULL);
    char actual[512] = "";
    size_t used = 0;
    for (int i = 0; i < produced; i++) {
        if (!mapping_hold_key(&c->table, i, &out[i])) {
            continue;
        }
        used += (size_t)snprintf(actual + used, sizeof(actual) - used, "%s%s 0x%02x %d", used == 0 ? "" : "; ",
                                 out[i].type == EV_KEY ? "key" : "abs", (unsigned)out[i].code, out[i].value);
    }
    const char *expected = arrow + 2 + strspn(arrow + 2, " ");
    // Compared as events, so the file's choice of hex or decimal does not matter.
    char wanted[512] = "";
    size_t length = 0;
    for (const char *part = expected; strcmp(expected, "none") != 0 && part != NULL;
         part = strchr(part, ';') == NULL ? NULL : strchr(part, ';') + 1) {
        struct input_event e;
        CHECK(case_event(part, &e));
        length += (size_t)snprintf(wanted + length, sizeof(wanted) - length, "%s%s 0x%02x %d",
                                   length == 0 ? "" : "; ", e.type == EV_KEY ? "key" : "abs",
                                   (unsigned)e.code, e.value);
    }
    if (strcmp(actual, wanted) != 0) {
        fprintf(stderr, "  mapping-cases.txt:%d %s: expected [%s], got [%s]\n", line_number, c->name, wanted,
                actual);
        failures++;
    }
}

static void golden_mapping_cases(void) {
    FILE *f = fopen(GOLDEN_DIR "mapping-cases.txt", "r");
    CHECK(f != NULL);
    if (f == NULL) {
        return;
    }
    static struct mapping_case c;
    char line[512];
    int line_number = 0;
    int cases = 0;
    while (fgets(line, sizeof(line), f) != NULL) {
        line_number++;
        line[strcspn(line, "\r\n")] = '\0';
        if (line[0] == '\0' || line[0] == '#') {
            continue;
        }
        if (strncmp(line, "in ", 3) == 0) {
            CHECK(cases > 0);
            case_input(&c, line + 3, line_number);
            continue;
        }
        char *save = NULL;
        const char *directive = strtok_r(line, " ", &save);
        if (strcmp(directive, "case") == 0) {
            CHECK(cases == 0 || c.events > 0);
            memset(&c, 0, sizeof(c));
            const char *name = strtok_r(NULL, " ", &save);
            snprintf(c.name, sizeof(c.name), "%s", name == NULL ? "" : name);
            cases++;
        } else if (strcmp(directive, "source") == 0) {
            case_axes(c.source, &save);
        } else if (strcmp(directive, "target") == 0) {
            case_axes(c.target, &save);
        } else if (strcmp(directive, "bind") == 0) {
            const char *from = strtok_r(NULL, " ", &save);
            const char *to = strtok_r(NULL, " ", &save);
            CHECK(c.events == 0 && c.count < MAX_BINDINGS && from != NULL && to != NULL);
            if (c.count < MAX_BINDINGS && from != NULL && to != NULL) {
                struct binding *b = &c.entries[c.count++];
                case_end(from, &b->source_kind, &b->source_code, &b->source_dir);
                case_end(to, &b->target_kind, &b->target_code, &b->target_dir);
            }
        } else {
            fprintf(stderr, "  mapping-cases.txt:%d: unknown directive %s\n", line_number, directive);
            failures++;
        }
    }
    fclose(f);
    CHECK(cases > 0 && c.events > 0);
}

// The table CompileBindings sends for a remapped trigger that also has a button.
static void config_keeps_a_button_bound_to_an_axis_the_target_lacks(void) {
    char path[] = "/tmp/daemon_cfg_XXXXXX";
    int fd = mkstemp(path);
    CHECK(fd >= 0);
    const char *json = "{\"generation\":3,\"bindings\":[[2,2,1,0,304,0],[0,312,0,2,63,1]]}";
    CHECK(write(fd, json, strlen(json)) == (ssize_t)strlen(json));
    close(fd);
    struct config current = {0};
    struct config out = {0};
    CHECK(parse_config(path, &current, &out) == 0);
    CHECK(out.binding_count == 2);
    CHECK(out.bindings[1].source_code == BTN_TL2 && out.bindings[1].target_kind == BIND_HALF &&
          out.bindings[1].target_code == ABS_MAX);
    unlink(path);
}

// A real pad with a stick, read by the daemon through its own descriptor.
static int create_ranged_stick_pad(struct test_uinput *dev, const char *name, int minimum, int maximum) {
    dev->path[0] = '\0';
    dev->fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if (dev->fd < 0) {
        return -1;
    }
    static const int keys[] = {BTN_SOUTH, BTN_EAST, BTN_TR, BTN_SELECT};
    int ok = ioctl(dev->fd, UI_SET_EVBIT, EV_KEY) == 0 && ioctl(dev->fd, UI_SET_EVBIT, EV_ABS) == 0;
    for (size_t i = 0; i < sizeof(keys) / sizeof(keys[0]); i++) {
        ok = ok && ioctl(dev->fd, UI_SET_KEYBIT, keys[i]) == 0;
    }
    static const int axes[] = {ABS_X, ABS_Y};
    for (size_t i = 0; i < sizeof(axes) / sizeof(axes[0]); i++) {
        struct uinput_abs_setup abs = {.code = (unsigned short)axes[i],
                                       .absinfo = {.value = (minimum + maximum + 1) / 2,
                                                   .minimum = minimum,
                                                   .maximum = maximum}};
        ok = ok && ioctl(dev->fd, UI_ABS_SETUP, &abs) == 0;
    }
    struct uinput_setup setup;
    memset(&setup, 0, sizeof(setup));
    setup.id = (struct input_id){BUS_USB, 0x045e, 0x3001, 1};
    snprintf(setup.name, sizeof(setup.name), "%s", name);
    char sysname[64] = {0};
    if (!ok || ioctl(dev->fd, UI_DEV_SETUP, &setup) != 0 || ioctl(dev->fd, UI_DEV_CREATE) != 0 ||
        ioctl(dev->fd, UI_GET_SYSNAME(sizeof(sysname)), sysname) < 0 ||
        find_uinput_event(sysname, dev->path, sizeof(dev->path)) != 0) {
        destroy_test_uinput(dev);
        return -1;
    }
    return 0;
}

static int create_test_stick_pad(struct test_uinput *dev) {
    return create_ranged_stick_pad(dev, "rp6-host-test-stick-pad", -32768, 32767);
}

static void pad_reports(const struct test_uinput *dev, unsigned short type, unsigned short code, int value) {
    CHECK(emit_event(dev->fd, type, code, value) == 0);
    CHECK(emit_event(dev->fd, EV_SYN, SYN_REPORT, 0) == 0);
}

// Wait up to [ms] for the left stick's X to arrive within one step of `value`.
static int stick_arrives(int reader, int value, int ms) {
    long long deadline = now_ms() + ms;
    while (now_ms() < deadline) {
        struct input_event ev;
        if (read(reader, &ev, sizeof(ev)) != (ssize_t)sizeof(ev)) {
            usleep(1000);
        } else if (ev.type == EV_ABS && ev.code == ABS_X && abs(ev.value - value) <= 1) {
            return 1;
        }
    }
    return 0;
}

// Two controllers whose sticks travel differently, as Players 2 and 3 with no Player 1 at all.
static void players_two_and_three_trade_sticks_without_a_player_one(void) {
    struct e2e e;
    e2e_open(&e);
    destroy_test_uinput(&e.source);
    destroy_test_uinput(&e.extra);
    CHECK(create_ranged_stick_pad(&e.source, "Stick Pad A", -32768, 32767) == 0);
    CHECK(create_ranged_stick_pad(&e.extra, "Stick Pad B", 0, 255) == 0);
    const char *a = e.source.path, *b = e.extra.path;
    write_file_text(e.config, "{\"generation\": 1}");
    const char *argv[] = {"input_mirror", "--no-primary", e.target.path, "--extra-source", a, "--slot", "2",
                          "--extra-hide-node", a, "--extra-source", b, "--slot", "3", "--extra-hide-node", b,
                          "--hidden-state-file", e.hidden, "--config-file", e.config, "--capture-file", e.capture,
                          "--control-fifo", e.fifo, "--pid-file", e.pid, "--heartbeat-file", e.heartbeat};
    fflush(NULL);
    e.child = fork();
    CHECK(e.child >= 0);
    if (e.child == 0) {
        keep_running = 1;
        owner_gone = 0;
        _exit(input_mirror_main((int)(sizeof(argv) / sizeof(argv[0])), (char **)argv));
    }
    char names[2][32];
    int two = open_dock_pad(2, names[0], sizeof(names[0]));
    int three = open_dock_pad(3, names[1], sizeof(names[1]));
    CHECK(two >= 0 && three >= 0);
    CHECK(players_are(&e, "pause", "-", a, b));
    pad_reports(&e.source, EV_ABS, ABS_X, 32767);
    CHECK(stick_arrives(two, 32767, TEST_WAIT_MS));

    // The stick still pushed is let go on Player 2, and each pad then reaches the full travel of its
    // new player's stick.
    write_file_text(e.config, "{\"generation\": 2}");
    send_arrange(&e, "pause", "-", b, a);
    CHECK(stick_arrives(two, 0, TEST_WAIT_MS));
    CHECK(players_are(&e, "pause", "-", b, a));
    CHECK(file_gets(e.heartbeat, "generation 2\n"));
    pad_reports(&e.extra, EV_ABS, ABS_X, 255);
    CHECK(stick_arrives(two, 32767, TEST_WAIT_MS));
    pad_reports(&e.source, EV_ABS, ABS_X, 0);
    pad_reports(&e.source, EV_ABS, ABS_X, 32767);
    CHECK(stick_arrives(three, 255, TEST_WAIT_MS));

    // With no Player 1 there is nobody to resume.
    send_arrange(&e, "forward", "-", a, b);
    usleep(100 * 1000);
    CHECK(players_are(&e, "pause", "-", b, a));

    // Killed outright, it restores nothing; the record it kept through the move brings both back.
    CHECK(access(a, F_OK) != 0 && access(b, F_OK) != 0);
    kill(e.child, SIGKILL);
    CHECK(e2e_wait(&e) == -1);
    restore_from_state_file(e.hidden, NULL, 0);
    CHECK(access(a, F_OK) == 0 && access(b, F_OK) == 0);
    close(two);
    close(three);
    e2e_close(&e);
}

// Swing the other stick axis until the kernel's queue for the daemon has overflowed.
// A result must not sit in the daemon until something else wakes it, a heartbeat a second later.
static void results_reach_the_log_before_the_daemon_sleeps(void) {
    for (int pads_only = 0; pads_only < 2; pads_only++) {
        struct e2e e;
        e2e_open(&e);
        const char *more[] = {"--extra-source", e.extra.path, "--slot", "2", NULL};
        const char *argv[] = {"input_mirror", "--no-primary", e.target.path, "--extra-source", e.extra.path,
                              "--slot", "2", "--hidden-state-file", e.hidden, "--capture-file", e.capture,
                              "--control-fifo", e.fifo, "--pid-file", e.pid, "--heartbeat-file", e.heartbeat};
        if (!pads_only) {
            e2e_start(&e, e.source.path, more);
        } else {
            fflush(NULL);
            e.child = fork();
            CHECK(e.child >= 0);
            if (e.child == 0) {
                keep_running = 1;
                owner_gone = 0;
                _exit(input_mirror_main((int)(sizeof(argv) / sizeof(argv[0])), (char **)argv));
            }
        }
        char name[32];
        int dock_pad = open_dock_pad(2, name, sizeof(name));
        CHECK(dock_pad >= 0);
        send_line(&e, "slot-monitor 2 on\n");
        for (int i = 0; i < 3; i++) {
            usleep(100 * 1000);
            unlink(e.capture);
            long long pressed = now_ms();
            press(&e.extra, BTN_SOUTH, i % 2 == 0);
            CHECK(file_gets(e.capture, i % 2 == 0 ? "out 1 304 1\n" : "out 1 304 0\n"));
            CHECK(now_ms() - pressed < 500);
        }

        if (pads_only) {
            kill(e.child, SIGTERM);
        } else {
            // Recorded on the very pass that ends the run.
            CHECK(kill(e.child, SIGSTOP) == 0);
            int status = 0;
            CHECK(waitpid(e.child, &status, WUNTRACED) == e.child && WIFSTOPPED(status));
            unlink(e.capture);
            press(&e.extra, BTN_SOUTH, 0);
            destroy_test_uinput(&e.source);
            CHECK(kill(e.child, SIGCONT) == 0);
        }
        CHECK(e2e_wait(&e) == 0);
        if (!pads_only) {
            CHECK(size_of(e.capture) > 0);
        }
        close(dock_pad);
        e2e_close(&e);
    }
}

static void pad_floods(const struct test_uinput *dev) {
    for (int i = 1; i <= 400; i++) {
        pad_reports(dev, EV_ABS, ABS_Y, i * 50);
    }
}

static void slot_reads_everything(struct multi_pad_state *state) {
    struct pollfd p = {.fd = state->slots[0].pad.fd, .events = POLLIN};
    while (poll(&p, 1, 50) > 0) {
        CHECK(multi_pad_on_source_revents(state, 0, (unsigned short)p.revents) == 0);
    }
}

static void a_dock_pad_catches_up_after_dropped_events(void) {
    struct test_uinput pad;
    CHECK(create_test_stick_pad(&pad) == 0);
    struct multi_pad_state state;
    multi_pad_init(&state, 0x18d1, 0);
    CHECK(multi_pad_start_slot(&state, 2, pad.path, NULL, 0, 0x045e, 0x3001, "", NULL, NULL) == 0);
    struct extra_pad_slot *slot = &state.slots[0];

    pad_reports(&pad, EV_KEY, BTN_SOUTH, 1);
    pad_reports(&pad, EV_KEY, BTN_TR, 1);
    slot_reads_everything(&state);
    CHECK(slot->key_down[BTN_SOUTH] && slot->key_down[BTN_TR]);

    // Let go of one button, press another and push the stick while the daemon is not reading.
    pad_reports(&pad, EV_KEY, BTN_SOUTH, 0);
    pad_reports(&pad, EV_KEY, BTN_EAST, 1);
    pad_reports(&pad, EV_ABS, ABS_X, 32767);
    pad_floods(&pad);
    slot_reads_everything(&state);
    CHECK(!slot->key_down[BTN_SOUTH]);
    CHECK(slot->key_down[BTN_EAST]);
    CHECK(slot->key_down[BTN_TR]);  // held throughout
    CHECK(slot->abs_last[ABS_X] == slot->target_axes[ABS_X].maximum);

    // And everything still works afterwards.
    pad_reports(&pad, EV_KEY, BTN_EAST, 0);
    pad_reports(&pad, EV_KEY, BTN_TR, 0);
    slot_reads_everything(&state);
    CHECK(!slot->key_down[BTN_EAST] && !slot->key_down[BTN_TR]);
    multi_pad_shutdown(&state);
    destroy_test_uinput(&pad);
}

static void a_shortcut_survives_a_drop_only_while_it_is_held(void) {
    struct test_uinput pad;
    CHECK(create_test_stick_pad(&pad) == 0);
    struct mirror_state s;
    fresh_state(&s);
    s.select_r1_home = 1;
    s.pad.fd = open(pad.path, O_RDONLY | O_CLOEXEC);
    CHECK(s.pad.fd >= 0);
    query_axis_ranges(s.pad.fd, s.pad.axes);
    source_state_init(&s.pad.now, s.pad.fd, s.pad.axes);

    static const unsigned short combo[] = {BTN_SELECT, BTN_TR};
    for (size_t i = 0; i < 2; i++) {
        pad_reports(&pad, EV_KEY, combo[i], 1);
        struct input_event down = {.type = EV_KEY, .code = combo[i], .value = 1};
        CHECK(handle_source_event(&s, &down) == 0);
    }
    CHECK(s.home_combo_pressed_at_ms != 0);

    // Still held after the drop: the hold goes on.
    long long armed = s.home_combo_pressed_at_ms;
    CHECK(source_state_resync(&s.pad.now, s.pad.fd, "source", s.pad.axes, handle_source_event, &s) == 0);
    CHECK(s.select_pressed && s.tr_pressed && s.home_combo_pressed_at_ms == armed);

    pad_reports(&pad, EV_KEY, BTN_SELECT, 0);
    pad_reports(&pad, EV_KEY, BTN_TR, 0);
    CHECK(source_state_resync(&s.pad.now, s.pad.fd, "source", s.pad.axes, handle_source_event, &s) == 0);
    CHECK(!s.select_pressed && !s.tr_pressed);
    CHECK(!s.key_down[BTN_SELECT] && !s.key_down[BTN_TR]);
    CHECK(s.home_combo_pressed_at_ms == 0);
    close(s.pad.fd);
    destroy_test_uinput(&pad);
}

static void a_drop_does_not_replay_queued_axis_events(void) {
    struct test_uinput pad;
    CHECK(create_test_stick_pad(&pad) == 0);
    struct multi_pad_state state;
    multi_pad_init(&state, 0x18d1, 0);
    CHECK(multi_pad_start_slot(&state, 2, pad.path, NULL, 0, 0x045e, 0x3001, "", NULL, NULL) == 0);
    pad_floods(&pad);
    struct extra_pad_slot *slot = &state.slots[0];
    // One read finds the drop and catches up; nothing older may be left behind it.
    CHECK(multi_pad_on_source_revents(&state, 0, POLLIN) == 0);
    CHECK(slot->pad.now.abs[ABS_Y] == 400 * 50);
    struct pollfd p = {.fd = slot->pad.fd, .events = POLLIN};
    CHECK(poll(&p, 1, 0) == 0);
    multi_pad_shutdown(&state);
    destroy_test_uinput(&pad);
}

static void a_pad_that_cannot_be_read_after_a_drop_is_released(void) {
    struct dock_pad_rig rig;
    dock_pad_rig_open(&rig, NULL);
    dock_pad_feed(&rig, EV_KEY, BTN_SOUTH, 1);
    dock_pad_feed(&rig, EV_ABS, ABS_X, 32767);
    // The rig's source is a pipe, which has no state to read.
    dock_pad_feed(&rig, EV_SYN, SYN_DROPPED, 0);
    CHECK(!rig.state.slots[0].key_down[BTN_SOUTH]);
    CHECK(rig.state.slots[0].abs_last[ABS_X] == 0);
    dock_pad_rig_close(&rig);
}

static void the_daemon_lets_go_of_a_button_released_while_it_was_stalled(void) {
    struct e2e e;
    e2e_open(&e);
    e2e_start(&e, e.source.path, NULL);
    wait_for_path(e.heartbeat);
    CHECK(gone_within(e.twin.path, TEST_WAIT_MS));
    press(&e.source, BTN_TR, 1);
    CHECK(target_saw(&e, BTN_TR, 1, TEST_WAIT_MS));

    CHECK(kill(e.child, SIGSTOP) == 0);
    int status = 0;
    CHECK(waitpid(e.child, &status, WUNTRACED) == e.child && WIFSTOPPED(status));
    press(&e.source, BTN_TR, 0);
    for (int i = 0; i < 200; i++) {
        press(&e.source, BTN_SOUTH, 1);
        press(&e.source, BTN_SOUTH, 0);
    }
    CHECK(kill(e.child, SIGCONT) == 0);
    CHECK(target_saw(&e, BTN_TR, 0, TEST_WAIT_MS));

    destroy_test_uinput(&e.source);
    CHECK(e2e_wait(&e) == 0);
    e2e_close(&e);
}

static void a_shortcut_let_go_during_a_stall_does_not_fire(void) {
    struct e2e e;
    e2e_open(&e);
    const char *more[] = {"--select-l1-back", NULL};
    e2e_start(&e, e.source.path, more);
    wait_for_path(e.heartbeat);
    CHECK(gone_within(e.twin.path, TEST_WAIT_MS));
    press(&e.source, BTN_SELECT, 1);
    press(&e.source, BTN_TL, 1);
    CHECK(target_saw(&e, BTN_SELECT, 1, TEST_WAIT_MS));
    CHECK(target_saw(&e, BTN_TL, 1, TEST_WAIT_MS));
    usleep(50 * 1000);  // let the daemon finish that pass, well short of the hold

    CHECK(kill(e.child, SIGSTOP) == 0);
    int status = 0;
    CHECK(waitpid(e.child, &status, WUNTRACED) == e.child && WIFSTOPPED(status));
    press(&e.source, BTN_TL, 0);
    press(&e.source, BTN_SELECT, 0);
    usleep(1200 * 1000);  // past the hold, though the buttons were not held for it
    CHECK(kill(e.child, SIGCONT) == 0);
    CHECK(target_saw(&e, BTN_TL, 0, TEST_WAIT_MS));
    CHECK(target_saw(&e, BTN_SELECT, 0, TEST_WAIT_MS));
    usleep(100 * 1000);
    CHECK(access(e.commands, F_OK) != 0);

    destroy_test_uinput(&e.source);
    CHECK(e2e_wait(&e) == 0);
    e2e_close(&e);
}

static void a_release_beyond_the_first_batch_stops_the_shortcut(void) {
    struct e2e e;
    e2e_open(&e);
    const char *more[] = {"--select-l1-back", NULL};
    e2e_start(&e, e.source.path, more);
    wait_for_path(e.heartbeat);
    CHECK(gone_within(e.twin.path, TEST_WAIT_MS));
    press(&e.source, BTN_SELECT, 1);
    press(&e.source, BTN_TL, 1);
    CHECK(target_saw(&e, BTN_SELECT, 1, TEST_WAIT_MS));
    CHECK(target_saw(&e, BTN_TL, 1, TEST_WAIT_MS));
    usleep(50 * 1000);

    CHECK(kill(e.child, SIGSTOP) == 0);
    int status = 0;
    CHECK(waitpid(e.child, &status, WUNTRACED) == e.child && WIFSTOPPED(status));
    // More than one read's worth ahead of the release, but not so much that the kernel drops any.
    for (int i = 0; i < 10; i++) {
        press(&e.source, BTN_SOUTH, 1);
        press(&e.source, BTN_SOUTH, 0);
    }
    press(&e.source, BTN_TL, 0);
    press(&e.source, BTN_SELECT, 0);
    usleep(1200 * 1000);
    CHECK(kill(e.child, SIGCONT) == 0);
    // Past the other presses to the last release.
    int released = 0;
    for (int i = 0; i < 40 && !released; i++) {
        released = target_saw(&e, BTN_SELECT, 0, TEST_WAIT_MS);
    }
    CHECK(released);
    usleep(100 * 1000);
    CHECK(access(e.commands, F_OK) != 0);

    destroy_test_uinput(&e.source);
    CHECK(e2e_wait(&e) == 0);
    e2e_close(&e);
}

static void a_hold_fires_while_the_source_keeps_streaming(void) {
    struct e2e e;
    e2e_open(&e);
    const char *more[] = {"--select-l1-back", NULL};
    e2e_start(&e, e.source.path, more);
    wait_for_path(e.heartbeat);
    CHECK(gone_within(e.twin.path, TEST_WAIT_MS));
    press(&e.source, BTN_SELECT, 1);
    press(&e.source, BTN_TL, 1);
    // Something is nearly always waiting, so only the check after a batch can fire the hold.
    for (int i = 0; i < 3000 && access(e.commands, F_OK) != 0; i++) {
        press(&e.source, BTN_SOUTH, i & 1);
        usleep(1000);
    }
    CHECK(access(e.commands, F_OK) == 0);

    destroy_test_uinput(&e.source);
    CHECK(e2e_wait(&e) == 0);
    e2e_close(&e);
}

struct fed_keys {
    int count;
    int code[4];
    int value[4];
};

static int record_key(void *ctx, const struct input_event *event) {
    struct fed_keys *fed = ctx;
    if (event->type == EV_KEY && fed->count < 4) {
        fed->code[fed->count] = event->code;
        fed->value[fed->count++] = event->value;
    }
    return 0;
}

static int refuse_event(void *ctx, const struct input_event *event) {
    (void)ctx;
    (void)event;
    return -1;
}

static void a_resync_releases_before_it_presses(void) {
    struct test_uinput pad;
    CHECK(create_test_stick_pad(&pad) == 0);
    int fd = open(pad.path, O_RDONLY | O_CLOEXEC);
    CHECK(fd >= 0);
    struct axis_range axes[ABS_CNT];
    query_axis_ranges(fd, axes);
    struct source_state state;
    source_state_init(&state, fd, axes);
    // The pressed button has the lower code, so code order alone would press it first.
    state.key_down[BTN_EAST] = 1;
    pad_reports(&pad, EV_KEY, BTN_SOUTH, 1);
    struct fed_keys fed = {0};
    CHECK(source_state_resync(&state, fd, "source", axes, record_key, &fed) == 0);
    CHECK(fed.count == 2);
    CHECK(fed.code[0] == BTN_EAST && fed.value[0] == 0);
    CHECK(fed.code[1] == BTN_SOUTH && fed.value[1] == 1);
    CHECK(source_state_resync(&state, fd, "source", axes, refuse_event, NULL) == -1);
    close(fd);
    destroy_test_uinput(&pad);
}

static void a_drop_during_press_to_map_reports_only_what_changed(void) {
    struct test_uinput pad;
    CHECK(create_test_stick_pad(&pad) == 0);
    struct mirror_state s;
    monitored_state(&s);
    s.pad.fd = open(pad.path, O_RDONLY | O_CLOEXEC);
    CHECK(s.pad.fd >= 0);
    query_axis_ranges(s.pad.fd, s.pad.axes);
    source_state_init(&s.pad.now, s.pad.fd, s.pad.axes);
    pad_reports(&pad, EV_KEY, BTN_SOUTH, 1);
    struct input_event held = {.type = EV_KEY, .code = BTN_SOUTH, .value = 1};
    CHECK(handle_source_event(&s, &held) == 0);

    capture_begin(&s.capture, CAPTURE_PRESS, now_ms());
    pad_reports(&pad, EV_KEY, BTN_EAST, 1);
    CHECK(source_state_resync(&s.pad.now, s.pad.fd, "source", s.pad.axes, handle_source_event, &s) == 0);
    char log[512];
    read_monitor(log, sizeof(log));
    CHECK(strstr(log, "305") != NULL);  // pressed during the gap
    CHECK(strstr(log, "304") == NULL);  // held throughout, so not pressed again
    close(s.pad.fd);
    unlink(monitor_path);
    destroy_test_uinput(&pad);
}

static void a_drop_in_mouse_mode_lets_go_of_the_click(void) {
    struct test_uinput pad;
    CHECK(create_test_stick_pad(&pad) == 0);
    struct mirror_state s;
    fresh_state(&s);
    s.mouse.mode = 1;
    s.pad.fd = open(pad.path, O_RDONLY | O_CLOEXEC);
    CHECK(s.pad.fd >= 0);
    query_axis_ranges(s.pad.fd, s.pad.axes);
    source_state_init(&s.pad.now, s.pad.fd, s.pad.axes);
    pad_reports(&pad, EV_KEY, BTN_SOUTH, 1);
    struct input_event down = {.type = EV_KEY, .code = BTN_SOUTH, .value = 1};
    CHECK(handle_source_event(&s, &down) == 0);
    CHECK(s.mouse.left_click_down);

    pad_reports(&pad, EV_KEY, BTN_SOUTH, 0);
    CHECK(source_state_resync(&s.pad.now, s.pad.fd, "source", s.pad.axes, handle_source_event, &s) == 0);
    CHECK(!s.mouse.left_click_down);
    close(s.pad.fd);
    destroy_test_uinput(&pad);
}

int main(void) {
    run_command = record_command;
    struct {
        const char *name;
        void (*run)(void);
    } tests[] = {
        {"home combo fires once held long enough", home_combo_fires_once_held_long_enough},

        {"back combo sends back once per hold", back_combo_sends_back_once_per_hold},
        {"back combo stays quiet when off or released early", back_combo_stays_quiet_when_off_or_released_early},
        {"home combo never fires without an armed hold", home_combo_never_fires_without_an_armed_hold},
        {"home combo released early does nothing", home_combo_released_early_does_nothing},
        {"a Dock Pad sends mapped Home and Back except while monitoring", a_dock_pad_sends_mapped_home_and_back_except_while_monitoring},
        {"a Dock Pad drops an unmapped Home key", a_dock_pad_drops_an_unmapped_home_key},
        {"Select+R1 does not go Home while monitoring", select_r1_does_not_go_home_while_monitoring},
        {"only Home and Back presses are withheld", only_home_and_back_presses_are_withheld},
        {"a trigger and the D-pad mapped to Home are withheld", a_trigger_and_the_dpad_mapped_to_home_are_withheld},
        {"two controls on Home release it once", two_controls_on_home_release_it_once},
        {"a withheld press is still reported", a_withheld_press_is_still_reported},
        {"mapped Home and Back are held back only while monitoring", mapped_home_and_back_are_held_back_only_while_monitoring},
        {"holding all three shortcut keys does nothing", holding_all_three_shortcut_keys_does_nothing},
        {"changing a setting or capturing drops a hold", changing_a_setting_or_capturing_drops_a_hold},
        {"a pending hold wakes the loop quickly", a_pending_hold_wakes_the_loop_quickly},
        {"hold times are as documented", hold_times_are_as_documented},
        {"a capture does not leave combo keys held", a_capture_does_not_leave_combo_keys_held},
        {"mouse entry releases axes to the target's rest", mouse_entry_releases_axes_to_the_targets_rest},
        {"a reload with the same table keeps a held trigger", a_reload_with_the_same_table_keeps_a_held_trigger},
        {"a new table releases what the old one held", a_new_table_releases_what_the_old_one_held},
        {"the pointer tracks sticks while it is down", the_pointer_tracks_sticks_while_it_is_down},
        {"exit removes only its own files", exit_removes_only_its_own_files},
        {"heal restores only evdev nodes", heal_restores_only_evdev_nodes},
        {"unbound axes are rescaled to the target", unbound_axes_are_rescaled_to_the_target},
        {"a kernel-layout pad is bridged to a HID target", a_kernel_layout_pad_is_bridged_to_a_hid_target},
        {"a stick sampled at its limit rests in the middle", a_stick_sampled_at_its_limit_rests_in_the_middle},
        {"monitor echoes forwarded events", monitor_echoes_forwarded_events},
        {"monitor reports where each axis rests", monitor_reports_where_each_axis_rests},
        {"monitor writes source events before mapping", monitor_writes_source_events_before_mapping},
        {"press capture reports down and up", press_capture_reports_down_and_up},
        {"monitor expires and yields to capture", monitor_expires_and_yields_to_capture},
        {"control parses monitor commands", control_parses_monitor_commands},
        {"only whole commands are taken", only_whole_commands_are_taken},
        {"control drains every queued line", control_drains_every_queued_line},
        {"control keeps each rumble payload", control_keeps_each_rumble_payload},
        {"config refuses an oversized file", config_refuses_an_oversized_file},
        {"config parses a valid document", config_parses_a_valid_document},
        {"config drops a bad binding row", config_drops_a_bad_binding_and_keeps_the_rest},
        {"config rejects a missing generation", config_rejects_a_missing_or_junk_generation},
        {"extra slot rejects a partial number", extra_slot_rejects_a_partial_number},
        {"a key-to-key mapping releases on replace", a_key_to_key_mapping_releases_on_replace},
        {"capture releases mapping holds", capture_releases_mapping_holds},
        {"write_hidden_state reports failure", write_hidden_state_reports_failure},
        {"hide_node skips unlink when persist fails", hide_node_skips_unlink_when_persist_fails},
        {"hide_node refuses a failed identity check", hide_node_refuses_a_failed_identity_check},
        {"restore keeps a node whose path is occupied", restore_keeps_a_node_whose_path_is_occupied},
        {"hidden state round-trips mode fields", hidden_state_round_trips_mode_fields},
        {"multi_pad keeps active hidden after teardown", multi_pad_keeps_active_hidden_after_teardown_restore},
        {"golden pads-only args parse", golden_pads_only_args_parse},
        {"pads-only refuses Player 1 options", pads_only_refuses_player_one_options},
        {"add-extra requests are checked", add_extra_requests_are_checked},
        {"arrange requests are checked", arrange_requests_are_checked},
        {"the players line is left out when it does not fit", the_players_line_is_left_out_when_it_does_not_fit},
        {"a dropped slot can start again once restored", a_dropped_slot_can_start_again_once_restored},
        {"pads-only runs and stops cleanly without Player 1", pads_only_runs_and_stops_cleanly_without_player_one},
        {"a Dock Pad applies its own table", a_dock_pad_applies_its_own_table},
        {"a kernel-layout pad reaches a Dock Pad in its layout", a_kernel_layout_pad_reaches_a_dock_pad_in_its_layout},
        {"a new Dock Pad table lets go of held buttons", a_new_dock_pad_table_lets_go_of_held_buttons},
        {"a Dock Pad capture swallows and records the press", a_dock_pad_capture_swallows_and_records_the_press},
        {"heal sweeps only staging nodes of dead processes", heal_sweeps_only_staging_nodes_of_dead_processes},
        {"heal keeps a file it could not read", heal_keeps_a_file_it_could_not_read},
        {"heal keeps lines past the cap", heal_keeps_lines_past_the_cap},
        {"heal drops a clean settled file", heal_drops_a_clean_settled_file},
        {"heal reads a current header", heal_reads_a_current_header_and_drops_the_settled_file},
        {"heal keeps but never acts on a future version", heal_keeps_but_never_acts_on_a_future_version},
        {"hidden-state header is recognised", hidden_state_header_is_recognised},
        {"log trim keeps the newest whole lines", log_trim_keeps_the_newest_whole_lines},
        {"a short home press sends back", a_short_home_press_sends_back},
        {"a long home hold sends nothing", a_long_home_hold_sends_nothing},
        {"home passes through when the setting is off", home_passes_through_when_the_setting_is_off},
        {"a home press the target saw is released there", a_home_press_the_target_saw_is_released_there},
        {"golden launch args parse", golden_launch_args_parse},
        {"golden heal args parse", golden_heal_args_parse},
        {"unknown arguments are refused", unknown_arguments_are_refused},
        {"golden usage text", golden_usage_text},
        {"stick capture waits for a second axis", stick_capture_waits_for_a_second_axis},
        {"nintendo face buttons swap", nintendo_face_buttons_swap},
        {"heartbeat self-exit after missing beats", heartbeat_self_exit_after_missing_beats},
        {"a dropped extra does not rewrite the last kept extra", dropped_extra_does_not_rewrite_the_last_kept_extra},
        {"golden control commands parse", golden_control_commands_parse},
        {"golden config parses", golden_config_parses},
        {"a config without the back key keeps the running value", a_config_without_the_back_key_keeps_the_running_value},
        {"golden heartbeat format", golden_heartbeat_format},
        {"golden hidden state round-trips", golden_hidden_state_round_trips},
        {"golden keeper args parse", golden_keeper_args_parse},
        {"keeper needs all three files", keeper_needs_all_three_files},
        {"golden restore plan parses", golden_restore_plan_parses},
        {"a restore plan with any bad line is rejected", a_restore_plan_with_any_bad_line_is_rejected},
        {"the watch keeps its plan when the file goes", the_watch_keeps_its_plan_when_the_file_goes},
        {"replay runs each entry without a shell", replay_runs_each_entry_without_a_shell},
        {"the keeper puts extras back twice when the app data is gone", the_keeper_puts_extras_back_twice_when_the_app_data_is_gone},
        {"the keeper replays nothing while the app is alive", the_keeper_replays_nothing_while_the_app_is_alive},
        {"multi_pad shutdown keeps unrestored nodes collectable", multi_pad_shutdown_keeps_unrestored_nodes_collectable},
        {"an unrestored node survives the next session", an_unrestored_node_survives_the_next_session},
        {"a failing target write backs off", a_failing_target_write_backs_off_before_giving_up},
        {"releasing holds covers unbound controls", releasing_holds_covers_controls_no_binding_names},
        {"a capture forgets a swallowed Home press", a_capture_forgets_a_swallowed_home_press},
        {"a Dock Pad capture resets the mapping drive", a_dock_pad_capture_resets_the_mapping_drive},
        {"control runs lines left by a full drain", control_reports_and_runs_lines_left_by_a_full_drain},
        {"control drops an over-long line", control_drops_an_over_long_line_and_keeps_going},
        {"an unreadable restore plan is retried", a_restore_plan_that_cannot_be_read_is_retried},
        {"out-of-range hidden-state fields are refused", a_hidden_state_line_with_out_of_range_fields_is_refused},
        {"heal sweeps dead temp state files", heal_sweeps_temp_state_files_of_dead_processes},
        {"only the target vendor marks a twin", only_the_targets_vendor_marks_a_twin},
        {"hide_node never unlinks the target", hide_node_never_unlinks_the_target},
        {"a Dock Pad never grabs the built-in pad", a_dock_pad_never_grabs_the_built_in_pad},
        {"a Dock Pad starts, hides and shuts down", a_dock_pad_starts_hides_and_shuts_down},
        {"a disconnected Dock Pad source frees its slot", a_disconnected_dock_pad_source_frees_its_slot},
        {"the pointer clicks and releases on leaving", the_pointer_clicks_and_releases_on_leaving},
        {"the restore plan limits are enforced", the_restore_plan_limits_are_enforced},
        {"golden source identity parses", golden_source_identity_parses},
        {"golden mapping cases", golden_mapping_cases},
        {"source identity checks the unique string", source_identity_checks_the_unique_string},
        {"another pads twin does not keep a pad hidden", another_pads_twin_does_not_keep_a_pad_hidden},
        {"a pad the firmware republished stays hidden", a_pad_the_firmware_republished_stays_hidden},
        {"capture and monitor sessions expire", capture_and_monitor_sessions_expire},
        {"only a fifo is taken as the control channel", only_a_fifo_is_taken_as_the_control_channel},
        {"a capture step holds the pointer still", a_capture_step_holds_the_pointer_still},
        {"a trigger as a button has hysteresis", a_trigger_as_a_button_has_hysteresis},
        {"a shared button stays down until every control lets go",
         a_shared_button_stays_down_until_every_control_lets_go},
        {"a repeat does not let a shared button go", a_repeat_does_not_let_a_shared_button_go},
        {"a stick held at start still centres when a remap shares it",
         a_stick_held_at_start_still_centres_when_a_remap_shares_it},
        {"two remaps and a trigger share a button", two_remaps_and_a_trigger_share_a_button},
        {"the face button swap shares buttons too", the_face_button_swap_shares_buttons_too},
        {"a dock pad holds a shared button until both let go", a_dock_pad_holds_a_shared_button_until_both_let_go},
        {"analog bindings flip and combine", analog_bindings_flip_and_combine},
        {"a binding wins over the face button swap", a_binding_wins_over_the_face_button_swap},
        {"the keeper runs a command and reports its exit", the_keeper_runs_a_command_and_reports_its_exit},
        {"control refuses a line its payload cannot hold", control_refuses_a_line_its_payload_cannot_hold},
        {"config drops bindings with out of range codes", config_drops_bindings_with_out_of_range_codes},
        {"the daemon runs a session from grab to exit", the_daemon_runs_a_session_from_grab_to_exit},
        {"the daemon refuses the built in pad and a stranger", the_daemon_refuses_the_built_in_pad_and_a_stranger},
        {"controllers change seats without new dock pads", controllers_change_seats_without_new_dock_pads},
        {"a move ends open sessions", a_move_ends_open_sessions},
        {"players two and three trade sticks without a player one",
         players_two_and_three_trade_sticks_without_a_player_one},
        {"player one pauses and resumes", player_one_pauses_and_resumes},
        {"the daemon starts with player one paused", the_daemon_starts_with_player_one_paused},
        {"a paused player one that is gone is done without", a_paused_player_one_that_is_gone_is_done_without},
        {"config keeps a button bound to an axis the target lacks",
         config_keeps_a_button_bound_to_an_axis_the_target_lacks},
        {"a dock pad catches up after dropped events", a_dock_pad_catches_up_after_dropped_events},
        {"a shortcut survives a drop only while it is held", a_shortcut_survives_a_drop_only_while_it_is_held},
        {"a shortcut let go during a stall does not fire", a_shortcut_let_go_during_a_stall_does_not_fire},
        {"a release beyond the first batch stops the shortcut", a_release_beyond_the_first_batch_stops_the_shortcut},
        {"a hold fires while the source keeps streaming", a_hold_fires_while_the_source_keeps_streaming},
        {"a resync releases before it presses", a_resync_releases_before_it_presses},
        {"a drop during press to map reports only what changed", a_drop_during_press_to_map_reports_only_what_changed},
        {"a drop in mouse mode lets go of the click", a_drop_in_mouse_mode_lets_go_of_the_click},
        {"a drop does not replay queued axis events", a_drop_does_not_replay_queued_axis_events},
        {"a pad that cannot be read after a drop is released", a_pad_that_cannot_be_read_after_a_drop_is_released},
        {"a node is on record before it is hidden", a_node_is_on_record_before_it_is_hidden},
        {"heal drops an empty or zeroed file", heal_drops_an_empty_or_zeroed_file},
        {"a beat is trimmed only when it gets shorter", a_beat_is_trimmed_only_when_it_gets_shorter},
        {"a shell command runs at normal priority", a_shell_command_runs_at_normal_priority},
        {"results are held back until the flush", results_are_held_back_until_the_flush},
        {"results past the buffer keep their order", results_past_the_buffer_keep_their_order},
        {"results reach the log before the daemon sleeps", results_reach_the_log_before_the_daemon_sleeps},
        {"leaving the mouse does not wait for the touch to end", leaving_the_mouse_does_not_wait_for_the_touch_to_end},
        {"the touch that hides the cursor lasts long enough", the_touch_that_hides_the_cursor_lasts_long_enough},
        {"the daemon lets go of a button released while it was stalled",
         the_daemon_lets_go_of_a_button_released_while_it_was_stalled},
    };
    size_t count = sizeof(tests) / sizeof(tests[0]);
    for (size_t i = 0; i < count; i++) {
        int before = failures;
        tests[i].run();
        printf("%s %s\n", failures == before ? "ok  " : "FAIL", tests[i].name);
    }
    printf("%zu tests, %d failed checks\n", count, failures);
    return failures == 0 ? 0 : 1;
}
