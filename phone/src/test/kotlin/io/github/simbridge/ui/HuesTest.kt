package io.github.simbridge.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class HuesTest {
    /** Colours a phone can have: every hue, strong and pale, and grey. */
    private val primaries = (0 until 360 step 15).flatMap { h -> listOf(Color.hsv(h.toFloat(), 1f, 0.7f), Color.hsv(h.toFloat(), 0.4f, 0.9f)) } + Color.Gray

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test fun iconsAndLettersCanBeReadOnTheirDisc() {
        for (dark in listOf(false, true)) for (p in primaries) for (h in Hues.people) {
            val t = Hues.tone(h, p, dark)
            assertTrue("hue $h on $p dark=$dark: ${contrast(t.icon, t.disc)}", contrast(t.icon, t.disc) >= 4.5f)
        }
    }

    @Test fun aHueMovesALittleAndNeverPastTheOther() {
        for (p in primaries) for (h in Hues.people) {
            val moved = ((Hues.harmonize(h, p) - h) % 360 + 540) % 360 - 180
            assertTrue("$h moved by $moved", abs(moved) <= 15.01f)
        }
        assertEquals(Hues.BLUE, Hues.harmonize(Hues.BLUE, Color.Gray), 0f)
    }
}
