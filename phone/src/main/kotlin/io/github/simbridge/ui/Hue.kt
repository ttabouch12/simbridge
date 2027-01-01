package io.github.simbridge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** An icon colour and the soft disc behind it. */
data class Tone(val disc: Color, val icon: Color)

/**
 * The app's small dash of colour: a few fixed hues, always equally soft, moved a little towards the
 * phone's own colour so they belong to it. For icons and avatars only; red is not one of them.
 */
object Hues {
    const val BLUE = 255f; const val GREEN = 150f; const val VIOLET = 300f; const val AMBER = 70f; const val TEAL = 200f
    /** For people: the topics' colours and a pink. */
    val people = listOf(BLUE, GREEN, VIOLET, AMBER, TEAL, 340f)

    /** How far a hue may move towards the phone's own colour, in degrees. */
    private const val PULL = 15f

    fun tone(hue: Float, primary: Color, dark: Boolean): Tone {
        val h = harmonize(hue, primary)
        return if (dark) Tone(oklch(0.34f, 0.055f, h), oklch(0.85f, 0.085f, h)) else Tone(oklch(0.93f, 0.045f, h), oklch(0.47f, 0.105f, h))
    }

    fun harmonize(hue: Float, primary: Color): Float {
        val p = primary.convert(ColorSpaces.Oklab)
        if (hypot(p.green, p.blue) < 0.02f) return hue   // grey: no hue to follow
        val to = (atan2(p.blue, p.green) * 180 / PI).toFloat()
        val diff = ((to - hue) % 360 + 540) % 360 - 180
        return hue + minOf(abs(diff) / 2, PULL) * if (diff < 0) -1 else 1
    }

    private fun oklch(l: Float, c: Float, hue: Float): Color {
        val r = hue * PI / 180
        return Color(l, (c * cos(r)).toFloat(), (c * sin(r)).toFloat(), 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
    }
}

@Composable
fun tone(hue: Float): Tone {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.isDark()
    return remember(hue, scheme.primary, dark) { Hues.tone(hue, scheme.primary, dark) }
}

/** The same person always has the same colour. */
@Composable
fun personTone(name: String): Tone = tone(Hues.people[Math.floorMod(name.hashCode(), Hues.people.size)])
