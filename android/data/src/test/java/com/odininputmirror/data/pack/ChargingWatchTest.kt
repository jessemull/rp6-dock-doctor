package com.odininputmirror.data.pack

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ChargingWatchTest {
    private var nowMs = 0L
    private val watch = ChargingWatch { nowMs }

    @Before
    fun begin() = watch.begin(mapOf("fan" to "4"), mapOf("fan" to "6"), isCharging = false)

    private fun chargingSetsTheFan() {
        watch.onCharging(true)
        watch.onValue("fan", "4")
    }

    @Test
    fun whatChargingReplacedIsTheHandheldsOwn() {
        chargingSetsTheFan()

        assertEquals("6", watch.ownValue("fan", "4"))
        assertEquals(1, watch.rewriteCount)
    }

    @Test
    fun aLaterChangeWhileChargingIsTheUsers() {
        watch.onCharging(true)
        nowMs = 10_000
        watch.onValue("fan", "4")

        assertEquals("4", watch.ownValue("fan", "4"))
        assertEquals(0, watch.rewriteCount)
    }

    @Test
    fun aModeTheUserPicksAfterwardsIsTheirOwn() {
        chargingSetsTheFan()
        watch.onValue("fan", "1")
        nowMs = 10_000
        watch.onValue("fan", "4")

        assertEquals("4", watch.ownValue("fan", "4"))
    }

    @Test
    fun chargingAgainCountsAgain() {
        chargingSetsTheFan()
        watch.onCharging(false)
        watch.onValue("fan", "5")
        nowMs = 10_000
        chargingSetsTheFan()

        assertEquals(2, watch.rewriteCount)
        assertEquals("5", watch.ownValue("fan", "4"))
    }

    @Test
    fun anAppStartedWhileChargingTakesWhatItFinds() {
        val late = ChargingWatch { nowMs }
        late.begin(mapOf("fan" to "4"), mapOf("fan" to "4"), isCharging = true)
        late.onCharging(true)

        assertEquals("4", late.ownValue("fan", "4"))
    }
}
