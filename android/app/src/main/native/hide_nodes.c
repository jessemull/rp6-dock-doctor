#include "hide_nodes.h"

#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <sys/sysmacros.h>
#include <sys/xattr.h>
#include <signal.h>
#include <time.h>
#include <unistd.h>

// Only an evdev event node (major 13, /dev/input/event plus digits) may be unlinked or recreated.
#define INPUT_MAJOR 13
// Bounds on a record read back from the state file. An input node belongs to root or a system group,
// and a device minor has 20 bits.
#define MINOR_LIMIT (1u << 20)
#define FIRST_APP_ID 10000u

// Host tests set this so restore_hidden_nodes leaves the node active without mknod, the same
// outcome as a recreate that did not settle. Production leaves it 0.
static int restore_test_leave_active = 0;
// Host tests set this when a mknod'd node has no /sys/dev/char entry, so restore can reach the
// occupied-path branch. Production leaves it 0.
static int restore_test_assume_device_present = 0;

static int is_evdev_event_node(const char *path, unsigned int maj) {
    static const char prefix[] = "/dev/input/event";
    if (maj != INPUT_MAJOR || strncmp(path, prefix, sizeof(prefix) - 1) != 0) {
        return 0;
    }
    const char *digits = path + sizeof(prefix) - 1;
    if (*digits == '\0') {
        return 0;
    }
    for (; *digits != '\0'; digits++) {
        if (*digits < '0' || *digits > '9') {
            return 0;
        }
    }
    return 1;
}

// How many nodes are still hidden, i.e. still owed a restore. Drives whether the hidden-state file
// is kept for a later --heal or dropped as fully settled.
int count_active_hidden(const struct hidden_node *nodes, int count) {
    int active = 0;
    for (int i = 0; i < count; i++) {
        if (nodes[i].active) {
            active++;
        }
    }
    return active;
}

