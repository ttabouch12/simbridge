package io.github.simbridge

import androidx.compose.animation.scaleIn
import androidx.compose.animation.core.tween
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import io.github.simbridge.ui.ChatScreen
import io.github.simbridge.ui.ConversationsScreen
import io.github.simbridge.ui.LinkTheme
import io.github.simbridge.ui.NewChatScreen
import io.github.simbridge.ui.SettingsScreen

sealed interface Screen {
    /** The bottom-bar home on one of its four places (see ui.Tabs). */
    data class Home(val tab: Int) : Screen
    data class Chat(val key: String, val address: String, val draft: String = "") : Screen
    data object NewChat : Screen
    data class Settings(val section: Int) : Screen
    data class Tool(val tool: io.github.simbridge.ui.Tool) : Screen
    data object Blocked : Screen
    /** One saved call transcript, by its file name. */
    data class Transcript(val name: String) : Screen
    data object Remote : Screen
    /** The full-page keypad. */
    data class Dialer(val number: String = "") : Screen
}

class MainActivity : ComponentActivity() {
    private val screen = mutableStateOf<Screen>(Screen.Home(io.github.simbridge.ui.Tabs.MESSAGES))
    /** The place the app opens on: Messages, or the setup guide on the SIM phone's place until it is done. */
    private var firstTab = io.github.simbridge.ui.Tabs.MESSAGES
    /** The bottom-bar place to come back to. */
    private var lastTab = io.github.simbridge.ui.Tabs.MESSAGES
    private val stack = ArrayDeque<Screen>()

    private fun open(next: Screen) {
        if (next is Screen.Home) { lastTab = next.tab; stack.clear() }
        else if (next != screen.value && screen.value != Screen.NewChat) stack.addLast(screen.value)
        screen.value = next
    }

    private fun back() {
        screen.value = stack.removeLastOrNull() ?: Screen.Home(if (screen.value is Screen.Home) firstTab else lastTab)
        (screen.value as? Screen.Home)?.let { lastTab = it.tab }
    }

