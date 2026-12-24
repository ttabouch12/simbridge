package io.github.simbridge

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pManager
import android.os.Looper
import io.github.sparkcyf.voicesipagent.sip.DirectLinkKeys
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * This phone's side of the Wi-Fi Direct backup link: joins the SIM phone's Wi-Fi Direct group
 * (name and passphrase come from the pairing, so no dialog) while staying on its own Wi-Fi.
 */
@SuppressLint("MissingPermission")
class DirectClient(private val ctx: Context) {
    private val p2p: WifiP2pManager? = ctx.getSystemService(WifiP2pManager::class.java)
    private var ch: WifiP2pManager.Channel? = null

    val usable: Boolean get() = p2p != null &&
        ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT) &&
        ctx.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED &&
        ctx.getSystemService(WifiManager::class.java).isWifiEnabled

    private fun channel(): WifiP2pManager.Channel? =
        ch ?: p2p?.initialize(ctx, Looper.getMainLooper()) { ch = null }?.also { ch = it }

    /** The SIM phone's address when this phone is in its group, else null. */
    suspend fun ownerAddress(pg: PairedGateway): String? {
        val c = channel() ?: return null
        val name = DirectLinkKeys.networkName(pg.id)
        return withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    p2p!!.requestGroupInfo(c) { g ->
                        if (g == null || g.isGroupOwner || g.networkName != name) { if (cont.isActive) cont.resume(null); return@requestGroupInfo }
                        p2p.requestConnectionInfo(c) { info ->
                            if (cont.isActive) cont.resume(info?.takeIf { it.groupFormed }?.groupOwnerAddress?.hostAddress)
                        }
                    }
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
    }

    /** Joins the group (if the SIM phone has it up) and returns the SIM phone's address. */
    suspend fun join(pg: PairedGateway, timeoutMs: Long = 20_000): String? {
        if (!usable) { Log.i("direct link: not available here (Wi-Fi off or no permission)"); return null }
        ownerAddress(pg)?.let { return it }
        val c = channel() ?: return null
        val cfg = WifiP2pConfig.Builder()
            .setNetworkName(DirectLinkKeys.networkName(pg.id))
            .setPassphrase(DirectLinkKeys.passphrase(pg.password, pg.id))
            .build()
        val asked = withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    p2p!!.connect(c, cfg, object : WifiP2pManager.ActionListener {
                        override fun onSuccess() { if (cont.isActive) cont.resume(true) }
                        override fun onFailure(reason: Int) {
                            Log.i("direct link: join refused ($reason)")
                            if (cont.isActive) cont.resume(false)
                        }
                    })
                }.onFailure { if (cont.isActive) cont.resume(false) }
            }
        } ?: false
        if (!asked) return null
        val until = System.currentTimeMillis() + timeoutMs
        try {
            while (System.currentTimeMillis() < until) {
                delay(1_000)
                ownerAddress(pg)?.let { return it }
            }
            Log.i("direct link: the SIM phone's Wi-Fi Direct group is not in range")
        } finally {
            // Not found, or not needed any more: the radio stops looking for it.
            if (ownerAddress(pg) == null) runCatching { p2p!!.cancelConnect(c, null) }
        }
        return null
    }

    /** Leaves the group (when the SIM phone is reachable another way, or the link is turned off). */
    suspend fun leave(pg: PairedGateway) {
        val c = ch ?: return
        if (ownerAddress(pg) == null) return   // not in our group: leave other Wi-Fi Direct use alone
        Log.i("direct link: leaving, the SIM phone is reachable another way")
        runCatching { p2p?.removeGroup(c, null) }
    }
}
