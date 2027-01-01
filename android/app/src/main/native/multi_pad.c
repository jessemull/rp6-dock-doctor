#include "multi_pad.h"

#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <stdio.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <unistd.h>

#include "evdev.h"

#ifndef BTN_SOUTH
#define BTN_SOUTH 0x130
#endif

static const int GAMEPAD_KEYS[] = {
    BTN_SOUTH, BTN_EAST, BTN_NORTH, BTN_WEST,
    BTN_TL, BTN_TR, BTN_TL2, BTN_TR2,
    BTN_SELECT, BTN_START, BTN_MODE,
    BTN_THUMBL, BTN_THUMBR,
    BTN_DPAD_UP, BTN_DPAD_DOWN, BTN_DPAD_LEFT, BTN_DPAD_RIGHT,
    // For a button mapped to Home or Back. Android goes Home on KEY_HOMEPAGE; BTN_MODE is only a game
    // button to it. A pad's own Back key is copied through here too, like any unmapped button, but not
    // its own Home key (see forward_slot_event).
    KEY_HOMEPAGE, KEY_BACK,
    // M2 and M1, the Retroid's rear buttons.
    BTN_C, BTN_Z,
};

static const int KERNEL_AXES[] = {
    ABS_X, ABS_Y, ABS_Z, ABS_RX, ABS_RY, ABS_RZ,
    ABS_HAT0X, ABS_HAT0Y,
    ABS_BRAKE, ABS_GAS,
};

static const unsigned short DOCK_PAD_VENDOR = 0x2323;
// Product is 0x0001 + slot: slot 2 → 0x0003, slot 3 → 0x0004, slot 4 → 0x0005.
// 0x0001 is the virtual mouse; 0x0002 is its touch helper.
static unsigned short dock_pad_product_for_slot(int slot) {
    return (unsigned short)(0x0001u + (unsigned)slot);
}

// Trigger travel the Dock Pad declares. Matches create_uinput_gamepad.
#define DOCK_PAD_TRIGGER_MAX 1023

static void set_target_axis(struct axis_range *axes, int code, int minimum, int maximum, int rest) {
    axes[code].present = 1;
    axes[code].minimum = minimum;
    axes[code].maximum = maximum;
    axes[code].rest = rest;
}

// RX/RY are declared on the device but left out here, so the mapping code sees a HID-layout target
// and moves a kernel-layout pad's right stick and triggers onto Z/RZ and BRAKE/GAS.
static void dock_pad_target_axes(struct axis_range *axes, int abs_min, int abs_max) {
    memset(axes, 0, sizeof(struct axis_range) * ABS_CNT);
    int middle = (int)(((long long)abs_min + (long long)abs_max) / 2);
    set_target_axis(axes, ABS_X, abs_min, abs_max, middle);
    set_target_axis(axes, ABS_Y, abs_min, abs_max, middle);
    set_target_axis(axes, ABS_Z, abs_min, abs_max, middle);
    set_target_axis(axes, ABS_RZ, abs_min, abs_max, middle);
    set_target_axis(axes, ABS_HAT0X, -1, 1, 0);
    set_target_axis(axes, ABS_HAT0Y, -1, 1, 0);
    set_target_axis(axes, ABS_BRAKE, 0, DOCK_PAD_TRIGGER_MAX, 0);
    set_target_axis(axes, ABS_GAS, 0, DOCK_PAD_TRIGGER_MAX, 0);
}

