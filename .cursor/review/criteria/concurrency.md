# Concurrency and timing (CONC)

**Review kinds:** pr, repo
**Applies when:** coroutines, threads, locks, `@Volatile` state, flows, timers, the supervisor tick, file handoffs between the app and the daemon, or the daemon's loop and signals are in scope.
**Policy:** `docs/TECHNICAL.md` (Changing a setting without restarting).

## How to review

List what runs concurrently: supervisor ticks, UI coroutines, the boot receiver, the tile service, PServer calls, and the daemon. For each piece of shared state (files in `filesDir`, caches, flows, preferences), name who writes it and who reads it, and whether the order is guaranteed.

## Criteria

- **CONC-01** (MUST) Daemon start, stop, restart, and `--heal` never overlap for the same controllers; the supervisor serializes them. Verify: trace each path that starts or kills the daemon.
- **CONC-02** (MUST) PServer calls are serialized and no code calls PServer while holding a lock another PServer caller needs. Verify: read the locks in `PServerExec` and `PServerShell` and every nested call.
- **CONC-03** (MUST) Coroutine cancellation is not swallowed: `runCatching` or a broad `catch` around suspending code rethrows `CancellationException`. Verify: search `runCatching` and `catch (e: Exception)` in suspending code.
- **CONC-04** (SHOULD) Shared mutable state (caches such as `installedShaCache`, singletons in `InputMirrorGraph`) is thread-safe or confined to one thread. Verify: read each write and read.
- **CONC-05** (MUST) File handoffs stay atomic: the config is written to a temp file and renamed, and readers tolerate a missing or partial heartbeat, pid, or capture file. Verify: read the writer and the reader.
- **CONC-06** (SHOULD) Blocking work runs off `Dispatchers.Main`, and flows are collected in a scope that ends with their owner. Verify: read each `launch`, `withContext`, and `collect`.
- **CONC-07** (SHOULD) Waits and retries are bounded: config pushes three times, restarts once, then holds; boot grace and settle delays are finite. Verify: read each loop's exit condition.
- **CONC-08** (MUST) The app writes the control fifo non-blocking, so a dead daemon cannot hang the writer. Verify: read the fifo writer's open flags.

## Automatic-fail signals

- Two daemons or a daemon and a heal able to act on the same node at once.
- A `CancellationException` swallowed by `runCatching`.
- A blocking fifo write.
