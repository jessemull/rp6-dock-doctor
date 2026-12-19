package com.odininputmirror.data

import android.view.KeyEvent
import android.view.MotionEvent
import java.io.File

internal val CONTROLLER_BUTTONS = intArrayOf(
    KeyEvent.KEYCODE_BUTTON_A,
    KeyEvent.KEYCODE_BUTTON_B,
    KeyEvent.KEYCODE_BUTTON_X,
    KeyEvent.KEYCODE_BUTTON_Y,
    KeyEvent.KEYCODE_BUTTON_L1,
    KeyEvent.KEYCODE_BUTTON_R1,
    KeyEvent.KEYCODE_BUTTON_L2,
    KeyEvent.KEYCODE_BUTTON_R2,
    KeyEvent.KEYCODE_BUTTON_THUMBL,
    KeyEvent.KEYCODE_BUTTON_THUMBR,
    KeyEvent.KEYCODE_BUTTON_START,
    KeyEvent.KEYCODE_BUTTON_SELECT,
    KeyEvent.KEYCODE_DPAD_UP,
    KeyEvent.KEYCODE_DPAD_DOWN,
    KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT,
)

internal val CONTROLLER_AXES = intArrayOf(
    MotionEvent.AXIS_X,
    MotionEvent.AXIS_Y,
    MotionEvent.AXIS_Z,
    MotionEvent.AXIS_RX,
    MotionEvent.AXIS_RY,
    MotionEvent.AXIS_RZ,
    MotionEvent.AXIS_HAT_X,
    MotionEvent.AXIS_HAT_Y,
    MotionEvent.AXIS_LTRIGGER,
    MotionEvent.AXIS_RTRIGGER,
)

internal const val BUS_USB = 0x0003
internal const val BUS_BLUETOOTH = 0x0005

internal const val PREFS = "input_mirror"
internal const val KEY_SOURCE = "source"
internal const val KEY_TARGET = "target"
internal const val KEY_SOURCE_GUID = "source_guid"
internal const val KEY_TARGET_GUID = "target_guid"
internal const val KEY_HOME_AS_BACK = "home_as_back"
internal const val KEY_COMBO_HOLD_KILL_APP = "combo_hold_kill_app"
internal const val KEY_VIRTUAL_MOUSE = "virtual_mouse"
internal const val KEY_AUTO_MIRROR_ENABLED = "auto_mirror_enabled"
// Generation of the live options (see MirrorSettings.configGeneration docs).
internal const val KEY_CONFIG_GENERATION = "config_generation"
internal const val KEY_EXPECTED_RUNNING = "expected_running"
internal const val KEY_STARTED_AT = "started_at"
internal const val KEY_MANUAL_INTERNAL_GUID = "manual_internal_guid"
internal const val KEY_MANUAL_EXTERNAL_GUID = "manual_external_guid"
internal const val KEY_MANUAL_EXTERNAL_NAME = "manual_external_name"
internal const val KEY_MANUAL_EXTERNAL_ID = "manual_external_id"
internal const val KEY_FAVORITE_EXTERNAL_ID = "favorite_external_id"
internal const val KEY_FAVORITE_EXTERNAL_NAME = "favorite_external_name"
internal const val KEY_STARTED_HIDE_NODES = "started_hide_nodes"
internal const val KEY_STARTED_EXTRA_PADS = "started_extra_pads"
internal const val KEY_MASTER_ENABLED = "master_enabled"
internal const val KEY_CONNECT_DEBOUNCE_MS = "connect_debounce_ms"
internal const val KEY_DISCONNECT_DEBOUNCE_MS = "disconnect_debounce_ms"
internal const val KEY_MANUAL_MODE_OVERRIDE = "manual_mode_override"
internal const val KEY_PAD_PRIORITY_IDS = "pad_priority_ids"
internal const val KEY_CONTROLLER_SLOT_IDS = "controller_slot_ids"
internal const val KEY_CONTROLLER_SLOT_NAMES = "controller_slot_names"
internal const val KEY_SETUP_COMPLETED = "setup_completed"
internal const val KEY_RUMBLE_ENABLED = "rumble_enabled"
internal const val KEY_RUMBLE_STRENGTH = "rumble_strength"
internal const val KEY_HOOK_PACKAGE_NAMES = "hook_package_names"
internal const val KEY_SYSTEM_EXTRAS_ENABLED = "system_extras_enabled"
internal const val KEY_ENABLED_SYSTEM_EXTRA_IDS = "enabled_system_extra_ids"
// Namespace for per-controller mappings, keyed by the REAL device's vendor:product. Namespaced
// because these share a preferences file with the mirror's own settings.
internal const val KEY_MAPPING_PREFIX = "mapping_"