static int create_uinput_gamepad(int slot, int abs_min, int abs_max) {
    int fd = open("/dev/uinput", O_RDWR | O_CLOEXEC | O_NONBLOCK);
    if (fd < 0) {
        fprintf(stderr, "extra slot %d: open /dev/uinput failed: %s\n", slot, strerror(errno));
        return -1;
    }

    if (ioctl(fd, UI_SET_EVBIT, EV_KEY) < 0 || ioctl(fd, UI_SET_EVBIT, EV_ABS) < 0 ||
        ioctl(fd, UI_SET_EVBIT, EV_SYN) < 0) {
        fprintf(stderr, "extra slot %d: UI_SET_EVBIT failed: %s\n", slot, strerror(errno));
        close(fd);
        return -1;
    }

    for (size_t i = 0; i < sizeof(GAMEPAD_KEYS) / sizeof(GAMEPAD_KEYS[0]); i++) {
        if (ioctl(fd, UI_SET_KEYBIT, GAMEPAD_KEYS[i]) < 0) {
            fprintf(stderr, "extra slot %d: UI_SET_KEYBIT failed: %s\n", slot, strerror(errno));
            close(fd);
            return -1;
        }
    }

    for (size_t i = 0; i < sizeof(KERNEL_AXES) / sizeof(KERNEL_AXES[0]); i++) {
        if (ioctl(fd, UI_SET_ABSBIT, KERNEL_AXES[i]) < 0) {
            fprintf(stderr, "extra slot %d: UI_SET_ABSBIT failed: %s\n", slot, strerror(errno));
            close(fd);
            return -1;
        }
        struct uinput_abs_setup abs_setup;
        memset(&abs_setup, 0, sizeof(abs_setup));
        abs_setup.code = KERNEL_AXES[i];
        if (KERNEL_AXES[i] == ABS_HAT0X || KERNEL_AXES[i] == ABS_HAT0Y) {
            abs_setup.absinfo.minimum = -1;
            abs_setup.absinfo.maximum = 1;
            abs_setup.absinfo.value = 0;
        } else if (KERNEL_AXES[i] == ABS_BRAKE || KERNEL_AXES[i] == ABS_GAS) {
            abs_setup.absinfo.minimum = 0;
            abs_setup.absinfo.maximum = DOCK_PAD_TRIGGER_MAX;
            abs_setup.absinfo.value = 0;
        } else {
            abs_setup.absinfo.minimum = abs_min;
            abs_setup.absinfo.maximum = abs_max;
            abs_setup.absinfo.value = (abs_min + abs_max) / 2;
        }
        if (ioctl(fd, UI_ABS_SETUP, &abs_setup) < 0) {
            fprintf(stderr, "extra slot %d: UI_ABS_SETUP failed: %s\n", slot, strerror(errno));
            close(fd);
            return -1;
        }
    }

    struct uinput_setup setup;
    memset(&setup, 0, sizeof(setup));
    setup.id.bustype = BUS_VIRTUAL;
    setup.id.vendor = DOCK_PAD_VENDOR;
    setup.id.product = dock_pad_product_for_slot(slot);
    setup.id.version = 1;
    snprintf(setup.name, sizeof(setup.name), "Dock Pad %d", slot);

    if (ioctl(fd, UI_DEV_SETUP, &setup) < 0) {
        fprintf(stderr, "extra slot %d: UI_DEV_SETUP failed: %s\n", slot, strerror(errno));
        close(fd);
        return -1;
    }
    if (ioctl(fd, UI_DEV_CREATE) < 0) {
        fprintf(stderr, "extra slot %d: UI_DEV_CREATE failed: %s\n", slot, strerror(errno));
        close(fd);
        return -1;
    }
    return fd;
}

static void read_abs_range_from_source(int source_fd, int *abs_min, int *abs_max) {
    *abs_min = -32768;
    *abs_max = 32767;
    struct input_absinfo info;
    if (ioctl(source_fd, EVIOCGABS(ABS_X), &info) == 0 && info.maximum > info.minimum) {
        *abs_min = info.minimum;
        *abs_max = info.maximum;
    }
}

static struct extra_pad_slot *slot_by_number(struct multi_pad_state *state, int slot) {
    for (int i = 0; i < state->configured_count; i++) {
        if (state->slots[i].slot == slot) {
            return &state->slots[i];
        }
    }
    return NULL;
}

static struct mapping_table *table_for(struct multi_pad_state *state, int slot) {
    return &state->mapping[slot - EXTRA_SLOT_MIN];
}

