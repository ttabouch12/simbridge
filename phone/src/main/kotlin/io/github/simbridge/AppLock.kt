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
import io.github.sparkcyf.voicesipagent.voice.PinGuard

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

    /** Checks a typed PIN. Slow on purpose: call it from a worker thread. */
    fun check(ctx: Context, prefs: Prefs, pin: String): PinGuard.Entry {
        val (e, s) = PinGuard.check(pin, prefs.lockPin, prefs.wipePin, prefs.lockState, SystemClock.elapsedRealtime(), boot(ctx),
            if (prefs.eraseAfterWrong) ERASE_AFTER else 0)
        prefs.lockState = s
        return e
    }

    /** Milliseconds until a PIN can unlock again, 0 when it can now. */
    fun waitLeft(ctx: Context, prefs: Prefs): Long =
        PinGuard.left(prefs.lockState, SystemClock.elapsedRealtime(), boot(ctx)).let { (s, left) -> prefs.lockState = s; left }

    private fun boot(ctx: Context) = Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, 0)

    /** With [Prefs.eraseAfterWrong]: this many wrong PINs in a row erase SimBridge. */
    const val ERASE_AFTER = 10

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
