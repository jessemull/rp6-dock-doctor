// Players 2–4: grab external pads and re-emit them as fixed-id uinput gamepads ("Dock Pad N").
//
// Kept separate from the P1 mirror path so mouse mode and home-as-back stay on the main source. Each
// extra slot owns its grab, its hidden firmware twin nodes, one virtual pad, its own button mapping
// and its own capture/monitor session for the app's Test and Press to Map screens.
#ifndef MULTI_PAD_H
#define MULTI_PAD_H

#include <sys/poll.h>
#include <sys/types.h>

#include "capture.h"
#include "config.h"
#include "hide_nodes.h"
#include "mapping.h"
#include "pad_source.h"

#define MAX_EXTRA_PAD_SLOTS 3
#define EXTRA_SLOT_MIN 2
#define EXTRA_SLOT_MAX 4

struct extra_pad_slot {
    int slot;           // 2, 3, or 4 — stable player number for vendor/product id and name
    struct pad_source pad;  // the controller that plays this slot; its fd is -1 when idle
    int uinput_fd;      // virtual gamepad sink, or -1
    int active;         // 1 while the pad is open and forwarding
    // The Dock Pad as Android reads it: the HID layout (right stick on Z/RZ, triggers on
    // BRAKE/GAS), so a kernel-layout source is routed into it the same way as into Player 1.
    struct axis_range target_axes[ABS_CNT];
    unsigned char key_down[KEY_CNT];
    int abs_last[ABS_CNT];
    struct capture capture;
};

struct multi_pad_state {
    unsigned short hide_vendor;
    dev_t target_rdev;
    struct extra_pad_slot slots[MAX_EXTRA_PAD_SLOTS];
    // Entries of `slots` in use: filled at startup or later by add-extra, and kept when a pad drops.
    int configured_count;
    // One table per player number (index slot - EXTRA_SLOT_MIN), kept while a pad is away so it
    // applies again when the pad comes back.
    struct mapping_table mapping[MAX_EXTRA_PAD_SLOTS];
    const char *capture_log_path;
};

void multi_pad_init(struct multi_pad_state *state, unsigned short hide_vendor, dev_t target_rdev);

// Whether [slot] can start: never used, or its pad dropped and nothing it hid still needs restoring.
int multi_pad_slot_available(struct multi_pad_state *state, int slot);

// Open [source_path], create "Dock Pad [slot]", grab, and hide [hide_paths]. Returns 0 on success.
// Refuses to grab when the source device number is the built-in target. `persist` is forwarded to
// hide_node so the heal file is written before each unlink.
int multi_pad_start_slot(struct multi_pad_state *state, int slot, const char *source_path,
                         const char *const *hide_paths, int hide_count, unsigned short expected_vendor,
                         unsigned short expected_product, const char *expected_uniq, hide_persist_fn persist,
                         void *persist_ctx);

// The controller playing [slot], or NULL while that seat is empty. Its contents may be exchanged with
// another player's once both are quiet.
struct pad_source *multi_pad_source(struct multi_pad_state *state, int slot);

// Let go of everything Dock Pad [slot] holds and end its capture and monitor sessions.
void multi_pad_quiet(struct multi_pad_state *state, int slot);

// poll() helpers: append one POLLIN entry per active extra source. Returns how many fds were added.
int multi_pad_poll_sources(const struct multi_pad_state *state, struct pollfd *fds, int base_index,
                           int slot_index_out[MAX_EXTRA_PAD_SLOTS]);

// After poll: index is the offset returned from poll_sources mapping. Handles read/disconnect.
// Returns 1 if this slot was torn down due to disconnect (main loop keeps running).
int multi_pad_on_source_revents(struct multi_pad_state *state, int slot_array_index,
                                unsigned short revents);

// Adopt the binding table for player [slot]. An unchanged table keeps its drive state; a new one
// first lets go of everything the old one held on that Dock Pad.
void multi_pad_set_mapping(struct multi_pad_state *state, int slot, const struct binding *entries, int count);

// Open a capture step on player [slot] (CAPTURE_OFF closes it). Ignored while that pad is away.
void multi_pad_capture(struct multi_pad_state *state, int slot, enum capture_want want, long long now);

// Start or stop echoing what Dock Pad [slot] receives into the capture log.
void multi_pad_monitor(struct multi_pad_state *state, int slot, int on, long long now);

// End capture and monitor sessions whose owner has gone quiet.
void multi_pad_expire_sessions(struct multi_pad_state *state, long long now);

// Append still-active hidden nodes from all extra slots into [out] (up to [max]).
int multi_pad_collect_hidden(const struct multi_pad_state *state, struct hidden_node *out, int max);

// Release grabs, restore hidden nodes, destroy uinput devices. A node that would not restore stays
// recorded, so multi_pad_collect_hidden still returns it afterwards.
void multi_pad_shutdown(struct multi_pad_state *state);

#endif  // MULTI_PAD_H