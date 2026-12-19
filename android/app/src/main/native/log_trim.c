#include "log_trim.h"

#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

static const char TRIM_MARKER[] = "--- earlier output trimmed ---\n";

int trim_log_fd(int fd, off_t trim_at, off_t keep) {
    struct stat st;
    if (fstat(fd, &st) != 0 || !S_ISREG(st.st_mode) || st.st_size <= trim_at) {
        return 0;
    }
    if (keep > st.st_size) {
        keep = st.st_size;
    }
    char *tail = malloc((size_t)keep);
    if (tail == NULL) {
        return -1;
    }
    ssize_t got = pread(fd, tail, (size_t)keep, st.st_size - keep);
    if (got <= 0) {
        free(tail);
        return -1;
    }
    // Start on a whole line, so the kept part does not open with half of one.
    char *start = memchr(tail, '\n', (size_t)got);
    start = start == NULL ? tail : start + 1;
    size_t length = (size_t)(tail + got - start);

    off_t at = 0;
    int ok = pwrite(fd, TRIM_MARKER, sizeof(TRIM_MARKER) - 1, at) == (ssize_t)(sizeof(TRIM_MARKER) - 1);
    at += (off_t)(sizeof(TRIM_MARKER) - 1);
    ok = ok && pwrite(fd, start, length, at) == (ssize_t)length;
    at += (off_t)length;
    free(tail);
    if (!ok || ftruncate(fd, at) != 0) {
        return -1;
    }
    return 1;
}

void trim_stderr_log(void) {
    int fd = open("/proc/self/fd/2", O_RDWR | O_CLOEXEC);
    if (fd < 0) {
        return;
    }
    if (trim_log_fd(fd, LOG_TRIM_AT_BYTES, LOG_KEEP_BYTES) < 0) {
        fprintf(stderr, "log: trim failed: %s\n", strerror(errno));
    }
    close(fd);
}
