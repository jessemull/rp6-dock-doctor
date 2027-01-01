#ifndef INPUT_MIRROR_RESTORE_PLAN_H
#define INPUT_MIRROR_RESTORE_PLAN_H

#include <sys/types.h>
#include <time.h>

// What the app would write back on undock: the saved values of the dock extras it applied. The
// keeper holds the last copy it read and replays it only if the app's data disappears (an
// uninstall or Clear storage), when nothing else is left to put those values back.

#define RESTORE_PLAN_FORMAT 1
#define RESTORE_PLAN_MAX_ENTRIES 16
#define RESTORE_KEY_MAX 96
#define RESTORE_VALUE_MAX 256

enum restore_kind { RESTORE_SETPROP, RESTORE_SETTINGS_PUT, RESTORE_SETTINGS_DELETE, RESTORE_DND_OFF };

struct restore_entry {
    enum restore_kind kind;
    char namespace_name[8];
    char key[RESTORE_KEY_MAX + 1];
    char value[RESTORE_VALUE_MAX + 1];
};

struct restore_plan {
    int count;
    struct restore_entry entries[RESTORE_PLAN_MAX_ENTRIES];
};

enum restore_load {
    RESTORE_LOADED = 0,
    // No file: the app has never written one, or its data is gone. Keep what was read before.
    RESTORE_MISSING = -1,
    // A file this build does not understand (another format, or a bad line): replay nothing.
    RESTORE_REJECTED = -2,
    // The file is there but could not be opened or read through: replay nothing, and try again.
    RESTORE_UNREADABLE = -3,
};

// Parse `text` into `out`. Every line must be valid or the whole plan is rejected: a half-read plan
// would put back some values and silently leave the rest.
enum restore_load restore_plan_parse(const char *text, struct restore_plan *out);

enum restore_load restore_plan_load(const char *path, struct restore_plan *out);

// Tracks the plan file between beats, so a change is re-read and a deletion keeps the last copy.
struct restore_watch {
    const char *path;
    int have_stat;
    ino_t inode;
    off_t size;
    struct timespec mtime;
    struct restore_plan plan;
};

void restore_watch_init(struct restore_watch *watch, const char *path);

// Re-read the file when it changed. Returns 1 when the held plan changed.
int restore_watch_poll(struct restore_watch *watch);

// Run every entry of `plan` through `run`, which gets an argv for execv. Returns how many failed.
int restore_plan_replay(const struct restore_plan *plan, int (*run)(char *const argv[]));

// fork + execv + wait. 0 when the command exited with status 0.
int restore_run_command(char *const argv[]);

#endif
