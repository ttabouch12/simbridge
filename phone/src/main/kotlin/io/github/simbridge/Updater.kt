package io.github.simbridge

import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import io.github.sparkcyf.voicesipagent.voice.GitHubRelease
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Installs SimBridge updates from GitHub without a browser: download the release APK, check it
 * against SHA256SUMS.txt, and hand it to Android's package installer. Android asks once to allow
 * installs from SimBridge; after that, updates install on their own (Android 12+ lets the app
 * that installed itself update without a prompt).
 */
object Updater {
    enum class Phase { IDLE, DOWNLOADING, INSTALLING, NEEDS_TAP, FAILED }
    data class State(val phase: Phase = Phase.IDLE, val progress: Int = 0, val error: String? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /** The APK this build updates from: the FOSS build stays FOSS. */
    private fun assetName(version: String) =
        if (BuildConfig.FLAVOR == "foss") "SimBridge-FOSS-$version.apk" else "SimBridge-$version.apk"

    /** Downloads and installs [version] in the background. Does nothing while one is running. */
    fun install(ctx: Context, version: String) {
        val p = _state.value.phase
        if (p == Phase.DOWNLOADING || p == Phase.INSTALLING) return
        val app = ctx.applicationContext
        _state.value = State(Phase.DOWNLOADING)
        Thread({
            runCatching {
                val rel = GitHubRelease.byVersion(version)
                var shown = -10
                val apk = GitHubRelease.fetchVerified(rel, assetName(rel.version), File(app.cacheDir, "update/simbridge.apk")) {
                    _state.value = State(Phase.DOWNLOADING, it)
                    if (it - shown >= 5) { shown = it; progress(app, rel.version, it) }
                }
                checkSignature(app, apk)
                progress(app, rel.version, 100)
                _state.value = State(Phase.INSTALLING, 100)
                Log.i("update: installing ${rel.version}")
                val id = commit(app, apk)
                watch(app, id, apk)
            }.onFailure {
                Log.w("update: failed", it)
                _state.value = State(Phase.FAILED, error = it.message)
                runCatching { app.getSystemService(android.app.NotificationManager::class.java).cancel(Notifier.ID_UPDATE) }
            }
        }, "updater").start()
    }

    /**
     * Refuses an APK that isn't this app signed with this app's key (or a key it rotated from), on
     * top of the checksum: a tampered release can't replace SimBridge.
     */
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

    /** Download progress in a notification, so it shows outside the app too. */
    private fun progress(ctx: Context, version: String, pct: Int) = runCatching {
        val n = Notification.Builder(ctx, Notifier.CH_ALERTS)
            .setSmallIcon(R.drawable.ic_link)
            .setContentTitle(ctx.getString(R.string.upd_progress_title, version))
            .setProgress(100, pct, false).setOngoing(pct < 100).setOnlyAlertOnce(true).build()
        ctx.getSystemService(android.app.NotificationManager::class.java).notify(Notifier.ID_UPDATE, n)
    }

    /** "Version X is available": what's new, with Install and Skip buttons. */
    fun notifyAvailable(ctx: Context, version: String, notes: String) = runCatching {
        fun action(act: String, req: Int) = PendingIntent.getBroadcast(ctx, req,
            Intent(ctx, UpdateReceiver::class.java).setAction(act).putExtra(EXTRA_VERSION, version),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(ctx, 18, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(ctx, Notifier.CH_ALERTS)
            .setSmallIcon(R.drawable.ic_link)
            .setContentTitle(ctx.getString(R.string.upd_avail_title, version))
            .setContentText(notes.lineSequence().firstOrNull().orEmpty())
            .setStyle(Notification.BigTextStyle().bigText(notes))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, ctx.getString(R.string.upd_install), action(ACTION_INSTALL, 19)).build())
            .addAction(Notification.Action.Builder(null, ctx.getString(R.string.upd_skip), action(ACTION_SKIP, 20)).build())
            .setAutoCancel(true).build()
        ctx.getSystemService(android.app.NotificationManager::class.java).notify(Notifier.ID_UPDATE, n)
    }

    const val ACTION_INSTALL = "io.github.simbridge.UPDATE_INSTALL"
    const val ACTION_SKIP = "io.github.simbridge.UPDATE_SKIP"
    const val EXTRA_VERSION = "version"

    /** No answer from the installer in this time: hand the APK to Android's own installer screen. */
    private const val STUCK_MS = 60_000L

    /**
     * Some phones never send the session's result (or send it without the confirmation screen), which
     * left the update on "installing" for ever. If nothing happened after [STUCK_MS], drop the session
     * and open the system installer with the downloaded APK instead.
     */
    private fun watch(ctx: Context, id: Int, apk: File) = Thread({
        val end = System.currentTimeMillis() + STUCK_MS
        while (System.currentTimeMillis() < end) {
            Thread.sleep(2000)
            if (_state.value.phase != Phase.INSTALLING) return@Thread
        }
        val info = runCatching { ctx.packageManager.packageInstaller.getSessionInfo(id) }.getOrNull()
        Log.w("update: no answer from the installer after ${STUCK_MS / 1000} s (session $id, active=${info?.isActive}, progress=${info?.progress}); opening the system installer")
        runCatching { ctx.packageManager.packageInstaller.abandonSession(id) }
        fallback(ctx, apk)
    }, "update-watch").apply { isDaemon = true; start() }

    /** Android's own "Update this app?" screen for [apk]: works when the session route doesn't. */
    private fun fallback(ctx: Context, apk: File) {
        if (!apk.exists()) {
            _state.value = State(Phase.FAILED, error = "the downloaded update is gone, try again")
            return
        }
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        @Suppress("DEPRECATION")
        val view = Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        tapToInstall(ctx, view, 21)
    }

    /** "Tap to install" notification opening [confirm], and the screen itself right away when we're in front. */
    private fun tapToInstall(ctx: Context, confirm: Intent, req: Int) {
        _state.value = State(Phase.NEEDS_TAP)
        val n = Notification.Builder(ctx, Notifier.CH_ALERTS)
            .setSmallIcon(R.drawable.ic_link)
            .setContentTitle(ctx.getString(R.string.upd_tap_title))
            .setContentText(ctx.getString(R.string.upd_tap_text))
            .setContentIntent(PendingIntent.getActivity(ctx, req, confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true).build()
        runCatching { ctx.getSystemService(android.app.NotificationManager::class.java).notify(Notifier.ID_UPDATE, n) }
        runCatching { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun commit(ctx: Context, apk: File): Int {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            if (Build.VERSION.SDK_INT >= 33) setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("simbridge.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val done = PendingIntent.getBroadcast(ctx, id, Intent(ctx, UpdateReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            s.commit(done.intentSender)
        }
        return id
    }

    internal fun result(ctx: Context, i: Intent) {
        val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        Log.i("update: installer status $st ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}")
        when (st) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // First update (or Android wants a confirmation): one tap, from a notification.
                val confirm = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirm == null) {
                    // Without the confirmation screen the session can't go on: use the system installer.
                    Log.w("update: confirmation asked without a screen; opening the system installer")
                    fallback(ctx, File(ctx.cacheDir, "update/simbridge.apk"))
                } else tapToInstall(ctx, confirm, 17)
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Log.i("update: installed"); _state.value = State()
                runCatching { ctx.getSystemService(android.app.NotificationManager::class.java).cancel(Notifier.ID_UPDATE) }
            }
            else -> {
                val msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $st"
                Log.w("update: install failed: $msg")
                _state.value = State(Phase.FAILED, error = "$msg ($st)")
            }
        }
    }
}

/** Receives the package installer's answer for an update. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val v = intent.getStringExtra(Updater.EXTRA_VERSION)
        when (intent.action) {
            Updater.ACTION_INSTALL -> if (v != null) Updater.install(context, v)
            Updater.ACTION_SKIP -> if (v != null) UpdateCheck.skip(context, v)
            else -> Updater.result(context, intent)
        }
    }
}