// Unlink a /dev/input node so Android's EventHub drops it from the device list (it watches
// /dev/input for IN_DELETE) — WITHOUT disturbing any process that already holds an open fd on it
// (POSIX: unlink removes the name, not the open description). The mirror never reads these nodes;
// they are duplicate representations of the source we simply want gone while mirroring. Records the
// device number so restore_hidden_nodes can recreate the node on exit.
void hide_node(const char *path, struct hidden_node *slot, unsigned short expected_vendor, dev_t own_rdev,
               dev_t target_rdev, hide_persist_fn persist, void *persist_ctx) {
    memset(slot, 0, sizeof(*slot));
    // Refuse anything we could not record verbatim. unlink() below would take the FULL path while the
    // state file kept a truncated one, so the node would go away and no restore — not on exit, not on
    // a later heal — could ever name it again. A /dev/input path never comes close to this, which is
    // exactly why the invariant is worth asserting rather than assuming.
    int written = snprintf(slot->path, sizeof(slot->path), "%s", path);
    if (written < 0 || (size_t)written >= sizeof(slot->path)) {
        fprintf(stderr, "hide: path too long to record, refusing: %s\n", path);
        return;
    }
    // A space would come back as two fields from the state file's scanner and strand the node the
    // same way. Also impossible for /dev/input/eventNN, also cheap to rule out.
    if (strchr(path, ' ') != NULL || strchr(path, '\n') != NULL) {
        fprintf(stderr, "hide: path is not recordable, refusing: %s\n", path);
        return;
    }

    // Verify identity before unlinking. Event numbers renumber across reconnects, so between the app
    // resolving this path and us acting on it the node could point to a DIFFERENT device. Open it,
    // confirm it is the vendor the caller expects — or exactly the device we are reading from — and
    // capture the device number from the SAME fd; refuse to unlink anything else.
    int probe = open(path, O_RDONLY | O_CLOEXEC);
    if (probe < 0) {
        fprintf(stderr, "hide: cannot open %s to verify: %s\n", path, strerror(errno));
        return;
    }
    struct stat st;
    struct input_id id;
    if (fstat(probe, &st) != 0 || !S_ISCHR(st.st_mode)) {
        fprintf(stderr, "hide: %s is not a character device, refusing\n", path);
        close(probe);
        return;
    }
    if (!is_evdev_event_node(path, major(st.st_rdev))) {
        fprintf(stderr, "hide: %s is not an evdev event node, refusing\n", path);
        close(probe);
        return;
    }
    if (target_rdev != 0 && st.st_rdev == target_rdev) {
        fprintf(stderr, "hide: %s is the mirror target, refusing\n", path);
        close(probe);
        return;
    }
    const int is_own_source = own_rdev != 0 && st.st_rdev == own_rdev;
    if (!is_own_source &&
        (expected_vendor == 0 || ioctl(probe, EVIOCGID, &id) != 0 || id.vendor != expected_vendor)) {
        fprintf(stderr, "hide: %s failed identity check (vendor is not %04x), refusing\n",
                path, expected_vendor);
        close(probe);
        return;
    }
    slot->rdev = st.st_rdev;
    slot->twin_vendor = expected_vendor;
    slot->mode = st.st_mode & 0777;
    slot->uid = st.st_uid;
    slot->gid = st.st_gid;
    const ino_t checked_inode = st.st_ino;
    slot->selinux[0] = '\0';
    ssize_t label_len = fgetxattr(probe, "security.selinux", slot->selinux, sizeof(slot->selinux) - 1);
    if (label_len > 0) {
        slot->selinux[label_len] = '\0';
    } else {
        slot->selinux[0] = '\0';
    }
    close(probe);

    // Record the node before unlink so a kill in between still has something for --heal to recreate.
    if (persist != NULL) {
        slot->active = 1;
        if (!persist(persist_ctx)) {
            slot->active = 0;
            return;
        }
    }
    // unlink() goes by name, and persisting took a disk sync: a reconnect since the check may have
    // put a new node at this path.
    struct stat now;
    if (lstat(path, &now) != 0 || now.st_ino != checked_inode || now.st_rdev != slot->rdev) {
        fprintf(stderr, "hide: %s changed while being recorded, leaving it\n", path);
    } else if (unlink(path) == 0) {
        slot->active = 1;
        return;
    } else {
        fprintf(stderr, "hide: unlink %s failed: %s\n", path, strerror(errno));
    }
    if (slot->active) {
        slot->active = 0;
        if (persist != NULL) {
            persist(persist_ctx);
        }
    }
}

// Read the first line of a sysfs file into buf, newline stripped. 0 on success.
static int read_sys_line(const char *path, char *buf, size_t size) {
    FILE *f = fopen(path, "r");
    if (f == NULL) {
        return -1;
    }
    char *got = fgets(buf, (int)size, f);
    fclose(f);
    if (got == NULL) {
        return -1;
    }
    buf[strcspn(buf, "\n")] = '\0';
    return 0;
}

// Name and vendor of the input device behind an event directory (".../eventN"). 0 on success.
static int read_event_identity(const char *event_dir, char *name, size_t name_size, unsigned int *vendor) {
    char path[512];
    char vendor_hex[16];
    snprintf(path, sizeof(path), "%s/device/name", event_dir);
    if (read_sys_line(path, name, name_size) != 0) {
        return -1;
    }
    snprintf(path, sizeof(path), "%s/device/id/vendor", event_dir);
    if (read_sys_line(path, vendor_hex, sizeof(vendor_hex)) != 0) {
        return -1;
    }
    *vendor = (unsigned int)strtoul(vendor_hex, NULL, 16);
    return 0;
}

// The N of the input device (inputN) behind an event directory, or -1. The kernel numbers devices in
// the order they are created.
static long input_number(const char *event_dir) {
    char path[512];
    char target[512];
    snprintf(path, sizeof(path), "%s/device", event_dir);
    ssize_t length = readlink(path, target, sizeof(target) - 1);
    if (length <= 0) {
        return -1;
    }
    target[length] = '\0';
    const char *base = strrchr(target, '/');
    base = base != NULL ? base + 1 : target;
    if (strncmp(base, "input", 5) != 0 || base[5] < '0' || base[5] > '9') {
        return -1;
    }
    return strtol(base + 5, NULL, 10);
}

