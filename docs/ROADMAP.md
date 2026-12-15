# Roadmap

Product direction for Dock Pad Swap after the fork hardening pass. This is planning,
not a commitment to ship dates. Behavior and UI described here are the **target**; today’s
code still follows the upstream Docking Enhancer shell plus grafted Dock Pad Swap Settings.

Audience: tech-savvy handheld gamers (not only developers). Power-user detail stays in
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
5. **Familiar to gamers** — Steam Deck Game Mode / QAM–style settings density and navigation;
   OLED-dark look with intentional accent (PULSE-class handheld companion apps), not a generic
   Android utility splash.

---

## What you see today (provenance)

Use this when deciding what to keep vs rewrite. Package remains `com.odininputmirror`; theme is
still `DockingEnhancerTheme`.

| Surface | Whose | Notes |
|---------|--------|------|
| Home splash | Mostly **upstream** | Dual Local/External cards, three gesture toggles, giant primary button, ACTIVE/DOCKED pills, gear |
| Home grafts | **Ours** | Mode line, slot summary lines, Toggle mode; title string “Dock Pad Swap” |
| Gear → Settings | **Upstream** shell | Full screen (not a menu). Upstream sections: Notifications, Diagnostics |
| Settings middle block | **Ours** | `DockPadSettingsSection`: master, extras, debounce, pad priority, rumble, emulator hooks, live status |
| Controller setup (map/remap/test) | **Upstream** | Opened from “Set up controls” *inside* the External card |
| QS tile | **Ours** | TV pad / Handheld |

Upstream’s job was “pick Local + External and mirror.” Ours is “configure dock + players once,
then forget it.” The splash is still optimized for their job, which is why it feels wrong.

---

## Current gaps (why this exists)

### Product / assignment

- P1 is locked on the **home** screen (Favorite / manual pick); P2–P4 order lives under
  Settings → Pad priority. The Settings copy says “P1–P4” but priority is P2–P4 only.
- With no Favorite/manual pick, mirroring can take **any** eligible connected external as P1
  and fill Dock Pad 2–4 from other connected pads.
- README install steps omit Favorite, manual pick, and how player assignment works.
- Mapping / remap / test is useful advanced tooling but dominates first-run attention.

### UI / UX (known anti-patterns)

- Giant Local/External cards burn the first fold on picker chrome, not on “is this configured?”
- Home is a second, conflicting “dashboard” while the real config already lives behind the gear —
  two shapes for one settings app.
- Nested actions on cards (card tap vs Favorite vs Set up controls) — buttons inside buttons.
- Parallel assignment UIs (Favorite vs priority vs future slots) confuse the journey.
- Controls appear/disappear with dock/state without clear empty states.
- Loud ACTIVE/DOCKED pills and a giant red/blue “Turn On/Off Automatic Mirror” CTA treat a
  preference like a launch button; auto-mirror should be a normal toggle + quiet status.
- Three splash toggles (Home as Back, Select+Start kill, Virtual mouse) are **upstream** and
  belong under Gestures — good features, wrong elevation.
- Visual language reads as generic Material + emoji gamepad, not a handheld gaming companion.

---

## Target information architecture

One settings-shaped app. Tabs **or** a single scrolling page with section headers both work;
Controllers is first-class because of the wizard. Prefer Steam Deck–familiar patterns: dense
rows (title + subtitle + switch/chevron), quiet status chips, controller-complete focus, optional
footer glyph hints (`Ⓐ` / `Ⓑ`) later.

| Area | Contents |
|------|----------|
| **Status** | Mode (TV pad / Handheld), docked, mirror on/off as a **toggle row** + quiet chip; P1–P4 summary; toggle mode when docked |
| **Controllers** | Four-slot list (source of truth); entry to wizard; live press-to-identify |
| **Gestures** | Home as Back, Select+Start kill, Virtual mouse (moved off the splash) |
| **Dock / extras** | Master enable, system extras, emulator hooks, debounce |
| **Advanced** | Mapping / remap / test, rumble test, diagnostics, notifications |

Demote or remove: dual hero cards, Favorite-as-separate-concept, mislabeled “P1–P4” priority,
giant primary mirror button, emoji-heavy device cards.

QS tile and notification actions stay for TV pad / Handheld.

---

## Target setup model

### Source of truth: Controllers screen

One list with four slots:

| Slot | Meaning |
|------|---------|
| Player 1 | Couch pad mirrored onto the built-in controller |
| Players 2–4 | Virtual **Dock Pad 2–4** |

