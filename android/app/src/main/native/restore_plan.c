#include "restore_plan.h"

#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <unistd.h>

#define RESTORE_FILE_MAX_BYTES 8192
#define RESTORE_HEADER "rp6dd-restore "

static const char *const SETPROP_BINARY = "/system/bin/setprop";
static const char *const SETTINGS_BINARY = "/system/bin/settings";
static const char *const CMD_BINARY = "/system/bin/cmd";

// Property and setting names: what the device packs allowlist, and nothing that could read as an
// option or a path.
static int valid_key(const char *key) {
    size_t length = strlen(key);
    if (length == 0 || length > RESTORE_KEY_MAX || key[0] == '-' || key[0] == '.') {
        return 0;
    }
    for (size_t i = 0; i < length; i++) {
        char c = key[i];
        int ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '.' ||
                 c == '_' || c == '-';
        if (!ok) {
            return 0;
        }
    }
    return 1;
}

// Printable ASCII only. Values reach execv as one argv entry, never a shell, but a control
// character has no business in a property or setting either.
static int valid_value(const char *value) {
    size_t length = strlen(value);
    if (length > RESTORE_VALUE_MAX) {
        return 0;
    }
    for (size_t i = 0; i < length; i++) {
        unsigned char c = (unsigned char)value[i];
        if (c < 0x20 || c > 0x7e) {
            return 0;
        }
    }
    return 1;
}

static int valid_namespace(const char *name) {
    return strcmp(name, "system") == 0 || strcmp(name, "secure") == 0 || strcmp(name, "global") == 0;
}

// Split `line` on tabs, in place. Returns the field count, or -1 when there are more than `max`.
static int split_tabs(char *line, char **fields, int max) {
    int count = 0;
    char *cursor = line;
    while (1) {
        if (count == max) {
            return -1;
        }
        fields[count++] = cursor;
        char *tab = strchr(cursor, '\t');
        if (tab == NULL) {
            return count;
        }
        *tab = '\0';
        cursor = tab + 1;
    }
}

static int parse_entry(char *line, struct restore_entry *out) {
    char *fields[5];
    int count = split_tabs(line, fields, 5);
    memset(out, 0, sizeof(*out));
    if (count == 3 && strcmp(fields[0], "setprop") == 0) {
        if (!valid_key(fields[1]) || !valid_value(fields[2])) {
            return -1;
        }
        out->kind = RESTORE_SETPROP;
        snprintf(out->key, sizeof(out->key), "%s", fields[1]);
        snprintf(out->value, sizeof(out->value), "%s", fields[2]);
        return 0;
    }
    if (count == 4 && strcmp(fields[0], "settings") == 0) {
        if (!valid_namespace(fields[1]) || !valid_key(fields[2]) || !valid_value(fields[3])) {
            return -1;
        }
        out->kind = RESTORE_SETTINGS_PUT;
        snprintf(out->namespace_name, sizeof(out->namespace_name), "%s", fields[1]);
        snprintf(out->key, sizeof(out->key), "%s", fields[2]);
        snprintf(out->value, sizeof(out->value), "%s", fields[3]);
        return 0;
    }
    if (count == 3 && strcmp(fields[0], "settings-delete") == 0) {
        if (!valid_namespace(fields[1]) || !valid_key(fields[2])) {
            return -1;
        }
        out->kind = RESTORE_SETTINGS_DELETE;
        snprintf(out->namespace_name, sizeof(out->namespace_name), "%s", fields[1]);
        snprintf(out->key, sizeof(out->key), "%s", fields[2]);
        return 0;
    }
    // Android undoes a direct write to zen_mode, so Do Not Disturb has a line of its own.
    if (count == 2 && strcmp(fields[0], "dnd") == 0 && strcmp(fields[1], "off") == 0) {
        out->kind = RESTORE_DND_OFF;
        snprintf(out->key, sizeof(out->key), "set_dnd");
        return 0;
    }
    return -1;
}

enum restore_load restore_plan_parse(const char *text, struct restore_plan *out) {
    memset(out, 0, sizeof(*out));
    size_t length = strlen(text);
    char *copy = malloc(length + 1);
    if (copy == NULL) {
        return RESTORE_REJECTED;
    }
    memcpy(copy, text, length + 1);

    enum restore_load result = RESTORE_LOADED;
    int line_number = 0;
    char *save = NULL;
    for (char *line = strtok_r(copy, "\n", &save); line != NULL; line = strtok_r(NULL, "\n", &save)) {
        line_number++;
        if (line_number == 1) {
            char *end = NULL;
            if (strncmp(line, RESTORE_HEADER, strlen(RESTORE_HEADER)) != 0 ||
                strtol(line + strlen(RESTORE_HEADER), &end, 10) != RESTORE_PLAN_FORMAT || *end != '\0') {
                result = RESTORE_REJECTED;
                break;
            }
            continue;
        }
        if (out->count == RESTORE_PLAN_MAX_ENTRIES || parse_entry(line, &out->entries[out->count]) != 0) {
            result = RESTORE_REJECTED;
            break;
        }
        out->count++;
    }
    if (line_number == 0) {
        result = RESTORE_REJECTED;
    }
    free(copy);
    if (result != RESTORE_LOADED) {
        memset(out, 0, sizeof(*out));
    }
    return result;
}