#define MAX_SAME_NAME_PADS 64

struct same_name_pad {
    long number;
    int is_twin;
    int has_node;
};

static int by_input_number(const void *a, const void *b) {
    long left = ((const struct same_name_pad *)a)->number;
    long right = ((const struct same_name_pad *)b)->number;
    return (left > right) - (left < right);
}

// Whether the node for `rdev` is a REAL pad the firmware has since republished. The daemon may hide
// a pad's real node when the firmware left it untwinned; if the firmware twinned it in the meantime
// it deletes the real node itself, and recreating it would list the pad twice. A twin is a device
// with the handheld's twin vendor and the pad's name, published after it. Pads of one model share a
// name, so each twin is paired with the latest unpaired pad created before it, as the app pairs
// them: another pad's twin must not keep this one hidden. Without a recorded twin vendor there is
// nothing to compare against, and the node is simply restored.
static int superseded_by_twin(dev_t rdev, unsigned int twin_vendor) {
    if (twin_vendor == 0) {
        return 0;
    }
    char own_dir[64];
    snprintf(own_dir, sizeof(own_dir), "/sys/dev/char/%u:%u", major(rdev), minor(rdev));
    char own_name[256];
    unsigned int own_vendor = 0;
    if (read_event_identity(own_dir, own_name, sizeof(own_name), &own_vendor) != 0 ||
        own_vendor == twin_vendor) {
        return 0;
    }
    long own_number = input_number(own_dir);
    DIR *dir = opendir("/sys/class/input");
    if (own_number < 0 || dir == NULL) {
        if (dir != NULL) {
            closedir(dir);
        }
        return 0;
    }
    struct same_name_pad pads[MAX_SAME_NAME_PADS];
    int count = 0;
    struct dirent *entry;
    while (count < MAX_SAME_NAME_PADS && (entry = readdir(dir)) != NULL) {
        if (strncmp(entry->d_name, "event", 5) != 0) {
            continue;
        }
        char event_dir[300];
        snprintf(event_dir, sizeof(event_dir), "/sys/class/input/%s", entry->d_name);
        char name[256];
        unsigned int vendor = 0;
        if (read_event_identity(event_dir, name, sizeof(name), &vendor) != 0 || vendor == 0 ||
            strcmp(name, own_name) != 0) {
            continue;
        }
        long number = input_number(event_dir);
        if (number < 0) {
            continue;
        }
        char node[300];
        snprintf(node, sizeof(node), "/dev/input/%s", entry->d_name);
        pads[count].number = number;
        pads[count].is_twin = vendor == twin_vendor;
        pads[count].has_node = access(node, F_OK) == 0;
        count++;
    }
    closedir(dir);
    qsort(pads, (size_t)count, sizeof(pads[0]), by_input_number);

    // In creation order, the pads still waiting for a twin form a stack: each twin takes the newest.
    long waiting[MAX_SAME_NAME_PADS];
    int depth = 0;
    for (int i = 0; i < count; i++) {
        if (!pads[i].is_twin) {
            waiting[depth++] = pads[i].number;
        } else if (depth > 0 && waiting[--depth] == own_number) {
            return pads[i].has_node;
        }
    }
    return 0;
}

// Apply the recorded owner, mode and SELinux label to a node. 1 when all three took.
static int apply_node_attrs(const char *node, const char *name, mode_t mode, uid_t uid, gid_t gid,
                            const char *label) {
    int ok = 1;
    if (chown(node, uid, gid) != 0) {
        fprintf(stderr, "restore: chown %s: %s\n", name, strerror(errno));
        ok = 0;
    }
    if (chmod(node, mode) != 0) {
        fprintf(stderr, "restore: chmod %s: %s\n", name, strerror(errno));
        ok = 0;
    }
    if (setxattr(node, "security.selinux", label, strlen(label) + 1, 0) != 0) {
        fprintf(stderr, "restore: setxattr %s: %s\n", name, strerror(errno));
        ok = 0;
    }
    return ok;
}

