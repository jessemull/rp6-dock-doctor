package com.odininputmirror.domain.pack

/**
 * A single typed hook step from a pack. [type] must be listed in [HookActionCatalog.allowedTypes].
 * Unknown fields in JSON are ignored at parse time.
 */
data class HookAction(
    val type: String,
    val title: String? = null,
    val text: String? = null,
    val packageName: String? = null,
    val key: String? = null,
    val value: String? = null,
    val namespace: String? = null,
    /** Names the app's own words for a notice; [title] and [text] stand in when it has none. */
    val titleKey: String? = null,
    val textKey: String? = null,
) {
    /** What this writes to, so two actions on one setting can be matched whatever their values. */
    val target: String get() = "$type:${namespace.orEmpty()}:${key.orEmpty()}"
}

data class SettingsPermit(
    val namespace: String,
    val key: String,
)

data class SystemExtraPack(
    val id: String,
    val label: String,
    val description: String,
    val dockActions: List<HookAction>,
    val undockActions: List<HookAction>,
    // Shown under Settings > Advanced instead of the Extras tab: for settings most people never need.
    val advanced: Boolean = false,
    // Hidden, and never applied, when this property is unset on the firmware.
    val requiresPresentProp: String? = null,
    // For an extra chosen from a list instead of switched on; [dockActions] is then empty.
    val options: List<ExtraOption> = emptyList(),
    // What the firmware itself writes shortly after this extra changes.
    val firmwareRewrites: List<FirmwareRewrite> = emptyList(),
) {
    /** One action for each setting this extra, or the firmware because of it, can change. */
    val changes: List<HookAction>
        get() =
            (dockActions + options.flatMap { it.dockActions } + undockActions + firmwareRewrites.map { it.action })
                .distinctBy { it.target }
}

/** One choice of a [SystemExtraPack]. An action's [NUMBER_VALUE] stands for the number the user set. */
data class ExtraOption(
    val id: String,
    val label: String,
    val dockActions: List<HookAction>,
    val number: ExtraNumber? = null,
    val requires: OptionRequirement? = null,
) {
    /** Whether this can be chosen while the other extras are set to [choices]. */
    fun isOffered(choices: Map<String, String>): Boolean =
        requires == null || choices[requires.extraId] in requires.optionIds

    companion object {
        const val NUMBER_VALUE = "@number"
    }
}

/** The range and starting value of the number an [ExtraOption] takes. */
data class ExtraNumber(
    val min: Int,
    val max: Int,
    val default: Int,
)

/** An [ExtraOption] is offered only while [extraId] is set to one of [optionIds]. */
data class OptionRequirement(
    val extraId: String,
    val optionIds: Set<String>,
)

/** [action] names a setting and has no value. */
data class FirmwareRewrite(
    val action: HookAction,
    val docked: DockedValue? = null,
) {
    /** What to write back while the extra is set to [option], for a handheld whose own value is [original]. */
    fun whileDocked(
        original: String,
        option: String?,
    ): String =
        if (docked == null || original != docked.insteadOf || option in docked.exceptOptions) {
            original
        } else {
            docked.value
        }
}

/** [value] stands in for a handheld's own [insteadOf], except with the options that allow it. */
data class DockedValue(
    val insteadOf: String,
    val value: String,
    val exceptOptions: Set<String>,
)

/**
 * Device pack loaded from assets/packs/devices/. It applies on a handheld whose `Build.MODEL` is one
 * of [models]; handheld detection itself is the HANDHELD_PROFILES table, not packs.
 */
data class DevicePack(
    val id: String,
    val displayName: String,
    val models: Set<String>,
    val permittedSetprops: Set<String>,
    val permittedSettings: Set<SettingsPermit>,
    val systemExtras: List<SystemExtraPack>,
    val dockHooks: List<HookAction>,
    val undockHooks: List<HookAction>,
    // What the firmware writes to a system setting whenever the battery starts charging.
    val chargingRewrites: List<HookAction> = emptyList(),
)

data class HookActionCatalog(
    val version: Int,
    val allowedTypes: Set<String>,
)
