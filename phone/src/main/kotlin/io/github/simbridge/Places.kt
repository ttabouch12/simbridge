package io.github.simbridge

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion

/**
 * Home / work Wi-Fi handover. This phone suggests the saved networks to Android (so it joins them
 * by itself once the hotspot goes away) and, while on the SIM phone's hotspot, watches for them:
 * when one is in range it asks the SIM phone to join it and turn the hotspot off.
 */
object Places {
    private const val FRESH_US = 150_000_000L   // 2.5 minutes
    @Volatile private var lastAsk = 0L
    private val notBefore = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** The SIM phone's answer: a place it could not join is not asked for again for 10 minutes. */
    fun result(ssid: String, ok: Boolean) {
        if (ok) notBefore.remove(ssid) else notBefore[ssid] = System.currentTimeMillis() + 10 * 60_000
        Log.i("places: the SIM phone ${if (ok) "joined" else "could not join"}")
    }

    /** Registers (or clears) the saved places as Wi-Fi suggestions. Android asks once to allow them. */
    fun apply(ctx: Context, core: LinkCore) {
        notBefore.clear(); lastAsk = 0
        val wm = ctx.getSystemService(WifiManager::class.java) ?: return
        runCatching { wm.removeNetworkSuggestions(emptyList()) }   // empty list = remove all of ours
        if (!core.prefs.placesAuto) return
        // Without a password the network must already be saved on this phone; nothing to suggest.
        val list = core.prefs.places.filter { it.password.isNotEmpty() }.map { p ->
            WifiNetworkSuggestion.Builder().setSsid(p.ssid).setWpa2Passphrase(p.password).build()
        }
        if (list.isNotEmpty()) runCatching { wm.addNetworkSuggestions(list) }.onFailure { Log.w("places: suggestions refused", it) }
    }

    @Suppress("DEPRECATION")
    fun currentSsid(ctx: Context): String? = runCatching {
        ctx.getSystemService(WifiManager::class.java).connectionInfo?.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
    }.getOrNull()

    /** Wi-Fi names this phone sees now, strongest first. */
    // ScanResult.SSID is deprecated for wifiSsid, whose text form differs; saved places use the old one.
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun nearby(ctx: Context): List<String> = runCatching {
        ctx.getSystemService(WifiManager::class.java).scanResults.sortedByDescending { it.level }.map { it.SSID }
            .filter { it.isNotBlank() }.distinct()
    }.getOrDefault(emptyList())

    /** Called every minute by the service. */
    @SuppressLint("MissingPermission")
    fun check(ctx: Context, core: LinkCore) {
        if (!core.prefs.placesAuto) return
        val places = core.prefs.places.takeIf { it.isNotEmpty() } ?: return
        val here = currentSsid(ctx)
        if (places.any { it.ssid == here }) return                 // already on a place's Wi-Fi
        if (System.currentTimeMillis() - lastAsk < 3 * 60_000) return
        // Never during a call: a scan takes the radio off the hotspot's channel for seconds (voice
        // gaps). The system's own scans are used first; see below for when they stop coming.
        if (ActiveCall.current != null) return
        val wm = ctx.getSystemService(WifiManager::class.java) ?: return
        val results = runCatching { wm.scanResults }.getOrDefault(emptyList())
        // Only what is really here now: Android keeps old results, and a place left minutes ago would
        // send both phones back to it. Weak signals at the edge of a place flap the same way.
        val nowUs = android.os.SystemClock.elapsedRealtimeNanos() / 1000
        @Suppress("DEPRECATION") val seen = results.filter { nowUs - it.timestamp < FRESH_US && it.level > -78 }.map { it.SSID }.toSet()
        if (results.none { nowUs - it.timestamp < 2 * FRESH_US }) {
            // Nothing recent at all: one scan (no call is on), read at the next check.
            @Suppress("DEPRECATION") runCatching { wm.startScan() }
        }
        val now = System.currentTimeMillis()
        val p = places.firstOrNull { it.ssid in seen && now >= (notBefore[it.ssid] ?: 0) } ?: return
        lastAsk = now
        Log.i("places: ${p.name.ifBlank { "a saved place" }} in range, asking the SIM phone to switch")
        core.control.atPlace(p)
    }
}
