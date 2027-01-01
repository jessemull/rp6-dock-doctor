package com.odininputmirror.ui.profile

import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.repository.MirrorSettingsRepository

internal class FakeSettings : MirrorSettingsRepository {
    @Volatile var bumps = 0

    override fun getSettings() = MirrorSettings()

    override fun setHomeAsBackEnabled(enabled: Boolean) = Unit

    override fun setSelectR1HomeEnabled(enabled: Boolean) = Unit

    override fun setSelectL1BackEnabled(enabled: Boolean) = Unit

    override fun setVirtualMouseEnabled(enabled: Boolean) = Unit

    override fun setDockController(choice: com.odininputmirror.domain.model.DockController) = Unit

    override fun setManualInternalController(
        guid: String?,
        id: String?,
    ) = Unit

    override fun setManualExternalController(
        guid: String?,
        name: String?,
        id: String?,
    ) = Unit

    override fun setControllerSlotIds(
        ids: List<String>,
        names: List<String>?,
    ) = Unit

    override fun bumpConfigGeneration() {
        bumps++
    }

    override fun setMasterEnabled(enabled: Boolean) = Unit

    override fun setConnectDebounceMs(ms: Long) = Unit

    override fun setBluetoothReconnectEnabled(enabled: Boolean) = Unit

    override fun setDisconnectDebounceMs(ms: Long) = Unit

    override fun setHookPackageNames(packages: List<String>) = Unit

    override fun setAutoCloseAppNames(packages: List<String>) = Unit

    override fun setSystemExtrasEnabled(enabled: Boolean) = Unit

    override fun setEnabledSystemExtraIds(ids: List<String>) = Unit

    override fun setSystemExtraChoices(choices: Map<String, String>) = Unit

    override fun setSystemExtraNumbers(numbers: Map<String, Int>) = Unit

    override fun setSetupCompleted(completed: Boolean) = Unit

    override fun resetToDefaults() = Unit
}
