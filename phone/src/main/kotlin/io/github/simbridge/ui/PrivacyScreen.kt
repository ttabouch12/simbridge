package io.github.simbridge.ui

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.view.WindowInsetsController
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import io.github.simbridge.AppLock
import io.github.simbridge.BuildConfig
import io.github.simbridge.LinkCore
import io.github.simbridge.Prefs
import io.github.simbridge.R
import io.github.simbridge.Recents
import io.github.simbridge.Wipe
import io.github.sparkcyf.voicesipagent.voice.PinGuard
import io.github.sparkcyf.voicesipagent.voice.PinHash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** With an own PIN the fingerprint is only a shortcut; without one the phone's own lock is the other way in. */
private fun authenticators(prefs: Prefs) = if (prefs.lockPin.isBlank()) BIOMETRIC_STRONG or DEVICE_CREDENTIAL else BIOMETRIC_STRONG

private fun canAsk(a: Activity, prefs: Prefs) = a.getSystemService(BiometricManager::class.java)
    .canAuthenticate(authenticators(prefs)) == BiometricManager.BIOMETRIC_SUCCESS

private const val LIGHT_BARS = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS

/** Covers the whole app, also its dialogs: its own window on top. */
@Composable
fun LockScreen(core: LinkCore) {
    val a = Guard.activity(LocalContext.current) ?: return
    val prefs = core.prefs
    val hasPin = remember { prefs.lockPin.isNotBlank() }
    val finger = remember { canAsk(a, prefs) }
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var wait by remember { mutableStateOf(0L) }
    val cancel = remember { CancellationSignal() }
    DisposableEffect(Unit) { onDispose { cancel.cancel() } }

    fun ask() {
        if (!finger) return
        BiometricPrompt.Builder(a).setTitle(a.getString(R.string.lock_title))
            .setAllowedAuthenticators(authenticators(prefs))
            .apply { if (hasPin) setNegativeButton(a.getString(R.string.lock_use_pin), a.mainExecutor) { _, _ -> } }
            .build().authenticate(cancel, a.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { prefs.lockState = PinGuard.State(); AppLock.unlock() }
            })
    }
    fun submit() {
        if (busy || pin.length < 4) return   // during a wait too: the wipe PIN still works
        busy = true
        val typed = pin
        scope.launch {
            val r = withContext(Dispatchers.Default) { AppLock.check(a, prefs, typed) }
            pin = ""; wrong = r == PinGuard.Entry.WRONG
            when (r) {
                PinGuard.Entry.OK -> { cancel.cancel(); AppLock.unlock() }
                PinGuard.Entry.WIPE -> Wipe.run(core, both = true)   // stays busy: the app closes by itself
                PinGuard.Entry.WRONG, PinGuard.Entry.WAIT -> busy = false
            }
        }
    }
    LaunchedEffect(Unit) {
        // The phone's own lock was removed and there is no PIN: nothing left to ask for.
        if (!hasPin && !finger) { AppLock.unlock(); return@LaunchedEffect }
        ask()
        while (true) { wait = (AppLock.waitLeft(a, prefs) + 999) / 1000; delay(500) }
    }
    Dialog({ a.moveTaskToBack(true) }, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // The clock and icons at the top follow the theme, as in the app itself.
        val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        (LocalView.current.parent as? DialogWindowProvider)?.window?.let { w ->
            SideEffect { w.insetsController?.setSystemBarsAppearance(if (light) LIGHT_BARS else 0, LIGHT_BARS) }
        }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { if (hasPin && !finger) { delay(300); runCatching { focus.requestFocus() } } }
        // The field is off while a PIN is checked, which drops the focus: give it back.
        LaunchedEffect(busy) { if (!busy && wrong) { delay(50); runCatching { focus.requestFocus() } } }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(32.dp),
                Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Icon(Icons.Filled.Lock, null, Modifier.size(48.dp), MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.lock_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                if (hasPin) {
                    PinField(pin, stringResource(R.string.lock_pin), Modifier.widthIn(max = 320.dp).focusRequester(focus), enabled = !busy, onDone = ::submit) { pin = it; wrong = false }
                    if (wait > 0) Text(stringResource(R.string.lock_wait, wait.toInt()), color = MaterialTheme.colorScheme.error)
                    else if (wrong) Text(stringResource(R.string.lock_wrong), color = MaterialTheme.colorScheme.error)
                    Button(::submit, enabled = !busy && pin.length >= 4) { Text(stringResource(R.string.lock_unlock)) }
                }
                if (finger) TextButton(::ask) { Text(stringResource(if (hasPin) R.string.lock_use_finger else R.string.lock_unlock)) }
            }
        }
    }
}

@Composable
private fun PinField(value: String, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onDone: () -> Unit = {}, set: (String) -> Unit) =
    OutlinedTextField(value, { set(it.filter(Char::isDigit).take(12)) }, modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
        label = { Text(label) }, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }))