enum restore_load restore_plan_load(const char *path, struct restore_plan *out) {
    memset(out, 0, sizeof(*out));
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        return errno == ENOENT ? RESTORE_MISSING : RESTORE_UNREADABLE;
    }
    char buffer[RESTORE_FILE_MAX_BYTES + 1];
    size_t total = 0;
    ssize_t failed = 0;
    while (total < RESTORE_FILE_MAX_BYTES) {
        ssize_t got = read(fd, buffer + total, RESTORE_FILE_MAX_BYTES - total);
        if (got < 0 && errno == EINTR) {
            continue;
        }
        if (got <= 0) {
            failed = got;
            break;
        }
        total += (size_t)got;
    }
    // One more byte means the file is larger than the read, so a bad tail would otherwise be ignored.
    char extra = 0;
    ssize_t more = 0;
    if (total == RESTORE_FILE_MAX_BYTES) {
        do {
            more = read(fd, &extra, 1);
        } while (more < 0 && errno == EINTR);
    }
    close(fd);
    // A cut-off read would otherwise parse as a shorter plan, possibly with a cut-off value.
    if (failed < 0 || more < 0) {
        return RESTORE_UNREADABLE;
    }
    if (more > 0) {
        return RESTORE_REJECTED;
    }
    if (total >= sizeof(buffer)) {
        return RESTORE_REJECTED;
    }
    buffer[total] = '\0';
    if (strlen(buffer) != total) {
        return RESTORE_REJECTED;
    }
    return restore_plan_parse(buffer, out);
}

void restore_watch_init(struct restore_watch *watch, const char *path) {
    memset(watch, 0, sizeof(*watch));
    watch->path = path;
}

int restore_watch_poll(struct restore_watch *watch) {
    if (watch->path == NULL) {
        return 0;
    }
    struct stat st;
    if (stat(watch->path, &st) != 0) {
        // Gone: keep the last plan. This is the uninstall case the keeper exists for.
        watch->have_stat = 0;
        return 0;
    }
    if (watch->have_stat && st.st_ino == watch->inode && st.st_size == watch->size &&
        st.st_mtim.tv_sec == watch->mtime.tv_sec && st.st_mtim.tv_nsec == watch->mtime.tv_nsec) {
        return 0;
    }
    watch->have_stat = 1;
    watch->inode = st.st_ino;
    watch->size = st.st_size;
    watch->mtime = st.st_mtim;

    struct restore_plan next;
    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    enum restore_load result = restore_plan_load(watch->path, &next);
    if (result == RESTORE_MISSING) {
        return 0;
    }
    if (result == RESTORE_REJECTED) {
        fprintf(stderr, "restore plan %s not understood; nothing will be replayed\n", watch->path);
    }
    if (result == RESTORE_UNREADABLE) {
        fprintf(stderr, "restore plan %s could not be read; retrying\n", watch->path);
        watch->have_stat = 0;  // an unchanged file is read again on the next beat
    }
    int changed = memcmp(&next, &watch->plan, sizeof(next)) != 0;
    watch->plan = next;
    return changed;
}

int restore_plan_replay(const struct restore_plan *plan, int (*run)(char *const argv[])) {
    int failed = 0;
    for (int i = 0; i < plan->count; i++) {
        const struct restore_entry *entry = &plan->entries[i];
        char *argv[6];
        switch (entry->kind) {
            case RESTORE_SETPROP:
                argv[0] = (char *)SETPROP_BINARY;
                argv[1] = (char *)entry->key;
                argv[2] = (char *)entry->value;
                argv[3] = NULL;
                break;
            case RESTORE_SETTINGS_PUT:
                argv[0] = (char *)SETTINGS_BINARY;
                argv[1] = "put";
                argv[2] = (char *)entry->namespace_name;
                argv[3] = (char *)entry->key;
                argv[4] = (char *)entry->value;
                argv[5] = NULL;
                break;
            case RESTORE_DND_OFF:
                argv[0] = (char *)CMD_BINARY;
                argv[1] = "notification";
                argv[2] = "set_dnd";
                argv[3] = "off";
                argv[4] = NULL;
                break;
            case RESTORE_SETTINGS_DELETE:
            default:
                argv[0] = (char *)SETTINGS_BINARY;
                argv[1] = "delete";
                argv[2] = (char *)entry->namespace_name;
                argv[3] = (char *)entry->key;
                argv[4] = NULL;
                break;
        }
        if (run(argv) != 0) {
            fprintf(stderr, "restore: %s %s failed\n", argv[0], entry->key);
            failed++;
        }
    }
    return failed;
}

int restore_run_command(char *const argv[]) {
    pid_t pid = fork();
    if (pid < 0) {
        return -1;
    }
    if (pid == 0) {
        // codeql[cpp/uncontrolled-process-operation]: argv[0] is setprop, settings or cmd; parse_entry checks the rest.
        execv(argv[0], argv);
        _exit(127);
    }
    int status = 0;
    while (waitpid(pid, &status, 0) < 0) {
        if (errno != EINTR) {
            return -1;
        }
    }
    return WIFEXITED(status) && WEXITSTATUS(status) == 0 ? 0 : -1;
}
