package io.github.sparkcyf.voicesipagent.app.ui

// Same look as the main phone app (phone/.../ui/Design.kt), only the parts this app needs. See docs/DESIGN.md.

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.sparkcyf.voicesipagent.app.R
import kotlin.math.abs
import kotlin.math.min

/*
 * SimBridge design language (see docs/DESIGN.md):
 * - Material 3 with the phone's own colours (Material You).
 * - One row pattern and one flat card. Rows of one topic sit together in one rounded container.
 * - A dash of colour on the row icons, one hue per group. Red only when the user must act, and the
 *   text always says it too.
 * - Spacing: 16 dp page margins, 12 dp between groups. Touch targets are 48 dp or more.
 */
object Space {
    val page = 16.dp
    val item = 12.dp
}

/** Green for a finished step. */
object Status {
    @Composable fun ok(): Color = if (MaterialTheme.colorScheme.isDark()) Color(0xFF81C995) else Color(0xFF1E8E3E)
}

private fun ColorScheme.isDark() = (surface.red + surface.green + surface.blue) / 3 < 0.5f

/** The colour of a group of rows: a hue pulled towards the wallpaper's colour, so it fits every scheme. */
enum class Tint(private val hue: Float) {
    Blue(215f), Teal(178f), Green(135f), Violet(268f), Plain(-1f), Red(-1f);

    /** Background and icon colour. */
    @Composable
    fun colors(): Pair<Color, Color> {
        val s = MaterialTheme.colorScheme
        if (this == Red) return s.errorContainer to s.onErrorContainer
        if (this == Plain) return s.surfaceContainerHighest to s.onSurfaceVariant
        val dark = s.isDark()
        return remember(this, s.primary, dark) {
            val h = harmonise(hue, hueOf(s.primary))
            if (dark) Color.hsl(h, 0.30f, 0.24f) to Color.hsl(h, 0.55f, 0.80f) else Color.hsl(h, 0.55f, 0.89f) to Color.hsl(h, 0.55f, 0.29f)
        }
    }
}

/** Hue of a colour in degrees, or null when it is (nearly) grey. */
internal fun hueOf(c: Color): Float? {
    val max = maxOf(c.red, c.green, c.blue); val d = max - minOf(c.red, c.green, c.blue)
    if (d < 0.06f) return null
    val h = when (max) {
        c.red -> (c.green - c.blue) / d
        c.green -> (c.blue - c.red) / d + 2
        else -> (c.red - c.green) / d + 4
    } * 60
    return (h + 360) % 360
}

/** Material's rule: turn a colour half the way towards the main one, 15 degrees at most. */
internal fun harmonise(hue: Float, to: Float?): Float {
    if (to == null) return hue
    val d = (to - hue + 540) % 360 - 180
    return (hue + min(abs(d) / 2, 15f) * (if (d < 0) -1 else 1) + 360) % 360
}

/** A page: title, back arrow, optional actions, scrolling content with page margins. The title wraps at large text sizes. */
@Composable
fun PageScaffold(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            onBack?.let { IconButton(it) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } }
            Text(title, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).padding(horizontal = if (onBack == null) 12.dp else 4.dp, vertical = 8.dp).semantics { heading() })
            actions()
        }
        Column(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = Space.page).navigationBarsPadding().padding(bottom = Space.page),
            verticalArrangement = Arrangement.spacedBy(Space.item), content = content)
    }
}

/** Label above a group of rows. */
@Composable
fun GroupLabel(text: String) = Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 4.dp, top = 8.dp).semantics { heading() })

/** Rows of one topic in a rounded container: big corners at the ends of the group, small between. */
@Composable
fun Group(label: String? = null, rows: List<@Composable () -> Unit>) {
    if (rows.isEmpty()) return
    if (label != null) GroupLabel(label)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEachIndexed { i, row ->
            val top = if (i == 0) 20.dp else 4.dp
            val bottom = if (i == rows.lastIndex) 20.dp else 4.dp
            Surface(shape = RoundedCornerShape(top, top, bottom, bottom), color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()) { row() }
        }
    }
}

/** Shrinks a little while pressed and springs back. */
@Composable
private fun Modifier.pressScale(src: MutableInteractionSource): Modifier {
    val pressed by src.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.98f else 1f,
        androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 800f), label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Icon on a soft patch of its group's colour. */
