package com.odininputmirror.data

import android.view.KeyEvent
import android.view.MotionEvent
import java.io.File

internal val CONTROLLER_BUTTONS =
    intArrayOf(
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

internal val CONTROLLER_AXES =
    intArrayOf(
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

// Which migrations the settings file has been through (see AndroidMirrorSettingsRepository).
internal const val KEY_SCHEMA_VERSION = "schema_version"
internal const val KEY_HOME_AS_BACK = "home_as_back"
internal const val KEY_SELECT_R1_HOME = "select_r1_home"

// The same switch while Select + R1 closed the app. Read only when the one above was never set.
internal const val KEY_SELECT_R1_CLOSE = "combo_hold_kill_app"
internal const val KEY_VIRTUAL_MOUSE = "virtual_mouse"
internal const val KEY_SELECT_L1_BACK = "select_l1_back"
internal const val KEY_DOCK_CONTROLLER = "dock_controller"

// Generation of the live options (see MirrorSettings.configGeneration docs).
internal const val KEY_CONFIG_GENERATION = "config_generation"
internal const val KEY_MANUAL_INTERNAL_GUID = "manual_internal_guid"
internal const val KEY_MANUAL_INTERNAL_ID = "manual_internal_id"
internal const val KEY_MANUAL_EXTERNAL_GUID = "manual_external_guid"
internal const val KEY_MANUAL_EXTERNAL_NAME = "manual_external_name"
internal const val KEY_MANUAL_EXTERNAL_ID = "manual_external_id"
internal const val KEY_FAVORITE_EXTERNAL_NAME = "favorite_external_name"
internal const val KEY_MASTER_ENABLED = "master_enabled"
internal const val KEY_CONNECT_DEBOUNCE_MS = "connect_debounce_ms"
internal const val KEY_DISCONNECT_DEBOUNCE_MS = "disconnect_debounce_ms"
internal const val KEY_BLUETOOTH_RECONNECT = "bluetooth_reconnect"

// Pre-Controllers P1 pick and soft priority list. Only read, by the schema 1 migration, which then
// deletes them.
internal const val LEGACY_KEY_FAVORITE_EXTERNAL_ID = "favorite_external_id"
internal const val LEGACY_KEY_PAD_PRIORITY_IDS = "pad_priority_ids"

// Automatic Forwarding, the stored TV/handheld override, and rumble. Only read, by the schema 3
// migration, which then deletes them.
internal const val LEGACY_KEY_AUTO_MIRROR_ENABLED = "auto_mirror_enabled"
internal const val LEGACY_KEY_MANUAL_MODE_OVERRIDE = "manual_mode_override"
internal const val LEGACY_KEY_RUMBLE_ENABLED = "rumble_enabled"
internal const val LEGACY_KEY_RUMBLE_STRENGTH = "rumble_strength"

// What was last launched (MirrorRuntimeState). Its own file since schema 2, so reading status never
// writes the user's settings; the migration moves the keys over under the same names.
internal const val RUNTIME_PREFS = "input_mirror_runtime"
internal const val KEY_SOURCE = "source"
internal const val KEY_TARGET = "target"
internal const val KEY_SOURCE_GUID = "source_guid"
internal const val KEY_TARGET_GUID = "target_guid"
internal const val KEY_SOURCE_STABLE_ID = "source_stable_id"
internal const val KEY_PAUSED_PLAYER_ONE = "paused_player_one"
internal const val KEY_EXPECTED_RUNNING = "expected_running"
internal const val KEY_STARTED_AT = "started_at"
internal const val KEY_STARTED_HIDE_NODES = "started_hide_nodes"
internal const val KEY_STARTED_EXTRA_PADS = "started_extra_pads"
internal val RUNTIME_KEYS =
    listOf(
        KEY_SOURCE,
        KEY_TARGET,
        KEY_SOURCE_GUID,
        KEY_TARGET_GUID,
        KEY_EXPECTED_RUNNING,
        KEY_STARTED_AT,
        KEY_STARTED_HIDE_NODES,
        KEY_STARTED_EXTRA_PADS,
    )
internal const val KEY_CONTROLLER_SLOT_IDS = "controller_slot_ids"
internal const val KEY_CONTROLLER_SLOT_NAMES = "controller_slot_names"
internal const val KEY_SETUP_COMPLETED = "setup_completed"
internal const val KEY_HOOK_PACKAGE_NAMES = "hook_package_names"
internal const val KEY_AUTO_CLOSE_APP_NAMES = "auto_close_app_names"
internal const val KEY_SYSTEM_EXTRAS_ENABLED = "system_extras_enabled"
internal const val KEY_ENABLED_SYSTEM_EXTRA_IDS = "enabled_system_extra_ids"
internal const val KEY_SYSTEM_EXTRA_CHOICES = "system_extra_choices"
internal const val KEY_SYSTEM_EXTRA_NUMBERS = "system_extra_numbers"

/** Per-controller profile records (see ProfileCodec). */
internal const val KEY_PROFILE_PREFIX = "profile_v1_"

internal const val STARTING_GRACE_MS = 1500L
internal const val HEARTBEAT_STALE_MS = 5000L

// After a heal that was not delivered, or that left the hidden-state file in place, wait this long
// before spawning another root --heal. The supervisor otherwise retries every tick.
internal const val HEAL_BACKOFF_MS = 30_000L

/**
 * Shell that sets `pids` to the daemons running [binary]: those `pidof` names whose
 * executable is this app's copy. Upstream Docking Enhancer, installable beside this app, runs its
 * own `input_mirror`, and a bare pidof would stop or wait on that one too. A daemon whose binary an
 * update has since replaced still matches, through the kernel's " (deleted)" suffix. The path is
 * also compared resolved: before Android 11 `/data/user/0` is a symlink, and the kernel reports
 * where it leads.
 */
internal fun ownDaemonPids(binary: File): String {
    val path = binary.absolutePath
    val name = binary.name
    require(name.matches(Regex("[A-Za-z0-9_.-]+"))) { "unexpected daemon name $name" }
    // "x" when it cannot be resolved: an empty pattern would match a process that cannot be read.
    return "real=\$(readlink -f ${path.shellQuote()} 2>/dev/null); real=\${real:-x}; " +
        "pids=; for p in \$(pidof $name 2>/dev/null); do " +
        "case \"\$(readlink /proc/\$p/exe 2>/dev/null)\" in " +
        "${path.shellQuote()}|${"$path (deleted)".shellQuote()}|\"\$real\"|\"\$real (deleted)\") " +
        "pids=\"\$pids \$p\";; esac; done"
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
