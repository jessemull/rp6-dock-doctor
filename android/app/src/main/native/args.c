#include "args.h"

#include <stdio.h>
#include <string.h>

#include "control.h"

void print_usage(FILE *out, const char *program) {
    fprintf(out,
            "Usage: %s /dev/input/eventSOURCE /dev/input/eventTARGET [--home-as-back] [--combo-hold-kill-app] "
            "[--virtual-mouse] [--nintendo-layout] [--hide-node PATH]... "
            "[--extra-source PATH --slot N [--extra-hide-node PATH]...]... "
            "[--hidden-state-file PATH] [--config-file PATH] [--control-fifo PATH] [--capture-file PATH] "
            "[--pid-file PATH] [--heartbeat-file PATH]\n"
            "       %s --no-primary /dev/input/eventTARGET [--extra-source PATH --slot N [--extra-hide-node PATH]...]... "
            "[--hidden-state-file PATH] [--config-file PATH] [--control-fifo PATH] [--pid-file PATH] "
            "[--heartbeat-file PATH]\n"
            "       %s --heal --hidden-state-file PATH\n"
            "       %s --keeper --restore-file PATH --pid-file PATH --heartbeat-file PATH\n",
            program, program, program, program);
}

// The option at argv[*index] when it is `name` and has a value after it; advances past the value.
static const char *option_value(int argc, char **argv, int *index, const char *name) {
    if (strcmp(argv[*index], name) != 0 || *index + 1 >= argc) {
        return NULL;
    }
    *index += 1;
    return argv[*index];
}

/*
 * Read the command line into `out`. -1 for anything this build does not understand, including an
 * unknown option: skipping one would run the daemon without something the app asked for, and the
 * app only ever sends options of the protocol version it ships the daemon for.
 *
 * Over-capacity repeats (a ninth --hide-node, a fourth --extra-source) are dropped, not refused, and
 * a bad --slot only disables its own extra: neither is worth losing Player 1 over.
 */
int parse_args(int argc, char **argv, struct daemon_args *out) {
    memset(out, 0, sizeof(*out));
    for (int i = 1; i < argc; i++) {
        if (strcmp(argv[i], "--heal") == 0) {
            out->heal = 1;
        }
    }
    if (out->heal) {
        for (int i = 1; i < argc; i++) {
            const char *value = NULL;
            if (strcmp(argv[i], "--heal") == 0) {
                continue;
            }
            if ((value = option_value(argc, argv, &i, "--hidden-state-file")) != NULL) {
                out->hidden_state_path = value;
                continue;
            }
            fprintf(stderr, "Unknown argument: %s\n", argv[i]);
            return -1;
        }
        return out->hidden_state_path != NULL ? 0 : -1;
    }

    if (argc > 1 && strcmp(argv[1], "--keeper") == 0) {
        out->keeper = 1;
        for (int i = 2; i < argc; i++) {
            const char *value = NULL;
            if ((value = option_value(argc, argv, &i, "--restore-file")) != NULL) {
                out->restore_file_path = value;
            } else if ((value = option_value(argc, argv, &i, "--pid-file")) != NULL) {
                out->pid_file_path = value;
            } else if ((value = option_value(argc, argv, &i, "--heartbeat-file")) != NULL) {
                out->heartbeat_file_path = value;
            } else {
                fprintf(stderr, "Unknown argument: %s\n", argv[i]);
                return -1;
            }
        }
        // Without its heartbeat the keeper could never tell that the app is gone.
        return out->restore_file_path != NULL && out->pid_file_path != NULL && out->heartbeat_file_path != NULL
                   ? 0
                   : -1;
    }

    int first_option = 3;
    if (argc > 1 && strcmp(argv[1], "--no-primary") == 0) {
        if (argc < 3 || argv[2][0] == '-') {
            return -1;
        }
        out->no_primary = 1;
        out->target_path = argv[2];
    } else {
        if (argc < 3 || argv[1][0] == '-' || argv[2][0] == '-') {
            return -1;
        }
        out->source_path = argv[1];
        out->target_path = argv[2];
    }

    for (int index = first_option; index < argc; index++) {
        const char *value = NULL;
        if (strcmp(argv[index], "--home-as-back") == 0) {
            out->home_as_back = 1;
        } else if (strcmp(argv[index], "--combo-hold-kill-app") == 0) {
            out->combo_hold_kill_app = 1;
        } else if (strcmp(argv[index], "--virtual-mouse") == 0) {
            out->virtual_mouse = 1;
        } else if (strcmp(argv[index], "--nintendo-layout") == 0) {
            out->nintendo_layout = 1;
        } else if ((value = option_value(argc, argv, &index, "--hidden-state-file")) != NULL) {
            out->hidden_state_path = value;
        } else if ((value = option_value(argc, argv, &index, "--config-file")) != NULL) {
            out->config_path = value;
        } else if ((value = option_value(argc, argv, &index, "--control-fifo")) != NULL) {
            out->control_fifo_path = value;
        } else if ((value = option_value(argc, argv, &index, "--capture-file")) != NULL) {
            out->capture_file_path = value;
        } else if ((value = option_value(argc, argv, &index, "--pid-file")) != NULL) {
            out->pid_file_path = value;
        } else if ((value = option_value(argc, argv, &index, "--heartbeat-file")) != NULL) {
            out->heartbeat_file_path = value;
        } else if ((value = option_value(argc, argv, &index, "--hide-node")) != NULL) {
            if (out->hide_count < MAX_HIDE_NODES) {
                out->hide_paths[out->hide_count++] = value;
            }
        } else if ((value = option_value(argc, argv, &index, "--extra-source")) != NULL) {
            if (out->extra_source_count < MAX_EXTRA_SOURCE_ARGS) {
                struct extra_source_arg *arg = &out->extra_sources[out->extra_source_count++];
                snprintf(arg->path, sizeof(arg->path), "%s", value);
            }
        } else if ((value = option_value(argc, argv, &index, "--slot")) != NULL) {
            if (out->extra_source_count > 0) {
                int slot = 0;
                if (parse_extra_slot(value, &slot) != 0) {
                    fprintf(stderr, "invalid --slot %s\n", value);
                    slot = -1;
                }
                out->extra_sources[out->extra_source_count - 1].slot = slot;
            }
        } else if ((value = option_value(argc, argv, &index, "--extra-hide-node")) != NULL) {
            // Hide nodes for the most recent --extra-source (P1 uses --hide-node).
            if (out->extra_source_count > 0) {
                struct extra_source_arg *arg = &out->extra_sources[out->extra_source_count - 1];
                if (arg->hide_count < MAX_HIDE_NODES) {
                    arg->hide_paths[arg->hide_count++] = value;
                }
            }
        } else {
            fprintf(stderr, "Unknown argument: %s\n", argv[index]);
            return -1;
        }
    }
    // Options that only mean something with a Player 1 source are refused, not ignored.
    if (out->no_primary && (out->hide_count > 0 || out->home_as_back ||
                            out->combo_hold_kill_app || out->virtual_mouse || out->nintendo_layout)) {
        fprintf(stderr, "--no-primary takes only Player 2-4 and file options\n");
        return -1;
    }
    return 0;
}
