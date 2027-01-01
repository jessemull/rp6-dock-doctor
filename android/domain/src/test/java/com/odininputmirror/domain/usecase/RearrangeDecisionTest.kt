package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.DaemonSeats
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.reseated
import com.odininputmirror.domain.model.seats
import com.odininputmirror.domain.model.withSeats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the running daemon moves its controllers between players, and when only a restart will do. */
class RearrangeDecisionTest {
    private val builtIn = pad(1).copy(isInternal = true, stableId = null, hideNodePath = null)
    private val a = pad(10)
    private val b = pad(11)
    private val c = pad(12)

    private fun pad(number: Int) =
        ControllerDevice(
            name = "Pad $number",
            path = "/dev/input/event$number",
            guid = "guid$number",
            controllerNumber = number,
            stableId = "uniq/$number",
            hideNodePath = "/dev/input/event$number",
        )

    private fun decide(
        slots: List<ControllerDevice?>,
        runtime: MirrorRuntimeState,
        connected: List<ControllerDevice> = listOf(a, b, c),
        builtInPlays: Boolean = false,
        current: Boolean = true,
    ) = ResolveAutoMirrorDecisionUseCase()(
        devices = listOf(builtIn) + connected,
        settings = MirrorSettings(controllerSlotIds = List(4) { slots.getOrNull(it)?.stableId.orEmpty() }),
        runtime = runtime,
        mirrorRunning = true,
        appliedGeneration = 0,
        runningBinaryCurrent = current,
        builtInPlays = builtInPlays,
    )

    /** What a fresh start with [slots] records. */
    private fun running(vararg slots: ControllerDevice?): MirrorRuntimeState {
        val devices = listOf(builtIn) + slots.filterNotNull()
        val settings = MirrorSettings(controllerSlotIds = List(4) { slots.getOrNull(it)?.stableId.orEmpty() })
        val start = ResolveAutoMirrorDecisionUseCase()(devices, settings, mirrorRunning = false)
        val request = (start as AutoMirrorDecision.Start).request
        return MirrorRuntimeState(
            source = request.source.ifEmpty { null },
            target = request.target,
            sourceGuid = request.sourceGuid,
            sourceStableId = request.sourceStableId,
            targetGuid = request.targetGuid,
            expectedRunning = true,
            startedHideNodes = request.hideNodes,
            startedExtraPads = request.extraPads,
        )
    }

    private fun MirrorSeats.bySlot() = pads.associate { it.slot to it.source }

    private fun arranged(decision: AutoMirrorDecision?): MirrorSeats {
        assertTrue(decision.toString(), decision is AutoMirrorDecision.Arrange)
        return (decision as AutoMirrorDecision.Arrange).seats
    }

    @Test
    fun `players that trade controllers are moved, each with its own hidden nodes`() {
        val seats = arranged(decide(listOf(b, c, a), running(a, b, c)))

        assertEquals(mapOf(1 to b.path, 2 to c.path, 3 to a.path), seats.bySlot())
        assertTrue(seats.pads.all { it.hideNodes == listOf(it.source) })
        val after = running(a, b, c).withSeats(seats)
        assertEquals(AutoMirrorDecision.Running, decide(listOf(b, c, a), after))
    }

    @Test
    fun `Players 2 to 4 trade controllers without a Player 1`() {
        val runtime = running(null, b, c).withSeats(MirrorSeats(running(a, b, c).startedExtraPads, true))
        // Controller 1 is assigned but away, so no pad takes its place.
        val away = pad(13)

        val seats = arranged(decide(listOf(away, c, b), runtime, connected = listOf(b, c)))

        assertEquals(mapOf(2 to c.path, 3 to b.path), seats.bySlot())
        assertTrue(seats.playerOnePaused)
    }

    @Test
    fun `the Retroid's controls pause Controller 1, also while players trade`() {
        val seats = arranged(decide(listOf(b, a), running(a, b), builtInPlays = true))
        assertTrue(seats.playerOnePaused)
        assertEquals(mapOf(1 to b.path, 2 to a.path), seats.bySlot())

        val paused = running(a, b).withSeats(seats)
        assertEquals(AutoMirrorDecision.Running, decide(listOf(b, a), paused, builtInPlays = true))
        assertEquals(b.path, arranged(decide(listOf(b, a), paused)).forwardedPlayerOne?.source)
    }

    @Test
    fun `a start with the Retroid's controls keeps the options for the switch back`() {
        val start =
            ResolveAutoMirrorDecisionUseCase()(
                devices = listOf(builtIn.copy(nintendoLayout = true), a, b),
                settings =
                    MirrorSettings(
                        controllerSlotIds = listOf(a.stableId!!, b.stableId!!, "", ""),
                        virtualMouse = true,
                    ),
                mirrorRunning = false,
                builtInPlays = true,
            )
        val request = (start as AutoMirrorDecision.Start).request
        assertEquals("", request.source)
        assertEquals(emptyList<String>(), request.hideNodes)
        assertEquals(listOf(a.path), request.pausedPlayerOne?.hideNodes)
        assertTrue(request.virtualMouse && request.nintendoLayout && !request.playerOne)
    }

