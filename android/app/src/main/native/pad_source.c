#include "pad_source.h"

#include <errno.h>
#include <stdio.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <unistd.h>

void pad_source_set_hide_paths(struct pad_source *pad, const char *const *paths, int count) {
    pad->hide_count = count > MAX_HIDE_NODES ? MAX_HIDE_NODES : count;
    memset(pad->hidden, 0, sizeof(pad->hidden));
    for (int i = 0; i < pad->hide_count; i++) {
        struct hidden_node *node = &pad->hidden[i];
        // Cut to fit, it could name another node.
        if (strlen(paths[i]) >= sizeof(node->path)) {
            fprintf(stderr, "hide: path too long to record, refusing: %s\n", paths[i]);
            continue;
        }
        snprintf(node->path, sizeof(node->path), "%s", paths[i]);
    }
}

void pad_source_hide(struct pad_source *pad, const struct hide_rules *rules) {
    struct stat own;
    if (fstat(pad->fd, &own) != 0) {
        fprintf(stderr, "hide: fstat %s failed: %s\n", pad->path, strerror(errno));
        return;
    }
    for (int i = 0; i < pad->hide_count; i++) {
        // One that would not restore is still hidden, and hiding it again would drop its record.
        if (pad->hidden[i].active || pad->hidden[i].path[0] == '\0') {
            continue;
        }
        char path[sizeof(pad->hidden[i].path)];
        memcpy(path, pad->hidden[i].path, sizeof(path));
        hide_node(path, &pad->hidden[i], rules->vendor, own.st_rdev, rules->target_rdev, rules->persist,
                  rules->persist_ctx);
    }
}

int pad_source_take(struct pad_source *pad, const struct hide_rules *rules) {
    if (ioctl(pad->fd, EVIOCGRAB, 1) < 0) {
        fprintf(stderr, "Failed to grab source %s: %s\n", pad->path, strerror(errno));
        return -1;
    }
    // What was pressed before the grab went to Android, and must not reach a player as well.
    source_drain(pad->fd);
    source_state_init(&pad->now, pad->fd, pad->axes);
    pad_source_hide(pad, rules);
    return 0;
}

void pad_source_give_back(struct pad_source *pad) {
    if (ioctl(pad->fd, EVIOCGRAB, 0) < 0) {
        fprintf(stderr, "Failed to release source %s: %s\n", pad->path, strerror(errno));
    }
    restore_hidden_nodes(pad->hidden, pad->hide_count);
}

void pad_source_close(struct pad_source *pad) {
    if (pad->fd >= 0) {
        close(pad->fd);
    }
    pad->fd = -1;
    pad->path[0] = '\0';
}
