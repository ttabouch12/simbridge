package io.github.sparkcyf.voicesipagent.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.sparkcyf.voicesipagent.app.ui.PageScaffold
import io.github.sparkcyf.voicesipagent.app.ui.Panel
import io.github.sparkcyf.voicesipagent.app.ui.SwitchLine
import io.github.sparkcyf.voicesipagent.voice.PinGuard
import io.github.sparkcyf.voicesipagent.voice.PinHash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The optional lock of SimBridge Gateway's own screens (settings, log, pairing code). Calls, texts and
 * the call screen go on as usual while it is locked.
 */
object GatewayLock : Application.ActivityLifecycleCallbacks {
    var locked by mutableStateOf(false); private set
    private var leftAt = -1L
    private var unlockedAt = 0L

    private fun p(ctx: Context) = ctx.getSharedPreferences("privacy", Context.MODE_PRIVATE)
    fun on(ctx: Context) = p(ctx).getBoolean("lock_on", false)
    fun setOn(ctx: Context, v: Boolean) { p(ctx).edit().putBoolean("lock_on", v).apply() }
    fun after(ctx: Context) = p(ctx).getInt("lock_after", 0)
    fun setAfter(ctx: Context, sec: Int) { p(ctx).edit().putInt("lock_after", sec).apply() }
    fun hasPin(ctx: Context) = pin(ctx).isNotBlank()
    private fun pin(ctx: Context) = p(ctx).getString("lock_pin", "").orEmpty()
    fun setPin(ctx: Context, hash: String) { p(ctx).edit().putString("lock_pin", hash).apply(); save(ctx, PinGuard.State()) }
    fun isWipePin(ctx: Context, typed: String) = PinHash.matches(typed, p(ctx).getString("wipe_pin", "").orEmpty())

    private fun state(ctx: Context) = p(ctx).run { PinGuard.State(getInt("lock_fails", 0), getLong("lock_wait", 0), getLong("lock_until", 0), getInt("lock_boot", 0)) }
    private fun save(ctx: Context, s: PinGuard.State) {
        if (s != state(ctx)) p(ctx).edit().putInt("lock_fails", s.fails).putLong("lock_wait", s.ms).putLong("lock_until", s.until).putInt("lock_boot", s.boot).commit()
    }
    private fun boot(ctx: Context) = Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, 0)

    fun waitLeft(ctx: Context): Long = PinGuard.left(state(ctx), SystemClock.elapsedRealtime(), boot(ctx)).let { (s, left) -> save(ctx, s); left }

    /** Slow on purpose: call it from a worker thread. */
    fun check(ctx: Context, typed: String): PinGuard.Entry {
        val (e, s) = PinGuard.check(typed, pin(ctx), p(ctx).getString("wipe_pin", "").orEmpty(), state(ctx), SystemClock.elapsedRealtime(), boot(ctx))
        save(ctx, s)
        return e
    }

    fun install(app: Application) { locked = on(app); app.registerActivityLifecycleCallbacks(this) }
    fun unlock(ctx: Context) { unlockedAt = SystemClock.elapsedRealtime(); locked = false; save(ctx, PinGuard.State()) }

    /** No picture of the settings in the recent apps while the lock is on. */
    fun shield(a: Activity) { if (Build.VERSION.SDK_INT >= 33) a.setRecentsScreenshotEnabled(!on(a)) }

    /** The phone's own lock counts only while there is no PIN here. */
    private fun authenticators(ctx: Context) = if (hasPin(ctx)) BIOMETRIC_STRONG else BIOMETRIC_STRONG or DEVICE_CREDENTIAL
    fun canAsk(ctx: Context) = ctx.getSystemService(BiometricManager::class.java).canAuthenticate(authenticators(ctx)) == BiometricManager.BIOMETRIC_SUCCESS

    fun ask(a: Activity, cancel: CancellationSignal) {
        if (!canAsk(a)) return
        BiometricPrompt.Builder(a).setTitle(a.getString(R.string.lock_title)).setAllowedAuthenticators(authenticators(a))
            .apply { if (hasPin(a)) setNegativeButton(a.getString(R.string.lock_use_pin), a.mainExecutor) { _, _ -> } }
            .build().authenticate(cancel, a.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) = unlock(a)
            })
    }

    override fun onActivityCreated(a: Activity, s: Bundle?) { if (a is MainActivity) shield(a) }
    override fun onActivityStarted(a: Activity) {
        if (a !is MainActivity) return
        val now = SystemClock.elapsedRealtime()
        if (!on(a)) locked = false
        else if (leftAt >= 0 && now - unlockedAt > 1500 && now - leftAt >= after(a) * 1000L) locked = true
    }
    override fun onActivityStopped(a: Activity) {
        if (a is MainActivity) leftAt = if (a.isChangingConfigurations) -1L else SystemClock.elapsedRealtime()
    }
    override fun onActivityResumed(a: Activity) = Unit
    override fun onActivityPaused(a: Activity) = Unit
    override fun onActivitySaveInstanceState(a: Activity, s: Bundle) = Unit
    override fun onActivityDestroyed(a: Activity) = Unit
}

