package io.github.simbridge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.simbridge.Demo
import io.github.simbridge.LinkCore
import io.github.simbridge.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** In the setup guide: for people without a second phone at hand. */
@Composable
internal fun DemoOffer(core: LinkCore) {
    var offered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { offered = withContext(Dispatchers.IO) { Demo.offered(core) } }
    val scope = rememberCoroutineScope()
    if (offered) Notice(Icons.Filled.PlayCircle, stringResource(R.string.demo_offer), stringResource(R.string.demo_offer_text),
        stringResource(R.string.demo_start), MaterialTheme.colorScheme.primary) { scope.launch(Dispatchers.IO) { Demo.start(core) } }
}

/** Always says that this is the demo, and is the way out. */
@Composable
internal fun DemoCard(core: LinkCore, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    Surface(modifier.fillMaxWidth(), RoundedCornerShape(20.dp), MaterialTheme.colorScheme.tertiaryContainer) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(stringResource(R.string.demo_on), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.demo_on_text), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), Arrangement.End) {
                TextButton({ scope.launch(Dispatchers.IO) { Demo.end(core) } }) { Text(stringResource(R.string.demo_leave)) }
                Spacer(Modifier.size(4.dp))
                Button({ Demo.ring() }) { Text(stringResource(R.string.demo_ring)) }
            }
        }
    }
}

/** The pretend call, over everything else. */
@Composable
internal fun DemoCallLayer() {
    val call by Demo.call.collectAsState()
    val c = call ?: return
    val ctx = LocalContext.current
    BackHandler { Demo.hangUp(ctx) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(c) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    val talking = c.answeredAt > 0
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Avatar(c.name, null, 112.dp)
            Text(c.name, Modifier.padding(top = 20.dp), style = MaterialTheme.typography.headlineMedium)
            val s = ((now - c.answeredAt) / 1000).coerceAtLeast(0)
            Text(when { talking -> "%d:%02d".format(s / 60, s % 60); c.incoming -> stringResource(R.string.demo_incoming); else -> stringResource(R.string.demo_calling) },
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.demo_no_call), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(2f))
            Row(horizontalArrangement = Arrangement.spacedBy(64.dp)) {
                Round(Icons.Filled.CallEnd, stringResource(if (c.incoming && !talking) R.string.demo_decline else R.string.demo_hang_up), Color(0xFFC5221F)) { Demo.hangUp(ctx) }
                if (c.incoming && !talking) Round(Icons.Filled.Call, stringResource(R.string.demo_answer), Color(0xFF1E8E3E)) { Demo.answer() }
            }
        }
    }
}

@Composable
private fun Round(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: Color, onClick: () -> Unit) =
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(onClick, Modifier.size(72.dp), shape = CircleShape, colors = IconButtonDefaults.filledIconButtonColors(color, Color.White)) { Icon(icon, label, Modifier.size(32.dp)) }
        Text(label, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
    }
