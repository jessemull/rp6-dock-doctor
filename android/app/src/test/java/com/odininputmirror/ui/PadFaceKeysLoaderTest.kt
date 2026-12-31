package com.odininputmirror.ui

import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.FrameworkDevice
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.repository.InputDeviceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PadFaceKeysLoaderTest {
    private val asked = mutableListOf<String>()

    /** Notes each question with whether it was asked inside one read, and how many reads there were. */
    private val devices =
        object : InputDeviceRepository {
            var reads = 0
            private var held = false

            private fun note(question: String) {
                asked += if (held) question else "$question on its own"
            }

            override fun <T> inOneRead(block: () -> T): T {
                reads++
                held = true
                return try {
                    block()
                } finally {
                    held = false
                }
            }

            override fun getConnectedControllers(): List<ControllerDevice> {
                note("controllers")
                return listOf(ControllerDevice("Pad", "/dev/input/event9", "guid", 1, mappingKey = KEY))
            }

            override fun frameworkDevices(): List<FrameworkDevice> {
                note("Android's list")
                return emptyList()
            }
        }

    @Test
    fun everyQuestionIsAnsweredFromOneRead() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val graph = InputMirrorGraph(RuntimeEnvironment.getApplication(), false)

        PadFaceKeysLoader(graph, scope, Dispatchers.Unconfined, devices).load(PadFaceKeys())
        scope.cancel()

        assertEquals(listOf("controllers", "Android's list"), asked)
        assertEquals(1, devices.reads)
    }

    private companion object {
        val KEY = MappingKey.of(0x2dc8, 0x301b)
    }
}
