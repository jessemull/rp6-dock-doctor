package com.odininputmirror.ui

import com.odininputmirror.data.InputMirrorGraph
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** Reads how each connected controller's face buttons play into [PadFaceKeys], off the main thread. */
class PadFaceKeysLoader(
    private val graph: InputMirrorGraph,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    // A read takes seconds and controllers change in bursts: only the latest request waits.
    private val requests = Channel<PadFaceKeys>(Channel.CONFLATED)
    private var reader: Job? = null

    fun load(into: PadFaceKeys) {
        requests.trySend(into)
        if (reader == null) reader = scope.launch(io) { for (keys in requests) keys.update(read()) }
    }

    private fun read(): Map<String, Map<Int, Int>> {
        val devices = graph.inputDeviceRepository
        val found = mutableMapOf<String, Map<Int, Int>>()
        runCatching {
            val pads = devices.getConnectedControllers().filterNot { it.isInternal }
            val listed = devices.frameworkDevices().associateBy { it.path }
            pads.forEach { pad ->
                val key = pad.mappingKey ?: return@forEach
                // The node the daemon reads, and the one Android lists, when they differ.
                val descriptors = listOfNotNull(pad.path, pad.hideNodePath).mapNotNull { listed[it]?.descriptor }
                if (descriptors.isEmpty()) return@forEach
                val meaning = graph.meaningFor(key, pad.path, player = 1, withRemaps = true) ?: return@forEach
                val keys = PadFaceKeys.differences(meaning::roleOfButton)
                descriptors.forEach { found[it] = keys }
            }
        }
        return found
    }
}
