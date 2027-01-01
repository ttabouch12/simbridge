package io.github.sparkcyf.voicesipagent.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServiceWatchTest {
    private val min = 60_000L

    @Test fun alertsOnceAfterTenMinutesAndTellsWhenItIsBack() {
        val w = ServiceWatch()
        for (m in 0L..9) assertNull(w.sample(1, true, m * min))
        assertEquals(ServiceWatch.Event.LOST, w.sample(1, true, 10 * min))
        assertNull(w.sample(1, true, 30 * min))
        assertEquals(ServiceWatch.Event.BACK, w.sample(1, false, 31 * min))
        assertNull(w.sample(1, false, 32 * min))
    }

    @Test fun shortGapsAndAirplaneModeStayQuiet() {
        val w = ServiceWatch()
        assertNull(w.sample(1, true, 0)); assertNull(w.sample(1, false, 9 * min))
        assertNull(w.sample(1, true, 10 * min)); assertNull(w.sample(1, null, 19 * min))
        assertNull(w.sample(1, true, 20 * min)); assertNull(w.sample(1, true, 29 * min))
    }

    @Test fun poorCoverageDoesNotRepeatTheAlertAndSimsAreSeparate() {
        val w = ServiceWatch()
        w.sample(1, true, 0); assertEquals(ServiceWatch.Event.LOST, w.sample(1, true, 10 * min))
        w.sample(1, false, 11 * min)
        w.sample(1, true, 12 * min); assertNull(w.sample(1, true, 60 * min))
        assertEquals(ServiceWatch.Event.LOST, w.sample(1, true, 371 * min))
        w.sample(2, true, 0); assertEquals(ServiceWatch.Event.LOST, w.sample(2, true, 10 * min))
    }
}
