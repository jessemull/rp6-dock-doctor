# UI redo — locked decisions

Source of truth for the UI redo. Update when a decision is confirmed in chat.
Implement only what is marked **LOCKED**.

### Visual references (keep)

| File | What it is | Use |
|------|------------|-----|
| [ui-refs/shell-left-rail-right-pane.jpg](ui-refs/shell-left-rail-right-pane.jpg) | Left icon tabs + right config (toggle / slider / select patterns, cyan) | **Primary shell + row patterns** |
| [ui-refs/slot-list/](ui-refs/slot-list/) | Ordered list / reorder patterns | **Players P1–P4** |

---

## Product (read this before every UI choice)

**This is a dock enhancer** — a hard fork of Docking Enhancer, rebranded as
**Dock Doctor**.

Primary job: when you dock the handheld to a display, the app makes TV-pad play
work — mode swap, mirroring, gestures, optional system extras / emulator hooks —
then gets out of the way.

Pads / Players are **supporting**. They are **not** the product identity. Do not
lead the IA, marketing copy, or first tab with “joypad manager” energy.

### Mistakes already made (do not repeat)

| Mistake | Why it was wrong |
|---------|------------------|
| Framing as Controllers-first / “joypad management” | Product is dock enhancement; pads are a subsystem |
| Gear → second Settings screen | Two apps; Dock/Advanced lived behind a door |
| Dual DeviceCards + giant mirror CTA | Upstream splash — **ditched**; no separate home |
| Home “Status” that is really controller status | Quiet dock status only, on Dock tab |
| Naming that sounds like a pad utility | Users installed a **dock** enhancer |
| “Pick” for assign | Use Set / Change / Clear / Up / Down |

### Brand

- App name: **Dock Doctor** (`app_name`) — **LOCKED** (user 2026-12-14).
- `applicationId` stays `com.jessemull.dockpadswap` this pass (no forced uninstall).
- Not “Joypad Dock”, not “Controllers”, not “Dock Pad Swap” as the title.

---

## Status key

| Tag | Meaning |
|-----|---------|
| **OPEN** | Not decided — discuss before building |
| **PROPOSED** | Waiting for user confirm |
| **LOCKED** | Confirmed — implement exactly this |
| **DEFER** | Explicitly later |

---

## 0. Shell (layout chrome)

| # | Decision | Status |
|---|----------|--------|
| 0.1 | **Left-hand navigation + right-hand content**. PULSE-style rail. | **LOCKED** |
| 0.2 | No gear that opens a second Settings screen. Right pane *is* the config. | **LOCKED** |
| 0.3 | Assignment domain stays `controllerSlotIds` + allowlist. | **LOCKED** |
| 0.4 | OLED near-black, one cyan accent, dense rows. No dual hero cards, no giant mirror CTA, no emoji pads. | **LOCKED** |
| 0.5 | **Dock-first IA** — first tab is the dock job. | **LOCKED** |
| 0.6 | **No separate home / splash.** Always-needed controls at top of Dock as normal rows. | **LOCKED** |
| 0.7 | Launcher icon: near-black + cyan dock/doctor mark (readable at small sizes). | **LOCKED** |

---

## 1. Tabs (left rail) — **LOCKED**

Order = product priority (dock enhancer).

| Order | Tab | Right pane |
|------:|-----|------------|
| 1 | **Dock** | Quiet status; Master; Automatic mirror; TV pad / Handheld select; short what’s-happening |
| 2 | **Gestures** | Home as Back; Select+Start kill; Virtual mouse |
| 3 | **Players** | Inline P1–P4 editor (Set/Change/Clear/Up/Down); allowlist note; wizard entry |
| 4 | **Extras** | System extras only (plain-English copy) |
| 5 | **Emulators** | Restart-on-dock toggles + Timing (On Connect / On Disconnect) |
| 6 | **More** | Mapping; rumble; notifications; diagnostics; built-in pad override; version |

Players editor is **inline in the right pane**. Device picker is a full-pane overlay.

