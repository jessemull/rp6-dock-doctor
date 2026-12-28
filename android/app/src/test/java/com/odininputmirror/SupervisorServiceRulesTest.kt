package com.odininputmirror

import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.supervisor.SupervisorState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SupervisorServiceRulesTest {
    @Test
    fun aPendingPadModeOnlyWordsTheStateItBelongsTo() {
        val waiting = SupervisorState.WaitingForExternalController
        assertEquals(R.string.no_pad_while_docked, notificationTextFor(waiting, PadMode.Pending))
        assertEquals(
            R.string.notification_forwarding_error_open_the_app,
            notificationTextFor(SupervisorState.Error, PadMode.Pending),
        )
        assertEquals(
            R.string.notification_rp6_dock_doctor_is_off,
            notificationTextFor(SupervisorState.Disabled, PadMode.Pending),
        )
    }

    @Test
    fun aServiceThatStopsAnsweringIsAskedUntilItDoes() =
        runTest {
            var asked = 0
            val waits = mutableListOf<Long>()
            val available =
                awaitPrivilegedService(
                    status = {
                        if (++asked > 20) {
                            PrivilegedServiceStatus.Available
                        } else {
                            PrivilegedServiceStatus.Unresponsive
                        }
                    },
                    onWaiting = {},
                    pause = { waits += it },
                )
            assertEquals(PrivilegedServiceStatus.Available, available)
            assertEquals(21, asked)
            assertEquals(MAX_WAIT_MS, waits.last())
        }

    @Test
    fun aServiceNotYetRegisteredIsAskedAgainAndAMissingOneGivenUpOn() =
        runTest {
            var asked = 0
            val late =
                awaitPrivilegedService(
                    status = {
                        if (++asked > 1) PrivilegedServiceStatus.Available else PrivilegedServiceStatus.Absent
                    },
                    onWaiting = {},
                    pause = {},
                )
            assertEquals(PrivilegedServiceStatus.Available, late)

            asked = 0
            val missing =
                awaitPrivilegedService(
                    status = {
                        asked++
                        PrivilegedServiceStatus.Absent
                    },
                    onWaiting = {},
                    pause = {},
                )
            assertEquals(PrivilegedServiceStatus.Absent, missing)
            assertEquals(ABSENT_TRIES, asked)
        }

    @Test
    fun aServiceThatNeverAnswersIsGivenUpOn() =
        runTest {
            var waited = 0L
            val available =
                awaitPrivilegedService(
                    status = { PrivilegedServiceStatus.Unresponsive },
                    onWaiting = {},
                    pause = { waited += it },
                )
            assertEquals(PrivilegedServiceStatus.Unresponsive, available)
            assertTrue(waited in MAX_UNRESPONSIVE_MS..(MAX_UNRESPONSIVE_MS + MAX_WAIT_MS))
        }
}
