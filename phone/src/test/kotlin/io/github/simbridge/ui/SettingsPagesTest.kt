package io.github.simbridge.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPagesTest {
    @Test fun searchNeedsEveryWordSomewhere() {
        assertTrue(SettingsSearch.matches("pi-hole", "Ad blocking on the hotspot  Pi-hole DNS"))
        assertTrue(SettingsSearch.matches("  quiet HOURS ", "Quiet hours Notifications VIP"))
        assertTrue(SettingsSearch.matches("lock pin", "App lock  PIN fingerprint"))
        assertFalse(SettingsSearch.matches("lock sim", "App lock PIN"))
        assertFalse(SettingsSearch.matches("   ", "anything"))
    }

    @Test fun everyPageLeadsBackToATab() {
        for (s in 0..Sections.WIPE) {
            var at: Int? = s
            var steps = 0
            while (at != null) { at = Sections.parent(at); assertTrue("section $s", ++steps < 5) }
        }
        for (t in Tool.entries) assertTrue(t.name, generateSequence(t) { it.parent }.take(5).count() < 5)
    }

    /** Other pages, notifications and older links use these numbers. */
    @Test fun oldSectionNumbersStay() {
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7, 8), listOf(Sections.CONNECTION, Sections.CALLS, Sections.MESSAGES, Sections.APP, Sections.ABOUT,
            Sections.TRANSLATE, Sections.BACKUP, Sections.UPDATES, Sections.PRIVACY))
        assertEquals(Sections.title(Sections.APP), Sections.title(Sections.BACKUP))   // backup is on that page now
        assertNotNull(Sections.parent(Sections.QUIET))
    }
}
