// The daemon's command line.
#ifndef ARGS_H
#define ARGS_H

#include <stdio.h>

#include "hide_nodes.h"

#define MAX_EXTRA_SOURCE_ARGS 3

// Exit status for a command line this build does not understand.
#define EXIT_USAGE 2

struct extra_source_arg {
    char path[256];
    int slot;
    const char *hide_paths[MAX_HIDE_NODES];
    int hide_count;
    unsigned short vendor;
    unsigned short product;
    char uniq[128];
};

struct daemon_args {
    int heal;
    int keeper;
    // Players 2–4 only: no Player 1 source, and the target is opened only to be protected.
    int no_primary;
    // Player 1's controller is held but left to Android until an `arrange forward`.
    int primary_paused;
    const char *restore_file_path;
    const char *source_path;
    const char *target_path;
    unsigned short source_vendor;
    unsigned short source_product;
    char source_uniq[128];
    const char *pid_file_path;
    const char *heartbeat_file_path;
    const char *hidden_state_path;
    const char *config_path;
    const char *control_fifo_path;
    const char *capture_file_path;
    int home_as_back;
    int select_r1_home;
    int select_l1_back;
    int virtual_mouse;
    int nintendo_layout;
    const char *hide_paths[MAX_HIDE_NODES];
    int hide_count;
    struct extra_source_arg extra_sources[MAX_EXTRA_SOURCE_ARGS];
    int extra_source_count;
};

void print_usage(FILE *out, const char *program);
int parse_args(int argc, char **argv, struct daemon_args *out);

#endif  // ARGS_H
