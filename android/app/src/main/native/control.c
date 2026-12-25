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

// Classify one control-fifo line. Unknown lines are CONTROL_NONE so a newer app talking to an older
// daemon degrades to "no-op" rather than to a parse error. Rumble payload is copied into `payload`.
enum control_command parse_control_line(const char *line, char *payload, size_t payload_size) {
    while (*line == ' ' || *line == '\t') {
        line++;
    }
    if (strncmp(line, "capture button", 14) == 0) {
        return CONTROL_CAPTURE_BUTTON;
    }
    if (strncmp(line, "capture stick", 13) == 0) {
        return CONTROL_CAPTURE_STICK;
    }
    if (strncmp(line, "capture press", 13) == 0) {
        return CONTROL_CAPTURE_PRESS;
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
int drain_control(int fd, struct control_event *out, int max) {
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
