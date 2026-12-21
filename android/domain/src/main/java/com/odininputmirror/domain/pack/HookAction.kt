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
)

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
)

data class EmulatorPack(
    val id: String,
    val displayName: String,
    val packageName: String,
    /** Systems this app emulates, shown under the name (e.g. "PlayStation"). */
    val platforms: String,
    val restartOnDock: Boolean,
    val restartOnUndock: Boolean,
    val dockHooks: List<HookAction>,
    val undockHooks: List<HookAction>,
)

data class HookActionCatalog(
    val version: Int,
    val allowedTypes: Set<String>,
)
