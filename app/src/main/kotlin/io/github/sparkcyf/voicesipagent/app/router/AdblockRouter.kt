package io.github.sparkcyf.voicesipagent.app.router

import android.content.Context
import android.net.ConnectivityManager
import android.os.Binder
import android.os.ParcelFileDescriptor
import io.github.sparkcyf.voicesipagent.app.AppLog
import io.github.sparkcyf.voicesipagent.gateway.adblock.AdblockEngine
import io.github.sparkcyf.voicesipagent.gateway.adblock.Gravity
import io.github.sparkcyf.voicesipagent.gateway.adblock.PlainUpstream
import io.github.sparkcyf.voicesipagent.gateway.adblock.Rules
import io.github.sparkcyf.voicesipagent.privileged.IPrivilegedService
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Ad blocking for every device on this phone's hotspot (Pi-hole on the SIM phone). Owns the
 * engine, the SOCKS server, the native tunnel and the admin web server; the privileged helper
 * provides the tunnel. Runs while switched on and the helper is available.
 */
object AdblockRouter {
    enum class State { OFF, STARTING, ACTIVE, WAITING_HOTSPOT, ERROR }

    @Volatile var state = State.OFF; private set
    @Volatile var message = ""; private set
    @Volatile var startedAt = 0L; private set
    @Volatile var upstreamIface = ""; private set

