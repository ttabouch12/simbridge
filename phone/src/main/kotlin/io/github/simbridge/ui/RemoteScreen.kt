package io.github.simbridge.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.simbridge.LinkCore
import io.github.simbridge.R
import io.github.simbridge.ScreenClient
import io.github.simbridge.ScreenRecorder
import io.github.simbridge.ScreenStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Quality presets: short side of the picture (px) and H.264 bit rate. */
private val QUALITY = listOf(720 to 3_000_000, 1080 to 6_000_000, 1440 to 12_000_000)
private const val MAX_RETRIES = 20

// The controls sit around a video, so they are dark in both themes.
private val Backdrop = Color(0xFF0B0D10)
private val Panel = Color(0xFF1A1D22)
private val PanelHigh = Color(0xFF262A31)
private val OnPanel = Color(0xFFE6E8EC)
private val OnPanelDim = Color(0xFF9BA1AB)
private val Good = Color(0xFF81C995)
private val Fair = Color(0xFFFDD663)
private val Bad = Color(0xFFFF8A80)

/**
 * Live remote control of the SIM phone: hardware-decoded H.264 video, optional sound, and direct
 * touch/key input over one encrypted LAN socket (scrcpy-style). The SIM phone's panel can stay
 * dark while it is controlled. Runs only while this screen is open.
 */
