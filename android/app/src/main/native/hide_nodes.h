// Hiding a controller's /dev/input node from the Android framework, and giving it back.
//
// Two platform details make this work: an open file descriptor outlives unlink(), so deleting the
// node cuts the framework off without costing the daemon its input stream; and Android's EventHub
// watches /dev/input with inotify, so it drops a device the moment its entry vanishes.
#ifndef HIDE_NODES_H
#define HIDE_NODES_H

#include <sys/types.h>

// Nodes hidden from the Android framework for the lifetime of one mirror (the external controller's
// firmware quirk twin). See hide_node / restore_hidden_nodes.
#define MAX_HIDE_NODES 8
// One session hides at most this many: P1 plus three extra Dock Pad slots, each with up to
// MAX_HIDE_NODES twins.
#define MAX_SESSION_HIDDEN_NODES (MAX_HIDE_NODES * 4)
// A state file also carries what earlier sessions could not restore, so it holds twice that.
#define MAX_HIDDEN_STATE_NODES (MAX_SESSION_HIDDEN_NODES * 2)

// First line of a hidden-state file: `# input_mirror hidden-state <version>`. A file without it is
// from before the header and is read as version 1.
#define HIDDEN_STATE_HEADER "# input_mirror hidden-state"
#define HIDDEN_STATE_VERSION 1

struct hidden_node {
    char path[256];
    dev_t rdev;  // device number captured before unlink, used to recreate the node on exit
    int active;  // 1 once we successfully unlinked it (so restore should recreate it)
    // The handheld's twin vendor (the target's) when this node was hidden; 0 when unknown, e.g. a
    // state file from an older daemon. Lets restore tell whether the firmware twinned the pad since.
    unsigned short twin_vendor;
    // Permissions captured from fstat before unlink. Restore uses these; 0 means "unknown / old
    // state file" and falls back to 0660 root:input.
    mode_t mode;
    uid_t uid;
    gid_t gid;
    // SELinux label from security.selinux xattr; empty means use the input_device default.
    char selinux[64];
};

// How many nodes are still hidden, i.e. still owed a restore. Drives whether the hidden-state file
// is kept for a later --heal or dropped as fully settled.
int count_active_hidden(const struct hidden_node *nodes, int count);

// Unlink a /dev/input node so the framework drops it, WITHOUT disturbing any process holding an open
// fd on it. Refuses to unlink anything whose EVIOCGID vendor is not `expected_vendor`: event numbers
// are recycled across reconnects, so a path resolved a moment ago may point at a different device by
// the time we act on it. The caller owns that policy — this module does not know one vendor from
// another.
//
// `own_rdev`, when non-zero, is the device the daemon itself has open and grabbed (its source). A node
// with that exact device number passes regardless of vendor: identity is proven by the device number,
// which is stronger than a vendor match. That is how an external pad the firmware did NOT republish
// (so it keeps its real vendor) still gets hidden while it is the one being mirrored.
//
// `target_rdev`, when non-zero, is the device the daemon writes to. It is always refused: it carries
// the expected vendor by definition, and hiding it would take the built-in pad away from the games.
// An `expected_vendor` of 0 means "unknown" and lets only the own source through.
//
// The path must be `/dev/input/event` plus digits, major 13. Anything else is refused before unlink.
//
// When `persist` is non-NULL it is called after the node is recorded and before unlink, then again
// if unlink fails and the record is cleared. That is the heal file: a kill between those two calls
// still names the node. Returns non-zero when the heal file was written successfully.
typedef int (*hide_persist_fn)(void *ctx);

void hide_node(const char *path, struct hidden_node *slot, unsigned short expected_vendor, dev_t own_rdev,
               dev_t target_rdev, hide_persist_fn persist, void *persist_ctx);

// Recreate the nodes hidden by hide_node so the framework re-enumerates them when the mirror stops.
void restore_hidden_nodes(struct hidden_node *nodes, int count);

// Persist which nodes are hidden so a crashed session can be healed later. Atomic (temp + rename).
// Returns 0 on success, -1 on failure.
int write_hidden_state(const char *path, const struct hidden_node *nodes, int count);

// Read one hidden-state line into `out` (marked active). 0 when the line is unreadable or names
// anything but an evdev event node.
int parse_hidden_state_line(const char *line, struct hidden_node *out);

// The version a hidden-state header line declares; 0 when the line is not a header, -1 when it is one
// with no readable version.
int hidden_state_header_version(const char *line);

// Restore nodes recorded by a previous session that never got to clean up, then drop the record.
// Sweeps leftover staging nodes from /dev first, and keeps an unreadable file as .corrupt-<time>.
// A file of another version is not acted on: it is kept as .future-<time> and nothing is restored.
// Up to `max` of the nodes that would not come back are copied to `left` (which may be NULL when
// `max` is 0), and their count is returned. A caller that goes on to write the same file must include
// them, or their only record is lost.
int restore_from_state_file(const char *path, struct hidden_node *left, int max);

// restore_from_state_file with the staging directory named, for tests.
int restore_from_state_file_in(const char *path, const char *staging_dir, struct hidden_node *left,
                               int max);

// restore_hidden_nodes stages each node as <dir>/<prefix><pid> before linking it into place.
#define RESTORE_STAGING_PREFIX ".input_mirror_restore."

// Remove staging nodes in `dir` whose restoring process is gone.
void sweep_restore_staging(const char *dir);

#endif  // HIDE_NODES_H
