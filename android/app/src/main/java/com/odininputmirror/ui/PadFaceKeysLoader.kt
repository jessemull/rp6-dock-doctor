package com.odininputmirror.ui

import com.odininputmirror.data.AppLog
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.repository.InputDeviceRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** Reads how each connected controller's face buttons play into [PadFaceKeys], off the main thread. */
class PadFaceKeysLoader(
    graph: InputMirrorGraph,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val devices: InputDeviceRepository = graph.inputDeviceRepository,
    private val meaningOf: (MappingKey, path: String, withRemaps: Boolean) -> ControllerMeaning? =
        { key, path, withRemaps -> graph.meaningFor(key, path, player = 1, withRemaps = withRemaps) },
) {
    // A read takes seconds and controllers change in bursts: only the latest request waits.
    private val requests = Channel<PadFaceKeys>(Channel.CONFLATED)
    private var reader: Job? = null
    private var lastReport: String? = null

    @Volatile
    private var shown: PadFaceKeys? = null

    /** Read again what [load] was last asked for, after a layout was saved. */
    fun reload() {
        shown?.let(::load)
    }

    fun load(into: PadFaceKeys) {
        shown = into
        requests.trySend(into)
        if (reader == null) reader = scope.launch(io) { for (keys in requests) read(keys) }
    }

    private fun read(into: PadFaceKeys) {
        val own = mutableMapOf<String, Map<Int, Int>>()
        val found = mutableMapOf<String, Map<Int, Int>>()
        val report = mutableListOf<String>()
        runCatching {
            // Everything below asks about the same moment, and the device list is a slow privileged command.
            devices.inKnownRead {
                val pads = devices.getConnectedControllers().filterNot { it.isInternal }
                val listed = devices.frameworkDevices().associateBy { it.path }
                pads.forEach { pad ->
                    val key =
                        pad.mappingKey ?: run {
                            report += "${pad.name}: no saved-layout key"
                            return@forEach
                        }
                    // The node the daemon reads, and the one Android lists, when they differ.
                    val descriptors = listOfNotNull(pad.path, pad.hideNodePath).mapNotNull { listed[it]?.descriptor }
                    if (descriptors.isEmpty()) {
                        report += "${pad.name}: ${pad.path} is not in Android's device list"
                        return@forEach
                    }
                    val meaning =
                        meaningOf(key, pad.path, true) ?: run {
                            report += "${pad.name}: layout of ${pad.path} could not be read"
                            return@forEach
                        }
                    val keys = PadFaceKeys.differences(meaning::roleOfButton)
                    val unmapped = meaningOf(key, pad.path, false) ?: meaning
                    val ownKeys = PadFaceKeys.differences(unmapped::roleOfButton)
                    descriptors.forEach {
                        found[it] = keys
                        own[it] = ownKeys
                    }
                    val ids = descriptors.joinToString { it.take(SHORT_ID) }
                    report += "${pad.name}: ${pad.path} id $ids changes ${keys.ifEmpty { "nothing" }}"
                }
            }
        }.onFailure {
            AppLog.w(TAG, "Could not read the controllers' buttons", it)
            // What was read before the failure still counts; there is nothing whole to report.
            into.update(found, own)
            return
        }
        // Reads repeat on every device change: only a different answer is news.
        val summary = report.sorted().joinToString("; ").ifEmpty { "no external controller" }
        if (summary != lastReport) {
            lastReport = summary
            AppLog.i(TAG, "Face buttons: $summary")
        }
        into.update(found, own)
    }

    private companion object {
        const val TAG = "PadFaceKeys"
        const val SHORT_ID = 8
    }
}