@Composable
fun RemoteScreen(core: LinkCore, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val main = remember { Handler(Looper.getMainLooper()) }
    val scope = rememberCoroutineScope()
    val offer by core.control.screen.collectAsState()
    var client by remember { mutableStateOf<ScreenClient?>(null) }
    var real by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var picture by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf<ScreenStats?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var surface by remember { mutableStateOf<android.view.Surface?>(null) }
    var view by remember { mutableStateOf<SurfaceView?>(null) }
    var quality by remember { mutableIntStateOf(core.prefs.remoteQuality.coerceIn(QUALITY.indices)) }
    var dark by remember { mutableStateOf(core.prefs.remoteDark) }
    var sound by remember { mutableStateOf(core.prefs.remoteSound) }
    var rotate by remember { mutableStateOf(core.prefs.remoteRotate) }
    var viewOnly by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }
    var bar by remember { mutableStateOf(true) }          // the controls while in full screen
    var barTouched by remember { mutableIntStateOf(0) }
    var typing by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    var unlock by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var recSeconds by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }        // starts the stream again
    var attempts by remember { mutableIntStateOf(0) }     // drops in a row, until it runs for 5 s
    val live = client != null && picture && error == null
    val modern = live && (client?.protocol ?: 1) >= 2     // the SIM phone's app knows the newer commands
    val landscape = real?.let { it.first > it.second } == true

    // (Re)start the stream when the options change or the drawing surface is new: each offer
    // opens one connection, so a new surface needs a new offer.
    LaunchedEffect(quality, dark, sound, rotate, surface, retry) {
        client?.close(); client = null; picture = false; stats = null; error = null
        if (surface == null) return@LaunchedEffect
        val (w, rate) = QUALITY[quality]
        core.control.startScreen(w, rate, (if (dark) 1 else 0) or (if (sound) 2 else 0) or (if (rotate) 4 else 0))
        // No answer at all (SIM phone asleep, link just lost): treat it like a dropped stream.
        delay(12_000)
        if (!picture && error == null) error = ""
    }
    DisposableEffect(Unit) { onDispose { client?.close(); core.control.stopScreen() } }
    // A dropped stream (Wi-Fi hiccup, SIM phone busy) reconnects by itself.
    LaunchedEffect(error) { if (error != null && attempts < MAX_RETRIES) { delay(1500); attempts++; retry++ } }
    LaunchedEffect(live) { if (live) { delay(5000); attempts = 0 } }
    LaunchedEffect(offer) {
        val o = offer ?: return@LaunchedEffect
        val sf = surface ?: return@LaunchedEffect
        client?.close()
        lateinit var c: ScreenClient
        // Callbacks of an older connection must not touch the current one.
        fun ui(block: () -> Unit) { main.post { if (client === c) block() } }
        c = ScreenClient(core.prefs.lastHost.orEmpty(), o, sf,
            onSize = { w, h -> ui { real = w to h } },
            onEnd = { e -> ui { if (e != null) error = e } },
            onClip = { text -> clipFromSim(ctx, text) },
            onStats = { s -> ui { stats = s } },
            onPicture = { ui { picture = true } })
        client = c
        c.start()
    }

    val window = (ctx as? Activity)?.window
    // Light status bar icons on the dark page.
    DisposableEffect(Unit) {
        val c = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val before = c?.isAppearanceLightStatusBars
        c?.isAppearanceLightStatusBars = false
        onDispose { before?.let { c.isAppearanceLightStatusBars = it } }
    }
    // This phone stays awake while it shows the other one.
    DisposableEffect(Unit) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    // Full screen hides the phone's own bars and turns with the SIM phone.
    DisposableEffect(full) {
        val c = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (full) { c?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; c?.hide(WindowInsetsCompat.Type.systemBars()) }
        onDispose { c?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    DisposableEffect(full, landscape) {
        val a = ctx as? Activity
        if (full) a?.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        onDispose { a?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    LaunchedEffect(full, barTouched, bar, typing) { if (full && bar && !typing) { delay(4000); bar = false } }
    LaunchedEffect(recording) { recSeconds = 0; while (recording) { delay(1000); recSeconds++ } }
    BackHandler(enabled = full || typing) { if (typing) typing = false else full = false }

    // Shared clipboard: anything copied here while the remote screen is open goes to the SIM phone.
    DisposableEffect(client) {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        val l = ClipboardManager.OnPrimaryClipChangedListener {
            val t = clipText(ctx)
            if (!t.isNullOrEmpty() && t != lastFromSim) client?.send("c $t")
        }
        cm.addPrimaryClipChangedListener(l)
        onDispose { cm.removePrimaryClipChangedListener(l) }
    }

    fun key(code: Int) { barTouched++; client?.send("k $code") }
    fun toggleRecording() {
        val c = client ?: return
        if (recording) { scope.launch(Dispatchers.IO) { c.stopRecording() }; return }
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                newRecording(ctx) { ok -> main.post {
                    recording = false
                    Toast.makeText(ctx, ctx.getString(if (ok) R.string.remote_rec_saved else R.string.remote_rec_failed), Toast.LENGTH_SHORT).show()
                } }
            }
            if (r == null) Toast.makeText(ctx, ctx.getString(R.string.remote_rec_failed), Toast.LENGTH_SHORT).show()
            else { recording = true; c.startRecording(r) }
        }
    }

    val nav: @Composable () -> Unit = {
        Row(Modifier.clip(CircleShape).background(PanelHigh), verticalAlignment = Alignment.CenterVertically) {
            NavKey(Icons.AutoMirrored.Filled.ArrowBack, R.string.back, live && !viewOnly) { key(4) }
            NavKey(Icons.Filled.Home, R.string.remote_home, live && !viewOnly) { key(3) }
            NavKey(Icons.Filled.CropSquare, R.string.remote_recents, live && !viewOnly) { key(187) }
        }
    }
    val tools: @Composable () -> Unit = {
        Tool(Icons.Filled.Keyboard, R.string.remote_type, live && !viewOnly, on = typing) { barTouched++; typing = !typing }
        Tool(Icons.Filled.PhotoCamera, R.string.remote_screenshot, live) { barTouched++; view?.let { screenshot(ctx, it, real) } }
        Tool(if (recording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord, if (recording) R.string.remote_rec_stop else R.string.remote_rec,
            recording || modern, on = recording, tint = Bad) { barTouched++; toggleRecording() }
        Tool(if (full) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, if (full) R.string.remote_full_exit else R.string.remote_full, true) {
            barTouched++; bar = true; full = !full }
        Tool(Icons.Filled.MoreHoriz, R.string.remote_more, true) { sheet = true }
    }

    Box(Modifier.fillMaxSize().background(if (full) Color.Black else Backdrop)) {
        Column(Modifier.fillMaxSize().then(if (full) Modifier else Modifier.statusBarsPadding().navigationBarsPadding()).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (!full) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = OnPanel) }
                Text(stringResource(R.string.dash_remote_screen), Modifier.weight(1f).padding(start = 4.dp), color = OnPanel,
                    style = MaterialTheme.typography.titleMedium, maxLines = 1)
                StatusChip(live, error != null, stats, recording, recSeconds)
            }
            // One layout for both modes, so the video surface (and its stream) survives the switch.
            Box(Modifier.weight(1f).fillMaxWidth().padding(if (full) 0.dp else 8.dp), contentAlignment = Alignment.Center) {
                val r = real
                val radius = if (full) 0.dp else 20.dp
                Box(Modifier.aspectRatio(r?.let { it.first.toFloat() / it.second } ?: 0.45f)
                    .then(if (full) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(radius)).padding(3.dp))
                    .clip(RoundedCornerShape(radius)).background(Color.Black), contentAlignment = Alignment.Center) {
                    AndroidView(
                        factory = { c ->
                            SurfaceView(c).apply {
                                view = this
                                holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(h: SurfaceHolder) { surface = h.surface }
                                    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
                                    override fun surfaceDestroyed(h: SurfaceHolder) { surface = null }
                                })
                            }
                        },
                        modifier = Modifier.fillMaxSize().remoteTouch(r, client, enabled = live && !viewOnly),
                    )
                    if (!live) Waiting(error, attempts) { attempts = 0; retry++ }
                }
                if (viewOnly && live) Row(Modifier.align(Alignment.TopCenter).padding(12.dp).clip(CircleShape).background(Panel.copy(alpha = 0.85f))
                    .clickable { viewOnly = false }.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Visibility, null, Modifier.size(16.dp), tint = Fair)
                    Text(stringResource(R.string.remote_view_only), color = OnPanel, style = MaterialTheme.typography.labelMedium)
                }
            }
            if (typing) LiveKeyboard(client) { typing = false }
            if (!full && !typing) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                nav()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { tools() }
            }
        }
        // Full screen: the controls float over the picture and hide after a few seconds.
        if (full && !typing) {
            AnimatedVisibility(bar, Modifier.align(Alignment.BottomCenter), enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
                Row(Modifier.navigationBarsPadding().padding(12.dp).clip(RoundedCornerShape(28.dp)).background(Panel.copy(alpha = 0.92f))
                    .horizontalScroll(rememberScrollState()).padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) { nav(); tools() }
            }
            AnimatedVisibility(!bar, Modifier.align(Alignment.BottomEnd), enter = fadeIn(), exit = fadeOut()) {
                IconButton({ bar = true }, Modifier.navigationBarsPadding().padding(10.dp).background(Panel.copy(alpha = 0.6f), CircleShape)) {
                    Icon(if (recording) Icons.Filled.FiberManualRecord else Icons.Filled.MoreHoriz, stringResource(R.string.remote_controls), tint = if (recording) Bad else OnPanel)
                }
            }
        }
    }

    if (sheet) RemoteSheet(
        live = live && !viewOnly, modern = modern && !viewOnly, onClose = { sheet = false },
        onKey = { key(it) }, onBar = { client?.send("b $it") },
        onUnlock = { sheet = false; unlock = true },
        onPaste = { clipText(ctx)?.takeIf { it.isNotEmpty() }?.let { client?.send("v $it") } },
        quality = quality, onQuality = { quality = it; core.prefs.remoteQuality = it },
        viewOnly = viewOnly, onViewOnly = { viewOnly = it; if (it) typing = false },
        dark = dark, onDark = { dark = it; core.prefs.remoteDark = it },
        sound = sound, onSound = { sound = it; core.prefs.remoteSound = it },
        rotate = rotate, onRotate = { rotate = it; core.prefs.remoteRotate = it },
    )
    if (unlock) UnlockDialog({ unlock = false }) { pin -> unlock = false; doUnlock(client, real, pin) }
}