@Composable
fun TintedIcon(icon: ImageVector, tint: Tint, enabled: Boolean = true) {
    val (bg, fg) = tint.colors()
    val alpha = if (enabled) 1f else 0.45f
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(bg.copy(alpha = alpha)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = fg.copy(alpha = alpha), modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun RowBody(modifier: Modifier, icon: ImageVector?, title: String, summary: String?, tint: Tint, enabled: Boolean, end: @Composable () -> Unit) {
    val alpha = if (enabled) 1f else 0.45f
    Row(modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            TintedIcon(icon, tint, enabled)
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
            if (!summary.isNullOrBlank()) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
        }
        end()
    }
}

/** One row: icon, title, a short line with the current value, then an arrow when it opens something. */
@Composable
fun GroupRow(icon: ImageVector?, title: String, summary: String? = null, tint: Tint = Tint.Plain, enabled: Boolean = true,
    onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    val src = remember { MutableInteractionSource() }
    RowBody(if (onClick == null) Modifier.semantics(mergeDescendants = trailing == null) {}
        else Modifier.pressScale(src).clickable(src, ripple(), enabled, role = Role.Button, onClick = onClick), icon, title, summary, tint, enabled) {
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
        else if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The same row with a switch; the whole row can be tapped. */
@Composable
fun SwitchRow(icon: ImageVector?, title: String, summary: String?, on: Boolean, tint: Tint = Tint.Plain, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
    RowBody(Modifier.toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange), icon, title, summary, tint, enabled) {
        Spacer(Modifier.width(12.dp))
        Switch(on, null, enabled = enabled)
    }

/** A choice with many or long options: one row each, the chosen one marked. */
@Composable
fun <T> ChoiceRows(options: List<T>, selected: T, name: (T) -> String, enabled: (T) -> Boolean = { true }, onSelect: (T) -> Unit) =
    Column(Modifier.selectableGroup()) {
        Group(rows = options.map { o ->
            {
                RowBody(Modifier.selectable(o == selected, enabled = enabled(o), role = Role.RadioButton) { onSelect(o) }, null, name(o), null, Tint.Plain, enabled(o)) {
                    RadioButton(o == selected, null, enabled = enabled(o))
                }
            }
        })
    }

/** The one card of the app, for forms and other content that is not a row. */
@Composable
fun Panel(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(16.dp), content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(padding), content = content)
    }
}

/** What a button says and does. */
class Fix(val label: String, val run: () -> Unit)

/** The first button does it, the others are quieter. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FixButtons(fixes: List<Fix>, bad: Boolean) {
    if (fixes.isEmpty()) return
    val s = MaterialTheme.colorScheme
    FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        fixes.forEachIndexed { i, f ->
            if (i == 0) Button(f.run, Modifier.heightIn(min = 48.dp),
                colors = if (bad) ButtonDefaults.buttonColors(s.error, s.onError) else ButtonDefaults.buttonColors()) { Text(f.label) }
            else TextButton(f.run, Modifier.heightIn(min = 48.dp),
                colors = if (bad) ButtonDefaults.textButtonColors(contentColor = s.onErrorContainer) else ButtonDefaults.textButtonColors()) { Text(f.label) }
        }
    }
}

/** The main switch with one sentence about what is true now. Red, with the fix, when it doesn't work. */
@Composable
fun StatusCard(title: String, text: String, on: Boolean, bad: Boolean, fixes: List<Fix>, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val s = MaterialTheme.colorScheme
    val bg by androidx.compose.animation.animateColorAsState(if (bad) s.errorContainer else s.surfaceContainer, label = "card")
    Surface(shape = RoundedCornerShape(20.dp), color = bg, contentColor = if (bad) s.onErrorContainer else s.onSurface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = if (fixes.isEmpty()) 0.dp else 12.dp)) {
            Row(Modifier.fillMaxWidth().toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
                .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = if (fixes.isEmpty()) 20.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (bad) { Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(28.dp)); Spacer(Modifier.width(8.dp)) }
                        Text(title, style = MaterialTheme.typography.headlineSmall)
                    }
                    Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge, color = if (bad) s.onErrorContainer else s.onSurfaceVariant)
                }
                Spacer(Modifier.width(16.dp))
                Switch(on, null, enabled = enabled, colors = if (bad) SwitchDefaults.colors(checkedTrackColor = s.onErrorContainer, checkedThumbColor = s.errorContainer)
                    else SwitchDefaults.colors())
            }
            if (fixes.isNotEmpty()) Column(Modifier.padding(horizontal = 20.dp)) { FixButtons(fixes, bad) }
        }
    }
}

/** Something the user should do or know: one sentence, and the button that does it. */
@Composable
fun Notice(icon: ImageVector, title: String, text: String? = null, bad: Boolean = false, tint: Tint = Tint.Plain, fixes: List<Fix> = emptyList()) {
    val s = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(20.dp), color = if (bad) s.errorContainer else s.surfaceContainer,
        contentColor = if (bad) s.onErrorContainer else s.onSurface, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp)) {
            if (bad) Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Icon(icon, null) } else TintedIcon(icon, tint)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f).heightIn(min = 40.dp), verticalArrangement = Arrangement.Center) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (!text.isNullOrBlank()) Text(text, style = MaterialTheme.typography.bodyMedium, color = if (bad) LocalContentColor.current else s.onSurfaceVariant)
                FixButtons(fixes, bad)
            }
        }
    }
}

/** A switch with its text inside a [Panel]; the whole line can be tapped. */
@Composable
fun SwitchLine(title: String, value: Boolean, summary: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .toggleable(value, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 48.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.5f))
            if (!summary.isNullOrBlank()) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(value, null, enabled = enabled)
    }
}

/** Small text under a group. */
@Composable
fun Hint(text: String) = Text(text, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** One step of a setup guide. [content] (buttons, codes) shows only while it is the current step. */
class GuideStep(val title: String, val text: String, val done: Boolean, val content: @Composable ColumnScope.() -> Unit)

/** A setup guide: finished steps are ticked, the first open one is unfolded, later ones wait below it. */
@Composable
fun GuideSteps(steps: List<GuideStep>) {
    val current = steps.indexOfFirst { !it.done }
    val view = remember { BringIntoViewRequester() }
    // The next step's buttons can be below the screen edge: scroll to them once it has unfolded.
    LaunchedEffect(current) { kotlinx.coroutines.delay(300); view.bringIntoView() }
    LinearProgressIndicator({ steps.count { it.done } / steps.size.toFloat() }, Modifier.fillMaxWidth())
    Group(null, steps.mapIndexed { i, s ->
        {
            Row((if (i == current) Modifier.bringIntoViewRequester(view) else Modifier).padding(16.dp)) {
                if (s.done) Icon(Icons.Rounded.CheckCircle, stringResource(R.string.done), Modifier.size(28.dp), tint = Status.ok())
                else Box(Modifier.size(28.dp).background(if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Text("${i + 1}", style = MaterialTheme.typography.labelLarge,
                        color = if (i == current) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(s.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 2.dp),
                        color = if (i == current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (i == current) {
                        Text(s.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        s.content(this)
                    }
                }
            }
        }
    })
}
