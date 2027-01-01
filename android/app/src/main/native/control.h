// The control fifo: one command per line from the app to the running daemon.
#ifndef CONTROL_H
#define CONTROL_H

#include <stddef.h>

#include "hide_nodes.h"

// Commands are one per line and unknown ones are ignored, so a newer app talking to an older daemon
// degrades to "no-op" rather than to a parse error.
enum control_command {
    CONTROL_NONE = 0,
    CONTROL_RELOAD,
    CONTROL_CAPTURE_BUTTON,
    CONTROL_CAPTURE_STICK,
    CONTROL_CAPTURE_OFF,
    CONTROL_MONITOR_ON,
    CONTROL_MONITOR_OFF,
    CONTROL_RUMBLE,
    CONTROL_ADD_EXTRA,
    CONTROL_SLOT_CAPTURE,
    CONTROL_SLOT_MONITOR,
    CONTROL_CAPTURE_PRESS,
    CONTROL_ARRANGE,
};

// A command line is shorter than this; a longer one is discarded. The read buffer holds four. Each
// command that takes arguments keeps its own copy of this size, so two lines of one read do not
// share a buffer and the copy cannot trip -Wformat-truncation.
#define CONTROL_LINE_MAX 512

struct control_event {
    enum control_command command;
    char payload[CONTROL_LINE_MAX];
};

struct add_extra_request {
    int slot;
    char path[64];
    char hide_storage[MAX_HIDE_NODES][64];
    const char *hide_paths[MAX_HIDE_NODES];
    int hide_count;
    unsigned short vendor;
    unsigned short product;
    char uniq[128];
};

// Players 1 to 4.
#define PLAYER_COUNT 4

struct arrange_request {
    int pause;                     // Player 1's controller is held but left to Android
    char paths[PLAYER_COUNT][64];  // each player's controller, empty for an empty seat
};

enum control_command parse_control_line(const char *line, char *payload, size_t payload_size);
// Returns up to `max` commands and keeps the rest for the next call.
int drain_control(int fd, struct control_event *out, int max);
// Whether a kept line is waiting. The fifo may already be empty, so poll() alone would not say so.
int control_has_queued_line(void);
int parse_add_extra(const char *payload, struct add_extra_request *out);
int parse_arrange(const char *payload, struct arrange_request *out);
// Whether `path` is the request's pad or one of its hide nodes.
int add_extra_touches(const struct add_extra_request *request, const char *path);
int parse_extra_slot(const char *text, int *slot_out);

#endif  // CONTROL_H
