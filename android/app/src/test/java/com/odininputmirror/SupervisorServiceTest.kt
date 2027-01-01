package com.odininputmirror

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import com.odininputmirror.domain.model.DockController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.shadows.ShadowToast
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The service as Android runs it, over the app's real graph. Only the firmware's PServerBinder is
 * stood in for; every command it is sent succeeds and prints nothing.
 */
@RunWith(RobolectricTestRunner::class)
class SupervisorServiceTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val controller = Robolectric.buildService(InputMirrorSupervisorService::class.java)
    private val pserver = FakePServer()
    private var created = false
    private var destroyed = false
    private val originalLookup = pserverField("lookup").get(sharedPServer())

    @Before
    fun publishTheService() {
        forgetPublishedState()
        val lookup: () -> IBinder? = { pserver }
        pointPServerAt(lookup)
    }

    @After
    fun stop() {
        pserver.release.countDown()
        try {
            if (created) {
                destroy()
                // A tick on the background thread outlives destroy(), and would write over the reset.
                val job = serviceJob()
                await { job.isCompleted }
            }
        } finally {
            pointPServerAt(originalLookup)
            forgetPublishedState()
        }
    }

    @Test
    fun startingUndockedSaysItIsWaitingForADisplayAndAsksToBeRestarted() {
        notifications.notify(SERVICE_SILENT, noticeNotification(context, "old", "old"))

        val result = start()

        assertEquals(Service.START_STICKY, result)
        // The service answered this time, so the word left about its silence goes.
        await { shadowOf(notifications).getNotification(SERVICE_SILENT) == null }
        awaitFirstTick()
        assertEquals(text(R.string.notification_waiting_for_external_display), ongoing()?.body())
        assertNull(MirrorStateStore.problem.value)
        assertNull(controller.get().onBind(Intent()))
    }

    @Test
    fun aStartWhileSupervisingActsOnAChangedSettingAtOnce() {
        start()
        awaitFirstTick()
        context.appGraph.settingsRepository.setMasterEnabled(false)

        start()

        // Well inside the eight seconds an idle supervisor sleeps.
        awaitText(R.string.notification_rp6_dock_doctor_is_off)
    }

    @Test
    fun aDisplayPluggedInIsActedOnWithoutWaitingForTheNextPoll() {
        start()
        awaitFirstTick()

        dock()

        awaitText(R.string.no_pad_while_docked)
    }

    @Test
    fun dockingWithNoControllerSaysSoAndOffersTheHandhelds() {
        dock()

        start()

        awaitText(R.string.no_pad_while_docked)
        await { ShadowToast.getTextOfLatestToast() == text(R.string.no_pad_while_docked) }
        await { actionTitle() == text(R.string.notif_action_switch_to_built_in) }
    }

    @Test
    fun theNotificationsSwitchChangesWhatPlaysThisDockOnly() {
        dock()
        start()
        await { actionTitle() == text(R.string.notif_action_switch_to_built_in) }
        val saved =
            context.appGraph.settingsRepository
                .getSettings()
                .dockController

        start(shadowOf(ongoing()!!.actions.single().actionIntent).savedIntent)

        await { actionTitle() == text(R.string.notif_action_switch_to_external) }
        awaitText(R.string.mode_handheld)
        assertEquals(DockController.BuiltIn, context.appGraph.sessionChoices.choice)
        assertEquals(
            saved,
            context.appGraph.settingsRepository
                .getSettings()
                .dockController,
        )
    }

    @Test
    fun aSwitchAskedForOutsideADockIsIgnored() {
        start()
        awaitFirstTick()

        start(InputMirrorSupervisorIntents.sessionChoiceIntent(context, DockController.BuiltIn))
        dock()

        await { actionTitle() == text(R.string.notif_action_switch_to_built_in) }
        assertNull(context.appGraph.sessionChoices.choice)
    }

    @Test
    fun settingsFromANewerVersionAreAProblemUntilTheServiceGoes() {
        stampSettingsAsNewer()

        start()

        awaitText(R.string.notification_forwarding_is_off_settings_are)
        assertEquals(R.string.notification_forwarding_is_off_settings_are, MirrorStateStore.problem.value)

        destroy()

        assertNull(MirrorStateStore.problem.value)
    }

    @Test
    fun aTickStillRunningAsTheServiceGoesPostsNothing() {
        stampSettingsAsNewer()
        pserver.holdCommands = true
        // Docked, a tick asks the firmware for the controllers.
        dock()
        start()
        assertTrue(pserver.held.await(WAIT_S, TimeUnit.SECONDS))

        destroy()
        notifications.cancelAll()
        pserver.release.countDown()

        // The tick goes on to publish what it saw, after which it reports its state.
        await { MirrorStateStore.snapshot.value != null }
        val job = serviceJob()
        await { job.isCompleted }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, shadowOf(notifications).size())
        assertNull(MirrorStateStore.problem.value)
    }

    @Test
    fun aStalledTickIsReportedAndTheNoticeGoesWhenTicksResume() {
        context.appGraph.settingsRepository.setMasterEnabled(false)
        start()
        // Posted as the tick's last step, so nothing of it is left to write over the report.
        awaitText(R.string.notification_rp6_dock_doctor_is_off)

        controller.get().onStalled(STALL_SECONDS)

        val stuck = shadowOf(notifications).getNotification(STALL)
        assertEquals(text(R.string.notification_rp6_dock_doctor_is_stuck), stuck.title())
        assertEquals(text(R.string.notification_forwarding_error_open_the_app), ongoing()?.body())
        assertEquals(R.string.notification_forwarding_error_open_the_app, MirrorStateStore.problem.value)

        controller.get().onStallEnded()

        assertNull(shadowOf(notifications).getNotification(STALL))
    }

    @Test
    fun aServiceThatDoesNotAnswerIsWaitedForRatherThanGivenUpOn() {
        pserver.failWith = { DeadObjectException() }

        start()

        awaitText(R.string.notification_waiting_for_system_service)
        assertTrue(!shadowOf(controller.get()).isStoppedBySelf)
    }

    @Test
    fun aServiceThatRefusesTheAppStopsSupervisingWithNoNoticeLeft() {
        pserver.failWith = { SecurityException("refused") }

        start()

        await { shadowOf(controller.get()).isStoppedBySelf }
        assertNull(shadowOf(notifications).getNotification(SERVICE_SILENT))
    }

    private fun start(intent: Intent = Intent(context, InputMirrorSupervisorService::class.java)): Int {
        if (!created) {
            controller.create()
            created = true
        }
        return controller.get().onStartCommand(intent, 0, 1)
    }

    private fun destroy() {
        if (destroyed) return
        destroyed = true
        controller.destroy()
    }

    private fun dock() {
        ShadowDisplayManager.addDisplay("w1920dp-h1080dp")
    }

    private fun stampSettingsAsNewer() {
        context
            .getSharedPreferences("input_mirror", Context.MODE_PRIVATE)
            .edit()
            .putInt("schema_version", Int.MAX_VALUE)
            .commit()
    }

    private fun step() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS))
        Thread.sleep(STEP_MS)
    }

    // The supervisor ticks on a real background thread and posts back to the main looper.
    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_S)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out; notification says: ${ongoing()?.body()}" }
            step()
        }
    }

    private fun awaitFirstTick() = await { MirrorStateStore.snapshot.value != null }

    private fun awaitText(id: Int) = await { ongoing()?.body() == text(id) }

    private fun text(id: Int) = context.getString(id)

    private fun ongoing(): Notification? = shadowOf(notifications).getNotification(ONGOING)

    private fun actionTitle() = ongoing()?.actions?.singleOrNull()?.title

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)

    private fun Notification.body() = extras.getCharSequence(Notification.EXTRA_TEXT)

    private fun serviceJob(): Job {
        val field = InputMirrorSupervisorService::class.java.getDeclaredField("scope").apply { isAccessible = true }
        return checkNotNull((field.get(controller.get()) as CoroutineScope).coroutineContext[Job])
    }

    // One per process: it looks the service up through a function and caches what it last found.
    private fun sharedPServer(): Any {
        val companion = Class.forName(PSERVER).getDeclaredField("Companion").get(null)
        return companion.javaClass.getMethod("getShared").invoke(companion)!!
    }

    private fun pserverField(name: String) = Class.forName(PSERVER).getDeclaredField(name).apply { isAccessible = true }

    private fun pointPServerAt(lookup: Any?) {
        val shared = sharedPServer()
        mapOf("lookup" to lookup, "cachedBinder" to null, "respondsToTransactions" to null, "accessDenied" to false)
            .forEach { (name, value) -> pserverField(name).set(shared, value) }
    }

    // Not a Binder subclass: Binder.transact would swallow a refusal instead of throwing it to the caller.
    private class FakePServer : IBinder by Binder() {
        @Volatile
        var failWith: (() -> Exception)? = null

        /** Keep the first command of a tick inside the binder call until [release]. */
        @Volatile
        var holdCommands = false
        val held = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun transact(
            code: Int,
            data: Parcel,
            reply: Parcel?,
            flags: Int,
        ): Boolean {
            data.setDataPosition(0)
            val command = data.createStringArray()?.firstOrNull().orEmpty()
            failWith?.let { throw it() }
            // Neither the availability probe nor the startup sweep belongs to a tick.
            if (holdCommands && command != "true" && "rm -f" !in command) {
                held.countDown()
                release.await(WAIT_S, TimeUnit.SECONDS)
            }
            reply?.writeByteArray(ByteArray(0))
            reply?.setDataPosition(0)
            return true
        }
    }

    private companion object {
        const val PSERVER = "com.odininputmirror.data.PServerExec"
        const val ONGOING = 1001
        const val STALL = 1004
        const val SERVICE_SILENT = 1005
        const val STALL_SECONDS = 130L
        const val STEP_MS = 10L
        const val WAIT_S = 5L
    }
}