// Put Dock Pad [slot] back at rest: every button it holds up, every axis at its resting value.
static void release_slot_holds(struct extra_pad_slot *slot) {
    if (slot->uinput_fd < 0) {
        return;
    }
    int wrote = 0;
    for (int code = 0; code < KEY_CNT; code++) {
        if (slot->key_down[code]) {
            slot->key_down[code] = 0;
            emit_event(slot->uinput_fd, EV_KEY, (unsigned short)code, 0);
            wrote = 1;
        }
    }
    for (int code = 0; code < ABS_CNT; code++) {
        const struct axis_range *axis = &slot->target_axes[code];
        if (axis->present && slot->abs_last[code] != axis->rest) {
            slot->abs_last[code] = axis->rest;
            emit_event(slot->uinput_fd, EV_ABS, (unsigned short)code, axis->rest);
            wrote = 1;
        }
    }
    if (wrote) {
        emit_event(slot->uinput_fd, EV_SYN, SYN_REPORT, 0);
    }
}

static void teardown_slot(struct extra_pad_slot *slot) {
    if (slot->pad.fd >= 0) {
        if (ioctl(slot->pad.fd, EVIOCGRAB, 0) < 0) {
            fprintf(stderr, "extra slot %d: EVIOCGRAB release failed: %s\n", slot->slot, strerror(errno));
        }
        close(slot->pad.fd);
        slot->pad.fd = -1;
    }
    if (slot->uinput_fd >= 0) {
        if (ioctl(slot->uinput_fd, UI_DEV_DESTROY) < 0) {
            fprintf(stderr, "extra slot %d: UI_DEV_DESTROY failed: %s\n", slot->slot, strerror(errno));
        }
        close(slot->uinput_fd);
        slot->uinput_fd = -1;
    }
    // Restore what we can, but keep any still-active records so the combined hidden-state write
    // (and a later --heal) can finish the job. Clearing them here stranded pads after a failed link.
    restore_hidden_nodes(slot->pad.hidden, slot->pad.hide_count);
    slot->active = 0;
}

void multi_pad_init(struct multi_pad_state *state, unsigned short hide_vendor, dev_t target_rdev) {
    memset(state, 0, sizeof(*state));
    state->hide_vendor = hide_vendor;
    state->target_rdev = target_rdev;
    for (int i = 0; i < MAX_EXTRA_PAD_SLOTS; i++) {
        state->slots[i].pad.fd = -1;
        state->slots[i].uinput_fd = -1;
    }
}

void multi_pad_set_mapping(struct multi_pad_state *state, int slot, const struct binding *entries, int count) {
    if (slot < EXTRA_SLOT_MIN || slot > EXTRA_SLOT_MAX) {
        return;
    }
    struct mapping_table *table = table_for(state, slot);
    if (mapping_same_table(table, entries, count)) {
        return;
    }
    struct extra_pad_slot *entry = slot_by_number(state, slot);
    if (entry != NULL && entry->active) {
        release_slot_holds(entry);
    }
    mapping_load(table, entries, count);
}

static struct extra_pad_slot *session_slot(struct multi_pad_state *state, int slot) {
    struct extra_pad_slot *entry = slot_by_number(state, slot);
    if (entry == NULL || !entry->active || state->capture_log_path == NULL) {
        return NULL;
    }
    return entry;
}

void multi_pad_capture(struct multi_pad_state *state, int slot, enum capture_want want, long long now) {
    struct extra_pad_slot *entry = session_slot(state, slot);
    if (entry == NULL) {
        return;
    }
    if (want == CAPTURE_OFF) {
        capture_end(&entry->capture);
        return;
    }
    // The pad stops reaching the Dock Pad while a step is open, so nothing may stay held on it.
    release_slot_holds(entry);
    mapping_release(table_for(state, slot));
    capture_begin(&entry->capture, want, now);
}