    lateinit var store: AdblockStore; private set
    private lateinit var app: Context
    lateinit var engine: AdblockEngine; private set
    private val socks by lazy { Socks5Server { q, n, c -> engine.handle(q, n, c) } }
    private val exec = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "adblock").apply { isDaemon = true } }
    private var tunnel: ParcelFileDescriptor? = null
    private var lifeline: Binder? = null
    private var service: (() -> IPrivilegedService?) = { null }
    private var lastIface = ""
    private var notOursSince = 0L
    private var nudged = false
    /** The helper may still hold an open tunnel: keep trying to close it, or hotspot devices lose internet. */
    @Volatile private var helperOpen = false
    private var failures = 0
    private var nextTry = 0L

    // Gravity update progress for the web page.
    private val gravityBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    val gravityRunning: Boolean get() = gravityBusy.get()
    val gravityLog = java.util.Collections.synchronizedList(ArrayList<String>())
    @Volatile var gravityFinished = 0L; private set

    @Synchronized
    fun init(ctx: Context, privileged: () -> IPrivilegedService?) {
        if (::app.isInitialized) { service = privileged; return }
        app = ctx.applicationContext
        service = privileged
        store = AdblockStore(app)
        val upstream = object : PlainUpstream({ operatorDns() }) {}
        engine = AdblockEngine(upstream).apply {
            expandServers = { upstream.resolveServers(it) }
            selfAddresses = { hotspotAddresses().map { it.address } }
            log = { store.log(it) }
        }
        applyConfig()
        exec.execute { loadGravity() }
        exec.scheduleWithFixedDelay({ runCatching { store.flush(engine.settings.retentionDays) } }, 2, 2, TimeUnit.SECONDS)
        exec.scheduleWithFixedDelay({ runCatching { tick() }.onFailure { AppLog.w("adblock tick: ${it.message}") } }, 5, 15, TimeUnit.SECONDS)
        if (store.enabled) AdminServer.start(app)
    }

    /** Pushes stored settings, rules and local records into the running engine. */
    fun applyConfig() {
        engine.settings = store.settings
        engine.rules = Rules.of(store.rules())
        engine.hosts = store.hosts().mapNotNull { (ip, d) -> runCatching { d.lowercase() to InetAddress.getByName(ip).address }.getOrNull() }
            .groupBy({ it.first }, { it.second })
        engine.cnames = store.cnames().associate { (d, t) -> d.lowercase() to t.lowercase() }
        engine.clearCache()
    }

    fun setEnabled(on: Boolean) {
        store.enabled = on
        if (on) AdminServer.start(app) else AdminServer.stop()
        exec.execute { if (on) start() else stop("off") }
    }

    private fun tick() {
        if (!store.enabled) {
            if (state != State.OFF || helperOpen) stop("off")
            return
        }
        if (store.gravityUpdated == 0L || System.currentTimeMillis() - store.gravityUpdated > 7 * 86_400_000L) {
            if (!gravityRunning && !io.github.sparkcyf.voicesipagent.app.Privacy.on(app)) updateGravity()
        }
        if (tunnel == null || !TProxy.TProxyIsRunning()) {
            if (System.currentTimeMillis() >= nextTry) start()
            return
        }
        // Is the hotspot actually using our network? Android re-picks the hotspot's upstream only
        // on network events; if it keeps the mobile network, restart the hotspot once.
        val st = runCatching { service()?.remoteAction("router-state", "") }.getOrNull().orEmpty()
        val iface = Regex("open (\\S+)").find(st)?.groupValues?.get(1).orEmpty()
        val upstream = Regex("upstream=(.*)").find(st)?.groupValues?.get(1).orEmpty()
        val hotspot = st.contains("hotspot=true")
        upstreamIface = upstream
        if (iface.isEmpty()) { restart("the tunnel was lost"); return }
        lastIface = iface
        when {
            !hotspot -> { set(State.WAITING_HOTSPOT, "Turn on the hotspot: devices on it get ads blocked"); notOursSince = 0 }
            upstream.contains(iface) -> { set(State.ACTIVE, ""); notOursSince = 0 }
            else -> {
                if (notOursSince == 0L) notOursSince = System.currentTimeMillis()
                set(State.STARTING, "Waiting for the hotspot to switch over")
                if (nudged && System.currentTimeMillis() - notOursSince > 180_000) { restart("hotspot never switched over"); return }
                if (!nudged && System.currentTimeMillis() - notOursSince > 75_000) {
                    nudged = true
                    AppLog.i("adblock: restarting the hotspot so it uses the filter")
                    service()?.let { s -> runCatching { s.remoteAction("hotspot", "off"); Thread.sleep(2500); s.remoteAction("hotspot", "on") } }
                }
            }
        }
    }

    private fun set(s: State, msg: String) { state = s; message = msg }

    @Synchronized
    private fun start() {
        if (tunnel != null && TProxy.TProxyIsRunning()) return
        val svc = service() ?: run { set(State.ERROR, "Shizuku is not running on this phone"); return }
        stopNative()
        set(State.STARTING, "")
        try {
            val life = Binder()
            helperOpen = true
            val fd = svc.openRouterTunnel(life)
            val port = socks.start()
            val conf = File(app.filesDir, "adblock/tunnel.yml")
            conf.writeText("""
                |tunnel:
                |  mtu: 1500
                |  ipv4: 198.18.0.1
                |socks5:
                |  port: $port
                |  address: 127.0.0.1
                |  udp: 'udp'
                |misc:
                |  log-level: warn
                |  tcp-buffer-size: 262144
                |  connect-timeout: 10000
                |  tcp-read-write-timeout: 300000
                |  udp-read-write-timeout: 60000
                |""".trimMargin())
            check(TProxy.TProxyStartService(conf.absolutePath, fd.fd)) { "tunnel did not start" }
            tunnel = fd; lifeline = life
            startedAt = System.currentTimeMillis(); nudged = false; notOursSince = 0; failures = 0; nextTry = 0
            set(State.STARTING, "")
            AppLog.i("adblock: tunnel up, socks on $port")
        } catch (e: Throwable) {
            AppLog.w("adblock: start failed: ${e.message}")
            stopNative()
            if (runCatching { svc.closeRouterTunnel() }.isSuccess) helperOpen = false
            failures++
            // Back off after repeated failures: 15 s, 30 s, 1 min ... up to 10 min.
            nextTry = System.currentTimeMillis() + (15_000L shl (failures - 1).coerceAtMost(6)).coerceAtMost(600_000L)
            set(State.ERROR, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun restart(why: String) { AppLog.w("adblock: $why, restarting"); stop("restart"); start() }

    @Synchronized
    private fun stop(why: String) {
        stopNative()
        val svc = service()
        if (svc != null && runCatching { svc.closeRouterTunnel() }.isSuccess) helperOpen = false
        set(State.OFF, if (why == "off") "" else why)
    }

    private fun stopNative() {
        runCatching { if (TProxy.TProxyIsRunning()) TProxy.TProxyStopService() }
        socks.stop()
        runCatching { tunnel?.close() }
        tunnel = null; lifeline = null
    }

    /** Devices on the hotspot: mac, ip, host name. */
    fun hotspotClients(): List<Triple<String, String, String>> =
        runCatching { service()?.remoteAction("router-clients", "") }.getOrNull().orEmpty().lines()
            .mapNotNull { l -> l.split('\t').takeIf { it.size >= 2 && it[0].isNotBlank() }?.let { Triple(it[0], it[1], it.getOrElse(2) { "" }) } }

    fun tunnelStats(): LongArray = runCatching { TProxy.TProxyGetStats() }.getOrNull() ?: LongArray(4)

    // ---- gravity ----
    private fun loadGravity() {
        val b = Gravity.Builder()
        for (l in store.lists().filter { it.enabled }) {
            val f = store.listFile(l.id)
            if (f.isFile) f.bufferedReader().useLines { lines -> lines.forEach { b.addLine(it) } }
        }
        engine.gravity = b.build()
        engine.clearCache()
        AppLog.i("adblock: ${engine.gravity.size} domains on lists")
    }

    /** Downloads every enabled list (in the background) and rebuilds the blocked set. */
    fun updateGravity() {
        if (!gravityBusy.compareAndSet(false, true)) return
        gravityLog.clear()
        Thread({
            try {
                for (l in store.lists()) {
                    if (!l.enabled) continue
                    gravityLog += "Downloading ${l.address}"
                    store.updateList(l.id) { it.copy(status = "updating") }
                    val r = runCatching { download(l.address, store.listFile(l.id)) }
                    r.onSuccess { (ok, bad) ->
                        gravityLog += "  $ok domains, $bad lines skipped"
                        store.updateList(l.id) { it.copy(status = "ok", number = ok, invalid = bad, updated = System.currentTimeMillis() / 1000, error = null) }
                    }.onFailure { e ->
                        gravityLog += "  failed: ${e.message} (keeping the previous copy)"
                        store.updateList(l.id) { it.copy(status = "failed", error = e.message) }
                    }
                }
                gravityLog += "Building the blocked set"
                loadGravity()
                gravityLog += "Done: ${engine.gravity.size} domains blocked"
                store.gravityUpdated = System.currentTimeMillis()
            } finally {
                gravityBusy.set(false)
                gravityFinished = System.currentTimeMillis() / 1000
            }
        }, "gravity").apply { isDaemon = true }.start()
    }

    private fun download(address: String, dest: File): Pair<Int, Int> {
        var url = URL(address)
        var conn: HttpURLConnection
        var hops = 0
        while (true) {
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = false
                setRequestProperty("User-Agent", "SimBridge-adblock")
            }
            val code = conn.responseCode
            if (code in 300..399 && hops++ < 5) {
                val next = URL(url, conn.getHeaderField("Location"))
                conn.disconnect()
                check(!(url.protocol == "https" && next.protocol != "https")) { "refused a redirect from https to http" }
                url = next; continue
            }
            if (code != 200) { conn.disconnect(); error("HTTP $code") }
            break
        }
        try {
        val tmp = File(dest.parentFile, dest.name + ".part")
        var ok = 0; var bad = 0; var bytes = 0L
        conn.inputStream.bufferedReader().use { r ->
            tmp.bufferedWriter().use { w ->
                while (true) {
                    val line = r.readLine() ?: break
                    bytes += line.length
                    check(bytes < 80_000_000) { "list too large" }
                    when (Gravity.parseLine(line)) { null -> if (line.isNotBlank() && !line.trimStart().startsWith("#") && !line.trimStart().startsWith("!")) bad++ ; else -> ok++ }
                    w.write(line); w.newLine()
                }
            }
        }
        check(ok > 0) { "no domains in the file" }
        tmp.renameTo(dest)
        return ok to bad
        } finally { conn.disconnect() }
    }

    // ---- addresses ----
    /** This phone's IPv4 addresses on its hotspot (what `pi.hole` resolves to). */
    fun hotspotAddresses(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.name in setOf("swlan0", "ap0", "wlan1", "softap0", "wlan2") }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
    }.getOrDefault(emptyList())

    /** Where the admin page can be opened: hotspot address first, then Wi-Fi. */
    fun adminUrls(): List<String> = runCatching {
        val ifs = NetworkInterface.getNetworkInterfaces().toList()
        val order = listOf("swlan0", "ap0", "wlan1", "softap0", "wlan2", "wlan0")
        ifs.filter { it.name in order }.sortedBy { order.indexOf(it.name) }
            .flatMap { i -> i.inetAddresses.toList().filterIsInstance<Inet4Address>() }
            .map { "http://${it.hostAddress}:${AdminServer.PORT}/admin/" }
    }.getOrDefault(emptyList())

    private fun operatorDns(): List<String> = runCatching {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        cm.getLinkProperties(cm.activeNetwork)?.dnsServers?.map { it.hostAddress!! }.orEmpty()
    }.getOrDefault(emptyList()).ifEmpty { listOf("1.1.1.1") }
}
