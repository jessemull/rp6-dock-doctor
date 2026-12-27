/*
 * libFuzzer harness for parse_config — writes arbitrary bytes into a temp file and parses them.
 */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "../../../main/native/config.c"

int LLVMFuzzerTestOneInput(const uint8_t *data, size_t size) {
    if (size == 0) {
        return 0;
    }
    if (size > CONFIG_MAX_BYTES + 64) {
        size = CONFIG_MAX_BYTES + 64;
    }

    char path[] = "/tmp/im_cfg_fuzz_XXXXXX";
    int fd = mkstemp(path);
    if (fd < 0) {
        return 0;
    }
    if (write(fd, data, size) < 0) {
        close(fd);
        unlink(path);
        return 0;
    }
    close(fd);

    struct config current = {
        .home_as_back = 0,
        .combo_hold_kill_app = 0,
        .virtual_mouse = 0,
        .generation = 0,
        .binding_count = 0,
    };
    struct config out;
    memset(&out, 0, sizeof(out));
    (void)parse_config(path, &current, &out);
    unlink(path);
    return 0;
}