    @Test
    fun `filling or leaving a seat restarts`() {
        assertTrue(decide(listOf(a, null, b), running(a, b)) is AutoMirrorDecision.Restart)
        assertTrue(decide(listOf(b, null), running(a, b)) is AutoMirrorDecision.Restart)
        assertTrue(decide(listOf(b, a, c), running(a, b)) is AutoMirrorDecision.Restart)
        assertTrue(decide(listOf(b, c), running(a, b)) is AutoMirrorDecision.Restart)
    }

    @Test
    fun `a paused Controller 1 given an empty seat restarts, since the daemon already holds it`() {
        val paused = running(a, b).let { it.withSeats(MirrorSeats(it.seats.pads, playerOnePaused = true)) }

        val decision = decide(listOf(null, b, a), paused, connected = listOf(a, b), builtInPlays = true)

        assertTrue(decision.toString(), decision is AutoMirrorDecision.Restart)
    }

    @Test
    fun `with no Controller 1 chosen, the one held stays however Android lists them`() {
        // Hiding a controller moves it down Android's list, and showing it moves it up again.
        val orders = listOf(listOf(a, b, c), listOf(c, b, a), listOf(b, a, c))
        val unassigned = running(a, b, c)
        for (order in orders) {
            assertEquals(AutoMirrorDecision.Running, decide(emptyList(), unassigned, connected = order))
            val paused = unassigned.withSeats(MirrorSeats(unassigned.seats.pads, playerOnePaused = true))
            assertEquals(
                AutoMirrorDecision.Running,
                decide(emptyList(), paused, connected = order, builtInPlays = true),
            )
        }
    }

    @Test
    fun `with only the other players chosen, the Controller 1 held stays`() {
        val runtime = running(a, b)
        for (order in listOf(listOf(a, b, c), listOf(c, b, a))) {
            assertEquals(AutoMirrorDecision.Running, decide(listOf(null, b), runtime, connected = order))
        }
    }

    @Test
    fun `a controller given another player's seat is not kept as Controller 1`() {
        val decision = decide(listOf(null, a), running(a, b), connected = listOf(a, b))

        assertTrue(decision.toString(), decision != AutoMirrorDecision.Running)
    }

    @Test
    fun `others trade seats while a connected Controller 1 is not held`() {
        // It joined while the Retroid's controls were playing, so the daemon never took it.
        val unheld = running(a, b, c).let { it.withSeats(MirrorSeats(it.startedExtraPads, playerOnePaused = true)) }

        val seats = arranged(decide(listOf(a, c, b), unheld, builtInPlays = true))

        assertEquals(mapOf(2 to c.path, 3 to b.path), seats.bySlot())
        assertTrue(seats.playerOnePaused)
    }

    @Test
    fun `an older daemon, another target or a node not yet hidden restarts`() {
        assertTrue(decide(listOf(b, a), running(a, b), current = false) is AutoMirrorDecision.Restart)
        assertTrue(decide(listOf(b, a), running(a, b).copy(targetGuid = "other")) is AutoMirrorDecision.Restart)
        val twinned = b.copy(hideNodePath = "/dev/input/event30")
        assertTrue(decide(listOf(b, a), running(a, b), connected = listOf(a, twinned)) is AutoMirrorDecision.Restart)
        // Another pad came back on b's node.
        val stranger = b.copy(stableId = "uniq/99")
        assertTrue(decide(listOf(stranger, a), running(a, b), listOf(a, stranger)) is AutoMirrorDecision.Restart)
    }

    @Test
    fun `a record is read in the seats the daemon reports`() {
        val recorded = running(a, b, c)
        val reported = DaemonSeats(listOf(b.path, a.path, null, null), playerOnePaused = false)

        val seated = recorded.reseated(reported)

        // Player 3's pad is not reported, which is not this record's to judge.
        assertEquals(mapOf(1 to b.path, 2 to a.path, 3 to c.path), seated.seats.bySlot())
        assertEquals(recorded, recorded.reseated(null))
        assertEquals(recorded, recorded.reseated(reported.copy(paths = listOf("/dev/input/event99", null, null, null))))
        assertEquals(recorded, seated.reseated(DaemonSeats(listOf(a.path, b.path, c.path, null), false)))
    }

    @Test
    fun `a paused Controller 1 the daemon lost is no longer in its seat`() {
        val paused = running(a, b).let { it.withSeats(MirrorSeats(it.seats.pads, playerOnePaused = true)) }
        assertEquals(a.path, paused.pausedPlayerOne?.source)
        assertEquals(null, paused.source)
        assertEquals(emptyList<String>(), paused.startedHideNodes)

        val lost = paused.reseated(DaemonSeats(listOf(null, b.path, null, null), playerOnePaused = true))

        assertEquals(null, lost.pausedPlayerOne)
        assertEquals(paused.startedExtraPads, lost.startedExtraPads)
    }
}
