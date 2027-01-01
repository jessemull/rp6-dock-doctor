package com.odininputmirror.data.pack

import com.odininputmirror.domain.pack.DevicePack
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.pack.SettingsPermit

/** One value on the handheld that a pack may change. */
internal sealed interface DeviceKey {
    data class Prop(
        val name: String,
    ) : DeviceKey

    data class Setting(
        val permit: SettingsPermit,
    ) : DeviceKey
}

/** One change to a [DeviceKey]: a dock action's, or the one that undoes it. */
internal sealed interface DeviceWrite {
    val target: DeviceKey

    data class Setprop(
        val key: String,
        val value: String,
    ) : DeviceWrite {
        override val target get() = DeviceKey.Prop(key)
    }

    data class Settings(
        val permit: SettingsPermit,
        val value: String,
    ) : DeviceWrite {
        override val target get() = DeviceKey.Setting(permit)
    }

    data class DeleteSetting(
        val permit: SettingsPermit,
    ) : DeviceWrite {
        override val target get() = DeviceKey.Setting(permit)
    }
}

/** What a [DeviceKey] holds. A failed privileged read is never mistaken for an unset or empty value. */
internal sealed interface KeyRead {
    data class Value(
        val value: String,
    ) : KeyRead

    data object Unset : KeyRead

    data object Failed : KeyRead
}

/** The key this action writes, or null when it is not a write. */
internal fun HookAction.deviceKey(): DeviceKey? {
    val name = key ?: return null
    return when (type) {
        "setprop" -> DeviceKey.Prop(name)
        "settings" -> namespace?.let { DeviceKey.Setting(SettingsPermit(it, name)) }
        else -> null
    }
}

internal fun DevicePack.permittedKeys(): Set<DeviceKey> =
    (permittedSetprops.map { DeviceKey.Prop(it) } + permittedSettings.map { DeviceKey.Setting(it) }).toSet()
