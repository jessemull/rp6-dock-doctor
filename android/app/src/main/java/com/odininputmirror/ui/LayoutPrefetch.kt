package com.odininputmirror.ui

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.repository.InputDeviceRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Reads the built-in pad's and each connected pad's layout whenever the controllers change, while
 * nothing waits on them, so the setup screens open without reading.
 */
internal class LayoutPrefetch(
    private val devices: InputDeviceRepository,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    private var readFor: Any? = null

    fun onControllers(
        available: List<ControllerDevice>,
        manualInternalGuid: String?,
        manualInternalId: String? = null,
    ) {
        val key = Triple(available.map { it.path to it.name }, manualInternalGuid, manualInternalId)
        if (key == readFor) return
        readFor = key
        scope.launch(io) {
            devices.forgetLayouts()
            devices.targetTraits()
            available.filter { !it.isInternal }.forEach { devices.readNodeLayout(it.path) }
        }
    }
}
