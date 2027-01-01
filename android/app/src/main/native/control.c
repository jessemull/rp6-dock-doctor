#include "control.h"

#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "multi_pad.h"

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

// Whether `line` is `command` and nothing more.
static int is_command(const char *line, const char *command) {
    const size_t length = strlen(command);
    return strncmp(line, command, length) == 0 && line[length + strspn(line + length, " \t\r\n")] == '\0';
}

// Classify one control-fifo line. Unknown lines are CONTROL_NONE so a newer app talking to an older
// daemon degrades to "no-op" rather than to a parse error. A command's arguments are copied into
// `payload`.
enum control_command parse_control_line(const char *line, char *payload, size_t payload_size) {
    while (*line == ' ' || *line == '\t') {
        line++;
    }
    if (is_command(line, "capture button")) {
        return CONTROL_CAPTURE_BUTTON;
    }
    if (is_command(line, "capture stick")) {
        return CONTROL_CAPTURE_STICK;
    }
    if (is_command(line, "capture press")) {
        return CONTROL_CAPTURE_PRESS;
    }
    if (is_command(line, "capture off")) {
        return CONTROL_CAPTURE_OFF;
    }
    if (is_command(line, "monitor on")) {
        return CONTROL_MONITOR_ON;
    }
    if (is_command(line, "monitor off")) {
        return CONTROL_MONITOR_OFF;
    }
    if (is_command(line, "reload")) {
        return CONTROL_RELOAD;
    }
    if (strncmp(line, "rumble ", 7) == 0) {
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
    if (strncmp(line, "arrange ", 8) == 0) {
        copy_control_line(payload, payload_size, line + 8);
        return CONTROL_ARRANGE;
    }
    return CONTROL_NONE;
}

// Bytes already read from the fifo and not yet returned. A drain that fills `max` leaves the rest
// here, so the next poll still runs every queued line.
static char control_pending[CONTROL_LINE_MAX * 4];
static size_t control_pending_len = 0;
// Set while the rest of an over-long line is still to be thrown away.
static int control_discarding = 0;

int control_has_queued_line(void) {
    return memchr(control_pending, '\n', control_pending_len) != NULL;
}

static int take_control_lines(struct control_event *out, int max, int count) {
    char *cursor = control_pending;
    char *end = control_pending + control_pending_len;
    if (control_discarding) {
        char *line_end = memchr(cursor, '\n', (size_t)(end - cursor));
        control_discarding = line_end == NULL;
        cursor = line_end == NULL ? end : line_end + 1;
    }
    while (cursor < end && count < max) {
        char *line_end = memchr(cursor, '\n', (size_t)(end - cursor));
        if (line_end == NULL) {
            break;
        }
        *line_end = '\0';
        // Its payload would be cut to fit, and a shortened path can name another node.
        if (line_end - cursor >= CONTROL_LINE_MAX) {
            fprintf(stderr, "control: discarding an over-long line\n");
            cursor = line_end + 1;
            continue;
        }
        enum control_command cmd = parse_control_line(cursor, out[count].payload, sizeof(out[count].payload));
        if (cmd != CONTROL_NONE) {
            out[count].command = cmd;
            if (cmd != CONTROL_RUMBLE && cmd != CONTROL_ADD_EXTRA && cmd != CONTROL_SLOT_CAPTURE &&
                cmd != CONTROL_SLOT_MONITOR && cmd != CONTROL_ARRANGE) {
                out[count].payload[0] = '\0';
            }
            count++;
        }
        cursor = line_end + 1;
    }
    size_t kept = (size_t)(end - cursor);
    memmove(control_pending, cursor, kept);
    control_pending_len = kept;
    control_pending[control_pending_len] = '\0';
    return count;
}

// Drain everything currently queued on the control fifo into `out` (one entry per complete line).
// Several commands may arrive between polls; every one must run, not only the last.
int drain_control(int fd, struct control_event *out, int max) {
    int count = take_control_lines(out, max, 0);
    while (count < max) {
        if (control_pending_len + 1 >= sizeof(control_pending)) {
            // Full with no newline in it (complete lines were taken above): no command is this long,
            // and keeping it would block every later one.
            fprintf(stderr, "control: discarding an over-long line\n");
            control_pending_len = 0;
            control_discarding = 1;
        }
        ssize_t got = read(fd, control_pending + control_pending_len,
                           sizeof(control_pending) - 1 - control_pending_len);
        if (got <= 0) {
            break;
        }
        control_pending_len += (size_t)got;
        control_pending[control_pending_len] = '\0';
        count = take_control_lines(out, max, count);
    }
    return count;
}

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

static int parse_hex_id(const char *text, unsigned short *out) {
    if (text == NULL || strlen(text) != 4) {
        return -1;
    }
    char *end = NULL;
    errno = 0;
    long parsed = strtol(text, &end, 16);
    if (end == text || *end != '\0' || errno == ERANGE || parsed < 0 || parsed > 0xffff) {
        return -1;
    }
    *out = (unsigned short)parsed;
    return 0;
}

// `add-extra SLOT PATH [id VVVV PPPP] [uniq VALUE] [HIDE_PATH]...`: a Player 2–4 pad that joined
// after launch. Every path must be a /dev/input/eventN node by name here; multi_pad and hide_node
// check the device itself.
int parse_add_extra(const char *payload, struct add_extra_request *out) {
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
    token = strtok_r(NULL, " \t", &save);
    if (token != NULL && strcmp(token, "id") == 0) {
        char *vendor = strtok_r(NULL, " \t", &save);
        char *product = strtok_r(NULL, " \t", &save);
        if (parse_hex_id(vendor, &out->vendor) != 0 || parse_hex_id(product, &out->product) != 0) {
            return -1;
        }
        token = strtok_r(NULL, " \t", &save);
    }
    if (token != NULL && strcmp(token, "uniq") == 0) {
        char *uniq = strtok_r(NULL, " \t", &save);
        if (uniq == NULL || strlen(uniq) >= sizeof(out->uniq)) {
            return -1;
        }
        snprintf(out->uniq, sizeof(out->uniq), "%s", uniq);
        token = strtok_r(NULL, " \t", &save);
    }
    while (token != NULL) {
        if (out->hide_count >= MAX_HIDE_NODES || strlen(token) >= sizeof(out->hide_storage[0]) ||
            !is_event_path_text(token)) {
            return -1;
        }
        snprintf(out->hide_storage[out->hide_count], sizeof(out->hide_storage[0]), "%s", token);
        out->hide_paths[out->hide_count] = out->hide_storage[out->hide_count];
        out->hide_count++;
        token = strtok_r(NULL, " \t", &save);
    }
    return 0;
}

// `arrange forward|pause P1 P2 P3 P4`: who plays which seat, each a /dev/input/eventN node or `-`.
int parse_arrange(const char *payload, struct arrange_request *out) {
    memset(out, 0, sizeof(*out));
    char copy[CONTROL_LINE_MAX];
    snprintf(copy, sizeof(copy), "%s", payload);
    char *save = NULL;
    const char *mode = strtok_r(copy, " \t", &save);
    if (mode == NULL || (strcmp(mode, "forward") != 0 && strcmp(mode, "pause") != 0)) {
        return -1;
    }
    out->pause = strcmp(mode, "pause") == 0;
    for (int i = 0; i < PLAYER_COUNT; i++) {
        const char *path = strtok_r(NULL, " \t", &save);
        if (path == NULL) {
            return -1;
        }
        if (strcmp(path, "-") == 0) {
            continue;
        }
        if (strlen(path) >= sizeof(out->paths[i]) || !is_event_path_text(path)) {
            return -1;
        }
        for (int j = 0; j < i; j++) {
            if (strcmp(out->paths[j], path) == 0) {
                return -1;
            }
        }
        snprintf(out->paths[i], sizeof(out->paths[i]), "%s", path);
    }
    return strtok_r(NULL, " \t", &save) == NULL ? 0 : -1;
}

int add_extra_touches(const struct add_extra_request *request, const char *path) {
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

// --slot must be a whole integer in range. "2abc" is not slot 2.
int parse_extra_slot(const char *text, int *slot_out) {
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