// Remove files in `dir` named `prefix` plus the pid of a process that is gone: what a kill left
// between creating one and moving or unlinking it. A live pid may still be using its file.
static void sweep_dead_pid_files(const char *dir, const char *prefix) {
    DIR *d = opendir(dir);
    if (d == NULL) {
        return;
    }
    size_t prefix_length = strlen(prefix);
    struct dirent *entry;
    while ((entry = readdir(d)) != NULL) {
        if (strncmp(entry->d_name, prefix, prefix_length) != 0) {
            continue;
        }
        char *end = NULL;
        long pid = strtol(entry->d_name + prefix_length, &end, 10);
        if (end == NULL || *end != '\0' || pid <= 0) {
            continue;
        }
        if (kill((pid_t)pid, 0) == 0 || errno != ESRCH) {
            continue;
        }
        char path[600];
        snprintf(path, sizeof(path), "%s/%s", dir, entry->d_name);
        if (unlink(path) == 0) {
            fprintf(stderr, "heal: removed leftover %s\n", path);
        }
    }
    closedir(d);
}

// A staging node's record stays active in the state file, so the heal that follows recreates the
// real node.
void sweep_restore_staging(const char *dir) {
    sweep_dead_pid_files(dir, RESTORE_STAGING_PREFIX);
}

// Remove the `<path>.tmp.<pid>` files write_hidden_state leaves if killed before its rename.
static void sweep_state_temp_files(const char *path) {
    char dir[320];
    char prefix[320];
    const char *slash = strrchr(path, '/');
    if (slash == NULL || (size_t)(slash - path) >= sizeof(dir)) {
        return;
    }
    snprintf(dir, sizeof(dir), "%.*s", (int)(slash - path), path);
    int written = snprintf(prefix, sizeof(prefix), "%s.tmp.", slash + 1);
    if (written > 0 && (size_t)written < sizeof(prefix)) {
        sweep_dead_pid_files(dir, prefix);
    }
}

