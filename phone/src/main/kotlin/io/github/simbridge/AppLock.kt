package io.github.simbridge

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.sparkcyf.voicesipagent.voice.PinHash

/**
 * The optional app lock: SimBridge asks for the fingerprint (or its own PIN) when it is opened
 * after [Prefs.lockAfterSec] in the background. Calls still ring and can be answered while locked.
 */
object AppLock : Application.ActivityLifecycleCallbacks {
    var locked by mutableStateOf(false); private set
    /** Nothing behind the lock was ever shown in this process, so it doesn't need to be composed yet. */
    var openedOnce by mutableStateOf(false); private set

    private var visible = 0
    private var leftAt = -1L
    private var unlockedAt = 0L

    fun install(app: Application) {
        locked = LinkApp.core(app).prefs.appLock
        openedOnce = !locked
        app.registerActivityLifecycleCallbacks(this)
    }

    fun unlock() { unlockedAt = SystemClock.elapsedRealtime(); locked = false; openedOnce = true }

    enum class Entry { OK, WRONG, WIPE }

    /** Checks a typed PIN. Slow on purpose (PBKDF2): call it from a worker thread. */
    fun check(ctx: Context, prefs: Prefs, pin: String): Entry = when {
        PinHash.matches(pin, prefs.wipePin) -> Entry.WIPE
        PinHash.matches(pin, prefs.lockPin) -> { prefs.lockFails = 0; Entry.OK }
        else -> {
            // From the fifth wrong PIN on: 30 s, 1 min, 2 min … up to an hour.
            val n = prefs.lockFails + 1
            prefs.lockFails = n
            if (n >= 5) startWait(ctx, prefs, minOf(30_000L shl minOf(n - 5, 7), 3_600_000L))
            Entry.WRONG
        }
    }

    /**
     * Counts the time since the phone started, not the clock: changing the date must not skip the wait.
     * After a restart the whole wait starts again.
     */
    private fun startWait(ctx: Context, prefs: Prefs, ms: Long) =
        prefs.setLockWait(ms, SystemClock.elapsedRealtime() + ms, bootCount(ctx))

    private fun bootCount(ctx: Context) = Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, 0)

    /** Milliseconds until the next PIN can be typed, 0 when it can be typed now. */
    fun waitLeft(ctx: Context, prefs: Prefs): Long {
        val ms = prefs.lockWaitMs
        if (ms <= 0) return 0
        if (prefs.lockBoot != bootCount(ctx)) startWait(ctx, prefs, ms)
        val left = prefs.lockUntil - SystemClock.elapsedRealtime()
        if (left > 0) return left
        prefs.setLockWait(0, 0, 0)
        return 0
    }

    /** Screenshots, screen recording and the preview in Recents, for one window. */
    fun shield(a: Activity) {
        val p = LinkApp.core(a).prefs
        if (p.hideScreen) a.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else a.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        a.setRecentsScreenshotEnabled(!p.hideScreen && !p.appLock)
    }

    override fun onActivityCreated(a: Activity, s: Bundle?) = shield(a)

    override fun onActivityStarted(a: Activity) {
        val now = SystemClock.elapsedRealtime()
        val prefs = LinkApp.core(a).prefs
        // Just unlocked: the system's fingerprint or PIN page may have covered the app.
        if (visible++ == 0 && prefs.appLock && leftAt >= 0 && now - unlockedAt > 1500 &&
            now - leftAt >= prefs.lockAfterSec * 1000L) locked = true
        if (!prefs.appLock) unlock()
    }

    override fun onActivityStopped(a: Activity) {
        visible = (visible - 1).coerceAtLeast(0)
        if (visible == 0) leftAt = if (a.isChangingConfigurations) -1L else SystemClock.elapsedRealtime()
    }

    override fun onActivityResumed(a: Activity) = Unit
    override fun onActivityPaused(a: Activity) = Unit
    override fun onActivitySaveInstanceState(a: Activity, s: Bundle) = Unit
    override fun onActivityDestroyed(a: Activity) = Unit
}
