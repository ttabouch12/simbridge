package io.github.sparkcyf.voicesipagent.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper

/**
 * The SIM phone's side of the Wi-Fi Direct backup link: a Wi-Fi Direct group the main phone
 * joins with a name and passphrase both phones derive from the pairing. Much faster than
 * Bluetooth (tens of Mbit/s) and the main phone keeps its own Wi-Fi for internet.
 * Most phones (the A56 too) can't run it while the hotspot is on: Wi-Fi + Wi-Fi Direct is fine.
 */
@SuppressLint("MissingPermission")
class DirectHost(private val app: Context) {
    private val p2p: WifiP2pManager? = app.getSystemService(WifiP2pManager::class.java)
    private var ch: WifiP2pManager.Channel? = null

    /** Name of the group this phone owns right now (null: none). Updated by [refresh]. */
    @Volatile var groupName: String? = null; private set
    @Volatile var clients = 0; private set
    @Volatile var lastError: String? = null; private set

    val supported get() = p2p != null && app.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)

    fun permitted() = Build.VERSION.SDK_INT < 33 ||
        app.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED

    private fun channel(): WifiP2pManager.Channel? =
        ch ?: p2p?.initialize(app, Looper.getMainLooper()) { ch = null }?.also { ch = it }

    /** Reads the current group, then calls [done] (on the main thread). */
    fun refresh(done: () -> Unit) {
        val c = if (supported && permitted()) channel() else null
        if (c == null) { groupName = null; clients = 0; done(); return }
        runCatching {
            p2p!!.requestGroupInfo(c) { g ->
                groupName = g?.takeIf { it.isGroupOwner }?.networkName
                clients = g?.clientList?.size ?: 0
                done()
            }
        }.onFailure { lastError = it.message; done() }
    }

    /**
     * [mhz]: the channel of the main phone's own Wi-Fi (0: unknown). On that channel its radio serves
     * both links at once; on another one it hops between them, which costs speed and delay.
     */
    fun start(name: String, passphrase: String, mhz: Int = 0) {
        val c = channel() ?: run { lastError = "Wi-Fi Direct is not available"; return }
        val cfg = WifiP2pConfig.Builder().setNetworkName(name).setPassphrase(passphrase).enablePersistentMode(false)
            .apply { if (mhz > 0) setGroupOperatingFrequency(mhz) else setGroupOperatingBand(WifiP2pConfig.GROUP_OWNER_BAND_AUTO) }.build()
        runCatching { p2p!!.createGroup(c, cfg, listener("started", "could not start")) }
            .onFailure { lastError = it.message; AppLog.w("direct link: could not start (${it.message})") }
    }

    fun stop(why: String) {
        val c = channel() ?: return
        AppLog.i("direct link: stopping ($why)")
        runCatching { p2p!!.removeGroup(c, listener(null, "could not stop")) }
        groupName = null; clients = 0
    }

    private fun listener(ok: String?, failed: String) = object : WifiP2pManager.ActionListener {
        override fun onSuccess() { lastError = null; ok?.let { AppLog.i("direct link: $it") } }
        override fun onFailure(reason: Int) {
            lastError = when (reason) {
                WifiP2pManager.P2P_UNSUPPORTED -> "not supported"
                WifiP2pManager.BUSY -> "Wi-Fi busy (hotspot on?)"
                else -> "error $reason"
            }
            AppLog.w("direct link: $failed ($lastError)")
        }
    }
}
