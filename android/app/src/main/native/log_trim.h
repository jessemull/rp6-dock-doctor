// Keeping the daemon log bounded within one session.
//
// The log is the daemon's stderr, a file the app created and owns so it can always read, clear and
// rotate it. Rotating it from here would replace it with a root-owned file the app cannot clear, so
// the file is trimmed in place instead: once it passes a size, only its newest part is kept.
#ifndef LOG_TRIM_H
#define LOG_TRIM_H

#include <sys/types.h>

#define LOG_TRIM_AT_BYTES (1024 * 1024)
#define LOG_KEEP_BYTES (256 * 1024)

// When the regular file behind `fd` is larger than `trim_at`, keep its last `keep` bytes, starting
// at a line boundary, behind a marker line. `fd` must be opened without O_APPEND, which would turn
// the rewrite at offset 0 into an append. Returns 1 when trimmed, 0 when not needed, -1 on error.
int trim_log_fd(int fd, off_t trim_at, off_t keep);

// trim_log_fd on whatever file stderr is, through a second, non-appending description of it.
void trim_stderr_log(void);

#endif  // LOG_TRIM_H