void multi_pad_monitor(struct multi_pad_state *state, int slot, int on, long long now) {
    struct extra_pad_slot *entry = session_slot(state, slot);
    if (entry == NULL) {
        return;
    }
    if (on) {
        monitor_begin(&entry->capture, now);
        monitor_rest(&entry->capture, entry->pad.axes, entry->pad.neutral);
    } else {
        monitor_end(&entry->capture);
    }
}

struct pad_source *multi_pad_source(struct multi_pad_state *state, int slot) {
    struct extra_pad_slot *entry = slot_by_number(state, slot);
    return entry != NULL && entry->active ? &entry->pad : NULL;
}

void multi_pad_quiet(struct multi_pad_state *state, int slot) {
    struct extra_pad_slot *entry = slot_by_number(state, slot);
    if (entry == NULL || !entry->active) {
        return;
    }
    release_slot_holds(entry);
    mapping_release(table_for(state, slot));
    capture_end(&entry->capture);
    monitor_end(&entry->capture);
}

void multi_pad_expire_sessions(struct multi_pad_state *state, long long now) {
    for (int i = 0; i < state->configured_count; i++) {
        struct capture *c = &state->slots[i].capture;
        if (capture_expired(c, now)) {
            fprintf(stderr, "extra slot %d: capture idle, resuming\n", state->slots[i].slot);
            capture_end(c);
        }
        if (monitor_expired(c, now)) {
            monitor_end(c);
        }
    }
}

int multi_pad_slot_available(struct multi_pad_state *state, int slot) {
    struct extra_pad_slot *existing = slot_by_number(state, slot);
    if (existing != NULL) {
        return !existing->active && count_active_hidden(existing->pad.hidden, existing->pad.hide_count) == 0;
    }
    return state->configured_count < MAX_EXTRA_PAD_SLOTS;
}

int multi_pad_start_slot(struct multi_pad_state *state, int slot, const char *source_path,
                         const char *const *hide_paths, int hide_count, unsigned short expected_vendor,
                         unsigned short expected_product, const char *expected_uniq, hide_persist_fn persist,
                         void *persist_ctx) {
    if (slot < EXTRA_SLOT_MIN || slot > EXTRA_SLOT_MAX) {
        fprintf(stderr, "extra slot %d: invalid slot number\n", slot);
        return -1;
    }
    if (!multi_pad_slot_available(state, slot)) {
        fprintf(stderr, "extra slot %d: in use or still restoring\n", slot);
        return -1;
    }
    struct extra_pad_slot *reuse = slot_by_number(state, slot);

    int source_fd = open(source_path, O_RDONLY | O_CLOEXEC);
    if (source_fd < 0) {
        fprintf(stderr, "extra slot %d: failed to open %s: %s\n", slot, source_path, strerror(errno));
        return -1;
    }

    // Same rule as the primary grab: do not EVIOCGRAB the built-in pad if this path was recycled
    // onto it. Vendor is not compared; an untwinned external pad keeps its own.
    struct stat source_st;
    if (fstat(source_fd, &source_st) != 0) {
        fprintf(stderr, "extra slot %d: fstat %s failed: %s\n", slot, source_path, strerror(errno));
        close(source_fd);
        return -1;
    }
    if (state->target_rdev != 0 && source_st.st_rdev == state->target_rdev) {
        fprintf(stderr, "extra slot %d: refusing to grab %s (it is the built-in target pad)\n", slot,
                source_path);
        close(source_fd);
        return -1;
    }
    if (confirm_source_identity(source_fd, expected_vendor, expected_product, expected_uniq) != 0) {
        fprintf(stderr, "extra slot %d: refusing to grab %s (identity check failed)\n", slot, source_path);
        close(source_fd);
        return -1;
    }

    int abs_min = 0;
    int abs_max = 0;
    read_abs_range_from_source(source_fd, &abs_min, &abs_max);

    int uinput_fd = create_uinput_gamepad(slot, abs_min, abs_max);
    if (uinput_fd < 0) {
        close(source_fd);
        return -1;
    }

    if (ioctl(source_fd, EVIOCGRAB, 1) < 0) {
        fprintf(stderr, "extra slot %d: EVIOCGRAB %s failed: %s\n", slot, source_path, strerror(errno));
        if (ioctl(uinput_fd, UI_DEV_DESTROY) < 0) {
            fprintf(stderr, "extra slot %d: UI_DEV_DESTROY failed: %s\n", slot, strerror(errno));
        }
        close(uinput_fd);
        close(source_fd);
        return -1;
    }

    struct extra_pad_slot *entry = reuse != NULL ? reuse : &state->slots[state->configured_count++];
    memset(entry, 0, sizeof(*entry));
    entry->slot = slot;
    entry->pad.fd = source_fd;
    snprintf(entry->pad.path, sizeof(entry->pad.path), "%s", source_path);
    entry->uinput_fd = uinput_fd;
    entry->active = 1;
    query_axis_ranges(source_fd, entry->pad.axes);
    source_state_init(&entry->pad.now, source_fd, entry->pad.axes);
    dock_pad_target_axes(entry->target_axes, abs_min, abs_max);
    for (int code = 0; code < ABS_CNT; code++) {
        entry->pad.neutral[code] = entry->pad.axes[code].rest;
        entry->abs_last[code] = entry->target_axes[code].rest;
    }
    entry->capture.log_path = state->capture_log_path;
    // A returning pad starts from rest: drop whatever the table remembered from its last session.
    struct mapping_table *table = table_for(state, slot);
    struct binding kept[MAX_BINDINGS];
    int kept_count = table->count;
    memcpy(kept, table->entries, sizeof(kept));
    mapping_load(table, kept, kept_count);

    const struct hide_rules rules = {state->hide_vendor, state->target_rdev, persist, persist_ctx};
    pad_source_set_hide_paths(&entry->pad, hide_paths, hide_count);
    pad_source_hide(&entry->pad, &rules);

    return 0;
}

