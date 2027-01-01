# Performance and responsiveness (PERF)

**Review kinds:** pr, repo
**Applies when:** any Kotlin or C that runs in the app or the daemon is in scope, including code that only calls something slow.
**Policy:** `docs/TECHNICAL.md` (Architecture, Latency).

## How to review

Correct code can still be slow, and running off the main thread does not make it fast: the user waits either way. A privileged command is the unit of cost here. Each `shell.read` is two PServer transactions, takes roughly 0.1–0.2 s on the RP6, and waits its turn behind every other caller.

Count, do not judge by eye. For each user action or repeated job the scope touches, follow the calls from the entry point to the bottom and list every privileged command, `dumpsys`, file or asset read, and wait, with how many times each runs. Repeats hide behind innocent names: `identity()`, `sourceTraits()` and `readNodeLayout()` each read the whole device list. Inside `inOneRead { }` on the same thread they share one read of each list, so count the block once. The actions are:

- opening a tab, the mapping screen, Test, and Press to Map, and switching controllers
- saving or resetting a mapping, and changing a setting
- docking, undocking, and a controller connecting or disconnecting
- one supervisor tick, docked and undocked
- app start

`android/app/src/test/java/com/odininputmirror/cost/` holds the exact count for these actions, with one controller and with four. Start from it: run `./android/gradlew -p android :app:testDebugUnitTest --tests '*cost*'`, and count by hand only what it does not cover. A line there marked "Should be" is a known repeat that is not fixed, and is a finding.

A repo review counts all of them. A PR review counts each one that reaches a changed function, through callers as well as callees, even when the slow code itself did not change.

```bash
rg -n "shell\.(read|readFirstLine|exec)\(|readText\(|readLines\(|assets\s*\.open|openRawResource" android/app/src/main android/data/src/main
rg -n "readProcEntries\(|getConnectedControllers\(|frameworkDevices?\(|inOneRead" android/app/src/main android/data/src/main
rg -n "identity\(|(source|target)Traits\(|readNodeLayout\(|twinPassesCodesThrough\(" android/app/src/main android/data/src/main
rg -n "produceState|LaunchedEffect|delay\(|Thread\.sleep" android/app/src/main
```

A wait the user can see that the code does not need, or a repeated privileged command in an action or a tick, is at least SHOULD. A wait `docs/TECHNICAL.md` explains, such as starting the daemon, is needed. It is not NICE because the result is right.

## Criteria

- **PERF-01** (SHOULD) One action asks for the same thing once: no privileged command, `dumpsys`, file, or asset is read twice for an answer that cannot have changed in between. Verify: the count for each action, given as evidence in the form `action: command × times`, with the `path:line` of each call.
- **PERF-02** (SHOULD) Going between screens or modes that show the same thing does not load it again. Verify: list what each of them reads on entry, and compare it with what the one before already held.
- **PERF-03** (SHOULD) Nothing slow runs per item, per event, per frame, or per tick when once would do. Verify: read each loop, `collect`, poll, and tick body, and what it calls.
- **PERF-04** (SHOULD) Slow steps that do not need each other's result do not make the user wait for their sum, and nothing optional runs before the screen is usable. PServer runs one command at a time, so there the answer is fewer commands, not parallel ones. Verify: the order of `await`, `withContext`, and `join` on each path the user waits for.
- **PERF-05** (SHOULD) Late data does not move or blank what is already drawn: the first frame has its final layout, and loading and loaded states share one composable. Verify: for each value that arrives after the first frame, compare the layout before and after it.
- **PERF-06** (SHOULD) Composition and drawing stay cheap: no parsing, sorting, or allocation of size on each recomposition without `remember`, and fast-changing state is read as low as possible. Verify: read each composable that polls, animates, or draws the controller.
- **PERF-07** (MUST) The daemon's forwarding path gains no work per event: no allocation, file open, log write, or privileged call between reading an event and writing it. Verify: read the path from `read()` to `write()` and compare it with the base. A repo review has no base: list what the path does per event, and report any of these.
- **PERF-08** (SHOULD) A cache says what makes it wrong, and is cleared then. Verify: list what can change the answer (reconnect, a pad's mode, a recycled event node, a saved profile, an app update) and find the clear for each.
- **PERF-09** (SHOULD) A fix that removes a cache or adds a read, retry, or wait states its cost: the count from PERF-01 before and after. Verify: compare both sides of the diff. `not-applicable` in a repo review, which has no diff.
- **PERF-10** (SHOULD) Slow paths log how long they took, as `Setup for player … ready in … ms` does, so a slow one can be found from a report. Verify: read the log line for each action that waits on PServer.
- **PERF-11** (SHOULD) An action that runs privileged commands has an exact-count test in `cost/`, and a fix for a repeat lowers that count in the same change. Verify: name the test; undo the fix and see the test fail.
- **PERF-12** (SHOULD) The cost does not grow with what is connected: four controllers cost the same reads as one. Verify: the counts for one and for four, side by side.
- **PERF-13** (SHOULD) The app stays out of the game's way. While docked with nothing changing it runs no privileged command and wakes as little as it can; undocked and out of sight it runs none. Verify: the steady-tick count, and the `performance` device suite when the tick, the supervisor, or the daemon changed.
- **PERF-14** (SHOULD) A change to app start, a tab, the tick, or forwarding is measured on the Retroid, not judged by reading. Verify: numbers before and after from `docs/DEVICE_TESTING.md` (Performance), screens from `scripts/e2e/app_speed.py` and never the debug build. Without the handheld, VERIFY.
- **PERF-15** (SHOULD) A long session does not grow memory, logs, or saved files, and nothing is written to storage again when it has not changed. Verify: read each collection, listener, and file that outlives one action; the `soak` suite when one changed.

## Automatic-fail signals

- A PERF-01 `pass` with no count.
- The same privileged command run twice in one action with nothing able to change between.
- A count test loosened to a limit or a range, or raised without a reason.
- "It runs on `Dispatchers.IO`" given as the reason a wait is acceptable.
