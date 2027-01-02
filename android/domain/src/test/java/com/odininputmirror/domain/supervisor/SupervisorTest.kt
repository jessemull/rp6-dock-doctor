package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DaemonHandshake
import com.odininputmirror.domain.model.DaemonSeats
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.SupervisorView
import com.odininputmirror.domain.model.reseated
import com.odininputmirror.domain.model.seatedPads
import com.odininputmirror.domain.model.seats
import com.odininputmirror.domain.model.withSeats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupervisorTest {
    private val env = FakeEnvironment()
    private val supervisor = Supervisor(env)

    @Test
    fun `docked with a pad starts forwarding once boot grace is over`() {
        env.dockWithPad()

        val sleep = supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(1, env.starts.size)
        assertEquals(SupervisorState.Active, supervisor.state)
        assertEquals(PadMode.TvPad, supervisor.padMode)
        assertEquals(SupervisorTiming().postLaunchCheckMs, sleep)
        assertTrue(env.notices.isEmpty())
        assertEquals(env.starts.single().hideNodes, env.runtime.startedHideNodes)
        assertEquals(env.starts.single().extraPads, env.runtime.startedExtraPads)
    }

    @Test
    fun `a failed add-extra stops the running mirror`() {
        env.dockWithPad()
        env.settings = env.settings.copy(controllerSlotIds = listOf(PAD.stableId!!, SECOND.stableId!!, "", ""))
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.extrasDelivered = false
        env.devices = listOf(INTERNAL, PAD, SECOND)

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(1, env.stops)
        assertFalse(env.running)
        assertEquals(SupervisorState.Restarting, supervisor.state)
    }

    @Test
    fun `a joining pad whose tables cannot be built stops the mirror and says why`() {
        env.dockWithPad()
        env.settings = env.settings.copy(controllerSlotIds = listOf(PAD.stableId!!, SECOND.stableId!!, "", ""))
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.devices = listOf(INTERNAL, PAD, SECOND)
        val failure = IllegalStateException("no tables")
        env.onBuildTables = { throw failure }

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(1, env.stops)
        val (message, error) = env.warnings.zip(env.warningErrors).single()
        assertTrue(message, "joining pad" in message)
        assertEquals(failure, error)
        assertFalse(env.published.last().mirrorRunning)
    }

    @Test
    fun `what an action did is published in the same tick`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        assertTrue(env.published.last().mirrorRunning)

        env.settings = env.settings.copy(configGeneration = 2)
        env.appliedGeneration = 1
        env.liveDelivered = false
        supervisor.tick(AFTER_GRACE + CHECK, uiVisible = false)

        assertFalse(env.published.last().mirrorRunning)
    }

    @Test
    fun `a restart is announced only once its daemon is still up at the next tick`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.devices = listOf(INTERNAL, PAD.copy(path = "/dev/input/event10"))
        val restart = AFTER_GRACE + SupervisorTiming().restartThrottleMs + 1

        supervisor.tick(restart, uiVisible = false)
        assertEquals(2, env.starts.size)
        assertTrue(env.notices.isEmpty())

        supervisor.tick(restart + CHECK, uiVisible = false)
        assertEquals(listOf(MirrorStartAnnouncer.Notice.On), env.notices)
    }

    @Test
    fun `a restarted daemon that exits at once is announced as off in that tick`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.tick(AFTER_GRACE + CHECK, uiVisible = false)
        env.devices = listOf(INTERNAL, PAD.copy(path = "/dev/input/event10"))
        env.exitsAtOnce = true

        supervisor.tick(AFTER_GRACE + SupervisorTiming().restartThrottleMs + CHECK, uiVisible = false)

        assertEquals(2, env.starts.size)
        assertEquals(listOf(MirrorStartAnnouncer.Notice.On, MirrorStartAnnouncer.Notice.Off), env.notices)
    }

    @Test
    fun `boot grace defers the start`() {
        env.dockWithPad()

        supervisor.tick(SupervisorBootGrace.MS - 1, uiVisible = false)

        assertTrue(env.starts.isEmpty())
        assertEquals(SupervisorState.WaitingForExternalController, supervisor.state)
        assertTrue("BootGrace" in env.decisions)
    }

    @Test
    fun `how long the dock and undock actions took is logged`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        assertEquals(1, env.logged.count { it.startsWith("Dock actions took ") })

        env.docked = false
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        assertEquals(1, env.logged.count { it.startsWith("Undock actions took ") })
    }

    @Test
    fun `a start held by boot grace is logged once`() {
        env.dockWithPad()

        supervisor.tick(SupervisorBootGrace.MS - 2, uiVisible = false)
        supervisor.tick(SupervisorBootGrace.MS - 1, uiVisible = false)

        assertEquals(listOf("BootGrace"), env.decisions)
    }

    @Test
    fun `a dock pad that disconnected is asked for again when it returns on the same node`() {
        dockTwoPads()
        env.devices = listOf(INTERNAL, PAD)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        assertTrue(env.added.isEmpty())

        env.devices = listOf(INTERNAL, PAD, SECOND)
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)
        supervisor.tick(AFTER_GRACE + 3, uiVisible = false)

        assertEquals(listOf(listOf(2)), env.added.map { pads -> pads.map { it.slot } })
        assertEquals(1, env.starts.size)
        assertEquals(0, env.stops)
    }

    @Test
    fun `a dock pad released between two ticks is asked for again`() {
        dockTwoPads()
        env.dockPads.clear()

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(1, env.added.size)
    }

    @Test
    fun `a dock pad the daemon keeps refusing is asked for only a few times`() {
        env.createsDockPads = false
        dockTwoPads()

        for (tick in 1L..10L) supervisor.tick(AFTER_GRACE + tick, uiVisible = false)

        assertEquals(3, env.added.size)
        assertEquals(1, env.warnings.count { "Dock Pad 2" in it })
    }

    @Test
    fun `a daemon that never adopts the settings is restarted once and then left alone`() {
        env.dockWithPad()
        env.running = true
        env.runtime = runtimeFor(env.settings)
        env.settings = env.settings.copy(configGeneration = 2)
        env.appliedGeneration = 1

        repeat(3) { supervisor.tick(AFTER_GRACE + it * TICK, uiVisible = false) }
        assertEquals(3, env.calls.count { it.startsWith("push") })
        assertEquals(0, env.stops)

        supervisor.tick(AFTER_GRACE + 3 * TICK, uiVisible = false)
        assertEquals(1, env.stops)
        assertEquals(SupervisorState.Restarting, supervisor.state)

        env.running = true
        supervisor.tick(AFTER_GRACE + 4 * TICK, uiVisible = false)
        assertEquals(1, env.stops)
        assertEquals(SupervisorState.Active, supervisor.state)

        supervisor.tick(AFTER_GRACE + 5 * TICK, uiVisible = false)
        assertEquals(1, env.warnings.count { "still not adopted" in it })
    }

    @Test
    fun `a Turn Off during the tick keeps a daemon that never adopts the settings from being stopped again`() {
        env.dockWithPad()
        env.running = true
        env.runtime = runtimeFor(env.settings)
        env.settings = env.settings.copy(configGeneration = 2)
        env.appliedGeneration = 1
        repeat(3) { supervisor.tick(AFTER_GRACE + it * TICK, uiVisible = false) }
        env.onListControllers = { env.turnOff() }

        supervisor.tick(AFTER_GRACE + 3 * TICK, uiVisible = false)

        assertEquals(0, env.stops)
        assertTrue(env.warnings.isEmpty())
    }

    @Test
    fun `an assigned pad that goes away stops the mirror and the next start is not throttled`() {
        env.dockWithPad()
        env.settings = env.settings.copy(controllerSlotIds = listOf(PAD.stableId!!, "", "", ""))
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.devices = listOf(INTERNAL)

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(1, env.stops)
        assertEquals(SupervisorState.WaitingForExternalController, supervisor.state)

        env.devices = listOf(INTERNAL, PAD)
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)

        assertEquals(2, env.starts.size)
    }

    @Test
    fun `undocking while forwarding stops the daemon`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.docked = false
        env.devices = emptyList()

        supervisor.tick(AFTER_GRACE + CHECK, uiVisible = false)

        assertEquals(1, env.stops)
        assertFalse(env.running)
        assertEquals(SupervisorState.WaitingForDock, supervisor.state)
    }

    @Test
    fun `undocking still stops the daemon when the controllers cannot be listed`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.docked = false
        env.listFails = true

        supervisor.tick(AFTER_GRACE + CHECK, uiVisible = true)

        assertEquals(1, env.stops)
        assertEquals(SupervisorState.WaitingForDock, supervisor.state)
    }

    @Test
    fun `a daemon recorded as running but read as dead is still stopped`() {
        env.runtime = runtimeFor(env.settings)

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(1, env.stops)
    }

    @Test
    fun `hidden nodes are healed only while nothing is forwarding`() {
        env.dockWithPad()
        env.running = true
        env.runtime = runtimeFor(env.settings)
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        assertEquals(0, env.heals)
        env.running = false

        supervisor.tick(AFTER_GRACE + CHECK, uiVisible = false)

        assertEquals(1, env.heals)
    }

    @Test
    fun `the first tick reconciles extras a previous process left applied`() {
        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(listOf(false), env.reconciled)
        assertTrue(env.sessionStarts.isEmpty())
        assertEquals(SupervisorState.WaitingForDock, supervisor.state)
    }

    @Test
    fun `master off while docked ends the session as turned off and stops forwarding`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.tick(AFTER_GRACE + CHECK, uiVisible = false)
        env.settings = env.settings.copy(masterEnabled = false)

        supervisor.tick(AFTER_GRACE + 10_000, uiVisible = false)

        assertEquals(listOf(DockSessionEnd.TurnedOff), env.sessionEnds)
        assertEquals(1, env.stops)
        assertEquals(SupervisorState.Disabled, supervisor.state)
        assertEquals(MirrorStartAnnouncer.Notice.Off, env.notices.last())
    }

    @Test
    fun `starting with the master off reconciles instead of transitioning`() {
        env.settings = env.settings.copy(masterEnabled = false)

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertTrue(env.sessionEnds.isEmpty())
        assertEquals(listOf(false), env.reconciled)
        assertEquals(SupervisorState.Disabled, supervisor.state)
    }

    @Test
    fun `settings from a newer version stop forwarding and start nothing`() {
        env.dockWithPad()
        env.running = true
        env.schemaSupported = false

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(1, env.stops)
        assertEquals(SupervisorState.SettingsTooNew, supervisor.state)
        assertTrue(env.starts.isEmpty())
        // Extras left applied are still put back.
        assertEquals(listOf(false), env.reconciled)
        assertEquals(1, env.pendingEnables)
        assertTrue(env.remembered.isEmpty())
        assertTrue(env.notices.isEmpty())
    }

    @Test
    fun `settings from a newer version still heal what a dead daemon left hidden`() {
        env.schemaSupported = false

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(1, env.heals)
    }

    @Test
    fun `a pending Bluetooth enable is finished on every tick`() {
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.settings = env.settings.copy(masterEnabled = false)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(2, env.pendingEnables)
    }

    @Test
    fun `undocked ends the dock session and does not enumerate with the screen hidden`() {
        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(1, env.dockSessionsEnded)
        assertEquals(0, env.listings)
        assertNull("not looking is not the same as finding none", env.publishedDevices)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = true)
        assertEquals(1, env.listings)
        assertNotNull(env.publishedDevices)
    }

    @Test
    fun `a failed start is reported and backs off`() {
        env.dockWithPad()
        env.startFails = true

        val sleep = supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(SupervisorState.MirrorStartFailed, supervisor.state)
        assertEquals(SupervisorTiming().intervalMs, sleep)

        env.startFails = false
        supervisor.tick(AFTER_GRACE + SupervisorTiming().restartThrottleMs + 1, uiVisible = false)

        assertTrue(env.starts.isEmpty())
    }

    @Test
    fun `a pad that moves to another node waits out the restart throttle`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.devices = listOf(INTERNAL, PAD.copy(path = "/dev/input/event10"))

        val sleep = supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(SupervisorState.Restarting, supervisor.state)
        assertEquals(SupervisorTiming().intervalMs, sleep)
        assertEquals(1, env.starts.size)
        assertEquals(0, env.stops)

        supervisor.tick(AFTER_GRACE + SupervisorTiming().restartThrottleMs + 1, uiVisible = false)

        assertEquals(listOf("start", "stop", "start"), env.order)
        assertEquals(SupervisorState.Active, supervisor.state)
    }

    @Test
    fun `a start is announced once the daemon is still up at the next tick`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)

        supervisor.tick(AFTER_GRACE + CHECK, uiVisible = false)

        assertEquals(listOf(MirrorStartAnnouncer.Notice.On), env.notices)
    }

    @Test
    fun `a low battery is said after activated, not under it`() {
        env.batteries = mapOf(PAD.stableId to 10)
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        val shown = AFTER_GRACE + CHECK
        supervisor.tick(shown, uiVisible = false)
        assertEquals(listOf(MirrorStartAnnouncer.Notice.On), env.notices)

        // Woken for it, sooner than the next look would be.
        val sleep = supervisor.tick(shown + PadAnnouncer.READ_MS - 100, uiVisible = false)
        assertTrue(env.named.isEmpty())
        assertEquals(100L, sleep)

        supervisor.tick(shown + PadAnnouncer.READ_MS, uiVisible = false)
        supervisor.tick(shown + PadAnnouncer.READ_MS * 2, uiVisible = false)

        assertEquals(listOf(PadAnnouncer.Notice.Low(PAD.name, 10)), env.named)
    }

    @Test
    fun `a low battery seen long before forwarding starts still waits for activated`() {
        env.batteries = mapOf(PAD.stableId to 10)
        env.dockWithPad()
        supervisor.tick(1, uiVisible = false)
        assertTrue(env.starts.isEmpty())

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(1, env.starts.size)
        assertTrue(env.named.isEmpty())
    }

    @Test
    fun `a controller dropping and coming back is named instead of forwarding going off and on`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.tick(AFTER_GRACE + CHECK, uiVisible = false)
        assertEquals(listOf(MirrorStartAnnouncer.Notice.On), env.notices)
        assertTrue(env.named.isEmpty())

        env.devices = listOf(INTERNAL)
        val dropped = AFTER_GRACE + 20_000
        val sleep = supervisor.tick(dropped, uiVisible = false)
        assertEquals("looks again once the drop counts", PadAnnouncer.CONFIRM_MS, sleep)
        assertTrue(env.named.isEmpty())
        supervisor.tick(dropped + sleep, uiVisible = false)
        assertEquals(listOf(PadAnnouncer.Notice.Left(PAD.name)), env.named)

        env.devices = listOf(INTERNAL, PAD)
        supervisor.tick(dropped + 30_000, uiVisible = false)
        supervisor.tick(dropped + 30_000 + CHECK, uiVisible = false)

        assertEquals(PadAnnouncer.Notice.Joined(PAD.name, 1), env.named.last())
        assertEquals(listOf(MirrorStartAnnouncer.Notice.On), env.notices)
        assertEquals(0, env.noPadNotices)
    }

    @Test
    fun `undocking names no controller`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.tick(AFTER_GRACE + CHECK, uiVisible = false)

        env.docked = false
        supervisor.tick(AFTER_GRACE + 20_000, uiVisible = false)
        supervisor.tick(AFTER_GRACE + 30_000, uiVisible = false)

        assertEquals(listOf(MirrorStartAnnouncer.Notice.On, MirrorStartAnnouncer.Notice.Off), env.notices)
        assertTrue(env.named.isEmpty())
    }

    @Test
    fun `undocking just after the only controller drops still says forwarding is off`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.tick(AFTER_GRACE + CHECK, uiVisible = false)
        env.devices = listOf(INTERNAL)
        supervisor.tick(AFTER_GRACE + 20_000, uiVisible = false)

        env.docked = false
        supervisor.tick(AFTER_GRACE + 20_500, uiVisible = false)

        assertEquals(listOf(MirrorStartAnnouncer.Notice.On, MirrorStartAnnouncer.Notice.Off), env.notices)
        assertTrue(env.named.isEmpty())
    }

    @Test
    fun `a daemon that keeps exiting after launch is reported as a failed start`() {
        env.dockWithPad()

        for (tick in 0L..8L) {
            supervisor.tick(AFTER_GRACE + tick * CHECK, uiVisible = false)
            env.running = false
        }

        assertEquals(SupervisorState.MirrorStartFailed, supervisor.state)
        assertTrue(env.notices.isEmpty())
        val failedFrom = env.states.indexOf(SupervisorState.MirrorStartFailed)
        assertTrue(env.states.drop(failedFrom).all { it == SupervisorState.MirrorStartFailed })
    }

    @Test
    fun `one daemon lost right after launch is not a failed start`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.running = false

        supervisor.tick(AFTER_GRACE + CHECK, uiVisible = false)

        assertEquals(SupervisorState.Active, supervisor.state)
        assertFalse(SupervisorState.MirrorStartFailed in env.states)
    }

    @Test
    fun `a failed start clears once a launched daemon stays up`() {
        env.dockWithPad()
        for (tick in 0L..2L) {
            supervisor.tick(AFTER_GRACE + tick * CHECK, uiVisible = false)
            env.running = false
        }
        assertEquals(SupervisorState.MirrorStartFailed, supervisor.state)
        val later = AFTER_GRACE + 60_000L
        supervisor.tick(later, uiVisible = false)
        assertEquals(SupervisorState.MirrorStartFailed, supervisor.state)

        supervisor.tick(later + SupervisorTiming().restartThrottleMs, uiVisible = false)

        assertEquals(SupervisorState.Active, supervisor.state)
        assertEquals(listOf(MirrorStartAnnouncer.Notice.On), env.notices)
    }

    @Test
    fun `a reset during the tick skips the start without a failure`() {
        env.dockWithPad()
        env.onListControllers = { env.resetGeneration++ }

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertTrue(env.starts.isEmpty())
        assertTrue(env.remembered.isEmpty())
        assertEquals(SupervisorState.Starting, supervisor.state)
    }

    @Test
    fun `a Turn Off during the tick keeps its session hooks from running`() {
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.dockWithPad()
        env.onListControllers = { env.turnOff() }

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertTrue(env.sessionStarts.isEmpty())
    }

    @Test
    fun `forwarding starts before the extras are applied`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(listOf(true), env.reconciled)
        assertEquals(listOf("start"), env.orderAtReconcile)
    }

    @Test
    fun `an undock stops forwarding before the extras go back`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.docked = false
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(listOf(true, false), env.reconciled)
        assertEquals(listOf("start", "stop"), env.orderAtReconcile)
    }

    @Test
    fun `extras are applied with the Retroid's controls playing too`() {
        env.settings = env.settings.copy(dockController = DockController.BuiltIn)
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(listOf(true), env.reconciled)
    }

    @Test
    fun `a reset during the tick keeps the extras from being applied again`() {
        env.dockWithPad()
        env.onListControllers = { env.resetGeneration++ }
        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertTrue(env.reconciled.isEmpty())
    }

    @Test
    fun `a reset while the extras change tells them to stop`() {
        env.dockWithPad()
        val seen = mutableListOf<Boolean>()
        env.onReconcile = {
            seen += env.isSuperseded()
            env.resetGeneration++
            seen += env.isSuperseded()
        }
        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(listOf(false, true), seen)
    }

    @Test
    fun `a failure while changing the extras is logged and the tick goes on`() {
        env.dockWithPad()
        env.onReconcile = { error("no service") }
        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertTrue("Could not update the extras" in env.warnings)
        assertEquals(1, env.starts.size)
    }

    @Test
    fun `a session skipped by a reset starts on the next tick`() {
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.dockWithPad()
        env.onListControllers = { env.resetGeneration++ }
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        env.onListControllers = {}

        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)

        assertEquals(listOf(DockSessionStart.Docked), env.sessionStarts)
    }

    @Test
    fun `off and on again between two ticks applies the extras again`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.turnOff()
        env.settings = env.settings.copy(masterEnabled = true)

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)

        assertEquals(listOf(DockSessionStart.Resumed, DockSessionStart.TurnedOn), env.sessionStarts)
        assertTrue(env.sessionEnds.isEmpty())
    }

    @Test
    fun `off and on again between two ticks ends a per-dock switch`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.requestSessionChoice(DockController.BuiltIn)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        env.turnOff()
        env.settings = env.settings.copy(masterEnabled = true)

        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)

        assertNull(supervisor.sessionChoice)
    }

    @Test
    fun `a Turn Off during the tick keeps a joining pad from being added`() {
        env.dockWithPad()
        env.settings = env.settings.copy(controllerSlotIds = listOf(PAD.stableId!!, SECOND.stableId!!, "", ""))
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.devices = listOf(INTERNAL, PAD, SECOND)
        env.onListControllers = { env.turnOff() }

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertTrue(env.calls.isEmpty())
        assertTrue(env.added.isEmpty())
        assertEquals(0, env.stops)
    }

    @Test
    fun `a Turn Off while a joining pad's tables are built sends nothing`() {
        env.dockWithPad()
        env.settings = env.settings.copy(controllerSlotIds = listOf(PAD.stableId!!, SECOND.stableId!!, "", ""))
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.devices = listOf(INTERNAL, PAD, SECOND)
        env.onBuildTables = { env.turnOff() }

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertTrue(env.calls.isEmpty())
        assertTrue(env.added.isEmpty())
        assertEquals(0, env.stops)
    }

    @Test
    fun `a Turn Off during the tick keeps changed settings from being pushed`() {
        env.dockWithPad()
        env.running = true
        env.runtime = runtimeFor(env.settings)
        env.settings = env.settings.copy(configGeneration = 2)
        env.appliedGeneration = 1
        env.onListControllers = { env.turnOff() }

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertTrue(env.calls.isEmpty())
        assertEquals(0, env.stops)
    }

    @Test
    fun `a daemon of another protocol is relaunched once, then held`() {
        env.dockWithPad()
        env.running = true
        env.runtime = runtimeFor(env.settings)
        env.handshake = DaemonHandshake(compatible = false)

        supervisor.tick(AFTER_GRACE, uiVisible = false)
        assertEquals(1, env.starts.size)
        assertEquals(1, env.stops)

        supervisor.tick(AFTER_GRACE + 60_000, uiVisible = false)

        assertEquals(SupervisorState.DaemonIncompatible, supervisor.state)
        assertTrue(supervisor.daemonIncompatible)
        assertEquals(1, env.starts.size)
        assertEquals(2, env.stops)
        assertTrue(env.published.last().daemonIncompatible)
    }

    @Test
    fun `playing with the Retroid's buttons stands down and never bounces Bluetooth`() {
        env.dockWithPad()
        env.settings = env.settings.copy(dockController = DockController.BuiltIn)
        env.running = true

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(1, env.stops)
        assertEquals(SupervisorState.HandheldDocked, supervisor.state)
        assertEquals(PadMode.Handheld, supervisor.padMode)
        assertEquals(0, env.reconnects)
    }

    @Test
    fun `playing with the Retroid's buttons still forwards Players 2 to 4`() {
        env.dockWithPad()
        env.devices = listOf(INTERNAL, PAD, SECOND)
        env.settings =
            env.settings.copy(
                controllerSlotIds = listOf(PAD.stableId!!, SECOND.stableId!!, "", ""),
                dockController = DockController.BuiltIn,
            )

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        val start = env.starts.single()
        assertFalse(start.playerOne)
        assertEquals(listOf(2), start.extraPads.map { it.slot })
        assertEquals(SECOND.path, start.extraPads.single().source)
        assertEquals(PadMode.Handheld, supervisor.padMode)
        assertEquals(0, env.reconnects)
    }

    @Test
    fun `switching to the Retroid's buttons and back pauses Controller 1 and never restarts`() {
        env.dockWithPad()
        env.devices = listOf(INTERNAL, PAD, SECOND)
        env.settings = env.settings.copy(controllerSlotIds = listOf(PAD.stableId!!, SECOND.stableId!!, "", ""))
        supervisor.tick(AFTER_GRACE, uiVisible = false)

        env.settings = env.settings.copy(dockController = DockController.BuiltIn)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        env.settings = env.settings.copy(dockController = DockController.External)
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)

        assertEquals(1, env.starts.size)
        assertEquals(0, env.stops)
        assertEquals(listOf(true, false), env.arranged.map { it.playerOnePaused })
        assertTrue(env.arranged.all { it.playerOne?.source == PAD.path && it.extraPads.single().source == SECOND.path })
        assertEquals(PAD.path, env.runtime.source)
    }

    @Test
    fun `a dock played with the Retroid's buttons holds Controller 1 for the switch back`() {
        env.dockWithPad()
        env.devices = listOf(INTERNAL, PAD, SECOND)
        env.settings =
            env.settings.copy(
                controllerSlotIds = listOf(PAD.stableId!!, SECOND.stableId!!, "", ""),
                dockController = DockController.BuiltIn,
            )
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        assertEquals(
            PAD.path,
            env.starts
                .single()
                .pausedPlayerOne
                ?.source,
        )

        env.settings = env.settings.copy(dockController = DockController.External)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(1, env.starts.size)
        assertEquals(PAD.path, env.runtime.source)
        assertEquals(0, env.stops)
    }

    @Test
    fun `a Controller 1 that joined while the Retroid's buttons play restarts only at the switch, unthrottled`() {
        env.docked = true
        env.devices = listOf(INTERNAL, SECOND)
        env.settings =
            env.settings.copy(
                controllerSlotIds = listOf(PAD.stableId!!, SECOND.stableId!!, "", ""),
                dockController = DockController.BuiltIn,
            )
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.devices = listOf(INTERNAL, PAD, SECOND)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        assertEquals(0, env.stops)

        env.settings = env.settings.copy(dockController = DockController.External)
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)

        assertEquals(1, env.stops)
        assertEquals(PAD.path, env.starts.last().source)
    }

    @Test
    fun `with no other player, switching to the Retroid's buttons stops the mirror`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)

        env.settings = env.settings.copy(dockController = DockController.BuiltIn)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        assertEquals(1, env.stops)

        env.settings = env.settings.copy(dockController = DockController.External)
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)
        assertEquals(2, env.starts.size)
        assertTrue(env.arranged.isEmpty())
    }

    @Test
    fun `playing with my controller reconnects bonded pads while docked`() {
        env.dockWithPad()

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(1, env.reconnects)
    }

    @Test
    fun `pads being forwarded are named to the Bluetooth reconnect even without a slot`() {
        env.dockWithPad()
        env.devices = listOf(INTERNAL, PAD, SECOND)
        env.settings = env.settings.copy(controllerSlotIds = listOf("", SECOND.stableId!!, "", ""))
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        assertEquals(PAD.path, env.starts.single().source)

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(setOf(PAD.stableId, SECOND.stableId), env.inUse.toSet())
        assertEquals(listOf(SECOND.stableId), env.remembered.last())
    }

    @Test
    fun `a switch to the Retroid's buttons stops the bounce on the tick that takes it`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.requestSessionChoice(DockController.BuiltIn)

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(1, env.reconnects)
    }

    @Test
    fun `turning off while docked forgets the pads seen in the session`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        assertEquals(0, env.dockSessionsEnded)
        env.settings = env.settings.copy(masterEnabled = false)

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(1, env.dockSessionsEnded)
    }

    @Test
    fun `with Bluetooth Reconnect off it never restarts Bluetooth and forgets the pads seen`() {
        env.dockWithPad()
        env.settings = env.settings.copy(bluetoothReconnect = false)

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(0, env.reconnects)
        assertEquals(1, env.dockSessionsEnded)
        assertEquals(1, env.dismissals)
        // A restart already interrupted is still finished.
        assertEquals(1, env.pendingEnables)
    }

    @Test
    fun `turning Bluetooth Reconnect off during a tick stops that tick's restart`() {
        env.dockWithPad()
        env.onRemember = { env.settings = env.settings.copy(bluetoothReconnect = false) }

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(0, env.reconnects)
    }

    @Test
    fun `turning Bluetooth Reconnect back on calls the reconnecter again`() {
        env.dockWithPad()
        env.settings = env.settings.copy(bluetoothReconnect = false)
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.settings = env.settings.copy(bluetoothReconnect = true)

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(1, env.reconnects)
    }

    @Test
    fun `docked with no pad waits and tells the user once`() {
        env.docked = true
        env.devices = listOf(INTERNAL)

        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(SupervisorState.WaitingForExternalController, supervisor.state)
        assertEquals(1, env.noPadNotices)
    }

    @Test
    fun `docked with only Controller 2 starts Players 2-4 without Player 1`() {
        env.docked = true
        env.devices = listOf(INTERNAL, SECOND)
        env.settings = env.settings.copy(controllerSlotIds = listOf(PAD.stableId!!, SECOND.stableId!!, "", ""))

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        val start = env.starts.single()
        assertFalse(start.playerOne)
        assertEquals("", start.source)
        assertEquals(listOf(2), start.extraPads.map { it.slot })
        assertEquals(PadMode.TvPad, supervisor.padMode)
        assertEquals(0, env.noPadNotices)
    }

    @Test
    fun `Controller 1 arriving after Players 2-4 started restarts with Player 1`() {
        env.docked = true
        env.devices = listOf(INTERNAL, SECOND)
        env.settings = env.settings.copy(controllerSlotIds = listOf(PAD.stableId!!, SECOND.stableId!!, "", ""))
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.devices = listOf(INTERNAL, PAD, SECOND)

        supervisor.tick(AFTER_GRACE + 600_000L, uiVisible = false)

        assertEquals(2, env.starts.size)
        assertEquals(PAD.path, env.starts.last().source)
        assertTrue(env.starts.last().playerOne)
    }

    @Test
    fun `docked with only an unassigned pad still waits for Controller 1`() {
        env.docked = true
        env.devices = listOf(INTERNAL, SECOND)
        env.settings = env.settings.copy(controllerSlotIds = listOf(PAD.stableId!!, "", "", ""))

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertTrue(env.starts.isEmpty())
        assertEquals(PadMode.Pending, supervisor.padMode)
    }

    @Test
    fun `a per-dock switch plays this dock with the other controller and leaves the setting alone`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.requestSessionChoice(DockController.BuiltIn)

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(DockController.External, env.settings.dockController)
        assertEquals(PadMode.Handheld, supervisor.padMode)
        assertEquals(DockController.BuiltIn, supervisor.sessionChoice)
        assertEquals(DockController.BuiltIn, supervisor.sessionController)
        assertEquals(
            DockController.BuiltIn,
            env.published
                .last()
                .view.sessionChoice,
        )
        assertTrue(
            env.published
                .last()
                .view.inDockSession,
        )
    }

    @Test
    fun `a per-dock switch ends on undock and does not carry to the next dock`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.requestSessionChoice(DockController.BuiltIn)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        env.docked = false
        env.devices = emptyList()
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)

        assertNull(supervisor.sessionChoice)
        assertNull(supervisor.sessionController)

        env.dockWithPad()
        supervisor.tick(AFTER_GRACE + 3, uiVisible = false)

        assertEquals(PadMode.TvPad, supervisor.padMode)
    }

    @Test
    fun `a per-dock switch ends when the app is turned off while docked`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.requestSessionChoice(DockController.BuiltIn)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        env.settings = env.settings.copy(masterEnabled = false)
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)
        env.settings = env.settings.copy(masterEnabled = true)
        supervisor.tick(AFTER_GRACE + 3, uiVisible = false)

        assertNull(supervisor.sessionChoice)
        assertEquals(PadMode.TvPad, supervisor.padMode)
    }

    @Test
    fun `a per-dock switch survives a process restart in the same dock`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.requestSessionChoice(DockController.BuiltIn)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        val restarted = Supervisor(env)
        restarted.tick(AFTER_GRACE + 2, uiVisible = false)

        assertEquals(DockController.BuiltIn, restarted.sessionChoice)
        assertEquals(PadMode.Handheld, restarted.padMode)
    }

    @Test
    fun `a restart undocked drops the kept switch`() {
        env.savedSessionChoice = DockController.BuiltIn
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        assertNull(env.savedSessionChoice)

        env.dockWithPad()
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertNull(supervisor.sessionChoice)
    }

    @Test
    fun `undock and turn off clear the kept switch`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.requestSessionChoice(DockController.BuiltIn)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        assertEquals(DockController.BuiltIn, env.savedSessionChoice)
        env.docked = false
        env.devices = emptyList()
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)
        assertNull(env.savedSessionChoice)

        env.dockWithPad()
        supervisor.tick(AFTER_GRACE + 3, uiVisible = false)
        supervisor.requestSessionChoice(DockController.BuiltIn)
        supervisor.tick(AFTER_GRACE + 4, uiVisible = false)
        env.turnOff()
        supervisor.tick(AFTER_GRACE + 5, uiVisible = false)

        assertNull(env.savedSessionChoice)
    }

    @Test
    fun `a per-dock switch asked for while undocked is dropped`() {
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.requestSessionChoice(DockController.BuiltIn)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)

        assertNull(supervisor.sessionChoice)
        assertEquals(PadMode.TvPad, supervisor.padMode)
    }

    @Test
    fun `switching back to the setting, or the setting catching up, leaves no switch`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.requestSessionChoice(DockController.BuiltIn)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        supervisor.requestSessionChoice(DockController.External)
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)

        assertNull(supervisor.sessionChoice)

        supervisor.requestSessionChoice(DockController.BuiltIn)
        supervisor.tick(AFTER_GRACE + 3, uiVisible = false)
        env.settings = env.settings.copy(dockController = DockController.BuiltIn)
        supervisor.tick(AFTER_GRACE + 4, uiVisible = false)

        assertNull(supervisor.sessionChoice)
        assertEquals(PadMode.Handheld, supervisor.padMode)
    }

    @Test
    fun `with the Retroid's buttons set, a per-dock switch plays my controller`() {
        env.settings = env.settings.copy(dockController = DockController.BuiltIn)
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.requestSessionChoice(DockController.External)

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(PadMode.TvPad, supervisor.padMode)
        assertEquals(1, env.starts.size)
    }

    @Test
    fun `a failing docked listing is a tick error`() {
        env.docked = true
        env.listFails = true

        val sleep = supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(SupervisorState.Error, supervisor.state)
        assertEquals(SupervisorTiming().errorIntervalMs, sleep)
        assertEquals("said as a look that did not happen", listOf(false), env.looks)
    }

    @Test
    fun `an undelivered live setting stops the daemon for a fresh start`() {
        env.dockWithPad()
        env.running = true
        env.runtime = runtimeFor(env.settings)
        env.settings = env.settings.copy(configGeneration = 2)
        env.appliedGeneration = 1
        env.liveDelivered = false

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(1, env.stops)
        assertEquals(SupervisorState.Restarting, supervisor.state)
    }

    @Test
    fun `the first tick while docked resumes the session without a real dock`() {
        env.dockWithPad()

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(listOf(DockSessionStart.Resumed), env.sessionStarts)
        assertEquals(listOf(true), env.reconciled)
    }

    @Test
    fun `docking starts the controller before the extras`() {
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.dockWithPad()

        supervisor.tick(AFTER_GRACE + TICK, uiVisible = false)

        assertEquals(listOf("start", "extras"), env.steps.filter { it == "start" || it == "extras" })
    }

    @Test
    fun `a controller that will not start does not cost the dock its extras`() {
        env.dockWithPad()
        env.startFails = true

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(listOf(DockSessionStart.Resumed), env.sessionStarts)
    }

    @Test
    fun `a dock with no controller still applies the extras`() {
        env.docked = true

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(listOf(DockSessionStart.Resumed), env.sessionStarts)
    }

    @Test
    fun `docking and undocking are real dock edges`() {
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        env.docked = false
        env.devices = emptyList()
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)

        assertEquals(listOf(DockSessionStart.Docked), env.sessionStarts)
        assertEquals(listOf(DockSessionEnd.Undocked), env.sessionEnds)
    }

    @Test
    fun `a pad dropping while docked leaves the session alone`() {
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        env.devices = listOf(INTERNAL)
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)
        env.devices = listOf(INTERNAL, PAD)
        supervisor.tick(AFTER_GRACE + 3, uiVisible = false)

        assertEquals(listOf(DockSessionStart.Docked), env.sessionStarts)
        assertTrue(env.sessionEnds.isEmpty())
    }

    @Test
    fun `switching to the built-in controller while docked leaves the session alone`() {
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        supervisor.requestSessionChoice(DockController.BuiltIn)
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)

        assertEquals(PadMode.Handheld, supervisor.padMode)
        assertEquals(listOf(DockSessionStart.Docked), env.sessionStarts)
        assertTrue(env.sessionEnds.isEmpty())
    }

    @Test
    fun `turning on while docked starts the session without a real dock`() {
        env.dockWithPad()
        env.settings = env.settings.copy(masterEnabled = false)
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.settings = env.settings.copy(masterEnabled = true)
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(listOf(DockSessionStart.TurnedOn), env.sessionStarts)
    }

    @Test
    fun `a joining pad's table reaches the daemon before its Dock Pad starts`() {
        env.dockWithPad()
        env.settings = env.settings.copy(controllerSlotIds = listOf(PAD.stableId!!, SECOND.stableId!!, "", ""))
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.devices = listOf(INTERNAL, PAD, SECOND)

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(listOf(listOf(2)), env.added.map { pads -> pads.map { it.slot } })
        assertEquals(listOf("push:[2]", "add:[2]"), env.calls.takeLast(2))
        assertEquals(1, env.starts.size)
    }

    @Test
    fun `a launch carries each Dock Pad's table`() {
        env.dockWithPad()
        env.devices = listOf(INTERNAL, PAD, SECOND)
        env.settings = env.settings.copy(controllerSlotIds = listOf(PAD.stableId!!, SECOND.stableId!!, "", ""))

        supervisor.tick(AFTER_GRACE, uiVisible = false)

        assertEquals(
            setOf(2),
            env.starts
                .single()
                .extraMappings.keys,
        )
    }

    @Test
    fun `the watchdog reports a stall once and its end once`() {
        val watchdog = SupervisorWatchdog(stallMs = 100)

        assertEquals(SupervisorWatchdog.Event.Stalled(0), watchdog.check(nowMs = 101, tickStartedAtMs = 0))
        assertEquals(null, watchdog.check(nowMs = 500, tickStartedAtMs = 0))
        assertEquals(SupervisorWatchdog.Event.Resumed, watchdog.check(nowMs = 600, tickStartedAtMs = 550))
        assertNull(watchdog.check(nowMs = 601, tickStartedAtMs = 550))
    }

    private fun swapSlots() {
        env.settings = env.settings.copy(controllerSlotIds = listOf(SECOND.stableId!!, PAD.stableId!!, "", ""))
    }

    @Test
    fun `controllers that trade players move without a restart`() {
        dockTwoPads()
        swapSlots()

        for (tick in 1L..3L) supervisor.tick(AFTER_GRACE + tick, uiVisible = false)

        val seats = env.arranged.single()
        assertEquals(mapOf(1 to SECOND.path, 2 to PAD.path), seats.pads.associate { it.slot to it.source })
        assertFalse(seats.playerOnePaused)
        assertEquals(1, env.starts.size)
        assertEquals(0, env.stops)
        assertEquals(SupervisorState.Active, supervisor.state)
        assertEquals(SECOND.path, env.runtime.source)
        assertEquals(SECOND.stableId, env.runtime.sourceStableId)
        assertEquals(
            PAD.stableId,
            env.runtime.startedExtraPads
                .single()
                .sourceStableId,
        )
    }

    @Test
    fun `a daemon that never moves its controllers is asked twice and then restarted`() {
        dockTwoPads()
        env.takesSeats = false
        swapSlots()

        for (tick in 1L..5L) supervisor.tick(AFTER_GRACE + 600_000L + tick, uiVisible = false)

        assertEquals(2, env.arranged.size)
        assertEquals(1, env.stops)
        assertEquals(2, env.starts.size)
        assertEquals(SECOND.path, env.starts.last().source)
        assertEquals(1, env.warnings.count { "never moved" in it })
    }

    @Test
    fun `a move is published as soon as it is sent`() {
        dockTwoPads()
        env.steps.clear()
        swapSlots()

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        // The screens read who plays from what is published, and the next tick is seconds away.
        assertEquals(listOf("publish", "arrange", "publish"), env.steps)
    }

    @Test
    fun `the tables of a move or a launch are built in one read`() {
        dockTwoPads()
        assertEquals(1, env.reads)
        swapSlots()

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(2, env.reads)
    }

    @Test
    fun `a daemon that cannot be told to move its controllers is stopped`() {
        dockTwoPads()
        env.arrangeDelivered = false
        swapSlots()

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertEquals(1, env.stops)
        assertEquals(SupervisorState.Restarting, supervisor.state)
    }

    @Test
    fun `a Turn Off while the tables of a move are built sends nothing`() {
        dockTwoPads()
        swapSlots()
        env.onBuildTables = { env.turnOff() }

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)

        assertTrue(env.arranged.isEmpty())
        assertEquals(0, env.stops)
    }

    @Test
    fun `a controller that joins is named by its own player, wherever Android lists it`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.devices = listOf(INTERNAL, SECOND, PAD)

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)

        assertEquals(listOf(PadAnnouncer.Notice.Joined(SECOND.name, 2)), env.named)
        assertEquals(PAD.path, env.runtime.source)
    }

    @Test
    fun `no controller is named as Player 1 while the Retroid's controls play`() {
        env.settings = env.settings.copy(dockController = DockController.BuiltIn)
        dockTwoPads()
        val tick = { ms: Long -> supervisor.tick(AFTER_GRACE + ms, uiVisible = false) }

        env.devices = listOf(INTERNAL, SECOND)
        tick(1_000)
        tick(4_000)
        assertTrue(env.named.isEmpty())

        env.devices = listOf(INTERNAL)
        tick(5_000)
        tick(8_000)
        assertEquals(listOf(PadAnnouncer.Notice.Left(SECOND.name)), env.named)
    }

    @Test
    fun `a reset during the tick names nobody, and the session after it starts afresh`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.devices = listOf(INTERNAL, PAD, SECOND)
        env.onListControllers = { env.resetGeneration++ }

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        assertTrue(env.named.isEmpty())

        env.onListControllers = {}
        supervisor.tick(AFTER_GRACE + 2, uiVisible = false)
        assertTrue("there as the session starts", env.named.isEmpty())

        supervisor.tick(AFTER_GRACE + 3, uiVisible = false)
        env.devices = listOf(INTERNAL, PAD)
        supervisor.tick(AFTER_GRACE + 1_000, uiVisible = false)
        supervisor.tick(AFTER_GRACE + 4_000, uiVisible = false)
        assertEquals(listOf(PadAnnouncer.Notice.Left(SECOND.name)), env.named)
    }

    @Test
    fun `settings from a newer version forget which controllers were there`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.schemaSupported = false
        env.devices = listOf(INTERNAL)
        supervisor.tick(AFTER_GRACE + 10_000, uiVisible = false)
        env.schemaSupported = true
        env.devices = listOf(INTERNAL, PAD)

        supervisor.tick(AFTER_GRACE + 20_000, uiVisible = false)

        assertTrue(env.named.isEmpty())
    }

    @Test
    fun `a stop held for a blip is said when forwarding does not come back`() {
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        supervisor.tick(AFTER_GRACE + CHECK, uiVisible = false)
        assertEquals(listOf(MirrorStartAnnouncer.Notice.On), env.notices)
        env.devices = listOf(INTERNAL)
        supervisor.tick(AFTER_GRACE + 10_000, uiVisible = false)
        env.startFails = true
        env.devices = listOf(INTERNAL, PAD)

        supervisor.tick(AFTER_GRACE + 11_000, uiVisible = false)
        assertEquals(listOf(MirrorStartAnnouncer.Notice.On), env.notices)
        supervisor.tick(AFTER_GRACE + 11_000 + PadAnnouncer.RESTART_MS, uiVisible = false)
        supervisor.tick(AFTER_GRACE + 60_000, uiVisible = false)

        assertEquals(listOf(MirrorStartAnnouncer.Notice.On, MirrorStartAnnouncer.Notice.Off), env.notices)
        assertTrue(env.named.isEmpty())
    }

    private fun dockTwoPads() {
        env.dockWithPad()
        env.devices = listOf(INTERNAL, PAD, SECOND)
        env.settings = env.settings.copy(controllerSlotIds = listOf(PAD.stableId!!, SECOND.stableId!!, "", ""))
        supervisor.tick(AFTER_GRACE, uiVisible = false)
    }

    private fun runtimeFor(settings: MirrorSettings) =
        MirrorRuntimeState(
            source = PAD.path,
            target = INTERNAL.path,
            sourceGuid = PAD.guid,
            targetGuid = INTERNAL.guid,
            expectedRunning = true,
            startedHideNodes = emptyList(),
        ).also { check(settings.masterEnabled) }

    private class Published(
        val mirrorRunning: Boolean,
        val view: SupervisorView,
    ) {
        val daemonIncompatible: Boolean get() = view.daemonIncompatible
    }

    @Test
    fun `a docked app is reopened only once forwarding is up`() {
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.closesAnApp = true
        env.dockWithPad()

        val sleep = supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        assertEquals(listOf("start"), env.order)
        assertTrue(sleep <= SupervisorTiming().reopenWaitMs)

        env.running = true
        env.runtime = runtimeFor(env.settings)
        supervisor.tick(AFTER_GRACE + 2_000, uiVisible = false)

        assertEquals(listOf("start", "reopen"), env.order)
    }

    @Test
    fun `an undocked app is reopened after forwarding has stopped`() {
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.dockWithPad()
        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        env.running = true
        env.runtime = runtimeFor(env.settings)
        env.closesAnApp = true
        env.order.clear()
        env.docked = false
        env.devices = emptyList()

        supervisor.tick(AFTER_GRACE + 2_000, uiVisible = false)

        assertEquals(listOf("stop", "reopen"), env.order)
        // The extras go back after it, so the app does not wait for them.
        assertEquals(listOf("stop", "reopen"), env.orderAtReconcile)
    }

    @Test
    fun `a docked app is reopened after a wait when no pad arrives`() {
        supervisor.tick(AFTER_GRACE, uiVisible = false)
        env.closesAnApp = true
        env.docked = true
        env.devices = listOf(INTERNAL)

        supervisor.tick(AFTER_GRACE + 1, uiVisible = false)
        assertTrue(env.order.isEmpty())
        supervisor.tick(AFTER_GRACE + 1 + SupervisorTiming().reopenWaitMs, uiVisible = false)

        assertEquals(listOf("reopen"), env.order)
    }

    private class FakeEnvironment : SupervisorEnvironment {
        var settings = MirrorSettings()
        var schemaSupported = true
        var docked = false
        var devices: List<ControllerDevice> = emptyList()
        var running = false
        var runtime = MirrorRuntimeState()
        var handshake: DaemonHandshake? = null
        var appliedGeneration: Long? = 0
        var startFails = false
        var listFails = false
        val looks = mutableListOf<Boolean>()
        var liveDelivered = true
        var resetGeneration = 0L
        var onListControllers: () -> Unit = {}
        var onBuildTables: () -> Unit = {}

        val starts = mutableListOf<MirrorStartRequest>()
        var stops = 0
        var listings = 0
        var publishedDevices: List<ControllerDevice>? = null
        var pendingEnables = 0
        var dismissals = 0
        var onRemember: () -> Unit = {}
        var dockSessionsEnded = 0
        val sessionStarts = mutableListOf<DockSessionStart>()
        val sessionEnds = mutableListOf<DockSessionEnd>()
        var noPadNotices = 0
        val remembered = mutableListOf<List<String>>()
        val reconciled = mutableListOf<Boolean>()
        var orderAtReconcile = emptyList<String>()
        var onReconcile: () -> Unit = {}
        var isSuperseded: () -> Boolean = { false }
        val notices = mutableListOf<MirrorStartAnnouncer.Notice>()
        val decisions = mutableListOf<String>()
        val published = mutableListOf<Published>()
        var reconnects = 0
        var inUse = emptyList<String>()
        var heals = 0
        val states = mutableListOf<SupervisorState>()
        var extrasDelivered = true
        val added = mutableListOf<List<ExtraPadSlot>>()
        val calls = mutableListOf<String>()

        /** Each "publish" and "arrange", in order. */
        val steps = mutableListOf<String>()
        val dockPads = mutableSetOf<Int>()
        var createsDockPads = true
        val warnings = mutableListOf<String>()
        val warningErrors = mutableListOf<Throwable?>()
        var exitsAtOnce = false

        fun dockWithPad() {
            docked = true
            devices = listOf(INTERNAL, PAD)
        }

        fun turnOff() {
            settings = settings.copy(masterEnabled = false)
            resetGeneration++
        }

        override fun settings() = settings

        override fun isSchemaSupported() = schemaSupported

        override fun isDocked() = docked

        override fun listControllers(): List<ControllerDevice> {
            listings++
            onListControllers()
            if (listFails) error("listing failed")
            // The daemon drops a slot when its pad goes away, and its Dock Pad with it.
            dockPads.retainAll(
                runtime.startedExtraPads
                    .filter { pad ->
                        devices.any { it.path == pad.source }
                    }.map { it.slot }
                    .toSet(),
            )
            return devices + dockPads.map(::dockPad)
        }

        override fun runtime() = runtime.reseated(daemon.takeIf { running })

        override fun isMirrorRunning() = running

        override fun daemonHandshake() = handshake

        override fun appliedConfigGeneration() = appliedGeneration

        override fun isRunningBinaryCurrent() = true

        /** Each time the tables were built, which reads the input devices once. */
        var reads = 0

        override fun tablesFor(
            devices: List<ControllerDevice>,
            sourcePath: String?,
            extras: List<ExtraPadSlot>,
        ): Pair<ControllerMapping, Map<Int, ControllerMapping>> {
            reads++
            onBuildTables()
            return ControllerMapping() to extras.associate { it.slot to ControllerMapping() }
        }

        override fun applyLiveSettings(
            settings: MirrorSettings,
            mapping: ControllerMapping,
            extraMappings: Map<Int, ControllerMapping>,
            moveTo: MirrorSeats?,
        ): Boolean {
            if (moveTo != null) return arrange(moveTo)
            calls += "push:${extraMappings.keys.sorted()}"
            return liveDelivered
        }

        override fun addExtraPads(
            joined: List<ExtraPadSlot>,
            all: List<ExtraPadSlot>,
        ): Boolean {
            if (!extrasDelivered) return false
            calls += "add:${joined.map { it.slot }}"
            added += joined
            if (createsDockPads) dockPads += joined.map { it.slot }
            runtime = runtime.copy(startedExtraPads = all)
            return true
        }

        // What the daemon does with a request, and so what its heartbeat then says.
        var takesSeats = true
        var arrangeDelivered = true
        var daemon: DaemonSeats? = null
        val arranged = mutableListOf<MirrorSeats>()

        private fun report(seats: MirrorSeats) {
            daemon =
                DaemonSeats(
                    (1..4).map { slot -> seats.pads.firstOrNull { it.slot == slot }?.source },
                    seats.playerOnePaused,
                )
        }

        private fun arrange(seats: MirrorSeats): Boolean {
            if (!arrangeDelivered) return false
            steps += "arrange"
            arranged += seats
            if (takesSeats) report(seats)
            runtime = runtime.withSeats(seats)
            return true
        }

        override fun startMirror(request: MirrorStartRequest) {
            order += "start"
            steps += "start"
            if (startFails) error("not delivered")
            starts += request
            running = !exitsAtOnce
            dockPads.clear()
            if (createsDockPads) dockPads += request.extraPads.map { it.slot }
            runtime =
                MirrorRuntimeState(
                    source = request.source.ifEmpty { null },
                    target = request.target,
                    sourceGuid = request.sourceGuid,
                    sourceStableId = request.sourceStableId,
                    targetGuid = request.targetGuid,
                    expectedRunning = true,
                    startedHideNodes = request.hideNodes,
                    startedExtraPads = request.extraPads,
                    pausedPlayerOne = request.pausedPlayerOne,
                )
            report(runtime.seats)
        }

        override fun stopMirror() {
            order += "stop"
            stops++
            running = false
            runtime = runtime.copy(expectedRunning = false)
        }

        override fun healOrphanedHideNodes() {
            heals++
        }

        override fun resetGeneration() = resetGeneration

        override fun <T> withDaemonLock(block: () -> T): T = block()

        override fun rememberBondedPads(stableIds: List<String>) {
            remembered += stableIds
            onRemember()
        }

        override fun finishPendingBluetoothEnable() {
            pendingEnables++
        }

        override fun reconnectBondedPads(inUseStableIds: List<String>) {
            reconnects++
            inUse = inUseStableIds
        }

        override fun endDockSession(restartingOff: Boolean) {
            dockSessionsEnded++
            if (restartingOff) dismissals++
        }

        override fun onDockSessionStarted(
            reason: DockSessionStart,
            settings: MirrorSettings,
        ) {
            closeForEdge()
            sessionStarts += reason
            steps += "extras"
        }

        override fun onDockSessionEnded(
            reason: DockSessionEnd,
            settings: MirrorSettings,
        ) {
            closeForEdge()
            sessionEnds += reason
        }

        /** Set to have each dock edge leave an app to reopen, as Auto-Close does. */
        var closesAnApp = false
        private var toReopen = false

        /** What was forwarding, in order, around a reopen: "start", "stop" and "reopen". */
        val order = mutableListOf<String>()

        fun closeForEdge() {
            if (closesAnApp) toReopen = true
        }

        override var savedSessionChoice: DockController? = null

        override val pendingReopen: (() -> Unit)?
            get() =
                if (!toReopen) {
                    null
                } else {
                    {
                        toReopen = false
                        order += "reopen"
                    }
                }

        override fun reconcileExtras(
            sessionActive: Boolean,
            settings: MirrorSettings,
            nowMs: Long,
            superseded: () -> Boolean,
        ) {
            isSuperseded = superseded
            reconciled += sessionActive
            orderAtReconcile = order.toList()
            onReconcile()
        }

        override fun publish(
            docked: Boolean,
            devices: List<ControllerDevice>?,
            mirrorRunning: Boolean,
            supervisor: SupervisorView,
        ) {
            steps += "publish"
            publishedDevices = devices
            published += Published(mirrorRunning, supervisor)
        }

        override fun observed(
            docked: Boolean,
            devices: List<ControllerDevice>,
            enumerated: Boolean,
        ) {
            looks += enumerated
        }

        override fun showState(state: SupervisorState) {
            states += state
        }

        override fun announce(notice: MirrorStartAnnouncer.Notice) {
            notices += notice
        }

        override fun announceNoPad() {
            noPadNotices++
        }

        val named = mutableListOf<PadAnnouncer.Notice>()
        var batteries = emptyMap<String?, Int>()

        override val padNotices =
            object : PadNotices {
                override fun players(
                    settings: MirrorSettings,
                    devices: List<ControllerDevice>,
                    playerOne: ControllerDevice?,
                    startedExtraPads: List<ExtraPadSlot>,
                ) = seatedPads(settings.controllerSlotIds, devices, playerOne, startedExtraPads)
                    .map { (player, device) ->
                        PadPlayer(device.stableId.orEmpty(), player, device.name, batteries[device.stableId])
                    }

                override fun announce(notices: List<PadAnnouncer.Notice>) {
                    named += notices
                }
            }

        override fun logDecision(decision: String) {
            decisions += decision
        }

        val logged = mutableListOf<String>()

        override fun log(message: String) {
            logged += message
        }

        override fun warn(
            message: String,
            error: Throwable?,
        ) {
            warnings += message
            warningErrors += error
        }
    }

    private companion object {
        fun dockPad(slot: Int) =
            ControllerDevice(
                name = "Dock Pad $slot",
                path = "/dev/input/event2$slot",
                guid = "0000000000000002:0000000000002323",
                controllerNumber = 10 + slot,
            )

        const val AFTER_GRACE = SupervisorBootGrace.MS + 1_000L
        const val TICK = 2_500L
        val CHECK = SupervisorTiming().postLaunchCheckMs

        val INTERNAL =
            ControllerDevice(
                name = "Retroid Pocket Controller",
                path = "/dev/input/event3",
                guid = "2022:3001",
                controllerNumber = 1,
                isInternal = true,
                isKnownInternal = true,
            )
        val PAD =
            ControllerDevice(
                name = "8BitDo Pro 2",
                path = "/dev/input/event9",
                guid = "2dc8:6003",
                controllerNumber = 2,
                stableId = "uniq/aa:bb:cc:00:00:01",
            )
        val SECOND =
            ControllerDevice(
                name = "Xbox Wireless Controller",
                path = "/dev/input/event11",
                guid = "045e:0b13",
                controllerNumber = 3,
                stableId = "uniq/aa:bb:cc:00:00:02",
            )
    }
}
