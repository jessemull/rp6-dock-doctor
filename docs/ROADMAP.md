# Roadmap

Product direction for Dock Pad Swap after the fork hardening pass. This is planning,
not a commitment to ship dates. Behavior described here is the **target**; today’s
code still follows the upstream Docking Enhancer UI plus grafted Settings.

Audience: tech-savvy handheld users (not only developers). Power-user detail stays in
[TECHNICAL.md](TECHNICAL.md).

---

## Goals

1. **One clear mental model** — which physical pad is Player 1–4, set once, reused on dock.
2. **Allowlisted pads** — after setup, only assigned controllers participate; a drawer full of
   extras does not get grabbed by accident.
3. **In-app walkthrough + short README** — wizard for setup; README for install and the
   “what did I configure?” reminder.
4. **UI we own** — hard fork under GPL-2.0; Compose UI can be fully replaced (layout, theme,
   navigation). Keep license and [NOTICE.md](../NOTICE.md) attribution.

---

## Current gaps (why this exists)

- Most of the Compose UI is still upstream Docking Enhancer (`com.odininputmirror`,
  `DockingEnhancerTheme`). Dock Pad Swap additions are mostly Settings (master, pad priority,
  extras, hooks, rumble), home mode/slot lines, and the QS tile.
- P1 is locked on the **home** screen (Favorite / manual pick); P2–P4 order lives under
  Settings → Pad priority. The Settings copy says “P1–P4” but priority is P2–P4 only.
- With no Favorite/manual pick, mirroring can take **any** eligible connected external as P1
  and fill Dock Pad 2–4 from other connected pads.
- README install steps omit Favorite, manual pick, and how player assignment works.
- Mapping / remap / test (upstream) is useful advanced tooling but dominates first-run attention.

---

## Target setup model

### Source of truth: Controllers screen

One list with four slots:

| Slot | Meaning |
|------|---------|
| Player 1 | Couch pad mirrored onto the built-in controller |
| Players 2–4 | Virtual **Dock Pad 2–4** |

- Empty slots allowed.
- Reorder (drag or Up/Down).
- Live feedback when the user presses a button on a pad (identify identical controllers).
- After setup completes, **only assigned pads** are used for mirroring / extras. Unlisted
  connected pads are ignored for assignment (Bluetooth reconnect allowlist stays aligned with
  this list).

Fold today’s Favorite + pad-priority lists into this single model. Do not keep three parallel
ways to assign players.

### First-run wizard (skippable, re-openable)

Reopen from Settings → **Set up controllers**. Reuse the Controllers screen body; do not invent
a second settings system.

1. **Welcome** — one sentence on what the app does; RP6 + dock + Bluetooth/USB pads.
2. **Permissions** — notifications (required for the foreground service).
3. **Turn on** — master enable + automatic mirror; explain dock → TV-pad mode.
4. **Your pads** — connect the pads you actually use; list live devices. Optional: press A
   (or similar) on the pad intended as Player 1 to disambiguate.
5. **Assign players** — the Controllers slot list (step above).
6. **Quick test** — press face buttons on each assigned pad; confirm seen.
7. **Optional** — emulator restart hooks / system extras (off / skip by default).
8. **Done** — “Next time: dock, turn pads on, play.” Point back to this wizard anytime.

Optional later: press-to-claim (Control Switch–style L+R lock) as a couch shortcut, not as the
only assignment path.

### Home after setup

- Status: mode (TV pad / Handheld), P1–P4 names or Empty, primary actions (toggle mode, edit
  controllers).
- Mapping / remap / test under **Advanced**.
- QS tile and notification actions stay for TV pad / Handheld.

### README (short)

1. Install APK, open once, allow notifications.
2. Run **Set up controllers** (or complete the first-launch wizard).
3. Dock + HDMI; assigned pads take their slots.
4. Note: Bluetooth reconnect may briefly drop all Bluetooth devices (already documented).
5. Link to TECHNICAL for internals.

---

## UI cleanup (same effort band)

Order matters: fix the assignment model first, then restyle.

1. Controllers screen as P1–P4 source of truth + wire assignment / allowlist behavior.
2. First-run wizard wrapping that screen; Settings entry to re-run it.
3. Simplify home to status + slots + primary actions.
4. Demote upstream dual-card / Favorite / mislabeled priority UI (remove or merge).
5. Compose theme pass (typography, color, layout) once structure is stable — full visual
   redo is allowed; this is not CSS, it is Jetpack Compose (`Theme.kt` and screens).
6. README + in-app “How this works” sheet matching the code.

---

## Patterns borrowed from elsewhere

| Pattern | Reference | Use |
|---------|-----------|-----|
| Ordered player slots | Steam “Reorder Controllers”, NX Redux Players page | Controllers screen |
| First-run wizard reusing Settings UI | Spela Controls onboarding | Wizard wraps Controllers |
| Player 1 lock / claim | Control Switch (L+R) | Optional later shortcut |
| Detect → assign order | EmuMapper | Mental model for handheld dock users |
| Short README + in-app depth | Docking Enhancer Plus install | Keep README thin |

---

## Out of scope for this track

- Rewriting the native daemon or PServer path.
- Fixing the RP6 USB-C DisplayPort hotplug firmware bug.
- Requiring Magisk / non-stock root.
- Shipping unsigned or alternate signing for the sole purpose of UI work.

---

## Suggested delivery slices

Small PRs, each reviewable alone:

1. **Controllers screen + allowlist behavior** (domain + Settings; home can still be ugly).
2. **First-run wizard** + “Set up controllers” entry + persistence that setup completed.
3. **Home simplification** (status / slots / actions).
4. **README + How this works** copy aligned with the new model.
5. **Theme / visual pass**.

Device gate applies to slices that change assignment or dock start behavior.

---

## Related docs

- [README.md](../README.md) — install and root/Bluetooth warnings (update when setup ships)
- [TECHNICAL.md](TECHNICAL.md) — app ↔ daemon protocol and RP6 notes
- [PACKS.md](PACKS.md) — device / emulator pack authoring