// ------------------------------------------------------------ touch

/** Sends fingers, mouse and wheel to the SIM phone in its own pixels. */
private fun Modifier.remoteTouch(real: Pair<Int, Int>?, client: ScreenClient?, enabled: Boolean) = pointerInput(real, client, enabled) {
    val (w, h) = real ?: return@pointerInput
    if (!enabled || client == null) return@pointerInput
    val fingers = LinkedHashMap<Long, Int>()   // pointer -> finger number on the SIM phone
    val at = HashMap<Long, Pair<Int, Int>>()
    val multi = client.protocol >= 2
    fun send(action: Int) {
        if (multi) client.send("p $action " + fingers.entries.joinToString(" ") { (id, n) -> "$n ${at[id]!!.first} ${at[id]!!.second}" })
        else fingers.entries.firstOrNull { it.value == 0 }?.let { (id, _) ->   // older gateway: one finger
            val c = when (action) { MotionEvent.ACTION_DOWN -> 'd'; MotionEvent.ACTION_MOVE -> 'm'; MotionEvent.ACTION_UP -> 'u'; else -> return }
            client.send("$c ${at[id]!!.first} ${at[id]!!.second}")
        }
    }
    try {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                fun x(v: Float) = (v / size.width * w).toInt().coerceIn(0, w - 1)
                fun y(v: Float) = (v / size.height * h).toInt().coerceIn(0, h - 1)
                if (e.type == PointerEventType.Scroll) {
                    e.changes.firstOrNull()?.let { c ->
                        if (multi) client.send("w ${x(c.position.x)} ${y(c.position.y)} ${-c.scrollDelta.y} ${-c.scrollDelta.x}")
                        c.consume()
                    }
                    continue
                }
                // Right mouse button = Back, as on a computer.
                if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed && e.changes.any { it.type == PointerType.Mouse }) {
                    client.send("k 4"); e.changes.forEach { it.consume() }; continue
                }
                var moved = false
                e.changes.forEach { c ->
                    val p = x(c.position.x) to y(c.position.y)
                    if (c.id.value in fingers && at[c.id.value] != p) { at[c.id.value] = p; moved = true }
                }
                e.changes.forEach { c ->
                    val id = c.id.value
                    if (c.pressed && !c.previousPressed && id !in fingers && !c.isConsumed) {
                        fingers[id] = (0..9).first { it !in fingers.values }; at[id] = x(c.position.x) to y(c.position.y)
                        send(if (fingers.size == 1) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN or ((fingers.size - 1) shl 8))
                    } else if (!c.pressed && id in fingers) {
                        send(if (fingers.size == 1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP or (fingers.keys.indexOf(id) shl 8))
                        fingers.remove(id); at.remove(id)
                        moved = false
                    }
                    if (id in fingers || !c.pressed) c.consume()
                }
                if (moved && e.type == PointerEventType.Move && fingers.isNotEmpty()) send(MotionEvent.ACTION_MOVE)
            }
        }
    } finally {
        // Left mid-touch (view only, screen turned): don't leave a finger pressed on the SIM phone.
        if (fingers.isNotEmpty()) send(if (multi) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP)
    }
}

