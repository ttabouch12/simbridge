package io.github.sparkcyf.voicesipagent.app

import io.github.sparkcyf.voicesipagent.app.HotspotMeet.Do
import org.junit.Assert.assertEquals
import org.junit.Test

class HotspotMeetTest {
    private val m = HotspotMeet(settleMs = 180_000, backMs = 150_000)
    private fun min(n: Int) = 1_000_000L + n * 60_000L

    /** Three minutes on the home Wi-Fi with only the main phone on the hotspot. */
    private fun untilOff() {
        for (i in 0..2) assertEquals(Do.NOTHING, m.tick(min(i), true, "Home", true, true))
        assertEquals(Do.OFF, m.tick(min(3), true, "Home", true, true))
    }

    @Test fun `the main phone follows to the Wi-Fi`() {
        untilOff()
        assertEquals(Do.NOTHING, m.tick(min(4), false, "Home", false, true))
        assertEquals(Do.NOTHING, m.tick(min(10), false, "Home", false, false))
    }

    @Test fun `a main phone that doesn't know the Wi-Fi gets the hotspot back, once`() {
        untilOff()
        assertEquals(Do.NOTHING, m.tick(min(5), false, "Home", false, false))
        assertEquals(Do.ON, m.tick(min(6), false, "Home", false, false))
        for (i in 7..30) assertEquals(Do.NOTHING, m.tick(min(i), true, "Home", true, true))
        // Another Wi-Fi is a new chance.
        for (i in 31..33) assertEquals(Do.NOTHING, m.tick(min(i), true, "Work", true, true))
        assertEquals(Do.OFF, m.tick(min(34), true, "Work", true, true))
    }

    @Test fun `others on the hotspot keep it on`() {
        for (i in 0..20) assertEquals(Do.NOTHING, m.tick(min(i), true, "Home", false, true))
    }

    @Test fun `no Wi-Fi keeps it on`() {
        for (i in 0..20) assertEquals(Do.NOTHING, m.tick(min(i), true, "", true, true))
    }

    @Test fun `Wi-Fi lost during the try is left to the usual automation`() {
        untilOff()
        assertEquals(Do.NOTHING, m.tick(min(10), false, "", false, false))
    }
}
