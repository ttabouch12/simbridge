package io.github.sparkcyf.voicesipagent.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import io.github.sparkcyf.voicesipagent.voice.GitHubRelease
import java.io.File

/**
 * Keeps SimBridge Gateway up to date from GitHub releases, without anyone touching the SIM
 * phone: download the release APK, check it against SHA256SUMS.txt, then install it silently
 * through Shizuku (pm install). Without Shizuku it uses Android's package installer, which is
 * silent after the first update on Android 12+. Checks once a day, or when a main phone asks.
 */
object GatewayUpdater {
    private const val PREFS = "gateway_update"
    @Volatile private var running = false

    fun autoEnabled(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("auto", true)

    /** Beta versions too? Set here or by a main phone (whichever changed it last), kept for the daily checks. */
    fun beta(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("beta", false)
    fun setBeta(ctx: Context, on: Boolean) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("beta", on).apply()

    private fun current(ctx: Context) =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "0"

    /**
     * Updates if a newer release exists. [force]: now, even if checked today (a main phone asked).
     * [privileged] runs a Shizuku action and returns its text, or null when Shizuku isn't running.
     * [say] tells the main phones what is happening.
     */
    fun check(ctx: Context, force: Boolean, privileged: (String, String) -> String?, say: (String) -> Unit = {}) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!force && (!autoEnabled(ctx) || System.currentTimeMillis() - p.getLong("at", 0) < 86_400_000L)) return
        if (Privacy.on(ctx) || running) return
        running = true
        Thread({
            try {
                p.edit().putLong("at", System.currentTimeMillis()).apply()
                val rel = GitHubRelease.newest(beta = beta(ctx))
                val mine = current(ctx)
                if (!GitHubRelease.newer(rel.version, mine)) { if (force) say("✅ SIM phone already has SimBridge Gateway $mine."); return@Thread }
                // The main phone asks again every hour while the SIM phone is behind. After three
                // attempts at the same version that didn't replace the app, wait a day instead of
                // downloading it again and again.
                val tries = if (p.getString("installing", null) == rel.version) p.getInt("tries", 0) else 0
                if (tries >= MAX_TRIES && System.currentTimeMillis() - p.getLong("tried_at", 0) < 86_400_000L) {
                    if (force) say("⚠️ SIM phone: updating to ${rel.version} failed $tries times (${p.getString("why", "no reason given")}). Next try tomorrow, or install it by hand on the SIM phone.")
                    return@Thread
                }
                p.edit().putString("installing", rel.version).putInt("tries", if (tries >= MAX_TRIES) 1 else tries + 1)
                    .putLong("tried_at", System.currentTimeMillis()).remove("needs_tap").remove("why").apply()
                say("⬇️ SIM phone: updating SimBridge Gateway $mine → ${rel.version}…")
                show(ctx, ctx.getString(R.string.update_downloading, rel.version), 0)
                // The external files folder: the shell user (Shizuku) can read it, other apps can't.
                val dir = ctx.getExternalFilesDir("update") ?: File(ctx.cacheDir, "update")
                var last = -1
                val apk = GitHubRelease.fetchVerified(rel, "SimBridge-Gateway-${rel.version}.apk", File(dir, "gateway.apk")) { pct ->
                    if (pct != last && (pct - last >= 2 || pct == 100)) { last = pct; show(ctx, ctx.getString(R.string.update_downloading, rel.version), pct) }
                }
                checkSignature(ctx, apk)
                AppLog.i("update: installing gateway ${rel.version}")
                show(ctx, ctx.getString(R.string.update_installing, rel.version), null)
                sayHook = say
                val r = privileged("self-update", apk.absolutePath)
                if (r == null || r.startsWith("error")) {
                    AppLog.w("update: Shizuku install didn't work (${r ?: "Shizuku not running"}), using the package installer")
                    if (r != null) p.edit().putString("why", r.removePrefix("error: ")).apply()
                    commit(ctx, apk)
                }
                watch(ctx, rel.version)
                // On success the app is replaced and restarts (MY_PACKAGE_REPLACED).
            } catch (e: Exception) {
                AppLog.w("update: gateway update failed: ${e.message}")
                p.edit().putString("why", e.message ?: e.javaClass.simpleName).apply()
                done(ctx, ctx.getString(R.string.update_failed), e.message ?: "")
                say("⚠️ SIM phone update failed: ${e.message}")
            } finally { running = false }
        }, "gateway-update").start()
    }

    private const val NOTE = 78
    private const val MAX_TRIES = 3
    /** Tells the main phones about the package installer's answer, which comes later. */
    @Volatile private var sayHook: (String) -> Unit = {}