---

## Settings control taxonomy

Shell ref patterns: **Toggle**, **Select**, **Slider**, **Boxed value**, **Action row**.

Players actions: **Set** / **Change** / **Clear** / **Up** / **Down** (never “Pick”).

First-stab OK for device picker, wizard, quiet status — expect a second visual pass.

---

## 7. Wizard — **LOCKED**

| Decision | Status |
|----------|--------|
| Skippable / re-openable; dock-first story then players | **LOCKED** |
| Does not invent a third settings system | **LOCKED** |
| `setupCompleted` flag | **LOCKED** |
| Title / copy: Dock Doctor setup (not “Set up controllers”) | **LOCKED** |

Steps: welcome → notifications → automatic mirror → assign players → done.

---

## 8. Out of scope

Native daemon rewrite, DP hotplug myth, Magisk, L+R claim, F-2 heal, `applicationId` migration.

---

## Changelog

| Date | Decision |
|------|----------|
| 2026-12-14 | Doc created; Controllers-first mistake recorded. |
| 2026-12-14 | Shell LOCKED: left rail + right pane. Dock-first IA. |
| 2026-12-14 | No home splash; always-needed controls = top of Dock. |
| 2026-12-14 | Brand **Dock Doctor** LOCKED. Tabs LOCKED Dock → Gestures → Players → Extras → More. Players inline + Set/Change/Clear/Up/Down. Wizard dock-first LOCKED. |
| 2026-12-14 | Implemented rail shell, panes, rename, launcher icon; Players/wizard/picker first stab. |
| 2026-12-14 | Next-pass backlog (not done): wider rail; focus ≠ selected; brand label distinct from tabs; selecting a tab also focuses it (stop Dock-stuck focus); rename/split Extras/More; hooks+debounce own tab; same-size toggle on/off; debounce = typed field + small ↑↓ not fat +/−. |
| 2026-12-14 | Extras titles: Enable Extras / Landscape Mode / Dim Screen. Debounce IME: stop window-focus rail steal so number fields keep focus. |
| 2026-12-14 | **Shipped bundle:** Emulators tab + platforms subtitles; Extras copy; full-height rail swatch; debounce − value + + typing fix. Prior pending list was: (1) Rename tab Hooks → Emulators. (2) Emulators header copy: restart on dock/undock for pad layout. (3) Per row: title = app name; subtitle = systems emulated (not package id). (4) Add platforms field on each emulator pack + wire to subtitle. (5) Section one-liner: on = force-stop dock/undock; off = leave alone (not duplicate titles). (6) Debounce copy: Timing / **On Connect** / **On Disconnect** (not After dock/undock). (7) Empty: “No known emulators installed.” (8) Selected-tab cyan swatch full height of row (top–bottom), not truncated mid-row. (9) **Fix debounce number field** — laggy, backspace broken, updates seconds late (controlled-state fight). Stepper chrome: **− value +** like the minus/value/plus ref (far-right style), but **floating buttons — no circles**; button height/size must **match the number** (not oversized +/- vs tiny digits). Labels **On Connect** / **On Disconnect**. Ref: `docs/ui-refs/number-stepper/`. (10) **Extras + Emulators copy** — **Title Case** for tab/section/row **titles** on both tabs (not sentence case — looks unprofessional). Descriptions: sentence case + period. Extras locked titles: “Extras Master”, “Gamepad Takeover”, “TV Landscape”, “Dim Handheld Screen”, “Performance Fan Mode” (or “Increase Fan Speed” if used as title). Extras descriptions: “Off ignores every option below.”; “Use external pads on TV instead of the built-in controls.”; “Keep the handheld screen sideways while docked.”; “Shorter timeout on the pocket screen while docked.”; “Increase fan speed while docked.” Section: “Changes while docked; restored when you undock.” Emulators: titles “Emulators”, “Timing”, “On Connect”, “On Disconnect”; same Title Case rule for emulator app name rows (already proper names). |