- Empty slots allowed.
- Reorder (drag or Up/Down) — Steam “Reorder Controllers” mental model.
- Live feedback when the user presses a button on a pad (identify identical controllers).
- After setup completes, **only assigned pads** are used for mirroring / extras. Unlisted
  connected pads are ignored for assignment (Bluetooth reconnect allowlist stays aligned with
  this list).

Fold today’s Favorite + pad-priority lists into this single model. Do not keep three parallel
ways to assign players.

### First-run wizard (skippable, re-openable)

Reopen from Controllers / Settings → **Set up controllers**. Reuse the Controllers screen body;
do not invent a second settings system. The wizard is part of the UI redesign, not a layer of
copy on the old splash.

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

### README (short)

1. Install APK, open once, allow notifications.
2. Run **Set up controllers** (or complete the first-launch wizard).
3. Dock + HDMI; assigned pads take their slots.
4. Note: Bluetooth reconnect may briefly drop all Bluetooth devices (already documented).
5. Link to TECHNICAL for internals.

---

## Visual language

Structure first, then paint. Full Compose redo is allowed (`Theme.kt` and screens) — not CSS.

**Aim for**

- Near-black OLED base (Steam Deck / PULSE territory), one intentional accent (cyan *or*
  magenta — not both fighting).
- Dense, uniform rows; small status chips instead of loud pills and panic CTAs.
- Optional cut/angled corners or subtle frame language (PULSE Cyberpunk / Neon / OLED themes as
  reference), used sparingly.
- Personality in theme and typography; kill emoji hero cards (use small glyphs or none).
- Controller-first navigation everywhere (already a fork strength — keep it while restyling).

**Do not**

- Buttons inside tappable cards.
- Parallel assignment UIs.
- State-dependent mystery controls without empty states.
- Full-screen “second apps” for what should be a section (except focused flows like the wizard
  or mapping editor).
- Treating auto-mirror as a giant destructive/primary launch button.

---

## Patterns borrowed from elsewhere

| Pattern | Reference | Use |
|---------|-----------|-----|
| Dense settings rows, quiet status, pad-native nav | Steam Deck Game Mode / QAM | Whole app chrome |
| Few top-level places; OLED + Cyberpunk-class themes | [PULSE](https://github.com/keiretrogaming/pulse) (RP6 / Odin companion) | IA + visual bar |
| Ordered player slots | Steam “Reorder Controllers”, NX Redux Players page | Controllers screen |
| First-run wizard reusing Settings UI | Spela Controls onboarding | Wizard wraps Controllers |
| Theme packs (Neon / OLED / Synthwave) | DroidDeck appearance | Optional later polish |
| Player 1 lock / claim | Control Switch (L+R) | Optional later shortcut |
| Detect → assign order | EmuMapper | Mental model for handheld dock users |
| Short README + in-app depth | Docking Enhancer Plus install | Keep README thin |

---

## Out of scope for this track

- Rewriting the native daemon or PServer path.
- Fixing the RP6 USB-C DisplayPort hotplug firmware bug.
- Requiring Magisk / non-stock root.
- Shipping unsigned or alternate signing for the sole purpose of UI work.
- Full Iron Man / HUD chrome on every row (accent and density beat decoration).

---

## Suggested delivery slices

Small PRs, each reviewable alone. Order: model → wizard → IA shell → copy → theme.

1. **Controllers screen + allowlist behavior** (domain + UI; old home can remain briefly).
2. **First-run wizard** + “Set up controllers” entry + persistence that setup completed.
3. **IA shell** — Status / Controllers / Gestures / Dock / Advanced; move splash toggles and
   demote dual cards / Favorite / giant mirror CTA.
4. **README + How this works** copy aligned with the new model.
5. **Theme / visual pass** — OLED + accent, row chrome, chips; Steam/PULSE familiarity.

Device gate applies to slices that change assignment or dock start behavior.

Process reminder: finish one more clean **repo-review** on `main` (and remediations) before
cutting a UI branch; then use **pr-review** per UI PR.

### Deferred hardening (post-remediation)

- **Hidden-node heal after failed restore (repo-review F-2 / NAT-04).** Happy-path
  restore + `setxattr` works on the RP6. If `chown`/`setxattr` ever fails while the
  node is already back on disk, today’s code can clear `active` and drop it from the
  heal set — worst case a pad stays invisible to EventHub until reboot. Low likelihood
  on this device; keep as a native follow-up: leave failed restores in the heal set
  (and/or force a bad-label heal on-device once to confirm). Do not block UI work on it.

---

## Related docs

- [README.md](../README.md) — install and root/Bluetooth warnings (update when setup ships)
- [TECHNICAL.md](TECHNICAL.md) — app ↔ daemon protocol and RP6 notes
- [PACKS.md](PACKS.md) — device / emulator pack authoring
