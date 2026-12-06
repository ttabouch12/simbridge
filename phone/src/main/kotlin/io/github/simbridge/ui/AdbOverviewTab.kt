package io.github.simbridge.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.simbridge.AdblockApi
import io.github.simbridge.R
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val nf: NumberFormat = NumberFormat.getIntegerInstance()

/** Numbers, a 24-hour chart, query types and the top lists, refreshed every 10 seconds. */
@Composable
internal fun AdbOverviewTab(api: AdblockApi) {
    var sum by remember { mutableStateOf<AdblockApi.Summary?>(null) }
    var hist by remember { mutableStateOf(emptyList<AdblockApi.Slot>()) }
    var topOk by remember { mutableStateOf(emptyList<AdblockApi.Top>()) }
    var topBad by remember { mutableStateOf(emptyList<AdblockApi.Top>()) }
    var devices by remember { mutableStateOf(emptyList<AdblockApi.Top>()) }
    var ups by remember { mutableStateOf(emptyList<AdblockApi.Upstream>()) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(api) {
        while (true) {
            runCatching {
                sum = api.summary(); hist = api.history()
                topOk = api.topDomains(false, 8); topBad = api.topDomains(true, 8)
                devices = api.topClients(8); ups = api.upstreams()
                error = null
            }.onFailure { if (sum == null) error = it.message }
            delay(10_000)
        }
    }
    val s = sum
    if (s == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) } ?: CircularProgressIndicator()
        }
        return
    }
    val grow by animateFloatAsState(if (hist.isEmpty()) 0f else 1f, tween(900), label = "grow")

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "stats") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat(stringResource(R.string.abd_ov_total), s.total.toInt(), Tint.Blue, Modifier.weight(1f))
                    Stat(stringResource(R.string.abd_ov_blocked), s.blocked.toInt(), AdbColors.Blocked, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatPercent(stringResource(R.string.abd_ov_percent), s.percent.toFloat(), Tint.Orange, Modifier.weight(1f))
                    Stat(stringResource(R.string.abd_ov_on_lists), s.gravityDomains.toInt(), AdbColors.Allowed, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat(stringResource(R.string.abd_ov_cached), s.cached.toInt(), AdbColors.Cached, Modifier.weight(1f))
                    Stat(stringResource(R.string.abd_ov_devices), s.totalClients, Tint.Purple, Modifier.weight(1f))
                }
            }
        }
        item(key = "chart") {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(stringResource(R.string.abd_ov_24h), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(10.dp))
                    Bars(hist, grow)
                    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(hist.firstOrNull()?.let { fmt.format(Date(it.time * 1000)) }.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                        Text(stringResource(R.string.abd_ov_now), style = MaterialTheme.typography.labelSmall)
                    }
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Legend(AdbColors.Allowed, stringResource(R.string.abd_ov_allowed))
                        Legend(AdbColors.Blocked, stringResource(R.string.abd_ov_blocked))
                    }
                }
            }
        }
        if (s.types.isNotEmpty()) item(key = "types") {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(stringResource(R.string.abd_ov_types), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val types = s.types.entries.sortedByDescending { it.value }
                        val all = types.sumOf { it.value }.coerceAtLeast(1)
                        Donut(types.map { it.value.toFloat() }, grow)
                        Spacer(Modifier.width(16.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            types.forEachIndexed { i, (k, v) ->
                                Legend(AdbColors.Chart[i % AdbColors.Chart.size], "$k  ${nf.format(v)}  (${v * 100 / all}%)")
                            }
                        }
                    }
                }
            }
        }
        item(key = "top-ok") { TopCard(stringResource(R.string.abd_ov_top_allowed), topOk, AdbColors.Allowed) }
        item(key = "top-bad") { TopCard(stringResource(R.string.abd_ov_top_blocked), topBad, AdbColors.Blocked) }
        item(key = "top-dev") { TopCard(stringResource(R.string.abd_ov_top_devices), devices, Tint.Purple) }
        if (ups.isNotEmpty()) item(key = "ups") {
            TopCard(stringResource(R.string.abd_ov_upstreams), ups.map { AdblockApi.Top(it.name, it.count) }, AdbColors.Cached,
                extra = ups.associate { it.name to String.format(Locale.getDefault(), "%.1f ms", it.avgMs) })
        }
    }
}

@Composable
private fun Stat(label: String, value: Int, color: Color, modifier: Modifier) {
    val shown by animateIntAsState(value, tween(700), label = "stat")
    StatBox(label, nf.format(shown), color, modifier)
}

@Composable
private fun StatPercent(label: String, value: Float, color: Color, modifier: Modifier) {
    val shown by animateFloatAsState(value, tween(700), label = "pct")
    StatBox(label, String.format(Locale.getDefault(), "%.1f%%", shown), color, modifier)
}

@Composable
private fun StatBox(label: String, text: String, color: Color, modifier: Modifier) {
    ElevatedCard(modifier) {
        Column(Modifier.padding(14.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = color)
            Text(text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun Bars(hist: List<AdblockApi.Slot>, grow: Float) {
    Canvas(Modifier.fillMaxWidth().height(150.dp)) {
        if (hist.isEmpty()) return@Canvas
        val maxV = hist.maxOf { it.total }.coerceAtLeast(1).toFloat()
        val w = size.width / hist.size
        hist.forEachIndexed { i, sl ->
            val x = i * w
            val ok = (sl.total - sl.blocked) / maxV * size.height * grow
            val bad = sl.blocked / maxV * size.height * grow
            if (ok > 0) drawRect(AdbColors.Allowed, Offset(x, size.height - ok), Size(w * 0.8f, ok))
            if (bad > 0) drawRect(AdbColors.Blocked, Offset(x, size.height - ok - bad), Size(w * 0.8f, bad))
        }
    }
}

@Composable
private fun Donut(values: List<Float>, grow: Float) {
    Canvas(Modifier.size(120.dp)) {
        val total = values.sum().coerceAtLeast(1f)
        val stroke = 20.dp.toPx()
        val box = Size(size.width - stroke, size.height - stroke)
        var start = -90f
        values.forEachIndexed { i, v ->
            val sweep = v / total * 360f * grow
            drawArc(AdbColors.Chart[i % AdbColors.Chart.size], start, sweep, false, Offset(stroke / 2, stroke / 2), box, style = Stroke(stroke))
            start += v / total * 360f
        }
    }
}

@Composable
private fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun TopCard(title: String, rows: List<AdblockApi.Top>, color: Color, extra: Map<String, String> = emptyMap()) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (rows.isEmpty()) Text(stringResource(R.string.abd_ov_none), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            val max = rows.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
            rows.forEach { r ->
                val frac by animateFloatAsState(r.count.toFloat() / max, tween(600), label = "bar")
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        extra[r.name]?.let { Text(it, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(end = 8.dp)) }
                        Text(nf.format(r.count), style = MaterialTheme.typography.labelLarge)
                    }
                    LinearProgressIndicator(progress = { frac }, Modifier.fillMaxWidth().height(4.dp).padding(top = 2.dp), color = color,
                        trackColor = color.copy(alpha = 0.15f))
                }
            }
        }
    }
}
