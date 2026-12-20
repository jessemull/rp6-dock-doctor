package com.odininputmirror.domain.model

data class MirrorStatus(
    val running: Boolean,
    val expectedRunning: Boolean,
    val source: String?,
    val target: String?,
    val sourceGuid: String?,
    val targetGuid: String?,
    val homeAsBack: Boolean,
    val comboHoldKillApp: Boolean,
    val virtualMouse: Boolean,
    val autoMirrorEnabled: Boolean,
    val docked: Boolean,
    val manualInternalGuid: String?,
    val manualExternalGuid: String? = null,
    val manualExternalName: String? = null,
    val manualExternalId: String? = null,
    val favoriteExternalId: String? = null,
    val favoriteExternalName: String? = null,
    val controllerSlotIds: List<String> = ControllerSlots.empty(),
    val padMode: String? = null,
    /** Stored TV/Handheld preference; survives undock so the Dock toggle can be set ahead of time. */
    val manualModeOverride: String? = null,
    val slotSummary: List<String> = emptyList(),
    val hookEventLog: List<String> = emptyList(),
    val masterEnabled: Boolean = true,
    /** The bundled daemon itself reports another protocol: forwarding is held until the app is reinstalled. */
    val daemonIncompatible: Boolean = false,
    /** Settings written by a newer app version: forwarding and extras are held until a reset. */
    val settingsTooNew: Boolean = false,
)

/**
 * Keep pad mode, slot lines, and the hook log from the supervisor's last publish.
 *
 * [com.odininputmirror.domain.usecase.GetMirrorStatusUseCase] does not compute those. A refresh
 * that copied this status's defaults over the screen would drop them, and the supervisor would
 * not emit again while its snapshot was unchanged.
 */
fun MirrorStatus.retainingPresentation(published: MirrorStatus?): MirrorStatus {
    if (published?.padMode == null) return this
    return copy(
        padMode = published.padMode,
        manualModeOverride = published.manualModeOverride,
        slotSummary = published.slotSummary,
        hookEventLog = published.hookEventLog,
        daemonIncompatible = published.daemonIncompatible,
    )
}