int multi_pad_poll_sources(const struct multi_pad_state *state, struct pollfd *fds, int base_index,
                           int slot_index_out[MAX_EXTRA_PAD_SLOTS]) {
    int added = 0;
    for (int i = 0; i < state->configured_count; i++) {
        if (!state->slots[i].active || state->slots[i].pad.fd < 0) {
            continue;
        }
        slot_index_out[added] = i;
        fds[base_index + added].fd = state->slots[i].pad.fd;
        fds[base_index + added].events = POLLIN;
        fds[base_index + added].revents = 0;
        added++;
    }
    return added;
}

int multi_pad_collect_hidden(const struct multi_pad_state *state, struct hidden_node *out, int max) {
    int total = 0;
    for (int i = 0; i < state->configured_count && i < MAX_EXTRA_PAD_SLOTS && total < max; i++) {
        const struct extra_pad_slot *slot = &state->slots[i];
        for (int j = 0; j < slot->pad.hide_count && total < max; j++) {
            if (slot->pad.hidden[j].active) {
                out[total++] = slot->pad.hidden[j];
            }
        }
    }
    return total;
}

static int write_to_dock_pad(struct extra_pad_slot *slot, const struct input_event *out) {
    if (out->type == EV_KEY && out->code < KEY_CNT) {
        slot->key_down[out->code] = out->value != 0;
    } else if (out->type == EV_ABS && out->code < ABS_CNT) {
        slot->abs_last[out->code] = out->value;
    }
    if (write_event_tolerant(slot->uinput_fd, out) != 0) {
        return -1;
    }
    monitor_note(&slot->capture, out);
    return 0;
}

struct slot_feed {
    struct extra_pad_slot *slot;
    struct mapping_table *table;
    long long now;
};

