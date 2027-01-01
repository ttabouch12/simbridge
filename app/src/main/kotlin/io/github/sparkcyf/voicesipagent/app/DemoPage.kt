package io.github.sparkcyf.voicesipagent.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sparkcyf.voicesipagent.app.ui.Group
import io.github.sparkcyf.voicesipagent.app.ui.GroupRow
import io.github.sparkcyf.voicesipagent.app.ui.Notice
import io.github.sparkcyf.voicesipagent.app.ui.PageScaffold
import io.github.sparkcyf.voicesipagent.app.ui.StatusCard
import io.github.sparkcyf.voicesipagent.app.ui.Tint
import kotlinx.coroutines.delay

/** What this app does, for people without a second phone (Play edition). A picture of it: nothing is sent, and no setting is changed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DemoPage(onBack: () -> Unit) {
    var on by remember { mutableStateOf(true) }
    var what by remember { mutableIntStateOf(0) }   // 1 = a text, 2 = a call
    var run by remember { mutableIntStateOf(0) }
    var shown by remember { mutableIntStateOf(0) }
    LaunchedEffect(run) { shown = 0; if (what > 0) repeat(3) { shown++; delay(1_600) } }
    fun play(w: Int) { what = w; run++ }
    PageScaffold(stringResource(R.string.demo_title), onBack) {
        Notice(Icons.Rounded.PlayCircle, stringResource(R.string.demo_about), stringResource(R.string.demo_about_text), tint = Tint.Violet)
        StatusCard(stringResource(if (on) R.string.forwarding_on else R.string.forwarding_off),
            if (on) pluralStringResource(R.plurals.forwarding_on_text, 1, 1) else stringResource(R.string.calls_stay), on, false, emptyList()) { on = it; what = 0; shown = 0 }
        Group(rows = listOf { GroupRow(Icons.Rounded.Devices, stringResource(R.string.main_phones), pluralStringResource(R.plurals.phones_connected, 1, 1), Tint.Blue) })
        if (on) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ play(1) }) { Text(stringResource(R.string.demo_text_in)) }
            FilledTonalButton({ play(2) }) { Text(stringResource(R.string.demo_call_in)) }
        }
        if (what > 0 && shown > 0) Group(rows = listOf<@Composable () -> Unit>(
            { GroupRow(Icons.Rounded.SimCard, stringResource(if (what == 1) R.string.demo_text_1 else R.string.demo_call_1), null, Tint.Green) },
            { GroupRow(Icons.Rounded.Lock, stringResource(if (what == 1) R.string.demo_text_2 else R.string.demo_call_2), null, Tint.Teal) },
            { GroupRow(Icons.Rounded.Smartphone, stringResource(if (what == 1) R.string.demo_text_3 else R.string.demo_call_3), null, Tint.Blue) },
        ).take(shown))
    }
}
