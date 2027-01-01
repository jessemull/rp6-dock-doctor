package com.odininputmirror.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PadBatteriesTest {
    @get:org.junit.Rule
    val folder = TemporaryFolder()

    private var now = 0L
    private val asked = mutableListOf<String>()
    private val waiting = ArrayDeque<Runnable>()
    private var answer: (String) -> BatteryReading = { BatteryReading.Level(80) }
    private var levels = emptyMap<String, Int>()
    private val batteries =
        PadBatteries(
            read = { mac ->
                asked += mac
                answer(mac)
            },
            background = { waiting += it },
            nowMs = { now },
        )

    @Before
    fun listen() {
        AppLog.init(folder.root)
        AppLog.clear()
        batteries.listener = { levels = it }
    }

    /** One look at the controllers, and every answer it led to. Returns how many were asked. */
    private fun look(
        vararg ids: String,
        docked: Boolean = true,
    ): Int {
        batteries.connected(ids.toList(), keepFresh = docked)
        return answers()
    }

    private fun answers(): Int {
        val before = asked.size
        while (waiting.isNotEmpty()) waiting.removeFirst().run()
        return asked.size - before
    }

    @Test
    fun `a controller is asked once as it connects, and one without an address never`() {
        assertEquals(1, look(BLUE, "2dc8:301b/name/pad"))
        assertEquals(mapOf(BLUE to 80), levels)
        now += 1_000
        assertEquals(0, look(BLUE))
        assertEquals(1, look(BLUE, RED))
        assertEquals(mapOf(BLUE to 80, RED to 80), levels)
    }

    @Test
    fun `the level is read again every ten minutes while docked only`() {
        look(BLUE)
        now = PadBatteries.KEEP_FRESH_MS - 1
        assertEquals(0, look(BLUE))
        now++
        assertEquals(0, look(BLUE, docked = false))
        answer = { BatteryReading.Level(70) }
        assertEquals(1, look(BLUE))
        assertEquals(mapOf(BLUE to 70), levels)
    }

    @Test
    fun `opening a screen reads a level over a minute old`() {
        look(BLUE)
        now = PadBatteries.SHOWN_MS - 1
        batteries.shown()
        assertEquals(0, answers())
        now++
        batteries.shown()
        assertEquals(1, answers())
    }

    @Test
    fun `a controller that goes is forgotten, also while it is being asked`() {
        look(BLUE)
        look()
        assertEquals(emptyMap<String, Int>(), levels)
        assertEquals("asked afresh when it is back", 1, look(BLUE))
        look()

        batteries.connected(listOf(BLUE), keepFresh = true)
        batteries.connected(emptyList(), keepFresh = true)
        answers()
        assertEquals(emptyMap<String, Int>(), levels)
    }

    @Test
    fun `a controller still being asked is not asked again`() {
        batteries.connected(listOf(BLUE), keepFresh = true)
        now = PadBatteries.KEEP_FRESH_MS * 2
        assertEquals(1, look(BLUE))
    }

    @Test
    fun `one that fails is asked once more and then left alone until it connects again`() {
        look(BLUE)
        answer = { BatteryReading.Failed("no answer") }
        now += PadBatteries.KEEP_FRESH_MS
        assertEquals(1, look(BLUE))
        assertEquals("no level rather than an old one", emptyMap<String, Int>(), levels)
        assertEquals(0, look(BLUE))
        now += PadBatteries.ASK_AGAIN_MS
        assertEquals(1, look(BLUE))
        now += PadBatteries.KEEP_FRESH_MS
        assertEquals(0, look(BLUE))
        batteries.shown()
        assertEquals(0, answers())

        look()
        assertEquals(1, look(BLUE))
    }

    @Test
    fun `an answer in between starts the count of failures over`() {
        for (reading in listOf(FAILED, BatteryReading.Level(50), FAILED, BatteryReading.Level(40))) {
            answer = { reading }
            assertEquals(1, look(BLUE))
            now += PadBatteries.KEEP_FRESH_MS
        }
        assertEquals(mapOf(BLUE to 40), levels)
    }

    @Test
    fun `one that reports none is not asked again, and one that could not be asked is`() {
        answer = { if (it == BLUE_MAC) BatteryReading.None else BatteryReading.Unavailable }
        assertEquals(2, look(BLUE, RED))
        repeat(3) {
            now += PadBatteries.ASK_AGAIN_MS
            asked.clear()
            look(BLUE, RED, docked = false)
            assertEquals(listOf(RED_MAC), asked)
        }
    }

    @Test
    fun `a failure is logged once for a controller, without its address`() {
        answer = { error("gatt $it") }
        look(BLUE)
        now += PadBatteries.ASK_AGAIN_MS
        look(BLUE)

        val log = AppLog.read()
        assertEquals(1, Regex("Could not read a controller's battery").findAll(log).count())
        assertFalse(log, BLUE_MAC in log)
    }

    @Test
    fun `a new listener is told the levels there are`() {
        look(BLUE)
        batteries.listener = null
        levels = emptyMap()
        batteries.listener = { levels = it }
        assertTrue(levels == mapOf(BLUE to 80))
    }

    private companion object {
        const val BLUE = "uniq/aa:bb:cc:12:34:56"
        const val BLUE_MAC = "AA:BB:CC:12:34:56"
        const val RED = "uniq/aa:bb:cc:12:34:57"
        const val RED_MAC = "AA:BB:CC:12:34:57"
        val FAILED = BatteryReading.Failed("no answer")
    }
}