// One event from the pad, through its capture session and mapping to its Dock Pad.
static int forward_slot_event(void *ctx, const struct input_event *event) {
    const struct slot_feed *in = ctx;
    struct extra_pad_slot *slot = in->slot;
    if (event->type != EV_KEY && event->type != EV_ABS && event->type != EV_SYN) {
        return 0;
    }
    source_state_note(&slot->pad.now, event);
    monitor_source(&slot->capture, event);
    if (capture_feed(&slot->capture, event, slot->pad.axes, slot->pad.neutral, in->now)) {
        return 0;
    }
    struct input_event mapped[MAX_MAPPED_EVENTS];
    int bound = 0;
    int produced = mapping_apply(in->table, slot->pad.axes, slot->target_axes, event, mapped,
                                 MAX_MAPPED_EVENTS, &bound);
    for (int j = 0; j < produced; j++) {
        // Some pads report their logo button as KEY_HOMEPAGE. Unmapped, it must not send everyone Home.
        if (!bound && mapped[j].type == EV_KEY && mapped[j].code == KEY_HOMEPAGE) {
            continue;
        }
        if (!mapping_hold_key(in->table, j, &mapped[j])) {
            continue;
        }
        if (bound && monitor_withholds(&slot->capture, &mapped[j])) {
            mapping_press_withheld(in->table, j, &mapped[j]);
            monitor_note(&slot->capture, &mapped[j]);
            continue;
        }
        if (write_to_dock_pad(slot, &mapped[j]) != 0) {
            fprintf(stderr, "extra slot %d: write to uinput failed\n", slot->slot);
            return -1;
        }
    }
    return 0;
}

static int forward_source_batch(struct multi_pad_state *state, struct extra_pad_slot *slot) {
    struct input_event events[32];
    ssize_t bytes_read = read(slot->pad.fd, events, sizeof(events));
    if (bytes_read == 0) {
        fprintf(stderr, "extra slot %d: source closed; releasing slot\n", slot->slot);
        return -1;
    }
    if (bytes_read < 0) {
        if (errno == EINTR) {
            return 0;
        }
        fprintf(stderr, "extra slot %d: read error (%s); releasing slot\n", slot->slot, strerror(errno));
        return -1;
    }
    size_t count = (size_t)bytes_read / sizeof(struct input_event);
    struct slot_feed feed = {.slot = slot, .table = table_for(state, slot->slot), .now = now_ms()};
    for (size_t i = 0; i < count; i++) {
        if (source_events_dropped(&events[i])) {
            char name[32];
            snprintf(name, sizeof(name), "extra slot %d", slot->slot);
            return source_state_resync(&slot->pad.now, slot->pad.fd, name, slot->pad.axes,
                                       forward_slot_event, &feed);
        }
        if (forward_slot_event(&feed, &events[i]) != 0) {
            return -1;
        }
    }
    return 0;
}

int multi_pad_on_source_revents(struct multi_pad_state *state, int slot_array_index,
                                unsigned short revents) {
    if (slot_array_index < 0 || slot_array_index >= state->configured_count) {
        return 0;
    }
    struct extra_pad_slot *slot = &state->slots[slot_array_index];
    if (!slot->active) {
        return 0;
    }
    if (revents & (POLLERR | POLLHUP | POLLNVAL)) {
        fprintf(stderr, "extra slot %d: source went away (revents 0x%x); releasing slot\n", slot->slot,
                revents);
        teardown_slot(slot);
        return 1;
    }
    if (revents & POLLIN) {
        if (forward_source_batch(state, slot) != 0) {
            teardown_slot(slot);
            return 1;
        }
    }
    return 0;
}

void multi_pad_shutdown(struct multi_pad_state *state) {
    for (int i = 0; i < state->configured_count; i++) {
        if (state->slots[i].active || state->slots[i].pad.fd >= 0 || state->slots[i].uinput_fd >= 0) {
            teardown_slot(&state->slots[i]);
        } else {
            // Released earlier; try once more for anything that did not come back then.
            restore_hidden_nodes(state->slots[i].pad.hidden, state->slots[i].pad.hide_count);
        }
    }
    // configured_count stays: multi_pad_collect_hidden still has to report what did not restore.
}