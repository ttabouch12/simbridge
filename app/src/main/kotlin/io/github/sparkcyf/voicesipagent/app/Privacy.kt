package io.github.sparkcyf.voicesipagent.app

import android.app.ActivityManager
import android.content.Context
import android.provider.Telephony
import io.github.sparkcyf.voicesipagent.voice.PinHash
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Private mode and the wipe PIN, both set on the main phone. */
object Privacy {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("privacy", Context.MODE_PRIVATE)

    /** Private mode: no text forwarding, iPhone link, update or internet checks. Their settings are kept. */
    fun on(ctx: Context) = prefs(ctx).getBoolean("private", false)

    /** Returns what is stored now, for the main phone to compare. */
    fun set(ctx: Context, o: JSONObject): JSONObject {
        val e = prefs(ctx).edit()
        val answer = JSONObject().put("op", "privacy-ok")
        if (o.has("private")) { e.putBoolean("private", o.optBoolean("private")); answer.put("private", o.optBoolean("private")) }
        if (o.has("wipePin")) {
            e.putString("wipe_pin", o.optString("wipePin").take(200)).putBoolean("wipe_by_text", o.optBoolean("wipeByText"))
            answer.put("wipePin", o.optString("wipePin")).put("wipeByText", o.optBoolean("wipeByText"))
        }
        e.commit()
        return answer
    }

    fun wipeByText(ctx: Context) = prefs(ctx).getBoolean("wipe_by_text", false) && !prefs(ctx).getString("wipe_pin", "").isNullOrBlank()

    private var fails = 0
    private var lockedUntil = 0L

    /** "SB <wipe PIN> wipe" from any phone. Five wrong PINs lock it for an hour, apart from the other text commands. */
    fun isWipeText(ctx: Context, pin: String): Boolean {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        if (now < lockedUntil) return false
        if (PinHash.matches(pin, p.getString("wipe_pin", "")!!)) return true
        if (++fails >= 5) { fails = 0; lockedUntil = now + 3_600_000L; AppLog.w("wipe text locked for an hour (wrong PIN 5 times)") }
        return false
    }

    private val wiping = AtomicBoolean()

    /**
     * Erases everything SimBridge has on this phone, and tells the main phones to do the same.
     * [replyTo]: the number that asked by text, told what happened.
     */
    fun wipe(ctx: Context, control: GatewayControl, replyTo: String? = null) {
        if (!wiping.compareAndSet(false, true)) return
        Thread({
            val done = CountDownLatch(1)
            val ok = AtomicBoolean()
            val sent = control.sendWipe { r -> ok.set(r); done.countDown() }
            if (sent) done.await(6, TimeUnit.SECONDS)
            replyTo?.let { SmsCommands.send(ctx, it, "SimBridge: SIM phone erased. Main phone " + if (ok.get()) "erased." else "NOT reached.") }
            // Copies outside the app's own storage first: clearing the app's data ends this process.
            if (!BuildConfig.PLAY) runCatching { BackupServer.folders(ctx).forEach { it.deleteRecursively() } }
            // Android only lets the default SMS app delete texts.
            if (Telephony.Sms.getDefaultSmsPackage(ctx) == ctx.packageName) {
                runCatching { ctx.contentResolver.delete(Telephony.Sms.CONTENT_URI, null, null) }
                runCatching { ctx.contentResolver.delete(Telephony.Mms.CONTENT_URI, null, null) }
            }
            if (replyTo != null) Thread.sleep(3000)   // let the reply leave
            if (!ctx.getSystemService(ActivityManager::class.java).clearApplicationUserData()) {
                AppLog.w("wipe: Android refused to clear the app's data")
                wiping.set(false)
            }
        }, "wipe").start()
    }
}
