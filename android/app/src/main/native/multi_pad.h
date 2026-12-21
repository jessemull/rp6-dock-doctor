// Players 2–4: grab external pads and re-emit them as fixed-id uinput gamepads ("Dock Pad N").
//
// Kept separate from the P1 mirror path so mapping, mouse mode, and home-as-back stay on the main
// source. Each extra slot owns its grab, its hidden firmware twin nodes, and one virtual pad.
#ifndef MULTI_PAD_H
#define MULTI_PAD_H

#include <sys/poll.h>
#include <sys/types.h>

#include "hide_nodes.h"

#define MAX_EXTRA_PAD_SLOTS 3
#define EXTRA_SLOT_MIN 2
#define EXTRA_SLOT_MAX 4

struct extra_pad_slot {
    int slot;           // 2, 3, or 4 — stable player number for vendor/product id and name
    int source_fd;      // grabbed evdev source, or -1 when idle
    int uinput_fd;      // virtual gamepad sink, or -1
    int active;         // 1 while source_fd is open and forwarding
    struct hidden_node hidden[MAX_HIDE_NODES];
    int hide_count;
};

struct multi_pad_state {
    unsigned short hide_vendor;
    dev_t target_rdev;
    struct extra_pad_slot slots[MAX_EXTRA_PAD_SLOTS];
    int configured_count;  // how many slots were set up at startup (may include inactive after leave)
};

void multi_pad_init(struct multi_pad_state *state, unsigned short hide_vendor, dev_t target_rdev);

// Whether [slot] can start: never used, or its pad dropped and nothing it hid still needs restoring.
int multi_pad_slot_available(struct multi_pad_state *state, int slot);

// Open [source_path], create "Dock Pad [slot]", grab, and hide [hide_paths]. Returns 0 on success.
// Refuses to grab when the source device number is the built-in target. `persist` is forwarded to
// hide_node so the heal file is written before each unlink.
int multi_pad_start_slot(struct multi_pad_state *state, int slot, const char *source_path,
                         const char *const *hide_paths, int hide_count, hide_persist_fn persist,
                         void *persist_ctx);

// poll() helpers: append one POLLIN entry per active extra source. Returns how many fds were added.
int multi_pad_poll_sources(const struct multi_pad_state *state, struct pollfd *fds, int base_index,
                           int slot_index_out[MAX_EXTRA_PAD_SLOTS]);

// After poll: index is the offset returned from poll_sources mapping. Handles read/disconnect.
// Returns 1 if this slot was torn down due to disconnect (main loop keeps running).
int multi_pad_on_source_revents(struct multi_pad_state *state, int slot_array_index,
                                unsigned short revents);

// Append still-active hidden nodes from all extra slots into [out] (up to [max]).
int multi_pad_collect_hidden(const struct multi_pad_state *state, struct hidden_node *out, int max);

// Release grabs, restore hidden nodes, destroy uinput devices.
void multi_pad_shutdown(struct multi_pad_state *state);

#endif  // MULTI_PAD_H