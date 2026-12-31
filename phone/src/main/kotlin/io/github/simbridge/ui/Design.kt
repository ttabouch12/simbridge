package io.github.simbridge.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.collapse
import kotlinx.coroutines.delay
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.simbridge.R

/*
 * SimBridge design language (see docs/DESIGN.md):
 * - Material 3 with the phone's own colours (Material You); strong colours only for what is selected,
 *   switched on, or the main button. Red only when the user must act.
 * - Four places at the bottom: Messages, Calls, SIM phone, Settings. Everything else is a page
 *   opened from a row, with a back arrow that returns to where you came from.
 * - Every list is a Group of rows: icon, title, one short line with the current value, then a switch
 *   or an arrow. Rare things are on a page behind one "Advanced" row.
 * - Spacing: 16 dp page margins, 8 dp inside groups, 24 dp between groups.
 */

object Space {
    val page = 16.dp
    val group = 24.dp
    val item = 8.dp
}

/** Meaning colours that work in light and dark mode. */
object Status {
    @Composable fun ok(): Color = if (MaterialTheme.colorScheme.isDark()) Color(0xFF81C995) else Color(0xFF1E8E3E)
    @Composable fun warn(): Color = if (MaterialTheme.colorScheme.isDark()) Color(0xFFFDD663) else Color(0xFFB06000)
    @Composable fun bad(): Color = MaterialTheme.colorScheme.error
}

internal fun androidx.compose.material3.ColorScheme.isDark() = (surface.red + surface.green + surface.blue) / 3 < 0.5f

/** Counts up every [ms] while the app is in front, and at once when it comes back. For states Android doesn't report. */
@Composable
fun rememberTick(ms: Long): Int {
    var t by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, ms) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { t++; delay(ms) } } }
    return t
}

/** A page: title, back arrow, optional actions, scrolling content with page margins. [onRefresh]: pull down to run it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageScaffold(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    scroll: Boolean = true,
    onRefresh: (suspend () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { onBack?.let { IconButton(it) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } } },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { pad ->
        val page = @Composable { m: Modifier ->
            Column(
                m.fillMaxSize().let { if (scroll) it.verticalScroll(rememberScrollState()) else it }
                    .padding(horizontal = Space.page).padding(bottom = Space.page),
                verticalArrangement = Arrangement.spacedBy(Space.item),
                content = content,
            )
        }
        if (onRefresh == null) page(Modifier.padding(pad))
        else {
            var pulled by remember { mutableStateOf(false) }
            LaunchedEffect(pulled) { if (pulled) { onRefresh(); pulled = false } }
            PullToRefreshBox(pulled, { pulled = true }, Modifier.fillMaxSize().padding(pad)) { page(Modifier) }
        }
    }
}

/** Label above a group of rows or tiles. */
@Composable
fun GroupLabel(text: String) = Text(
    text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 4.dp, top = Space.group - Space.item, bottom = 2.dp),
)

/**
 * Rows of one topic in a rounded container; each child is drawn with [GroupRow] (or anything
 * else) and gets the right corners: big at the ends of the group, small between.
 */
@Composable
fun Group(label: String? = null, rows: List<@Composable () -> Unit>) {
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

/** Rows for a [Group]; the ones that don't apply right now are null. */
fun rows(vararg r: (@Composable () -> Unit)?): List<@Composable () -> Unit> = r.filterNotNull()

/** Material motion: emphasized easing curves (M3 motion tokens). */
object Motion {
    val emphasizedDecelerate = androidx.compose.animation.core.CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val emphasizedAccelerate = androidx.compose.animation.core.CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val pressSpring = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.6f, stiffness = 800f)
}

/** Shrinks a little while pressed and springs back: quick tactile feedback on rows and tiles. */
@Composable
fun Modifier.pressScale(src: androidx.compose.foundation.interaction.MutableInteractionSource, to: Float = 0.97f): Modifier {
    val pressed by src.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (pressed) to else 1f, Motion.pressSpring, label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** One row: tinted icon, title, optional summary, optional trailing content (or a chevron when it opens a page). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GroupRow(
    icon: ImageVector?,
    title: String,
    summary: String? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    opens: Boolean = onClick != null,
    /** Lines of the summary: more only where it says how to fix something. */
    lines: Int = 2,
    trailing: (@Composable () -> Unit)? = null,
) {
    val alpha = if (enabled) 1f else 0.45f
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).pressScale(src, 0.98f)
            .let { if (onClick != null && enabled) it.combinedClickable(src, androidx.compose.material3.ripple(), onClick = onClick) else it }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.alpha(alpha)) { TintedIcon(icon, tint) }
            Spacer(Modifier.width(16.dp))
        }
        RowText(title, summary, Modifier.weight(1f), alpha, lines)
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
        else if (opens) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RowText(title: String, summary: String?, modifier: Modifier, alpha: Float, lines: Int) = Column(modifier) {
    Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
    if (!summary.isNullOrBlank()) Text(summary, style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha), maxLines = lines, overflow = TextOverflow.Ellipsis)
}

/** A row with a switch; the whole row can be tapped. [value] null: not known yet. */
@Composable
fun GroupSwitch(title: String, value: Boolean?, summary: String? = null, icon: ImageVector? = null, tint: Color = MaterialTheme.colorScheme.primary,
                enabled: Boolean = true, busy: Boolean = false, lines: Int = 4, onChange: (Boolean) -> Unit) {
    val active = enabled && value != null && !busy
    Row(Modifier.fillMaxWidth().toggleable(value == true, enabled = active, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val alpha = if (enabled) 1f else 0.45f
        if (icon != null) {
            Box(Modifier.alpha(alpha)) { TintedIcon(icon, tint) }
            Spacer(Modifier.width(16.dp))
        }
        RowText(title, summary, Modifier.weight(1f), alpha, lines)
        Spacer(Modifier.width(12.dp))
        if (busy) { Spinner(); Spacer(Modifier.width(8.dp)) }
        androidx.compose.material3.Switch(value == true, null, enabled = active)
    }
}

/** A row with choices or other controls under its title. */
@Composable
fun GroupChoice(title: String?, summary: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp)) {
    if (title != null) RowText(title, summary, Modifier, 1f, 6)
    else if (summary != null) Muted(summary)
    content()
}