    /**
     * The package installer may never answer, or wait for a tap on the SIM phone that nobody
     * sees. After 2 minutes without the app being replaced, say so instead of showing
     * "installing" for ever.
     */
    private fun watch(ctx: Context, version: String) = Thread({
        Thread.sleep(120_000)
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getString("installing", null) != version || current(ctx) == version) return@Thread
        if (p.getBoolean("needs_tap", false)) return@Thread
        val why = p.getString("why", null) ?: "no answer from the package installer"
        AppLog.w("update: $version still not installed after 2 min ($why)")
        done(ctx, ctx.getString(R.string.update_failed), why)
        sayHook("⚠️ SIM phone update to $version didn't install: $why")
    }, "gateway-update-watch").apply { isDaemon = true; start() }

    private fun channel(ctx: Context): NotificationManager {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("update-progress", ctx.getString(R.string.update_progress_channel), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("update", ctx.getString(R.string.update_channel), NotificationManager.IMPORTANCE_HIGH))
        return nm
    }

    /** Download / install progress on the SIM phone. [pct] null = installing (no percentage). */
    private fun show(ctx: Context, title: String, pct: Int?) = runCatching {
        channel(ctx).notify(NOTE, Notification.Builder(ctx, "update-progress").setSmallIcon(R.drawable.ic_gateway)
            .setContentTitle(title).setOngoing(true).setOnlyAlertOnce(true)
            .setProgress(100, pct ?: 0, pct == null)
            .apply { if (pct != null) setContentText("$pct %") }.build())
    }

    private fun done(ctx: Context, title: String, text: String) = runCatching {
        channel(ctx).notify(NOTE, Notification.Builder(ctx, "update").setSmallIcon(R.drawable.ic_gateway)
            .setContentTitle(title).setContentText(text).setAutoCancel(true).build())
    }

    /** After the app was replaced: say which version is now installed. */
    fun afterReplace(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val v = p.getString("installing", null) ?: return
        p.edit().remove("installing").remove("tries").remove("why").remove("needs_tap").apply()
        done(ctx, ctx.getString(R.string.update_done, current(ctx)), "")
        AppLog.i("update: now on ${current(ctx)} (asked for $v)")
    }

    /** Refuses an APK that isn't this app signed with this app's key (on top of the checksum). */
    private fun checkSignature(ctx: Context, apk: File) {
        val pm = ctx.packageManager
        val flags = android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        val got = pm.getPackageArchiveInfo(apk.path, flags) ?: error("the download is not an app")
        check(got.packageName == ctx.packageName) { "the download is a different app (${got.packageName})" }
        fun digests(i: android.content.pm.SigningInfo?): Set<String> {
            val certs: Array<android.content.pm.Signature> = when {
                i == null -> emptyArray()
                i.hasMultipleSigners() -> i.apkContentsSigners
                else -> i.signingCertificateHistory
            }
            return certs.map { GitHubRelease.sha256Hex(it.toByteArray()) }.toSet()
        }
        val mine = digests(pm.getPackageInfo(ctx.packageName, flags).signingInfo)
        check(digests(got.signingInfo).any { it in mine }) { "the download is signed with a different key" }
    }

    private fun commit(ctx: Context, apk: File) {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("gateway.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            s.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, GatewayUpdateReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
        }
    }

    internal fun result(ctx: Context, i: Intent) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        when (val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // First update without Shizuku: one tap on the SIM phone.
                val confirm = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirm == null) {
                    AppLog.w("update: the package installer wants a confirmation but gave no screen")
                    p.edit().putString("why", "Android wants a confirmation on the SIM phone but showed no screen").apply()
                    return
                }
                p.edit().putBoolean("needs_tap", true).apply()
                // Nobody looks at the SIM phone: tell the main phones it needs one tap there.
                sayHook("📲 SIM phone: tap the \"Tap to update SimBridge Gateway\" notification on the SIM phone once to finish the update. Starting Shizuku avoids this.")
                channel(ctx).cancel(NOTE)
                val nm = ctx.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(NotificationChannel("update", ctx.getString(R.string.update_channel), NotificationManager.IMPORTANCE_HIGH))
                nm.notify(77, Notification.Builder(ctx, "update").setSmallIcon(R.drawable.ic_gateway)
                    .setContentTitle(ctx.getString(R.string.update_tap_title))
                    .setContentText(ctx.getString(R.string.update_tap_text))
                    .setContentIntent(PendingIntent.getActivity(ctx, 77, confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                    .setAutoCancel(true).build())
            }
            PackageInstaller.STATUS_SUCCESS -> AppLog.i("update: gateway installed")
            else -> {
                val why = "${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "failed"} ($st)"
                AppLog.w("update: gateway install failed: $why")
                p.edit().putString("why", why).apply()
                done(ctx, ctx.getString(R.string.update_failed), why)
                sayHook("⚠️ SIM phone update failed: $why")
            }
        }
    }
}

/** The package installer's answer for a gateway update. */
class GatewayUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = GatewayUpdater.result(context, intent)
}