// Recreate the nodes hidden by hide_node so the framework re-enumerates them when the mirror stops.
// Only recreate when the underlying device still exists (/sys/dev/char/<maj>:<min>) — if the
// controller disconnected, its input_dev is gone and the framework already dropped it; a mknod then
// would leave a dead, unopenable node. The node is created OUTSIDE the watched dir with the correct
// SELinux label and hardlinked in: EventHub opens it on the resulting IN_CREATE, and a label set
// only after the node appears would lose that race and the device would never be listed.
//
// A node whose owner, mode or label did not take is linked anyway (a node EventHub may open beats
// none) but stays active, so the heal set keeps it and a later heal fixes the attributes in place.
void restore_hidden_nodes(struct hidden_node *nodes, int count) {
    // Per-process staging name. A shared constant meant a shutting-down daemon and a concurrent
    // `--heal` could collide: one's unlink(tmp) removes the node the other had just mknod'd, between
    // its mknod and its link, and that node is then lost with no name left to restore it by. The
    // supervisor is built to keep those two apart; this makes the collision impossible rather than
    // merely unlikely.
    char tmp[64];
    snprintf(tmp, sizeof(tmp), "/dev/" RESTORE_STAGING_PREFIX "%d", (int)getpid());
    const char *ctx = "u:object_r:input_device:s0";
    for (int i = 0; i < count; i++) {
        struct hidden_node *n = &nodes[i];
        if (!n->active) {
            continue;
        }
        if (restore_test_leave_active) {
            continue;
        }
        char syschar[64];
        snprintf(syschar, sizeof(syschar), "/sys/dev/char/%u:%u",
                 major(n->rdev), minor(n->rdev));
        if (!restore_test_assume_device_present && access(syschar, F_OK) != 0) {
            n->active = 0;  // device gone; nothing to restore
            continue;
        }
        if (superseded_by_twin(n->rdev, n->twin_vendor)) {
            fprintf(stderr, "restore: %s now has a firmware twin, leaving it hidden\n", n->path);
            n->active = 0;  // the firmware owns this pad's visibility now
            continue;
        }
        // Prefer the mode/owner/label recorded at hide time. Older state files leave these zeroed;
        // fall back to 0660 root:input (typical for /dev/input/event*) rather than world-writable 0666.
        mode_t mode = (n->mode != 0) ? (n->mode & 0777) : 0660;
        uid_t uid = n->uid;  // 0 is a valid recorded root uid
        gid_t gid = (n->mode != 0 || n->gid != 0) ? n->gid : 1004;  // input
        if (n->mode == 0 && n->uid == 0 && n->gid == 0 && n->selinux[0] == '\0') {
            uid = 0;
            gid = 1004;
        }
        const char *label = (n->selinux[0] != '\0') ? n->selinux : ctx;

        // Already back: a previous restore linked it without its attributes, or the kernel
        // recreated it. Fix our own node in place. A different device on the old path means the
        // hidden node is still unlinked, so the heal set keeps it.
        struct stat existing;
        if (lstat(n->path, &existing) == 0) {
            if (S_ISCHR(existing.st_mode) && existing.st_rdev == n->rdev) {
                if (!apply_node_attrs(n->path, n->path, mode, uid, gid, label)) {
                    continue;
                }
                n->active = 0;
                continue;
            }
            fprintf(stderr, "restore: %s is occupied by another device; keeping the hidden node\n", n->path);
            continue;
        }

        unlink(tmp);
        if (mknod(tmp, S_IFCHR | mode, n->rdev) != 0) {
            fprintf(stderr, "restore: mknod for %s failed: %s\n", n->path, strerror(errno));
            continue;
        }
        int attrs_ok = apply_node_attrs(tmp, n->path, mode, uid, gid, label);
        if (link(tmp, n->path) != 0) {
            fprintf(stderr, "restore: link %s failed: %s\n", n->path, strerror(errno));
        }
        unlink(tmp);
        // Settle this node only once the name is really back — the filesystem, not the return code,
        // is the authority. A link() that failed with EEXIST means it returned on its own (fine);
        // any other failure means it is STILL hidden, and clearing the flag there would drop it from
        // the state file and strand the user's controller with nothing left to heal it.
        if (access(n->path, F_OK) == 0) {
            if (attrs_ok) {
                n->active = 0;
            } else {
                fprintf(stderr, "restore: %s is back without its attributes; keeping it for heal\n", n->path);
            }
        }
    }
}