/** Asks for a new PIN twice. [refuse] returns the reason a PIN can't be used, or null. It runs on a worker thread. */
@Composable
private fun NewPin(title: String, text: String, min: Int, refuse: (String) -> Int?, onClose: () -> Unit, onSet: (String) -> Unit) {
    var one by remember { mutableStateOf("") }
    var two by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = onClose, title = { Text(title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text)
            PinField(one, stringResource(R.string.lock_new_pin, min)) { one = it; error = null }
            PinField(two, stringResource(R.string.lock_again)) { two = it; error = null }
            error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        TextButton({
            if (one != two) { error = R.string.lock_differ; return@TextButton }
            busy = true
            scope.launch {
                val no = withContext(Dispatchers.Default) { refuse(one) }
                busy = false
                if (no != null) error = no else { onSet(one); onClose() }
            }
        }, enabled = !busy && one.length >= min && two.length >= min) { Text(stringResource(R.string.save)) }
    }, dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } })
}

/** Settings > Privacy > App lock: who can open SimBridge and change things on the SIM phone. */
@Composable
internal fun LockPage(core: LinkCore) {
    val a = Guard.activity(LocalContext.current) ?: return
    val prefs = core.prefs
    val scope = rememberCoroutineScope()
    var lock by remember { mutableStateOf(prefs.appLock) }
    var after by remember { mutableStateOf(prefs.lockAfterSec) }
    var erase by remember { mutableStateOf(prefs.eraseAfterWrong) }
    var pinSet by remember { mutableStateOf(prefs.lockPin.isNotBlank()) }
    var ask by remember { mutableStateOf(false) }
    var hide by remember { mutableStateOf(prefs.hideScreen) }
    var recents by remember { mutableStateOf(prefs.hideFromRecents) }
    var controls by remember { mutableStateOf(prefs.lockControls) }
    val wipeSet = prefs.wipePin.isNotBlank()
    fun turnOn() { lock = true; prefs.appLock = true; AppLock.shield(a) }
    Group(null, rows(
        { GroupSwitch(stringResource(R.string.lock_switch), lock, stringResource(R.string.lock_card_text)) { on ->
            when {
                !on -> { lock = false; prefs.appLock = false; AppLock.shield(a) }
                pinSet || canAsk(a, prefs) -> turnOn()
                else -> ask = true    // no screen lock on this phone: SimBridge needs its own PIN
            }
        } },
        if (!lock) null else ({ GroupChoice(stringResource(R.string.lock_after)) { ChipRow {
            listOf(0 to R.string.lock_now, 60 to R.string.lock_1m, 1800 to R.string.lock_30m).forEach { (s, label) ->
                FilterChip(after == s, { after = s; prefs.lockAfterSec = s }, { Text(stringResource(label)) })
            }
        } } }),
        if (!lock) null else ({ GroupRow(null, stringResource(if (pinSet) R.string.lock_change_pin else R.string.lock_add_pin), onClick = { ask = true }, opens = false,
            // The wipe PIN is typed where the PIN is, so it needs one.
            trailing = if (!pinSet || wipeSet) null else ({ TextButton({
                prefs.lockPin = ""; pinSet = false
                if (!canAsk(a, prefs)) { lock = false; prefs.appLock = false }
            }) { Text(stringResource(R.string.remove)) } })) }),
        if (!lock || !pinSet) null else ({ GroupSwitch(stringResource(R.string.lock_erase), erase, stringResource(R.string.lock_erase_n), lines = 6) { erase = it; prefs.eraseAfterWrong = it } }),
    ))
    Group(null, rows(
        { GroupSwitch(stringResource(R.string.hide_switch), hide, stringResource(R.string.hide_text)) { hide = it; prefs.hideScreen = it; AppLock.shield(a) } },
        { GroupSwitch(stringResource(R.string.recents_switch), recents, stringResource(R.string.recents_text)) { recents = it; prefs.hideFromRecents = it; Recents.apply(a) } },
        if (BuildConfig.PLAY) null else ({ GroupSwitch(stringResource(R.string.guard_switch), controls, stringResource(R.string.guard_card_text)) { controls = it; prefs.lockControls = it } }),
    ))
    if (ask) NewPin(stringResource(R.string.lock_add_pin), stringResource(R.string.lock_pin_text), 4,
        { if (PinHash.matches(it, prefs.wipePin)) R.string.lock_same else null }, { ask = false }) { p ->
        scope.launch { prefs.lockPin = withContext(Dispatchers.Default) { PinHash.make(p) }; prefs.lockState = PinGuard.State(); pinSet = true; turnOn() }
    }
}

