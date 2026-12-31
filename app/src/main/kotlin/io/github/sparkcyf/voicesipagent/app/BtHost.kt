package io.github.sparkcyf.voicesipagent.app

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import io.github.sparkcyf.voicesipagent.sip.LinkMux
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The SIM phone's side of the Bluetooth link: waits for the paired main phone, which connects by itself
 * when there is no Wi-Fi. Only paired phones can connect, and inside it is the same encrypted link with
 * the same login as on Wi-Fi (see [LinkMux]).
 */
@SuppressLint("MissingPermission")
class BtHost(private val app: Context, private val ports: () -> Set<Int>) {
    private val adapter: BluetoothAdapter? get() = app.getSystemService(BluetoothManager::class.java)?.adapter
    private val links = ConcurrentHashMap<String, LinkMux>()
    @Volatile private var running = false
    @Volatile private var server: BluetoothServerSocket? = null
    private val wait = Object()
    private var receiver: BroadcastReceiver? = null

    val enabled: Boolean get() = runCatching { adapter?.isEnabled == true }.getOrDefault(false)

    private fun permitted() = Build.VERSION.SDK_INT < 31 ||
        app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @Synchronized fun start() {
        if (running) return
        running = true
        // Turned on or off: listen again at once.
        receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { runCatching { server?.close() }; poke() }
        }.also { app.registerReceiver(it, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)) }
        Thread(::loop, "bt-host").apply { isDaemon = true; start() }
    }

    @Synchronized fun stop() {
        if (!running) return
        running = false
        receiver?.let { runCatching { app.unregisterReceiver(it) } }; receiver = null
        runCatching { server?.close() }
        links.values.forEach { it.close() }; links.clear()
        poke()
    }

    fun poke() = synchronized(wait) { wait.notifyAll() }
    private fun pause(ms: Long) = synchronized(wait) { if (running) wait.wait(ms) }

    private fun loop() {
        while (running) {
            if (!permitted() || !enabled) { pause(5_000); continue }
            try {
                adapter!!.listenUsingRfcommWithServiceRecord("SimBridge", UUID.fromString(LinkMux.SERVICE)).use { s ->
                    server = s
                    AppLog.i("bluetooth link: waiting for the main phone")
                    while (running) {
                        val c = s.accept()
                        val who = c.remoteDevice.address
                        links.remove(who)?.close()
                        val m = LinkMux.server(c.inputStream, c.outputStream, ports()) {
                            runCatching { c.close() }
                            AppLog.i("bluetooth link: closed")
                        }
                        links[who] = m
                        AppLog.i("bluetooth link: main phone connected")
                    }
                }
            } catch (e: Exception) {
                if (running) { AppLog.i("bluetooth link: ${e.message}"); pause(3_000) }
            }
        }
    }
}