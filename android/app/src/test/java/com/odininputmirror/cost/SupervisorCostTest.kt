package com.odininputmirror.cost

import android.app.Application
import android.os.SystemClock
import com.odininputmirror.InputMirrorSupervisorService
import com.odininputmirror.MainApplication
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.cost.FakeHandheld.Companion.ANDROID_LIST
import com.odininputmirror.cost.FakeHandheld.Companion.CLEAN
import com.odininputmirror.cost.FakeHandheld.Companion.KERNEL_LIST
import com.odininputmirror.cost.FakeHandheld.Companion.LAUNCH
import com.odininputmirror.cost.FakeHandheld.Companion.PROBE
import com.odininputmirror.cost.FakeHandheld.Companion.STOP
import com.odininputmirror.domain.supervisor.Supervisor
import com.odininputmirror.domain.supervisor.SupervisorState
import com.odininputmirror.forgetPublishedState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * The root commands each supervisor tick runs, exactly, with one controller and with four. They run
 * while a game is playing, and everything else the app asks the handheld waits behind them.
 *
 * A count that goes up is a regression. One that goes down is an improvement: lower the number here.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
class SupervisorCostTest(
    private val pads: Int,
) {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val handheld = FakeHandheld(context, pads)
    private val service: ServiceController<InputMirrorSupervisorService>
    private val supervisor: Supervisor
    private val nothing = emptyMap<String, Int>()
    private val lists = mapOf(KERNEL_LIST to 1, ANDROID_LIST to 1)

    init {
        forgetPublishedState()
        // The service takes the app's one graph, so the app is given the fake handheld's.
        MainApplication::class.java
            .getDeclaredField("graph\$delegate")
            .apply { isAccessible = true }
            .set(context, lazyOf(handheld.graph))
        service = Robolectric.buildService(InputMirrorSupervisorService::class.java).create()
        supervisor = Supervisor(service.get().Environment())
    }

    @After
    fun tearDown() {
        service.destroy()
        forgetPublishedState()
    }

    /** One tick [afterMs] the last; the default is past the boot grace and the dock delay. */
    private fun tick(
        uiVisible: Boolean = false,
        afterMs: Long = 30_000,
    ): Map<String, Int> {
        ShadowSystemClock.advanceBy(Duration.ofMillis(afterMs))
        handheld.beat()
        return handheld.cost { supervisor.tick(SystemClock.elapsedRealtime(), uiVisible) }
    }

    private fun tickUntil(done: (Map<String, Int>) -> Boolean): Map<String, Int> =
        generateSequence { tick() }.take(MOST_TICKS).firstOrNull(done)
            ?: error("still not done after $MOST_TICKS ticks")

    private fun dock(): Int {
        tick()
        return ShadowDisplayManager.addDisplay("w1920dp-h1080dp")
    }

    private fun play(): Int {
        val display = dock()
        // The dock delay starts with the first tick that sees the display.
        tickUntil { supervisor.state == SupervisorState.Active }
        return display
    }

    @Test
    fun undockedWithTheAppClosedCostsNothing() {
        tick()
        assertEquals(nothing, tick())
    }

    @Test
    fun undockedWithTheAppOpenListsTheControllersOnce() {
        assertEquals(lists, tick(uiVisible = true))
        repeat(3) { assertEquals(nothing, tick(uiVisible = true, afterMs = IDLE_MS)) }
    }

    @Test
    fun playingWithNothingChangedCostsOneReadEveryHalfMinute() {
        play()
        tick(afterMs = PLAYING_MS)
        val halfAMinute = List(12) { tick(afterMs = PLAYING_MS) }.flatMap { it.entries }

        // The slow check that nothing was missed.
        assertEquals(listOf(KERNEL_LIST to 1), halfAMinute.map { it.toPair() })
    }

    @Test
    fun aControllerThatConnectsWhilePlayingIsSeenAtTheNextTick() {
        play()
        tick(afterMs = PLAYING_MS)
        handheld.connect()

        assertEquals(lists, tick(afterMs = PLAYING_MS))
        assertTrue(devices().any { it.name == "Late Pad" })
        assertEquals(nothing, tick(afterMs = PLAYING_MS))
    }

    @Test
    fun aHiddenControllerOneThatDropsIsSeenAtTheNextTick() {
        play()
        tick(afterMs = PLAYING_MS)
        handheld.dropControllerOne()

        tick(afterMs = PLAYING_MS)
        assertFalse(devices().any { it.name == "Test Pad 1" })
    }

    private fun devices() =
        MirrorStateStore.snapshot.value
            ?.devices
            .orEmpty()

    @Test
    fun dockingStartsTheDaemonOnce() {
        dock()
        val start = tickUntil { LAUNCH in it }

        assertEquals(
            mapOf(KERNEL_LIST to 1, ANDROID_LIST to 1, STOP to 1, PROBE to 1, CLEAN to 1, LAUNCH to 1),
            start,
        )
    }

    @Test
    fun aChangedSettingIsPushedWithoutARestart() {
        play()
        tick()
        handheld.beat()
        handheld.graph.settingsRepository.bumpConfigGeneration()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))

        val push = handheld.cost { supervisor.tick(SystemClock.elapsedRealtime(), false) }

        assertEquals(nothing, push)
    }

    @Test
    fun undockingOnlyStopsTheDaemon() {
        val display = play()
        ShadowDisplayManager.removeDisplay(display)
        val stop = tickUntil { STOP in it }

        assertEquals(mapOf(STOP to 1), stop)
        assertEquals(emptyMap<String, Int>(), tick())
    }

    companion object {
        private const val MOST_TICKS = 10
        private const val PLAYING_MS = 2_500L
        private const val IDLE_MS = 8_000L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "controllers: {0}")
        fun pads() = listOf(arrayOf<Any>(1), arrayOf<Any>(4))
    }
}