/** Per-controller profile records (see ProfileCodec); `mapping_` entries are only read to migrate. */
internal const val KEY_PROFILE_PREFIX = "profile_v1_"

internal const val STARTING_GRACE_MS = 1500L
internal const val HEARTBEAT_STALE_MS = 5000L
// After a heal that was not delivered, or that left the hidden-state file in place, wait this long
// before spawning another root --heal. The supervisor otherwise retries every tick.
internal const val HEAL_BACKOFF_MS = 30_000L
// Line prefix the daemon uses to acknowledge the config it is actually running. Liveness uses the
// heartbeat file's mtime (and non-emptiness), not line 1; the body still carries a timestamp then
// "key value" pairs such as generation.
internal const val GENERATION_PREFIX = "generation "
// Commands the control fifo carries. It is a channel rather than a signal precisely so that the
// mapping wizard's capture steps could join it without any new machinery.
internal const val RELOAD_COMMAND = "reload\n"
// The daemon stops forwarding while a capture step is open — pressing A to map it must not also
// press A in whatever is on screen — and closes the step on its own after 30s, so a wizard that
// crashed cannot leave the controller mute.
internal const val CAPTURE_BUTTON_COMMAND = "capture button\n"
internal const val CAPTURE_STICK_COMMAND = "capture stick\n"
internal const val CAPTURE_OFF_COMMAND = "capture off\n"
internal const val MONITOR_ON_COMMAND = "monitor on\n"
internal const val MONITOR_OFF_COMMAND = "monitor off\n"
// `rumble SLOT STRONG WEAK DURATION_MS` — handled by input_mirror when built from matching sources.
internal const val RUMBLE_COMMAND_PREFIX = "rumble"
/**
 * Shell that sets `pids` to the daemons running [binary]: those `pidof input_mirror` names whose
 * executable is this app's copy. Upstream Docking Enhancer, installable beside this app, runs its
 * own `input_mirror`, and a bare pidof would stop or wait on that one too. A daemon whose binary an
 * update has since replaced still matches, through the kernel's " (deleted)" suffix.
 */
internal fun ownDaemonPids(binary: File): String {
    val path = binary.absolutePath
    return "pids=; for p in \$(pidof input_mirror 2>/dev/null); do " +
        "case \"\$(readlink /proc/\$p/exe 2>/dev/null)\" in " +
        "${path.shellQuote()}|${"$path (deleted)".shellQuote()}) pids=\"\$pids \$p\";; esac; done"
}

/** Prints BUSY while one of this app's daemons is running, CLEAR otherwise. */
internal fun daemonBusyProbe(binary: File): String =
    "${ownDaemonPids(binary)}; [ -n \"\$pids\" ] && echo BUSY || echo CLEAR"

// Give the daemon time to run its cleanup (restore hidden nodes, destroy uinput devices) on SIGTERM
// before escalating to SIGKILL. 0.5s comfortably covers the restore (a handful of syscalls) even
// under load, so a stop never orphans a hidden node.
internal fun stopMirrorCommand(binary: File): String =
    "${ownDaemonPids(binary)}; [ -z \"\$pids\" ] && exit 0; kill -TERM \$pids 2>/dev/null; sleep 0.5; " +
        "for pid in \$pids; do [ -d /proc/\$pid ] && kill -KILL \$pid 2>/dev/null; done; exit 0"
