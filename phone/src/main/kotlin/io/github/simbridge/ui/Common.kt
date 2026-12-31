package io.github.simbridge.ui

import androidx.compose.material.icons.filled.PhoneAndroid
import android.net.Uri
import android.os.Build
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Router
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.simbridge.DisplayMode
import io.github.simbridge.LinkApp
import io.github.simbridge.Notifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun LinkTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val displayMode = LinkApp.core(ctx).prefs.displayMode
    val useDark = when (displayMode) {
        DisplayMode.SYSTEM -> isSystemInDarkTheme()
        DisplayMode.LIGHT -> false
        DisplayMode.DARK, DisplayMode.AMOLED_BLACK -> true
    }
    val base = when {
        Build.VERSION.SDK_INT >= 31 && useDark -> dynamicDarkColorScheme(ctx)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(ctx)
        useDark -> darkColorScheme()
        else -> lightColorScheme(primary = Color(0xFF1A73E8))
    }
    // AMOLED: every background and container is true #000000 so OLED pixels switch off; cards stay readable with a faint lift.
    val scheme = if (displayMode == DisplayMode.AMOLED_BLACK) base.copy(
        background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
        surfaceContainerLowest = Color.Black, surfaceContainerLow = Color.Black, surfaceContainer = Color.Black,
        surfaceContainerHigh = Color(0xFF0C0C0C), surfaceContainerHighest = Color(0xFF151515),
        surfaceVariant = Color(0xFF151515), surfaceBright = Color(0xFF151515),
    ) else base
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Contact photo, or a coloured circle with the first letter, like Google Messages. */
@Composable
fun Avatar(name: String, photo: Uri?, size: Dp = 48.dp, gateway: Boolean = false) {
    val ctx = LocalContext.current
    val bmp: ImageBitmap? by produceState<ImageBitmap?>(null, photo) {
        value = photo?.let { withContext(Dispatchers.IO) { LinkApp.core(ctx).contacts.photo(it)?.asImageBitmap() } }
    }
    val b = bmp
    if (b != null) {
        Image(b, null, Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
        return
    }
    val t = if (gateway) tone(Hues.BLUE) else personTone(name)
    Box(Modifier.size(size).clip(CircleShape).background(t.disc), contentAlignment = Alignment.Center) {
        val letter = name.firstOrNull { it.isLetter() }?.uppercaseChar()
        when {
            gateway -> Icon(Icons.Filled.PhoneAndroid, null, tint = t.icon, modifier = Modifier.size(size * 0.5f))
            // The letter keeps its size: with large system text it would not fit the circle.
            letter != null -> Text(letter.toString(), color = t.icon, fontWeight = FontWeight.Medium,
                fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (size * 0.42f).toSp() })
            else -> Icon(Icons.Filled.Person, null, tint = t.icon, modifier = Modifier.size(size * 0.55f))
        }
    }
}

/** A phone number reads from left to right also in Arabic and Persian; names stay as they are. */
fun numberText(s: String): String = if (s.any { it.isLetter() }) s else "\u2066$s\u2069"

/** Runs [content] from left to right with text of at most 130 %: a keypad is the same in every language and has a fixed size. */
@Composable
fun KeypadLayout(content: @Composable () -> Unit) {
    val now = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr,
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(now.density, minOf(now.fontScale, 1.3f)), content = content)
}

fun shortTime(t: Long): String {
    val now = System.currentTimeMillis()
    return when {
        DateUtils.isToday(t) -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))
        now - t < 6 * DateUtils.DAY_IN_MILLIS -> SimpleDateFormat("EEE", Locale.getDefault()).format(Date(t))
        sameYear(t, now) -> SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(t))
        else -> SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(t))
    }
}

fun dayHeader(t: Long): String = when {
    DateUtils.isToday(t) || DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS) ->
        DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString()
    sameYear(t, System.currentTimeMillis()) -> SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date(t))
    else -> SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(Date(t))
}

fun clockTime(t: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))

fun sameDay(a: Long, b: Long): Boolean {
    val ca = Calendar.getInstance().apply { timeInMillis = a }
    val cb = Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
}

private fun sameYear(a: Long, b: Long): Boolean =
    Calendar.getInstance().apply { timeInMillis = a }.get(Calendar.YEAR) ==
        Calendar.getInstance().apply { timeInMillis = b }.get(Calendar.YEAR)

fun isGateway(address: String) = address == io.github.simbridge.GATEWAY_CONVERSATION
