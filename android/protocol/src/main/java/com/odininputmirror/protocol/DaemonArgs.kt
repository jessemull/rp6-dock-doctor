package com.odininputmirror.protocol

/** Every option `input_mirror` accepts. The daemon rejects anything else with its usage text. */
object DaemonFlag {
    const val HOME_AS_BACK = "--home-as-back"
    const val COMBO_HOLD_KILL_APP = "--combo-hold-kill-app"
    const val VIRTUAL_MOUSE = "--virtual-mouse"
    const val NINTENDO_LAYOUT = "--nintendo-layout"
    const val HIDE_NODE = "--hide-node"
    const val EXTRA_SOURCE = "--extra-source"
    const val SLOT = "--slot"
    const val EXTRA_HIDE_NODE = "--extra-hide-node"
    const val HIDDEN_STATE_FILE = "--hidden-state-file"
    const val CONFIG_FILE = "--config-file"
    const val CONTROL_FIFO = "--control-fifo"
    const val CAPTURE_FILE = "--capture-file"
    const val PID_FILE = "--pid-file"
    const val HEARTBEAT_FILE = "--heartbeat-file"
    const val HEAL = "--heal"
    const val KEEPER = "--keeper"
    const val RESTORE_FILE = "--restore-file"
    const val NO_PRIMARY = "--no-primary"

    val ALL: Set<String> =
        setOf(
            HOME_AS_BACK,
            COMBO_HOLD_KILL_APP,
            VIRTUAL_MOUSE,
            NINTENDO_LAYOUT,
            HIDE_NODE,
            EXTRA_SOURCE,
            SLOT,
            EXTRA_HIDE_NODE,
            HIDDEN_STATE_FILE,
            CONFIG_FILE,
            CONTROL_FIFO,
            CAPTURE_FILE,
            PID_FILE,
            HEARTBEAT_FILE,
            HEAL,
            KEEPER,
            RESTORE_FILE,
            NO_PRIMARY,
        )
}

/** Exit status the daemon uses for a command line it does not understand. */
const val DAEMON_EXIT_USAGE = 2

/** Slot numbers `--slot` accepts: Player 1 is the mirror itself. */
val EXTRA_SLOTS: IntRange = 2..4

/** Players 2–4: each becomes a virtual Dock Pad fed from its own source. */
data class ExtraSource(
    val path: String,
    val slot: Int,
    val hideNodes: List<String> = emptyList(),
) {
    init {
        require(slot in EXTRA_SLOTS) { "slot $slot is outside $EXTRA_SLOTS" }
    }
}

/** A mirror launch: `input_mirror SOURCE TARGET [options]`. */
data class DaemonLaunch(
    val source: String,
    val target: String,
    val hiddenStateFile: String,
    val configFile: String,
    val controlFifo: String,
    val captureFile: String,
    val pidFile: String,
    val heartbeatFile: String,
    val homeAsBack: Boolean = false,
    val comboHoldKillApp: Boolean = false,
    val virtualMouse: Boolean = false,
    val nintendoLayout: Boolean = false,
    val hideNodes: List<String> = emptyList(),
    val extraSources: List<ExtraSource> = emptyList(),
) {
    /** The arguments after the binary, unquoted. The caller quotes them for its shell. */
    fun argv(): List<String> =
        buildList {
            add(source)
            add(target)
            if (homeAsBack) add(DaemonFlag.HOME_AS_BACK)
            if (comboHoldKillApp) add(DaemonFlag.COMBO_HOLD_KILL_APP)
            if (virtualMouse) add(DaemonFlag.VIRTUAL_MOUSE)
            if (nintendoLayout) add(DaemonFlag.NINTENDO_LAYOUT)
            hideNodes.forEach { addAll(listOf(DaemonFlag.HIDE_NODE, it)) }
            extraSources.sortedBy { it.slot }.forEach { extra ->
                addAll(listOf(DaemonFlag.EXTRA_SOURCE, extra.path, DaemonFlag.SLOT, extra.slot.toString()))
                extra.hideNodes.forEach { addAll(listOf(DaemonFlag.EXTRA_HIDE_NODE, it)) }
            }
            addAll(listOf(DaemonFlag.HIDDEN_STATE_FILE, hiddenStateFile))
            addAll(listOf(DaemonFlag.CONFIG_FILE, configFile))
            addAll(listOf(DaemonFlag.CONTROL_FIFO, controlFifo))
            addAll(listOf(DaemonFlag.CAPTURE_FILE, captureFile))
            addAll(listOf(DaemonFlag.PID_FILE, pidFile))
            addAll(listOf(DaemonFlag.HEARTBEAT_FILE, heartbeatFile))
        }
}

/**
 * `input_mirror --no-primary TARGET ...`: Players 2–4 with no Player 1. [target] is the built-in pad,
 * opened only so the daemon never grabs or hides it.
 */
data class DaemonPadsOnly(
    val target: String,
    val hiddenStateFile: String,
    val configFile: String,
    val captureFile: String,
    val controlFifo: String,
    val pidFile: String,
    val heartbeatFile: String,
    val extraSources: List<ExtraSource>,
) {
    fun argv(): List<String> =
        buildList {
            add(DaemonFlag.NO_PRIMARY)
            add(target)
            extraSources.sortedBy { it.slot }.forEach { extra ->
                addAll(listOf(DaemonFlag.EXTRA_SOURCE, extra.path, DaemonFlag.SLOT, extra.slot.toString()))
                extra.hideNodes.forEach { addAll(listOf(DaemonFlag.EXTRA_HIDE_NODE, it)) }
            }
            addAll(listOf(DaemonFlag.HIDDEN_STATE_FILE, hiddenStateFile))
            addAll(listOf(DaemonFlag.CONFIG_FILE, configFile))
            addAll(listOf(DaemonFlag.CAPTURE_FILE, captureFile))
            addAll(listOf(DaemonFlag.CONTROL_FIFO, controlFifo))
            addAll(listOf(DaemonFlag.PID_FILE, pidFile))
            addAll(listOf(DaemonFlag.HEARTBEAT_FILE, heartbeatFile))
        }
}

/** `input_mirror --heal --hidden-state-file PATH`: restore what a dead daemon left hidden, then exit. */
data class DaemonHeal(
    val hiddenStateFile: String,
) {
    fun argv(): List<String> = listOf(DaemonFlag.HEAL, DaemonFlag.HIDDEN_STATE_FILE, hiddenStateFile)
}

/**
 * `input_mirror --keeper ...`: holds no devices, and puts the dock extras in [restoreFile] back if
 * the app's data disappears while they are applied. Its own pid and heartbeat files, so it is never
 * mistaken for a running mirror.
 */
data class DaemonKeeper(
    val restoreFile: String,
    val pidFile: String,
    val heartbeatFile: String,
) {
    fun argv(): List<String> =
        listOf(
            DaemonFlag.KEEPER,
            DaemonFlag.RESTORE_FILE,
            restoreFile,
            DaemonFlag.PID_FILE,
            pidFile,
            DaemonFlag.HEARTBEAT_FILE,
            heartbeatFile,
        )
}