// ------------------------------------------------------------ pieces

@Composable
private fun StatusChip(live: Boolean, failed: Boolean, stats: ScreenStats?, recording: Boolean, seconds: Int) {
    val ping = stats?.ping ?: -1
    val dot = when { failed -> Bad; !live -> Fair; recording -> Bad; ping > 150 -> Bad; ping > 60 -> Fair; else -> Good }
    val text = when {
        recording -> "REC %d:%02d".format(seconds / 60, seconds % 60)
        !live -> stringResource(if (failed) R.string.remote_reconnecting else R.string.remote_connecting)
        // A still screen sends no pictures: "0 fps" would look like a fault.
        ping >= 0 && (stats?.fps ?: 0) > 1 -> stringResource(R.string.remote_live_ms, ping, stats!!.fps)
        else -> stringResource(R.string.remote_live)
    }
    Row(Modifier.padding(end = 8.dp).clip(CircleShape).background(PanelHigh).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(8.dp).background(dot, CircleShape))
        Text(text, color = OnPanel, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun Waiting(error: String?, retry: Int, onRetry: () -> Unit) {
    val gaveUp = error != null && retry >= MAX_RETRIES
    Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        if (!gaveUp) CircularProgressIndicator(Modifier.size(36.dp), color = OnPanel, strokeWidth = 3.dp)
        Text(stringResource(when { gaveUp -> R.string.remote_failed; error != null || retry > 0 -> R.string.remote_reconnecting; else -> R.string.remote_waiting }),
            color = OnPanel, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        if (gaveUp && !error.isNullOrBlank()) Text(error, color = OnPanelDim, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        if (gaveUp) Button(onRetry) { Text(stringResource(R.string.remote_try_again)) }
    }
}

@Composable
private fun NavKey(icon: ImageVector, label: Int, enabled: Boolean, onClick: () -> Unit) =
    IconButton(onClick, Modifier.width(60.dp), enabled = enabled) {
        Icon(icon, stringResource(label), tint = if (enabled) OnPanel else OnPanelDim.copy(alpha = 0.5f))
    }

@Composable
private fun Tool(icon: ImageVector, label: Int, enabled: Boolean, on: Boolean = false, tint: Color = OnPanel, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(48.dp).background(if (on) PanelHigh else Color.Transparent, CircleShape), enabled = enabled) {
        Icon(icon, stringResource(label), tint = if (enabled) tint else OnPanelDim.copy(alpha = 0.5f))
    }

/**
 * Types on the SIM phone while you type here: every change of the field goes over at once. The
 * field always holds an invisible first character, so Backspace works when it looks empty.
 */
@Composable
private fun LiveKeyboard(client: ScreenClient?, onClose: () -> Unit) {
    val mark = "\u200B"
    fun blank() = TextFieldValue(mark, TextRange(1))
    var v by remember { mutableStateOf(blank()) }
    val focus = remember { FocusRequester() }
    val c by rememberUpdatedState(client)
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(v, { n ->
            val old = v.text
            val new = n.text
            val same = old.commonPrefixWith(new).length
            repeat(old.length - same) { c?.send("k 67") }
            if (new.length > same) c?.send("s ${new.substring(same)}")
            // The mark was deleted (Backspace on an empty field) or the field got long: start over.
            v = if (!new.startsWith(mark) || new.length > 200) blank() else n
        }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
            label = { Text(stringResource(R.string.remote_type_live)) },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Text, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { c?.send("k 66"); v = blank() }),
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedTextColor = OnPanel, unfocusedTextColor = OnPanel, focusedLabelColor = OnPanelDim, unfocusedLabelColor = OnPanelDim,
                focusedBorderColor = OnPanelDim, unfocusedBorderColor = OnPanelDim.copy(alpha = 0.5f), cursorColor = OnPanel))
        IconButton(onClose) { Icon(Icons.Filled.Close, stringResource(R.string.remote_type_close), tint = OnPanel) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RemoteSheet(
    live: Boolean, modern: Boolean, onClose: () -> Unit, onKey: (Int) -> Unit, onBar: (String) -> Unit, onUnlock: () -> Unit, onPaste: () -> Unit,
    quality: Int, onQuality: (Int) -> Unit, viewOnly: Boolean, onViewOnly: (Boolean) -> Unit, dark: Boolean, onDark: (Boolean) -> Unit,
    sound: Boolean, onSound: (Boolean) -> Unit, rotate: Boolean, onRotate: (Boolean) -> Unit,
) = ModalBottomSheet(onClose) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.page).padding(bottom = Space.page)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 4) {
            Action(Icons.Filled.LockOpen, R.string.remote_unlock, live, onUnlock)
            Action(Icons.Filled.PowerSettingsNew, R.string.remote_power, live) { onKey(26) }
            Action(Icons.AutoMirrored.Filled.VolumeDown, R.string.remote_vol_down, live) { onKey(25) }
            Action(Icons.AutoMirrored.Filled.VolumeUp, R.string.remote_vol_up, live) { onKey(24) }
            Action(Icons.Filled.Notifications, R.string.remote_notifications, modern) { onBar("notifications"); onClose() }
            Action(Icons.Filled.Tune, R.string.remote_quick_settings, modern) { onBar("settings"); onClose() }
            Action(Icons.Filled.ContentPaste, R.string.remote_paste, live) { onPaste(); onClose() }
        }
        GroupLabel(stringResource(R.string.remote_quality))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.remote_fast, R.string.remote_balanced, R.string.remote_sharp).forEachIndexed { i, r ->
                FilterChip(quality == i, { onQuality(i) }, label = { Text(stringResource(r)) })
            }
        }
        GroupLabel(stringResource(R.string.remote_options))
        OptionRow(stringResource(R.string.remote_view_only_opt), viewOnly, onViewOnly)
        OptionRow(stringResource(R.string.remote_rotate), rotate, onRotate)
        OptionRow(stringResource(R.string.remote_dark), dark, onDark)
        OptionRow(stringResource(R.string.remote_sound), sound, onSound)
    }
}

