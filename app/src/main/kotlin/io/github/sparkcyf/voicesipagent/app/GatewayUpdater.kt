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

    private fun current(ctx: Context) =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "0"

    /**
     * Updates if a newer release exists. [force]: now, even if checked today (a main phone asked).
     * [privileged] runs a Shizuku action and returns its text, or null when Shizuku isn't running.
     * [say] tells the main phones what is happening.
     */
    fun check(ctx: Context, force: Boolean, privileged: (String, String) -> String?, beta: Boolean? = null, say: (String) -> Unit = {}) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // A main phone on the beta channel brings the SIM phone along; remembered for daily checks.
        if (beta != null) p.edit().putBoolean("beta", beta).apply()
        if (!force && (!autoEnabled(ctx) || System.currentTimeMillis() - p.getLong("at", 0) < 86_400_000L)) return
        if (running) return
        running = true
        Thread({
            try {
                p.edit().putLong("at", System.currentTimeMillis()).apply()
                val rel = GitHubRelease.newest(beta = p.getBoolean("beta", false))
                val mine = current(ctx)
                if (!GitHubRelease.newer(rel.version, mine)) { if (force) say("✅ SIM phone already has SimBridge Gateway $mine."); return@Thread }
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
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("installing", rel.version).apply()
                val r = privileged("self-update", apk.absolutePath)
                if (r == null || r.startsWith("error")) {
                    AppLog.w("update: Shizuku install unavailable ($r), using the package installer")
                    commit(ctx, apk)
                }
                // On success the app is replaced and restarts (MY_PACKAGE_REPLACED).
            } catch (e: Exception) {
                AppLog.w("update: gateway update failed: ${e.message}")
                done(ctx, ctx.getString(R.string.update_failed), e.message ?: "")
                say("⚠️ SIM phone update failed: ${e.message}")
            } finally { running = false }
        }, "gateway-update").start()
    }

    private const val NOTE = 78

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
        p.edit().remove("installing").apply()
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
        when (val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // First update without Shizuku: one tap on the SIM phone.
                @Suppress("DEPRECATION") val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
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
                val why = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: st.toString()
                AppLog.w("update: gateway install failed: $why")
                done(ctx, ctx.getString(R.string.update_failed), why)
            }
        }
    }
}

/** The package installer's answer for a gateway update. */
class GatewayUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = GatewayUpdater.result(context, intent)
}
