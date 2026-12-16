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
)

/**
 * Device pack loaded from assets/packs/devices/.
 *
 * [vendorId] and [builtInProductId] are documentation only — handheld detection uses the hard-coded
 * HANDHELD_PROFILES table, not these fields.
 */
data class DevicePack(
    val id: String,
    val displayName: String,
    val vendorId: Int,
    val builtInProductId: Int,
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
