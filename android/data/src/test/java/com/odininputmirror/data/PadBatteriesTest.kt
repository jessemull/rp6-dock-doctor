package com.odininputmirror.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PadBatteriesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var now = 0L
    private val asked = mutableListOf<String>()
    private val waiting = ArrayDeque<Runnable>()
    private var answer: (String) -> BatteryReading = { BatteryReading.Level(80) }
    private var batteriesShown = emptyMap<String, PadBattery>()

    /** The controllers with a level; the others have none to show, or are still being asked. */
    private val levels get() = batteriesShown.mapNotNull { (id, it) -> it.percent?.let { id to it } }.toMap()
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
        batteries.listener = { batteriesShown = it }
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
        assertEquals(1, look(BLUE, CABLE))
        assertEquals(mapOf(BLUE to 80), levels)
        now += 1_000
        assertEquals(0, look(BLUE))
        assertEquals(1, look(BLUE, RED))
        assertEquals(mapOf(BLUE to 80, RED to 80), levels)
    }

    @Test
    fun `a controller has no level to show only once that is known`() {
        val noLevel = PadBattery(null)
        batteries.connected(listOf(BLUE, CABLE), keepFresh = true)
        assertEquals("one is still being asked", mapOf(CABLE to noLevel), batteriesShown)

        for (reading in listOf(BatteryReading.None, FAILED, BatteryReading.Unavailable)) {
            answer = { reading }
            look()
            look(BLUE)
            assertEquals("$reading", mapOf(BLUE to noLevel), batteriesShown)
        }

        batteries.notLooking()
        batteries.connected(listOf(BLUE), keepFresh = true)
        assertEquals("it does not come and go while asked again", mapOf(BLUE to noLevel), batteriesShown)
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
    fun `after a time of not looking a controller counts as newly connected`() {
        answer = { if (it == BLUE_MAC) BatteryReading.None else BatteryReading.Level(80) }
        look(BLUE, RED)
        answer = { BatteryReading.Level(60) }

        batteries.notLooking()
        assertEquals("only the one left alone: the other's level is fresh", 1, look(BLUE, RED))
        assertEquals(mapOf(BLUE to 60, RED to 80), levels)

        batteries.notLooking()
        now += PadBatteries.KEEP_FRESH_MS
        batteries.connected(listOf(BLUE, RED), keepFresh = false)
        assertEquals("no old level", emptyMap<String, Int>(), levels)
        assertEquals(2, answers())
        now += PadBatteries.KEEP_FRESH_MS
        assertEquals("seen since", 0, look(BLUE, RED, docked = false))
    }

    @Test
    fun `not being able to ask in between does not forgive a failure`() {
        for (reading in listOf(FAILED, BatteryReading.Unavailable, FAILED)) {
            answer = { reading }
            assertEquals(1, look(BLUE))
            now += PadBatteries.ASK_AGAIN_MS
        }
        assertEquals(0, look(BLUE))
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
        assertEquals(1, Regex("Could not read a controller's battery in 0 ms").findAll(log).count())

        answer = { BatteryReading.Level(80) }
        look()
        look(BLUE)
        assertTrue(AppLog.read(), "Read a controller's battery in 0 ms" in AppLog.read())
        assertFalse(log, BLUE_MAC in AppLog.read())
    }

    @Test
    fun `a new listener is told the levels there are`() {
        look(BLUE)
        batteries.listener = null
        batteriesShown = emptyMap()
        batteries.listener = { batteriesShown = it }
        assertTrue(levels == mapOf(BLUE to 80))
    }

    private companion object {
        const val CABLE = "2dc8:301b/name/pad"
        const val BLUE = "uniq/aa:bb:cc:12:34:56"
        const val BLUE_MAC = "AA:BB:CC:12:34:56"
        const val RED = "uniq/aa:bb:cc:12:34:57"
        const val RED_MAC = "AA:BB:CC:12:34:57"
        val FAILED = BatteryReading.Failed("no answer")
    }
}