@Composable
private fun Action(icon: ImageVector, label: Int, enabled: Boolean, onClick: () -> Unit) {
    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f)
    Column(Modifier.width(80.dp).clip(RoundedCornerShape(16.dp)).clickable(enabled, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint) }
        Text(stringResource(label), color = tint, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun OptionRow(text: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).padding(end = 12.dp))
        Switch(on, onChange)
    }

@Composable
private fun UnlockDialog(onClose: () -> Unit, onPin: (String) -> Unit) {
    var t by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.remote_unlock)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.remote_unlock_text))
                OutlinedTextField(t, { t = it.take(200) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), label = { Text(stringResource(R.string.remote_pin)) })
            }
        },
        confirmButton = { TextButton({ onPin(t) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

// ------------------------------------------------------------ files, unlock, clipboard

/** Saves the current picture, in the SIM phone's own resolution, to Pictures/SimBridge. */
private fun screenshot(ctx: Context, v: SurfaceView, real: Pair<Int, Int>?) {
    if (v.width == 0 || v.height == 0) return
    val bmp = Bitmap.createBitmap(real?.first ?: v.width, real?.second ?: v.height, Bitmap.Config.ARGB_8888)
    val main = Handler(Looper.getMainLooper())
    PixelCopy.request(v, bmp, { r ->
        Thread {
            val ok = r == PixelCopy.SUCCESS && runCatching {
                val cv = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "SimBridge-${System.currentTimeMillis()}.png")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SimBridge")
                }
                val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)!!
                ctx.contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }.isSuccess
            main.post { Toast.makeText(ctx, ctx.getString(if (ok) R.string.remote_saved else R.string.remote_save_failed), Toast.LENGTH_SHORT).show() }
        }.start()
    }, main)
}