    private val pendingPair = mutableStateOf<PairedGateway?>(null)

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        LinkApp.core(this).contacts.clearCache()
        // Microphone may have just been granted: restart the service so it gets the microphone type.
        LinkService.start(this, fromUi = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val core = LinkApp.core(this)
        LinkService.start(this, fromUi = true)
        // Before pairing, the setup guide explains the permissions and asks for them itself.
        if (core.prefs.paired != null) askPermissions()
        if (core.prefs.paired == null && !Demo.on(core) || core.prefs.setupOpen) { firstTab = io.github.simbridge.ui.Tabs.SIM; lastTab = firstTab; screen.value = Screen.Home(firstTab) }
        handle(intent)
        setContent {
            LinkTheme {
                if (AppLock.locked) io.github.simbridge.ui.LockScreen(core)
                Surface(Modifier.fillMaxSize().alpha(if (AppLock.locked) 0f else 1f), color = MaterialTheme.colorScheme.surface) {
                    if (!AppLock.openedOnce) return@Surface
                    val s by screen
                    io.github.simbridge.ui.KeepFresh(core)
                    // Back returns to the page this one was opened from; on the home, other places go back to the first one.
                    BackHandler(enabled = (s as? Screen.Home)?.tab != firstTab) { back() }
                    if (!AppLock.locked) io.github.simbridge.ui.ConfirmPairing(core, pendingPair.value) { pendingPair.value = null }
                    // Big screens: rail + list + detail. Remote control stays full screen.
                    if (isWide() && s !is Screen.Remote && s !is Screen.Dialer) {
                        WideHome(core, s) { next -> open(next) }
                        return@Surface
                    }
                    // Keeps each place where it was scrolled to while a page is open over it.
                    val places = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                    val notice by core.control.notice.collectAsState()
                    // A toast shows two lines at most; longer hints say what to change, so they get a dialog.
                    val long = notice?.takeIf { it.length > 80 }
                    LaunchedEffect(notice) {
                        if (long == null) notice?.let { android.widget.Toast.makeText(this@MainActivity, it, android.widget.Toast.LENGTH_LONG).show(); core.control.clearNotice() }
                    }
                    if (long != null) androidx.compose.material3.AlertDialog(
                        onDismissRequest = { core.control.clearNotice() },
                        confirmButton = { androidx.compose.material3.TextButton({ core.control.clearNotice() }) {
                            androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(android.R.string.ok)) } },
                        text = { androidx.compose.material3.Text(long) })
                    // Going deeper slides in from the side; changing place on the home only fades.
                    AnimatedContent(s, transitionSpec = {
                        val ed = io.github.simbridge.ui.Motion.emphasizedDecelerate
                        val ea = io.github.simbridge.ui.Motion.emphasizedAccelerate
                        when {
                            // Changing place: fade through (Material).
                            initialState is Screen.Home && targetState is Screen.Home ->
                                (fadeIn(tween(210, 90)) + scaleIn(tween(210, 90, ed), 0.94f)) togetherWith fadeOut(tween(90))
                            // Going back: shared axis, right to left reversed.
                            targetState is Screen.Home ->
                                (slideInHorizontally(tween(350, easing = ed)) { -it / 8 } + fadeIn(tween(200, 50))) togetherWith
                                    (slideOutHorizontally(tween(200, easing = ea)) { it / 8 } + fadeOut(tween(100)))
                            // Going deeper: shared axis X.
                            else -> (slideInHorizontally(tween(350, easing = ed)) { it / 8 } + fadeIn(tween(200, 50))) togetherWith
                                (slideOutHorizontally(tween(200, easing = ea)) { -it / 8 } + fadeOut(tween(100)))
                        }
                    }, contentKey = { if (it is Screen.Home) "home" else it.toString() }, label = "nav") { cur ->
                        when (cur) {
                            is Screen.Home -> places.SaveableStateProvider("home") { io.github.simbridge.ui.HomeScreen(core, cur.tab,
                                onTab = { open(Screen.Home(it)) },
                                onOpenChat = { k, a -> open(Screen.Chat(k, a)) },
                                onNewChat = { open(Screen.NewChat) },
                                onTool = { open(Screen.Tool(it)) },
                                onRemote = { open(Screen.Remote) },
                                onSettingsSection = { open(Screen.Settings(it)) },
                                onDial = { open(Screen.Dialer(it)) },
                                onBlocked = { open(Screen.Blocked) },
                                onRecorded = { open(Screen.Transcript(it)) }) }
                            is Screen.Tool -> io.github.simbridge.ui.SimPhoneScreen(core, cur.tool,
                                onTool = { t -> if (t == null) back() else open(Screen.Tool(t)) },
                                onDial = { open(Screen.Dialer(it)) },
                                onRemote = { open(Screen.Remote) })
                            Screen.Remote -> if (!BuildConfig.PLAY) io.github.simbridge.ui.RemoteScreen(core) { back() }
                            is Screen.Dialer -> io.github.simbridge.ui.DialerScreen(core, cur.number) { back() }
                            is Screen.Chat -> ChatScreen(core, cur.key, cur.address, cur.draft, { open(Screen.Settings(io.github.simbridge.ui.Sections.ALERTS)) }) { back() }
                            Screen.NewChat -> NewChatScreen(core, { back() }) { k, a -> open(Screen.Chat(k, a)) }
                            is Screen.Settings -> SettingsScreen(core, cur.section,
                                onSection = { sec -> if (sec == null) back() else open(Screen.Settings(sec)) },
                                onTool = { open(Screen.Tool(it)) }, onBlocked = { open(Screen.Blocked) })
                            Screen.Blocked -> io.github.simbridge.ui.BlockedScreen(core) { back() }
                            is Screen.Transcript -> if (!BuildConfig.PLAY) io.github.simbridge.ui.TranscriptScreen(cur.name) { back() }
                        }
                    }
                }
                // Over the app, so that it covers every page.
                if (BuildConfig.PLAY && !AppLock.locked) io.github.simbridge.ui.DemoCallLayer()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Recents.apply(this)
        if (!LinkService.micReady) LinkService.start(this, fromUi = true)
        LinkApp.core(this).checkNow()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        fun show(next: Screen) { lastTab = io.github.simbridge.ui.Tabs.MESSAGES; stack.clear(); screen.value = next }
        if (intent.action == Intent.ACTION_VIEW && intent.data?.scheme == "simbridge") {
            pendingPair.value = PairedGateway.parse(intent.data.toString())
            return
        }
        intent.getStringExtra(EXTRA_KEY)?.let { key ->
            val address = LinkApp.core(this).store.thread(key).lastOrNull()?.address ?: return@let
            show(Screen.Chat(key, address))
        }
        if (intent.action == Intent.ACTION_SENDTO || intent.action == Intent.ACTION_SEND) {
            val number = intent.data?.schemeSpecificPart?.substringBefore('?')?.trim()
                ?.split(',', ';')?.firstOrNull()?.trim()
            val body = intent.getStringExtra("sms_body") ?: intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
            show(if (!number.isNullOrBlank()) Screen.Chat(MessageStore.keyOf(number), number, body) else Screen.NewChat)
        }
    }

    private fun askPermissions() {
        val wanted = PERMISSIONS.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) permissions.launch(wanted.toTypedArray())
    }

    companion object {
        const val EXTRA_KEY = "key"

        val PERMISSIONS = if (BuildConfig.PLAY) listOf(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE, Manifest.permission.NEARBY_WIFI_DEVICES,
            "android.permission.ACCESS_LOCAL_NETWORK",
        ) else listOf(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE, Manifest.permission.NEARBY_WIFI_DEVICES,
            "android.permission.ACCESS_LOCAL_NETWORK", Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
    }
}
