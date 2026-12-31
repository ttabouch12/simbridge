package io.github.simbridge

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Once a day: is there a newer SimBridge release on GitHub? (Off in the F-Droid build.) */
object UpdateCheck {
    const val RELEASES = "https://github.com/ttabouch12/simbridge/releases/latest"
    private val _latest = MutableStateFlow<String?>(null)
    /** Newer version name, or null when up to date / unknown. */
    val latest: StateFlow<String?> = _latest

    /** The newest release seen on GitHub (also when this phone already has it), or null. */
    fun releaseVersion(ctx: Context): String? = ctx.getSharedPreferences("update", Context.MODE_PRIVATE).getString("latest", null)

    /** The changelog of the newest release seen, as plain lines. */
    fun notes(ctx: Context): String = ctx.getSharedPreferences("update", Context.MODE_PRIVATE).getString("notes", null).orEmpty()

    /** Newer than this build, on the chosen channel, and not skipped. */
    private fun offer(ctx: Context, version: String?): String? =
        version?.takeIf { newer(it, BuildConfig.VERSION_NAME) && it != LinkApp.core(ctx).prefs.skippedVersion }

    fun maybeCheck(ctx: Context, force: Boolean = false) {
        val core = LinkApp.core(ctx)
        if (core.prefs.privateMode || (!core.prefs.updateCheck && !force)) return
        val p = ctx.getSharedPreferences("update", Context.MODE_PRIVATE)
        _latest.value = offer(ctx, p.getString("latest", null))
        if (!force && System.currentTimeMillis() - p.getLong("at", 0) < 86_400_000L) return
        Thread {
            runCatching {
                val rel = io.github.sparkcyf.voicesipagent.voice.GitHubRelease.newest(beta = core.prefs.updateBeta)
                val notes = io.github.sparkcyf.voicesipagent.voice.GitHubRelease.plainNotes(rel.notes)
                p.edit().putString("latest", rel.version).putString("notes", notes).putLong("at", System.currentTimeMillis()).apply()
                val v = offer(ctx, rel.version)
                _latest.value = v
                if (v == null) return@runCatching
                // Install by itself (Wi-Fi only if asked), but never in the middle of a call; otherwise just tell.
                val idle = ActiveCall.current == null && ActiveCall.shown == null
                if (core.prefs.autoUpdate && idle && (!core.prefs.updateWifiOnly || unmetered(ctx))) Updater.install(ctx, v)
                else Updater.notifyAvailable(ctx, v, notes)
            }.onFailure { Log.w("update check failed: ${it.message}") }
        }.start()
    }

    /** Skips [version]: no more offers or notifications for it. */
    fun skip(ctx: Context, version: String) {
        LinkApp.core(ctx).prefs.skippedVersion = version
        if (_latest.value == version) _latest.value = null
        ctx.getSystemService(android.app.NotificationManager::class.java).cancel(Notifier.ID_UPDATE)
    }

    private fun unmetered(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }.getOrDefault(false)

    /** "2.1.0" > "2.0.3", and a final release beats its test builds ("2.10.0" > "2.10.0-rc1"). */
    fun newer(a: String, b: String): Boolean = io.github.sparkcyf.voicesipagent.voice.GitHubRelease.newer(a, b)
}
