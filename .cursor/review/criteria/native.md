# Native daemon (NAT)

**Review kinds:** pr, repo
**Applies when:** any file under `android/app/src/main/native/`, `android/app/src/test/native/`, `scripts/build-input-mirror.*`, or the committed binary is in scope, and on every repo review.
**Policy:** `docs/TECHNICAL.md` (Architecture, Hiding the external controller, App ↔ daemon protocol, Latency).

## How to review

The daemon runs as root and owns the user's controllers while it runs. Read every changed C file in full. For each `read`, `write`, `ioctl`, `open`, `mknod`, `link`, string operation, and array index, check the length and the error path. Follow every exit path (normal, signal, error) and confirm what it releases.

```bash
rg -n "strcpy|strcat|sprintf\(|gets\(|atoi|atol|scanf" android/app/src/main/native
rg -n "signal\(|sigaction|SIGTERM|SIGHUP|SIGINT" android/app/src/main/native
```

## Criteria

- **NAT-01** (MUST) No out-of-bounds access: every index, `memcpy`, `snprintf`, and `read` is bounded by its buffer, `snprintf` truncation is handled where it matters, and no `strcpy`/`strcat`/`sprintf`/`gets` is used. Verify: the first search and each changed buffer.
- **NAT-02** (MUST) Numbers are parsed with `strtol`/`strtoll` plus end-pointer and range checks, and config values (kind, code, dir, generation) are range-checked as `docs/TECHNICAL.md` describes; a bad row is dropped on its own. Verify: `config.c` and its tests.
- **NAT-03** (MUST) Every syscall and ioctl result is checked (`open`, `EVIOCGRAB`, `EVIOCGID`, uinput writes, `mknod`, `chown`, `setxattr`, `link`), and failures are written to stderr, which is the daemon log. Verify: read each call.
- **NAT-04** (MUST) Every exit path releases what it holds: fds closed, uinput devices destroyed, `EVIOCGRAB` released, hidden nodes restored, pid and heartbeat removed only if still ours; `--heal` covers a crash. Verify: walk normal exit, each signal, and each error exit.
- **NAT-05** (MUST) Signal handlers only set `volatile sig_atomic_t` flags or call async-signal-safe functions; the main loop notices them and exits cleanly. Verify: the second search.
- **NAT-06** (MUST) Device identity is confirmed (`EVIOCGID`, twin vendor check) immediately before hiding or grabbing, and the built-in pad and unconfigured devices are never hidden or grabbed. Verify: `hide_nodes.c`, `evdev.c`, and the callers.
- **NAT-07** (SHOULD) The poll loop cannot spin or block: `POLLHUP`/`POLLERR` handled, the control fifo opened `O_RDWR`, capture steps time out after 30 s, and no blocking call sits on the forwarding path. Verify: read the loop.
- **NAT-08** (MUST) Hardening flags in `scripts/build-input-mirror.sh` and `.ps1` are not weakened (`-Werror`, `-D_FORTIFY_SOURCE`, `-fstack-protector-strong`, PIE, RELRO), and both scripts build the same way. Verify: diff both scripts.
- **NAT-09** (SHOULD) New or changed daemon behavior has a host test in `daemon_test.c`. Verify: name the test that fails if the behavior breaks.
- **NAT-10** (SHOULD) Forwarding keeps `SYN_REPORT` framing, neither drops nor duplicates events, and releases held buttons when a mapping or capture state ends. Verify: read the forwarding and release paths.

## Automatic-fail signals

- An unbounded copy or unchecked index on data from a device, file, or fifo.
- An exit path that leaves a node hidden, a grab held, or a uinput device alive.
- Weakened hardening flags.