/** A row that opens and closes what is under it. */
@Composable
fun Fold(title: String, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.semantics(mergeDescendants = true) { if (open) collapse { open = false; true } else expand { open = true; true } }) {
        GroupRow(null, title, onClick = { open = !open }, opens = false, trailing = {
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) })
    }
    if (open) Column(content = content)
}

/**
 * A Quick Settings style tile: filled when on, a spinner while the SIM phone works on it.
 * Tap runs [onClick]; long-press opens details when [onLongClick] is given.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tile(
    icon: ImageVector,
    label: String,
    state: String,
    on: Boolean,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        when {
            !enabled -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f)
            on -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        }, label = "tile")
    val fg = if (on && enabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    // Expressive press: the tile squares its corners and shrinks a touch, then springs back.
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val corner by androidx.compose.animation.core.animateDpAsState(if (pressed) 12.dp else if (on) 28.dp else 24.dp,
        androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 800f), label = "corner")
    Row(
        modifier.heightIn(min = 72.dp).pressScale(src, 0.96f).clip(RoundedCornerShape(corner)).background(bg)
            .combinedClickable(src, androidx.compose.material3.ripple(), enabled = enabled, onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape)
            .background(if (on && enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center) {
            if (busy) Spinner(if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary)
            else Icon(icon, null, Modifier.size(22.dp),
                tint = if (on && enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = fg.copy(alpha = if (enabled) 1f else 0.5f),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(state, style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = if (enabled) 0.8f else 0.4f),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Tiles two per row. */
@Composable
fun TileGrid(tiles: List<@Composable (Modifier) -> Unit>) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.item)) {
        tiles.chunked(2).forEach { pair ->
            Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.item)) {
                pair.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** A small rounded label for a state: connected, offline, roaming. */
@Composable
fun StatusPill(text: String, color: Color) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** A plain card for free-form content inside a page (charts, maps, dial pad). */
@Composable
fun Panel(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(16.dp), content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(padding), content = content)
    }
}

@Composable
fun VSpace(h: androidx.compose.ui.unit.Dp = Space.item) = Spacer(Modifier.height(h))

/** The one container of the app: flat, rounded, in the surface tone. */
@Composable
fun FlatCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier) { Column(content = content) }

/** Icon on a soft disc, as on every row. A [Tint] is a topic; any other colour is a state and is used as it is. */
@Composable
fun TintedIcon(icon: ImageVector, tint: Color) {
    val t = Tint.hue(tint)?.let { tone(it) } ?: Tone(tint.copy(alpha = 0.14f), tint)
    Box(Modifier.size(40.dp).clip(CircleShape).background(t.disc), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = t.icon, modifier = Modifier.size(22.dp))
    }
}

/** Something the user should do now: what is wrong, and the button that fixes it. */
@Composable
fun Notice(icon: ImageVector, title: String, text: String?, action: String? = null, tint: Color = Status.warn(), onAction: () -> Unit = {}) {
    Surface(shape = RoundedCornerShape(20.dp), color = tint.copy(alpha = 0.12f), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TintedIcon(icon, tint)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (!text.isNullOrBlank()) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (action != null) androidx.compose.material3.Button(onAction, Modifier.align(Alignment.End).padding(top = 8.dp)) { Text(action) }
        }
    }
}

/** A switch with its text; the whole row can be tapped. [value] null: not known yet. */
@Composable
fun SwitchLine(title: String, value: Boolean?, summary: String? = null, enabled: Boolean = true, busy: Boolean = false, onChange: (Boolean) -> Unit) {
    val active = enabled && value != null && !busy
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .toggleable(value == true, enabled = active, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange)
        .heightIn(min = 48.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.5f))
            if (!summary.isNullOrBlank()) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        if (busy) { Spinner(); Spacer(Modifier.width(8.dp)) }
        androidx.compose.material3.Switch(value == true, null, enabled = active)
    }
}

/** Choices side by side; they wrap to the next line instead of squeezing their text. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ChipRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    androidx.compose.foundation.layout.FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** One step of a setup guide. [content] (buttons, codes) shows only while it is the current step. */
class GuideStep(val title: String, val text: String, val done: Boolean, val content: @Composable ColumnScope.() -> Unit)

/** A setup guide: finished steps are ticked, the first open one is unfolded, later ones wait below it. */
@Composable
fun GuideSteps(steps: List<GuideStep>) {
    val current = steps.indexOfFirst { !it.done }
    val view = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    // The next step's buttons can be below the screen edge: scroll to them once it has unfolded.
    androidx.compose.runtime.LaunchedEffect(current) { kotlinx.coroutines.delay(300); view.bringIntoView() }
    androidx.compose.material3.LinearProgressIndicator({ steps.count { it.done } / steps.size.toFloat() }, Modifier.fillMaxWidth())
    Group(null, steps.mapIndexed { i, s ->
        {
            Row((if (i == current) Modifier.bringIntoViewRequester(view) else Modifier).padding(16.dp)) {
                if (s.done) Icon(Icons.Filled.CheckCircle, stringResource(R.string.done), Modifier.size(28.dp), tint = Status.ok())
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