/** Shown instead of every page while locked. */
@Composable
fun GatewayLockScreen(a: Activity, rt: GatewayRuntime) {
    val hasPin = remember { GatewayLock.hasPin(a) }
    val finger = remember { GatewayLock.canAsk(a) }
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var wait by remember { mutableStateOf(0L) }
    val focus = remember { FocusRequester() }
    val cancel = remember { CancellationSignal() }
    DisposableEffect(Unit) { onDispose { cancel.cancel() } }
    fun submit() {
        if (busy || pin.length < 4) return
        busy = true
        val typed = pin
        scope.launch {
            val r = withContext(Dispatchers.Default) { GatewayLock.check(a, typed) }
            pin = ""; wrong = r == PinGuard.Entry.WRONG
            when (r) {
                PinGuard.Entry.OK -> GatewayLock.unlock(a)
                PinGuard.Entry.WIPE -> Privacy.wipe(a.applicationContext, rt.control)   // stays busy: the app closes by itself
                else -> busy = false
            }
        }
    }
    LaunchedEffect(Unit) {
        // The phone's own lock was removed and there is no PIN: nothing left to ask for.
        if (!hasPin && !finger) { GatewayLock.unlock(a); return@LaunchedEffect }
        GatewayLock.ask(a, cancel)
        while (true) { wait = (GatewayLock.waitLeft(a) + 999) / 1000; delay(500) }
    }
    // The field is off while a PIN is checked, which drops the focus: give it back.
    LaunchedEffect(busy) { if (hasPin && !busy && (!finger || wrong)) { delay(300); runCatching { focus.requestFocus() } } }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(32.dp),
        Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.Lock, null, Modifier.size(48.dp), MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.lock_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        if (hasPin) {
            PinField(pin, stringResource(R.string.lock_pin), Modifier.widthIn(max = 320.dp).focusRequester(focus), !busy, ::submit) { pin = it; wrong = false }
            if (wait > 0) Text(stringResource(R.string.lock_wait, wait.toInt()), color = MaterialTheme.colorScheme.error)
            else if (wrong) Text(stringResource(R.string.lock_wrong), color = MaterialTheme.colorScheme.error)
            Button(::submit, enabled = !busy && pin.length >= 4) { Text(stringResource(R.string.lock_unlock)) }
        }
        if (finger) TextButton({ GatewayLock.ask(a, cancel) }) { Text(stringResource(if (hasPin) R.string.lock_use_finger else R.string.lock_unlock)) }
    }
}

@Composable
private fun PinField(value: String, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onDone: () -> Unit = {}, set: (String) -> Unit) =
    OutlinedTextField(value, { set(it.filter(Char::isDigit).take(12)) }, modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
        label = { Text(label) }, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }))

/** App and help > App lock. */
@Composable
fun LockPage(a: Activity, onBack: () -> Unit) = PageScaffold(stringResource(R.string.lock_card), onBack) {
    var on by remember { mutableStateOf(GatewayLock.on(a)) }
    var after by remember { mutableStateOf(GatewayLock.after(a)) }
    var pinSet by remember { mutableStateOf(GatewayLock.hasPin(a)) }
    var ask by remember { mutableStateOf(false) }
    fun turn(v: Boolean) { on = v; GatewayLock.setOn(a, v); GatewayLock.shield(a) }
    Panel {
        SwitchLine(stringResource(R.string.lock_switch), on, stringResource(R.string.gw_lock_text)) { v ->
            if (v && !pinSet && !GatewayLock.canAsk(a)) ask = true else turn(v)
        }
        if (on) {
            Text(stringResource(R.string.lock_after), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to R.string.lock_now, 60 to R.string.lock_1m, 1800 to R.string.lock_30m).forEach { (s, label) ->
                    FilterChip(after == s, { after = s; GatewayLock.setAfter(a, s) }, { Text(stringResource(label)) })
                }
            }
            Row {
                TextButton({ ask = true }) { Text(stringResource(if (pinSet) R.string.lock_change_pin else R.string.lock_add_pin)) }
                if (pinSet) TextButton({ GatewayLock.setPin(a, ""); pinSet = false; if (!GatewayLock.canAsk(a)) turn(false) }) { Text(stringResource(R.string.remove)) }
            }
        }
    }
    if (ask) NewPin(a, { ask = false }) { pinSet = true; turn(true) }
}

@Composable
private fun NewPin(a: Activity, onClose: () -> Unit, onSet: () -> Unit) {
    var one by remember { mutableStateOf("") }
    var two by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = onClose, title = { Text(stringResource(R.string.lock_add_pin)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.lock_pin_text))
            PinField(one, stringResource(R.string.lock_new_pin, 4)) { one = it; error = null }
            PinField(two, stringResource(R.string.lock_again)) { two = it; error = null }
            error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        TextButton({
            if (one != two) { error = R.string.lock_differ; return@TextButton }
            busy = true
            scope.launch {
                val hash = withContext(Dispatchers.Default) { if (GatewayLock.isWipePin(a, one)) null else PinHash.make(one) }
                busy = false
                if (hash == null) error = R.string.lock_same else { GatewayLock.setPin(a, hash); onSet(); onClose() }
            }
        }, enabled = !busy && one.length >= 4 && two.length >= 4) { Text(stringResource(R.string.save)) }
    }, dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } })
}