/** Settings > Privacy > Erase: the wipe PIN, wiping by text, and erasing now. */
@Composable
internal fun WipePage(core: LinkCore) {
    val prefs = core.prefs
    val scope = rememberCoroutineScope()
    var wipeSet by remember { mutableStateOf(prefs.wipePin.isNotBlank()) }
    var byText by remember { mutableStateOf(prefs.wipeByText) }
    var ask by remember { mutableStateOf("") }   // which dialog is open
    val seen by core.control.status.collectAsState()   // looks again when the SIM phone answers
    val unsent = remember(seen, wipeSet, byText) { wipeSet && prefs.wipeUnsent }
    Text(stringResource(R.string.wipe_text) + " " + stringResource(R.string.wipe_all_texts), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium)
    if (unsent) Notice(Icons.Filled.DeleteForever, stringResource(R.string.wipe_title), stringResource(R.string.wipe_pending))
    Group(null, rows(
        { GroupRow(Icons.Filled.Lock, stringResource(if (wipeSet) R.string.wipe_change else R.string.wipe_set), stringResource(R.string.wipe_pin_sub), Tint.Amber,
            { ask = if (wipeSet || (prefs.lockPin.isNotBlank() && prefs.appLock)) "wipe" else "needpin" }, opens = false,
            trailing = if (!wipeSet) null else ({ TextButton({ prefs.wipePin = ""; wipeSet = false; core.control.setWipePin() }) { Text(stringResource(R.string.remove)) } })) },
        if (!wipeSet || BuildConfig.PLAY) null else ({ GroupSwitch(stringResource(R.string.wipe_sms), byText, stringResource(R.string.wipe_sms_n), lines = 6) {
            byText = it; prefs.wipeByText = it; core.control.setWipePin() } }),
        { GroupRow(Icons.Filled.DeleteForever, stringResource(R.string.wipe_now), null, Status.bad(), { ask = "now" }, opens = false) },
    ))
    when (ask) {
        "wipe" -> NewPin(stringResource(R.string.wipe_set), stringResource(R.string.wipe_pin_text), 6,
            { if (PinHash.matches(it, prefs.lockPin)) R.string.lock_same else null }, { ask = "" }) { p ->
            scope.launch { prefs.wipePin = withContext(Dispatchers.Default) { PinHash.make(p) }; wipeSet = true; core.control.setWipePin() }
        }
        "needpin" -> AlertDialog({ ask = "" }, title = { Text(stringResource(R.string.wipe_set)) }, text = { Text(stringResource(R.string.wipe_need_pin)) },
            confirmButton = { TextButton({ ask = "" }) { Text(stringResource(R.string.ok)) } })
        "now" -> {
            var both by remember { mutableStateOf(true) }
            AlertDialog({ ask = "" }, title = { Text(stringResource(R.string.wipe_now_q)) }, text = {
                Column { Text(stringResource(R.string.wipe_now_text)); SwitchLine(stringResource(R.string.wipe_both), both) { both = it } }
            }, confirmButton = { TextButton({ ask = ""; Wipe.run(core, both) }) { Text(stringResource(R.string.wipe_now), color = MaterialTheme.colorScheme.error) } },
                dismissButton = { TextButton({ ask = "" }) { Text(stringResource(R.string.cancel)) } })
        }
    }
}

/**
 * Settings > Privacy > Old texts and calls. Two settings that look alike but aren't: texts can live on
 * the SIM phone only and come back from there; auto-delete also takes transcripts and recordings.
 */
@Composable
internal fun OldPage(core: LinkCore) {
    val prefs = core.prefs
    var keep by remember { mutableStateOf(prefs.keepMessagesDays) }
    var days by remember { mutableStateOf(prefs.autoDeleteDays) }
    var pick by remember { mutableStateOf<Int?>(null) }
    fun apply(d: Int) { days = d; prefs.autoDeleteDays = d; io.github.simbridge.AutoDelete.run(core) }
    Group(null, rows(
        { GroupChoice(stringResource(R.string.msg_keep_title), stringResource(R.string.msg_keep_text)) {
            ChipRow(Modifier.padding(top = 8.dp)) {
                listOf(0 to R.string.keep_all, 365 to R.string.keep_1y, 90 to R.string.keep_3m, 30 to R.string.keep_1m).forEach { (d, label) ->
                    FilterChip(keep == d, { keep = d; prefs.keepMessagesDays = d; core.store.applyRetention(d) }, { Text(stringResource(label)) })
                }
            }
        } },
        { GroupChoice(stringResource(R.string.auto_title), stringResource(R.string.auto_text)) {
            ChipRow(Modifier.padding(top = 8.dp)) {
                listOf(0 to R.string.auto_never, 1 to R.string.auto_1d, 7 to R.string.auto_1w, 30 to R.string.keep_1m, 90 to R.string.keep_3m).forEach { (d, label) ->
                    FilterChip(days == d, { if (d == 0) apply(0) else if (d != days) pick = d }, { Text(stringResource(label)) })
                }
            }
        } },
    ))
    pick?.let { d ->
        AlertDialog({ pick = null }, title = { Text(stringResource(R.string.auto_q)) }, text = { Text(stringResource(R.string.auto_q_text)) },
            confirmButton = { TextButton({ apply(d); pick = null }) { Text(stringResource(R.string.auto_yes)) } },
            dismissButton = { TextButton({ pick = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
