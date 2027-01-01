package io.github.sparkcyf.voicesipagent.app

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

class MainActivity : DialerRoleActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()   // status bar icons follow light and dark
        super.onCreate(savedInstanceState)
        val runtime = GatewayRuntime.get(this)
        GatewayService.start(this)
        setContent {
            GatewayTheme {
                val message by roleMessage.collectAsState()
                // The open pages, first page first: back goes to the page you came from, at the same place.
                var path by rememberSaveable { mutableStateOf(if (SetupGuide.wanted(runtime)) "HOME,GUIDE" else "HOME") }
                val pages = rememberSaveableStateHolder()
                val open: (GwPage) -> Unit = { p -> if (p.name !in path.split(',')) path += "," + p.name }
                val back: () -> Unit = { val old = path.substringAfterLast(','); path = path.substringBeforeLast(','); pages.removeState(old) }
                val dialer = remember { DialerActions(::requestDialer, ::switchDialer, ::chooseDialerInSettings, ::cancelDialerChange, ::setTakeoverFromUi) }
                BackHandler(enabled = ',' in path) { back() }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    if (GatewayLock.locked) GatewayLockScreen(this@MainActivity, runtime)
                    else Crossfade(path.substringAfterLast(','), label = "page") { p ->
                        pages.SaveableStateProvider(p) {
                            when (GwPage.valueOf(p)) {
                                GwPage.HOME -> HomeScreen(runtime, dialer, open)
                                GwPage.GUIDE -> SetupGuidePage(runtime, { open(GwPage.DEMO) }) { SetupGuide.close(runtime.app); back() }
                                GwPage.DEMO -> DemoPage(back)
                                GwPage.PHONES -> PhonesPage(runtime, open, back)
                                GwPage.IPHONE -> IPhonePage(runtime, back)
                                GwPage.APPS -> SipAppsPage(runtime, back)
                                GwPage.POWER -> PowerPage(runtime, back)
                                GwPage.DIAG -> CheckPage(runtime, dialer, message, open, back)
                                GwPage.LOG -> LogPage(runtime, back)
                                GwPage.ADVANCED -> AppPage(runtime, open, back)
                                GwPage.LOCK -> LockPage(this@MainActivity, back)
                                GwPage.CALLS -> CallsPage(runtime, dialer, message, back)
                                GwPage.SERVER -> ServerPage(runtime, back)
                            }
                        }
                    }
                }
            }
        }
    }
}
