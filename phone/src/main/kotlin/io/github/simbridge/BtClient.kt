package io.github.simbridge

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import io.github.sparkcyf.voicesipagent.sip.LinkMux
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * This phone's side of the Bluetooth link: connects to the paired SIM phone by itself, without Android's
 * "Internet access" switch. Only SimBridge uses it, so other apps can't fill it up.
 */
@SuppressLint("MissingPermission")
class BtClient(private val ctx: Context) {
    private val adapter get() = ctx.getSystemService(BluetoothManager::class.java)?.adapter
    @Volatile var mux: LinkMux? = null; private set

    private fun permitted() = ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    val on: Boolean get() = runCatching { adapter?.isEnabled == true }.getOrDefault(false)

    /** Bluetooth is on, and the SIM phone at [addr] is paired in Android's settings. */
    fun usable(addr: String): Boolean = addr.isNotEmpty() && permitted() && on &&
        runCatching { adapter!!.bondedDevices.any { it.address.equals(addr, true) } }.getOrDefault(false)

    /** Connects, or returns null when the SIM phone isn't near. Worker thread; takes up to [timeoutMs]. */
    fun connect(addr: String, ports: Set<Int>, timeoutMs: Long = 12_000, onClosed: () -> Unit): LinkMux? {
        close()
        if (!usable(addr)) return null
        val s = runCatching { adapter!!.getRemoteDevice(addr).createRfcommSocketToServiceRecord(UUID.fromString(LinkMux.SERVICE)) }.getOrNull() ?: return null
        val watchdog = Executors.newSingleThreadScheduledExecutor()
        watchdog.schedule({ if (mux == null) runCatching { s.close() } }, timeoutMs, TimeUnit.MILLISECONDS)
        return try {
            s.connect()
            LinkMux.client(s.inputStream, s.outputStream, ports) { runCatching { s.close() }; onClosed() }.also { mux = it }
        } catch (e: Exception) {
            Log.i("bluetooth link: no answer (${e.message})")
            runCatching { s.close() }
            null
        } finally { watchdog.shutdownNow() }
    }

    fun close() { val m = mux ?: return; mux = null; m.close() }
}