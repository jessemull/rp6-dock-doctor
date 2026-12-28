package com.odininputmirror

import android.app.Notification
import com.odininputmirror.domain.model.DockController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class StatusNotificationTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun duringADockItsActionAsksTheServiceForTheOtherController() {
        val labels =
            mapOf(
                DockController.External to R.string.notif_action_switch_to_built_in,
                DockController.BuiltIn to R.string.notif_action_switch_to_external,
            )
        for ((playing, label) in labels) {
            val notification = statusNotification(context, "text", playing)

            val action = notification.actions.single()
            assertEquals(context.getString(label), action.title.toString())
            val pending = shadowOf(action.actionIntent)
            assertEquals(true, pending.isService)
            val intent = pending.savedIntent
            assertEquals(InputMirrorSupervisorService::class.java.name, intent.component?.className)
            assertEquals(InputMirrorSupervisorIntents.ACTION_SET_SESSION_CHOICE, intent.action)
            assertEquals(playing.other, InputMirrorSupervisorIntents.sessionChoiceOf(intent))
        }
    }

    @Test
    fun outsideADockThereIsNoSwitchAndItCannotBeSwipedAway() {
        val notification = statusNotification(context, "text", null)

        assertNull(notification.actions)
        assertEquals(Notification.FLAG_ONGOING_EVENT, notification.flags and Notification.FLAG_ONGOING_EVENT)
        assertEquals(
            MainActivity::class.java.name,
            shadowOf(notification.contentIntent).savedIntent.component?.className,
        )
    }
}
