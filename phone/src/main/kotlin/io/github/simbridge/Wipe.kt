package io.github.simbridge

import android.app.ActivityManager
import android.content.Context
import android.provider.CallLog
import android.provider.Telephony
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Erases everything SimBridge has on this phone, without asking: texts, transcripts, recordings,
 * the pairing keys and every setting. Started by the wipe PIN on the lock screen, by "Erase now",
 * or by the SIM phone when it got the wipe text.
 */
object Wipe {
    private val running = AtomicBoolean()

    /** [both]: tell the SIM phone to erase itself too, if the link is up. */
    fun run(core: LinkCore, both: Boolean) {
        if (!running.compareAndSet(false, true)) return
        val ctx = core.context.applicationContext
        Thread({
            val told = CountDownLatch(1)
            if (!both || !core.control.wipeSimPhone { told.countDown() }) told.countDown()
            // Copies outside the app's own storage first: clearing the app's data ends this process.
            runCatching { Recordings.list(ctx).forEach { r -> runCatching { ctx.contentResolver.delete(r.uri, null, null) } } }
            if (!BuildConfig.PLAY) {
                if (SystemSms.permitted(ctx)) {
                    runCatching { ctx.contentResolver.delete(Telephony.Sms.CONTENT_URI, null, null) }
                    runCatching { ctx.contentResolver.delete(Telephony.Mms.CONTENT_URI, null, null) }
                }
                runCatching { ctx.contentResolver.delete(CallLog.Calls.CONTENT_URI,
                    "${CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME} LIKE ?", arrayOf("${ctx.packageName}/%")) }
            }
            told.await(4, TimeUnit.SECONDS)
            // Also removes the Keystore keys, so nothing left on the flash can be opened again.
            if (!ctx.getSystemService(ActivityManager::class.java).clearApplicationUserData()) {
                Log.w("wipe: Android refused to clear the app's data")
                running.set(false)
            }
        }, "wipe").start()
    }
}
