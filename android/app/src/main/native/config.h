/*
 * Live configuration.
 *
 * The app writes this document and pokes the control fifo; the daemon re-reads it between two
 * events, so a live option change does not release the exclusive grab.
 *
 * `generation` is the contract that makes the change observable: the app picks the next number,
 * writes the file, asks for a reload, and waits to see that number come back in the heartbeat. A
 * config we fail to parse is never adopted, so the previous one keeps running and the app sees its
 * generation stall rather than a toggle that silently lied. parse_config says what "fail" covers.
 */
#ifndef CONFIG_H
#define CONFIG_H

// Custom mapping capacity. A controller has far fewer controls than this; the limit exists so a
// malformed config can never walk us off the end of the table.
#define MAX_BINDINGS 64

// Players 2–4 each carry their own table (`bindings_2` … `bindings_4`).
#define CONFIG_EXTRA_TABLES 3
#define CONFIG_FIRST_EXTRA_SLOT 2

/*
 * What one end of a binding refers to. The kind is named on each end, so a button can drive a
 * stick half and an axis can fill a button slot from the same table.
 */
enum bind_kind {
    BIND_KEY = 0,   // a button; `dir` unused, stored as 0
    BIND_AXIS = 1,  // a whole axis; `dir` is its orientation (+1 as-is, -1 flipped)
    BIND_HALF = 2,  // one half of an axis's travel; `dir` says which half, measured from rest
};

// One remapped control. A source absent from the table is forwarded untouched, which is what lets
// the wizard's "skip" mean "leave this one alone" rather than "break it".
struct binding {
    unsigned char source_kind;
    unsigned short source_code;
    signed char source_dir;
    unsigned char target_kind;
    unsigned short target_code;
    signed char target_dir;
};

struct config {
    int home_as_back;
    int combo_hold_kill_app;
    int select_l1_back;
    int virtual_mouse;
    long long generation;

    struct binding bindings[MAX_BINDINGS];
    int binding_count;

    // Index slot - CONFIG_FIRST_EXTRA_SLOT.
    struct binding extra_bindings[CONFIG_EXTRA_TABLES][MAX_BINDINGS];
    int extra_binding_count[CONFIG_EXTRA_TABLES];
};

/**
 * Read and parse the config. `out` is untouched when the file is missing, empty, too large or has no
 * usable `generation`; nothing else is validated. The app writes `generation` first, so a document
 * cut short after it is adopted: omitted booleans fall back to `current`, an omitted or empty
 * `bindings` array clears the table (the same for each player's `bindings_N`), and a list damaged
 * part-way keeps the rows before the damage. Only the app's write to a temporary file and rename
 * keeps a half-written config from being read. Returns 0 on success.
 */
int parse_config(const char *path, const struct config *current, struct config *out);

/**
 * Open the control fifo. Opened O_RDWR so the daemon is its own phantom writer: as the only reader
 * it would otherwise see POLLHUP on every gap between the app's writes and spin the loop at full
 * speed. Returns the fd, or -1.
 */
int open_control_fifo(const char *path);

#endif  // CONFIG_H
