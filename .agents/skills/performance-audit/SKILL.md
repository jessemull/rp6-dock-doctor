---
name: performance-audit
description: >-
  Performance audit for RP6 Dock Doctor: counts what every user action and
  background job costs in root commands and slow reads, measures the app on the
  Retroid, and reports only problems backed by a count or a timing. Use when the
  user asks for a performance audit, says something is slow, or asks whether
  work is repeated.
---

# Performance Audit

The question: **does any action do work it does not need, and does the app ever cost the player or the game anything they could notice?**

Reading code for "slow" misses most of this, because every line looks correct. Count instead. Agents trace and count; tests and the handheld settle it.

The criteria are in `.agents/review/criteria/performance.md` (PERF). Read it first. The severities are in `.agents/review/REVIEW.md`.

## Rules

- **No fixes.** Report only. Do not change code, tests, or budgets in the repository.
- **No finding without a number.** A count (`action: command × times`, with the `path:line` of each call) or a timing with how it was taken. Anything else is "not proven" and goes under Not on the fix list.
- **A count that matches today's test is not a pass.** The test pins what the code does, including known repeats. Judge the count against what the action needs.
- **Say how each number was got:** counted by a test, traced by reading, or measured on the Retroid. Never turn a count into seconds without a timing.
- **The handheld is shared.** Check that nothing else is using it (`pgrep -fl 'scripts/e2e|run\.py'`) before an install, a tap, or a suite. The owner turns real controllers off. If it is not free, skip phase 4 and say so.

## 1. Count

```bash
./android/gradlew -p android :app:testDebugUnitTest --tests '*cost*'
rg -n "Should be" android/app/src/test/java/com/odininputmirror/cost
```

List every action in `performance.md` with its count for one controller and for four, and mark the ones no test covers.

## 2. Trace

Run one agent per group, in parallel, each with fresh context. Give it `performance.md`, its entry points, and the rule that it reads every function it follows. Do not give it the counts from phase 1 or earlier findings.

| Group | Actions |
| --- | --- |
| Background | supervisor tick docked and undocked, docking, undocking, controller on and off, a changed setting, sleep and wake |
| Screens | app start, coming back to the app, each tab, the Quick Settings tile, notifications |
| Mapping | opening Map, Test, Press to Map, switching controller, save, reset, presets |
| Drawing and forwarding | composition, animation, and polling in `ui/`; the daemon from `read()` to `write()`; files, logs, and memory over a long session |

Each agent returns two things:

1. A table: action, each slow call with its `path:line`, how many times it runs with one controller and with four, and how many the action needs.
2. Findings: what repeats or waits, the number, the smallest fix, and the count after it.

Compare the tables with phase 1. Where they disagree, one of them is wrong: find out which. Where a test is missing, write a throwaway one against `FakeHandheld` outside the repository's tracked files, or delete it afterwards, to get the count.

## 3. Sweep

Tracing actions misses what no action list names. So go the other way: start from the code and walk up to whatever triggers it. Run one agent per group, in parallel, with fresh context. Give these agents the findings so far, and ask only for what is missing from them and for any proposed fix that would miss a call site or break something.

| Group | Every one of these, found with `rg` |
| --- | --- |
| Root commands | each `shell` call and each function that reads a device list, up to its trigger, including boot, recovery, retries, and failures |
| Background | timers, loops, receivers, listeners, services, file and preference access, binder calls, regexes and parsing per tick, and every daemon source file |
| Screens | every file in `ui/`: main-thread work, recomposition, what a tab builds when it opens, polling while hidden |

Each agent ends with a table that has one line per site: site, trigger, and a finding number, "new", or "fine". A site with no line was not checked.

## 4. Measure

Follow [Performance in docs/DEVICE_TESTING.md](../../../docs/DEVICE_TESTING.md#performance): the `performance` suite for background work and forwarding delay, and `app_speed.py` for app start and tabs. Record the numbers, the build, and the commit.

## 5. Verify

Give every finding, from both directions, to one agent with fresh context, as claims to disprove: open each cited line, follow the calls again, and check that nothing can change between two reads of the same thing (a comment in the code may say why). Drop what it disproves, and say how many were dropped.

## 6. Report

Use `.agents/review/REPORT_TEMPLATE.md` exactly. Put the number in the Problem cell. A measurement that no finding explains is a finding too: say that its cause is not known. Order each table by what the user would notice first, then by what runs during a game.

Under Record, in place of a ledger, give the cost table: action, one controller, four controllers, needed, and how it was counted. Save the report to `.review/performance-<short head sha>/REPORT.md`, which is gitignored.

After a fix, lower the count in `cost/` in the same change and run this skill's phase 1 again.