// Persist which nodes we have hidden (a HIDDEN_STATE_HEADER line, then path, device number and twin
// vendor, one node per line) so a crashed or KILL'd session — which never runs restore_hidden_nodes —
// can be healed later. Rewritten each time the hidden set changes; cleared on clean exit. Written via a temp file + rename so a crash mid-write
// cannot leave a truncated state file that strands a controller.
int write_hidden_state(const char *path, const struct hidden_node *nodes, int count) {
    if (path == NULL) {
        return -1;
    }
    char tmp[320];
    int written = snprintf(tmp, sizeof(tmp), "%s.tmp.%d", path, (int)getpid());
    if (written < 0 || (size_t)written >= sizeof(tmp)) {
        fprintf(stderr, "hidden-state: path too long for atomic write: %s\n", path);
        return -1;
    }
    // codeql[cpp/path-injection]: the root caller chooses this path on the command line.
    int fd = open(tmp, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
    if (fd < 0) {
        fprintf(stderr, "hidden-state: cannot write %s: %s\n", tmp, strerror(errno));
        return -1;
    }
    if (fchmod(fd, 0644) != 0) {
        fprintf(stderr, "hidden-state: chmod %s: %s\n", tmp, strerror(errno));
    }
    FILE *f = fdopen(fd, "w");
    if (f == NULL) {
        fprintf(stderr, "hidden-state: cannot write %s: %s\n", tmp, strerror(errno));
        close(fd);
        unlink(tmp);
        return -1;
    }
    fprintf(f, "%s %d\n", HIDDEN_STATE_HEADER, HIDDEN_STATE_VERSION);
    for (int i = 0; i < count; i++) {
        if (nodes[i].active) {
            // path maj min twin mode uid gid selinux — selinux may be "-" when unknown.
            const char *label = nodes[i].selinux[0] != '\0' ? nodes[i].selinux : "-";
            fprintf(f, "%s %u %u %x %o %u %u %s\n", nodes[i].path, major(nodes[i].rdev),
                    minor(nodes[i].rdev), (unsigned int)nodes[i].twin_vendor,
                    (unsigned int)(nodes[i].mode & 0777), (unsigned int)nodes[i].uid,
                    (unsigned int)nodes[i].gid, label);
        }
    }
    // Flushed to disk before the rename, or a power loss could leave the new name on an empty file.
    if (fflush(f) != 0 || fsync(fileno(f)) != 0) {
        fprintf(stderr, "hidden-state: flush %s: %s\n", tmp, strerror(errno));
        fclose(f);
        unlink(tmp);
        return -1;
    }
    if (fclose(f) != 0) {
        fprintf(stderr, "hidden-state: fclose %s: %s\n", tmp, strerror(errno));
        unlink(tmp);
        return -1;
    }
    if (rename(tmp, path) != 0) {
        fprintf(stderr, "hidden-state: rename %s -> %s: %s\n", tmp, path, strerror(errno));
        unlink(tmp);
        return -1;
    }
    return 0;
}

// Only an evdev node is ever hidden, so only one may be recreated. The state file sits in the app's
// directory, and restoring makes a device node: a corrupt or foreign line must not turn into one
// at an arbitrary path, or for an arbitrary device.
static int is_restorable_input_node(const char *path, unsigned int maj) {
    if (!is_evdev_event_node(path, maj)) {
        fprintf(stderr, "heal: refusing to restore %s (major %u)\n", path, maj);
        return 0;
    }
    return 1;
}

int hidden_state_header_version(const char *line) {
    size_t prefix = strlen(HIDDEN_STATE_HEADER);
    if (strncmp(line, HIDDEN_STATE_HEADER, prefix) != 0 || line[prefix] != ' ') {
        return 0;
    }
    int version = 0;
    return sscanf(line + prefix, "%d", &version) == 1 && version > 0 ? version : -1;
}

int parse_hidden_state_line(const char *line, struct hidden_node *out) {
    char parsed[256];
    unsigned int maj = 0;
    unsigned int min = 0;
    unsigned int twin_vendor = 0;
    unsigned int mode = 0;
    unsigned int uid = 0;
    unsigned int gid = 0;
    char selinux[64];
    selinux[0] = '\0';
    // Newer lines carry mode/uid/gid/selinux; older lines (3–4 fields) keep restore fallbacks.
    int fields = sscanf(line, "%255s %u %u %x %o %u %u %63s", parsed, &maj, &min, &twin_vendor,
                        &mode, &uid, &gid, selinux);
    if (fields < 3 || !is_restorable_input_node(parsed, maj)) {
        return 0;
    }
    if (min >= MINOR_LIMIT ||
        (fields >= 7 && (mode > 0777 || uid >= FIRST_APP_ID || gid >= FIRST_APP_ID))) {
        fprintf(stderr, "heal: refusing out-of-range record for %s\n", parsed);
        return 0;
    }
    memset(out, 0, sizeof(*out));
    snprintf(out->path, sizeof(out->path), "%s", parsed);
    out->rdev = makedev(maj, min);
    out->twin_vendor = (unsigned short)twin_vendor;
    if (fields >= 7) {
        out->mode = (mode_t)(mode & ~0002u);  // never recreate an input node world-writable
        out->uid = (uid_t)uid;
        out->gid = (gid_t)gid;
    }
    if (fields >= 8 && selinux[0] != '\0' && strcmp(selinux, "-") != 0) {
        snprintf(out->selinux, sizeof(out->selinux), "%s", selinux);
    }
    out->active = 1;
    return 1;
}

// Move a state file this heal will not act on out of the way, so the daemon can record afresh and the
// lines survive. 0 when the file could not be moved and was left in place.
static int keep_unhealed(const char *path, const char *suffix, const char *why) {
    char kept[400];
    snprintf(kept, sizeof(kept), "%s.%s-%ld", path, suffix, (long)time(NULL));
    fprintf(stderr, "heal: %s %s; keeping it as %s\n", path, why, kept);
    if (rename(path, kept) != 0) {
        fprintf(stderr, "heal: rename %s: %s\n", path, strerror(errno));
        return 0;
    }
    return 1;
}

// Restore nodes recorded in a hidden-state file left by a previous session (orphaned by a crash),
// then remove the file. restore_hidden_nodes skips any whose device is gone, so a controller that
// disconnected meanwhile leaves no dead node behind.
//
// A file with a line that cannot be read back, or more lines than fit, is renamed to
// `<path>.corrupt-<time>` rather than rewritten or removed: the lines this heal could not act on may
// be the only record of a hidden node. The kept copy stays beside the state file for a person to read;
// the diagnostics report does not include it.
// A file whose header names another version is kept the same way, as `<path>.future-<time>`, and not
// acted on at all.
int restore_from_state_file(const char *path, struct hidden_node *left, int max) {
    return restore_from_state_file_in(path, "/dev", left, max);
}

int restore_from_state_file_in(const char *path, const char *staging_dir, struct hidden_node *left,
                               int max) {
    if (path == NULL) {
        return 0;
    }
    sweep_restore_staging(staging_dir);
    sweep_state_temp_files(path);
    FILE *f = fopen(path, "r");
    if (f == NULL) {
        if (errno != ENOENT) {
            fprintf(stderr, "heal: cannot open %s: %s\n", path, strerror(errno));
        }
        return 0;
    }
    struct hidden_node nodes[MAX_HIDDEN_STATE_NODES];
    memset(nodes, 0, sizeof(nodes));
    int count = 0;
    int unread = 0;
    int first = 1;
    char line[320];
    while (fgets(line, sizeof(line), f) != NULL) {
        if (line[0] == '\n' || line[0] == '\0') {
            continue;
        }
        if (first) {
            first = 0;
            int version = hidden_state_header_version(line);
            if (version == HIDDEN_STATE_VERSION) {
                continue;
            }
            if (version != 0) {
                // Written by a different daemon: its lines may not mean what this one reads them as.
                fclose(f);
                keep_unhealed(path, "future", "is another hidden-state version; not healing it");
                return 0;
            }
        }
        if (count >= MAX_HIDDEN_STATE_NODES) {
            unread++;
            continue;
        }
        if (parse_hidden_state_line(line, &nodes[count])) {
            count++;
        } else {
            unread++;
        }
    }
    fclose(f);
    restore_hidden_nodes(nodes, count);
    int kept = 0;
    for (int i = 0; i < count; i++) {
        if (!nodes[i].active) {
            continue;
        }
        if (kept < max) {
            left[kept++] = nodes[i];
        } else if (max > 0) {
            fprintf(stderr, "heal: no room to carry %s forward\n", nodes[i].path);
        }
    }
    if (unread > 0) {
        char why[64];
        snprintf(why, sizeof(why), "has %d line(s) that could not be used", unread);
        if (!keep_unhealed(path, "corrupt", why)) {
            return kept;  // leave the original in place rather than lose those lines
        }
    }
    // Keep whatever refused to come back so the next heal tries again; a heal that restored
    // everything (or found the devices gone) has nothing left to record.
    if (count_active_hidden(nodes, count) > 0) {
        write_hidden_state(path, nodes, count);
    } else if (unread == 0 && unlink(path) != 0) {
        fprintf(stderr, "heal: cannot remove %s: %s\n", path, strerror(errno));
    }
    return kept;
}