/** A new video in Movies/SimBridge; it appears in the gallery once finished, or is removed if empty. */
private fun newRecording(ctx: Context, done: (Boolean) -> Unit): ScreenRecorder? {
    val cr = ctx.contentResolver
    var uri: Uri? = null
    return runCatching {
        uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "SimBridge-${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/SimBridge")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        })!!
        val fd = cr.openFileDescriptor(uri!!, "rw")!!
        ScreenRecorder(fd.fileDescriptor) { ok ->
            runCatching { fd.close() }
            runCatching {
                if (ok) cr.update(uri!!, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                else cr.delete(uri!!, null, null)
            }
            done(ok)
        }
    }.getOrElse { uri?.let { u -> runCatching { cr.delete(u, null, null) } }; null }
}

/**
 * The lock screen is hidden from screen capture (it shows black), so unlock blind: wake, swipe
 * up, type the PIN, Enter. The PIN goes over the encrypted stream and is never stored.
 */
private fun doUnlock(c: ScreenClient?, real: Pair<Int, Int>?, pin: String) {
    c ?: return
    val (w, h) = real ?: (1080 to 2340)
    Thread {
        c.send("k 224"); Thread.sleep(400)
        val x = w / 2
        c.send("d $x ${h * 85 / 100}")
        for (i in 1..8) { c.send("m $x ${h * (85 - i * 6) / 100}"); Thread.sleep(15) }
        c.send("u $x ${h * 37 / 100}"); Thread.sleep(600)
        if (pin.isNotEmpty()) { c.send("s $pin"); Thread.sleep(200); c.send("k 66") }
    }.start()
}

private fun clipText(ctx: Context): String? = ctx.getSystemService(ClipboardManager::class.java)
    .primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()

/** Last text that came from the SIM phone, so it isn't sent straight back. */
@Volatile private var lastFromSim: String? = null

/** Text copied on the SIM phone: put it on this phone's clipboard too. */
private fun clipFromSim(ctx: Context, text: String) {
    lastFromSim = text
    Handler(Looper.getMainLooper()).post {
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("SIM phone", text))
    }
}
