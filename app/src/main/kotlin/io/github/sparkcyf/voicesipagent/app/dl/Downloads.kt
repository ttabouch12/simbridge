package io.github.sparkcyf.voicesipagent.app.dl

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import io.github.sparkcyf.voicesipagent.app.AppLog
import org.json.JSONArray
import org.json.JSONObject
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * The download manager on the SIM phone: plain web downloads (http/https, resumable) and
 * torrents (magnet links or .torrent URLs, via libtorrent4j). Files stay on this phone under
 * its app storage; the main phone lists them over the control link and pulls them with
 * [FileServer]. Downloads only run while the conditions in [Settings] hold (Wi-Fi, charging),
 * and the torrent engine is only running while a torrent is active.
 */
object Downloads {
    enum class Kind { HTTP, TORRENT }
    enum class State { QUEUED, METADATA, DOWNLOADING, SEEDING, PAUSED, WAITING, DONE, ERROR }

    class Item(
        val id: String, val kind: Kind, val source: String, var name: String,
        var size: Long = -1, var done: Long = 0, var state: State = State.QUEUED, var paused: Boolean = false,
        var error: String = "", val added: Long = System.currentTimeMillis(), var finished: Long = 0,
        @Volatile var down: Long = 0, @Volatile var up: Long = 0, @Volatile var peers: Int = 0, var uploaded: Long = 0,
    ) {
        fun json(): JSONObject = JSONObject().put("id", id).put("kind", kind.name.lowercase()).put("name", name.take(120))
            .put("size", size).put("done", done).put("state", state.name.lowercase()).put("paused", paused).put("error", error.take(160))
            .put("added", added).put("finished", finished).put("down", down).put("up", up).put("peers", peers).put("uploaded", uploaded)
        fun save(): JSONObject = json().put("source", source)
    }

    data class Settings(
        val wifiOnly: Boolean = true, val chargingOnly: Boolean = false, val seed: Boolean = false,
        val downKBs: Int = 0, val upKBs: Int = 200, val active: Int = 2,
    ) {
        fun json(): JSONObject = JSONObject().put("wifiOnly", wifiOnly).put("chargingOnly", chargingOnly).put("seed", seed)
            .put("downKBs", downKBs).put("upKBs", upKBs).put("active", active)
        companion object {
            fun from(o: JSONObject?) = if (o == null) Settings() else Settings(o.optBoolean("wifiOnly", true), o.optBoolean("chargingOnly"),
                o.optBoolean("seed"), o.optInt("downKBs").coerceAtLeast(0), o.optInt("upKBs", 200).coerceAtLeast(0), o.optInt("active", 2).coerceIn(1, 5))
        }
    }

    private const val MAX_ITEMS = 40
    private lateinit var app: Context
    private val items = ConcurrentHashMap<String, Item>()
    private val order = ArrayList<String>()
    @Volatile var settings = Settings(); private set
    @Volatile var blockedBy: String = ""; private set
    private val httpJobs = ConcurrentHashMap<String, Thread>()
    private val conns = ConcurrentHashMap<String, HttpURLConnection>()
    private val tick = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "downloads").apply { isDaemon = true } }
    private var session: SessionManager? = null
    private val handles = ConcurrentHashMap<String, Sha1Hash>()
    private val starting = ConcurrentHashMap.newKeySet<String>()
    private var ticks = 0L
    private var wake: PowerManager.WakeLock? = null

    val root: File get() = File(app.getExternalFilesDir(null) ?: app.filesDir, "Downloads").apply { mkdirs() }
    /** Ids are 12 hex characters; anything else (such as "..") never reaches the file system. */
    fun dirOf(id: String) = File(root, id.takeIf { ID.matches(it) } ?: "invalid")
    private val ID = Regex("[0-9a-f]{12}")

    @Synchronized fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        load()
        tick.scheduleWithFixedDelay({ runCatching { step() }.onFailure { AppLog.w("downloads: ${it.message}") } }, 2, 2, java.util.concurrent.TimeUnit.SECONDS)
    }

    // ------------------------------------------------------------ control-link API

    fun state(): JSONObject = JSONObject().put("op", "dl-state").put("items", JSONArray(synchronized(order) { order.mapNotNull { items[it]?.json() } }))
        .put("settings", settings.json()).put("blocked", blockedBy).put("free", root.usableSpace)

    @Synchronized fun add(src: String): String? {
        val s = src.trim()
        val kind = when {
            s.startsWith("magnet:?", true) -> Kind.TORRENT
            s.startsWith("http://", true) || s.startsWith("https://", true) ->
                if (s.substringBefore('?').endsWith(".torrent", true)) Kind.TORRENT else Kind.HTTP
            else -> return "Use a web link (http/https) or a magnet link"
        }
        if (items.values.any { it.source == s }) return "Already in the list"
        if (items.size >= MAX_ITEMS) return "The list is full: remove finished downloads first"
        val id = java.util.UUID.randomUUID().toString().replace("-", "").take(12)
        val name = when (kind) {
            Kind.HTTP -> Uri.decode(s.substringBefore('?').substringAfterLast('/')).ifBlank { "download" }
            Kind.TORRENT -> Regex("[?&]dn=([^&]+)").find(s)?.groupValues?.get(1)?.let(Uri::decode) ?: "Torrent"
        }
        items[id] = Item(id, kind, s, safe(name))
        synchronized(order) { order.add(0, id) }
        persist()
        return null
    }

    @Synchronized fun act(id: String, act: String) {
        val it = items[id] ?: return
        when (act) {
            "pause" -> { it.paused = true; stopJob(it) }
            "resume" -> { it.paused = false; if (it.state == State.ERROR) { it.error = ""; it.state = State.QUEUED } }
            "retry" -> { it.paused = false; it.error = ""; it.state = State.QUEUED }
            "remove", "delete" -> {
                stopJob(it)
                items.remove(id); synchronized(order) { order.remove(id) }
                if (act == "delete") dirOf(id).deleteRecursively()
            }
        }
        persist()
    }

    @Synchronized fun setSettings(o: JSONObject) { settings = Settings.from(o); persist(); session?.let { applyLimits(it) } }

    /** The files of one download: index, path inside its folder, size, bytes on disk. */
    fun files(id: String): JSONArray {
        val dir = dirOf(id)
        val out = JSONArray()
        list(id).forEachIndexed { i, f ->
            out.put(JSONObject().put("i", i).put("path", f.relativeTo(dir).path.take(200)).put("size", f.length()))
        }
        return out
    }

    /** Every finished file of a download, in a stable order (FileServer uses the same index). */
    fun list(id: String): List<File> {
        val dir = dirOf(id)
        if (!dir.isDirectory) return emptyList()
        return dir.walkTopDown().filter { it.isFile && !it.name.endsWith(".part") && it.name != ".meta.torrent" }
            .sortedBy { it.path }.take(150).toList()
    }

    // ------------------------------------------------------------ the loop

    private fun step() {
        val s = settings
        blockedBy = when {
            s.wifiOnly && !onWifi() -> "wifi"
            s.chargingOnly && !charging() -> "charging"
            else -> ""
        }
        val all = synchronized(order) { order.mapNotNull { items[it] } }
        var running = 0
        for (it in all.reversed()) {   // oldest first
            if (it.paused || it.state == State.DONE || it.state == State.ERROR) { if (it.paused && it.state != State.DONE) it.state = State.PAUSED; continue }
            if (blockedBy.isNotEmpty()) { stopJob(it); it.state = State.WAITING; continue }
            if (isRunning(it)) { if (it.state != State.SEEDING) running++; continue }
            if (it.state == State.SEEDING) continue
            if (running >= s.active) { it.state = State.QUEUED; continue }
            start(it); running++
        }
        // Seeding torrents count toward nothing; stop them when seeding is off.
        all.filter { it.kind == Kind.TORRENT && it.state == State.SEEDING && (!s.seed || blockedBy.isNotEmpty() || it.paused) }.forEach {
            stopJob(it); it.state = State.DONE
        }
        pollTorrents()
        val busy = all.any { isRunning(it) }
        holdWake(busy)
        if (!busy && session != null && handles.isEmpty()) stopSession()
        if (++ticks % 15 == 0L) persist()
    }

    /** Something is downloading over the SIM phone's connection right now. */
    fun busy(): Boolean = synchronized(this) { items.values.any { isRunning(it) } }

    private fun isRunning(it: Item) = when (it.kind) {
        Kind.HTTP -> httpJobs[it.id]?.isAlive == true
        Kind.TORRENT -> handles.containsKey(it.id) || it.id in starting
    }

    private fun start(it: Item) {
        it.error = ""
        when (it.kind) {
            Kind.HTTP -> httpJobs[it.id] = Thread({ httpRun(it) }, "dl-http").apply { isDaemon = true; start() }
            Kind.TORRENT -> { it.state = State.METADATA; starting += it.id; Thread({ torrentStart(it) }, "dl-torrent").apply { isDaemon = true; start() } }
        }
    }

    private fun stopJob(it: Item) {
        // The thread stays in httpJobs until it ends, so a new one never writes the same file at the same time.
        httpJobs[it.id]?.interrupt()
        conns.remove(it.id)?.let { c -> Thread { runCatching { c.disconnect() } }.start() }
        handles.remove(it.id)?.let { h -> session?.find(h)?.let { th -> runCatching { session?.remove(th) } } }
        it.down = 0; it.up = 0; it.peers = 0
    }

    // ------------------------------------------------------------ web downloads

    private fun httpRun(it: Item) {
        val dir = dirOf(it.id).apply { mkdirs() }
        try {
            var url = URL(it.source)
            var redirects = 0
            while (true) {
                val part = File(dir, it.name + ".part")
                val have = if (part.exists()) part.length() else 0L
                val c = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "SimBridge/1 (Android)")
                    if (have > 0) setRequestProperty("Range", "bytes=$have-")
                }
                conns[it.id] = c
                val code = c.responseCode
                if (code in 301..308) {
                    val loc = c.getHeaderField("Location") ?: throw Exception("redirect without a location")
                    val next = URL(url, loc)
                    if (url.protocol == "https" && next.protocol != "https") throw Exception("refused a redirect from https to http")
                    c.disconnect(); url = next
                    if (++redirects > 8) throw Exception("too many redirects")
                    continue
                }
                if (code == 416 && have > 0) { finishHttp(it, part, dir); return }
                if (code !in 200..299) throw Exception("server answered $code")
                if (it.name == "download" || it.done == 0L) nameFrom(c)?.let { n -> if (!part.exists()) it.name = n }
                val append = code == 206 && have > 0
                val len = c.contentLengthLong
                it.size = if (len >= 0) (if (append) have + len else len) else -1
                it.done = if (append) have else 0
                it.state = State.DOWNLOADING
                val target = File(dir, it.name + ".part")
                RandomAccessFile(target, "rw").use { f ->
                    if (!append) f.setLength(0)
                    f.seek(it.done)
                    c.inputStream.use { inp ->
                        val buf = ByteArray(64 * 1024)
                        var winStart = System.nanoTime(); var winBytes = 0L; var lastSpeed = System.nanoTime(); var speedBytes = 0L
                        while (!Thread.currentThread().isInterrupted) {
                            val n = inp.read(buf); if (n < 0) break
                            f.write(buf, 0, n); it.done += n; winBytes += n; speedBytes += n
                            val now = System.nanoTime()
                            if (now - lastSpeed > 1_000_000_000L) { it.down = speedBytes * 1_000_000_000L / (now - lastSpeed); speedBytes = 0; lastSpeed = now }
                            val cap = settings.downKBs * 1024L
                            if (cap > 0) {
                                val want = winBytes * 1_000_000_000L / cap
                                val spent = now - winStart
                                if (want > spent) Thread.sleep((want - spent) / 1_000_000L)
                                if (spent > 2_000_000_000L) { winStart = System.nanoTime(); winBytes = 0 }
                            }
                        }
                    }
                }
                if (Thread.currentThread().isInterrupted) return
                if (it.size >= 0 && it.done < it.size) throw Exception("the connection ended early")
                finishHttp(it, target, dir)
                return
            }
        } catch (e: InterruptedException) {
        } catch (e: Exception) {
            if (Thread.currentThread().isInterrupted) return
            it.state = State.ERROR; it.error = e.message ?: e.javaClass.simpleName
            AppLog.w("download failed: ${it.error}")
        } finally { it.down = 0; conns.remove(it.id); persist() }
    }

    private fun finishHttp(it: Item, part: File, dir: File) {
        var out = File(dir, it.name)
        var n = 1
        while (out.exists()) out = File(dir, it.name.substringBeforeLast('.') + " ($n)" + it.name.substringAfterLast('.', "").let { e -> if (e.isEmpty()) "" else ".$e" }).also { n++ }
        part.renameTo(out)
        it.size = out.length(); it.done = it.size; it.state = State.DONE; it.finished = System.currentTimeMillis()
        AppLog.i("download finished")
    }

    private fun nameFrom(c: HttpURLConnection): String? {
        val cd = c.getHeaderField("Content-Disposition") ?: return Uri.decode(c.url.path.substringAfterLast('/')).takeIf { it.isNotBlank() }?.let(::safe)
        val n = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.groupValues?.get(1)?.let(Uri::decode)
            ?: Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(cd)?.groupValues?.get(1)
        return n?.let(::safe)
    }

    private fun safe(n: String) = n.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_").trim().trimStart('.').take(150).ifBlank { "download" }

    // ------------------------------------------------------------ torrents

    @Synchronized private fun sm(): SessionManager = session ?: SessionManager(false).also { s ->
        val sp = SettingsPack().apply { setEnableDht(true); setEnableLsd(true) }.activeDownloads(5).activeSeeds(5).connectionsLimit(120)
        s.start(SessionParams(sp))
        applyLimits(s)
        session = s
        AppLog.i("torrent engine started")
    }

    private fun applyLimits(s: SessionManager) {
        runCatching {
            s.downloadRateLimit(settings.downKBs * 1024)
            s.uploadRateLimit(if (settings.upKBs == 0) 0 else settings.upKBs * 1024)
        }
    }

    @Synchronized private fun stopSession() {
        val s = session ?: return
        session = null
        Thread({ runCatching { s.stop() }; AppLog.i("torrent engine stopped") }, "torrent-stop").start()
    }

    private fun torrentStart(it: Item) {
        try {
            val dir = dirOf(it.id).apply { mkdirs() }
            val meta = File(dir, ".meta.torrent")
            val s = sm()
            if (!meta.exists()) {
                val bytes = if (it.source.startsWith("magnet:", true)) s.fetchMagnet(it.source, 120, dir)
                    ?: throw Exception("no one shared the file list within 2 minutes; try again later")
                else fetchSmall(it.source)
                meta.writeBytes(bytes)
            }
            if (it.paused || blockedBy.isNotEmpty()) return
            val ti = TorrentInfo(meta)
            it.name = safe(ti.name()); it.size = ti.totalSize()
            s.download(ti, dir)
            handles[it.id] = ti.infoHash()
            it.state = State.DOWNLOADING
        } catch (e: Exception) {
            it.state = State.ERROR; it.error = e.message ?: e.javaClass.simpleName
            AppLog.w("torrent failed: ${it.error}")
        } finally { starting -= it.id; persist() }
    }

    private fun fetchSmall(u: String): ByteArray {
        val c = (URL(u).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 30_000 }
        if (c.responseCode !in 200..299) throw Exception("server answered ${c.responseCode}")
        if (c.contentLengthLong > 10_000_000) throw Exception("the .torrent file is too big")
        return c.inputStream.use { it.readBytes() }.also { if (it.size > 10_000_000) throw Exception("the .torrent file is too big") }
    }

    private fun pollTorrents() {
        val s = session ?: return
        for ((id, h) in handles) {
            val it = items[id] ?: continue
            val th: TorrentHandle = s.find(h) ?: continue
            val st = runCatching { th.status() }.getOrNull() ?: continue
            it.done = st.totalWantedDone(); it.size = st.totalWanted().takeIf { v -> v > 0 } ?: it.size
            it.down = st.downloadPayloadRate().toLong(); it.up = st.uploadPayloadRate().toLong(); it.peers = st.numPeers()
            it.uploaded = st.allTimeUpload()
            val err = st.errorCode()
            if (err != null && err.isError) { it.state = State.ERROR; it.error = err.message; stopJob(it); continue }
            when (st.state()) {
                TorrentStatus.State.CHECKING_FILES, TorrentStatus.State.CHECKING_RESUME_DATA, TorrentStatus.State.DOWNLOADING_METADATA -> it.state = State.METADATA
                TorrentStatus.State.FINISHED, TorrentStatus.State.SEEDING -> {
                    if (it.finished == 0L) { it.finished = System.currentTimeMillis(); AppLog.i("torrent finished") }
                    if (settings.seed) it.state = State.SEEDING else { stopJob(it); it.state = State.DONE }
                }
                else -> it.state = State.DOWNLOADING
            }
        }
    }

    // ------------------------------------------------------------ conditions and storage

    private fun onWifi(): Boolean = runCatching {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true || caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
    }.getOrDefault(false)

    private fun charging(): Boolean = runCatching {
        val b = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }.getOrDefault(false)

    private fun holdWake(on: Boolean) {
        val pm = app.getSystemService(PowerManager::class.java)
        if (on) {
            if (wake?.isHeld != true) wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "simbridge:downloads").apply { setReferenceCounted(false); acquire(10 * 60_000L) }
            else wake?.acquire(10 * 60_000L)
        } else if (wake?.isHeld == true) runCatching { wake?.release() }
    }

    private val file get() = File(app.filesDir, "downloads.json")

    @Synchronized private fun persist() = runCatching {
        val a = JSONArray(synchronized(order) { order.mapNotNull { items[it]?.save() } })
        val tmp = File(file.path + ".tmp")
        tmp.writeText(JSONObject().put("items", a).put("settings", settings.json()).toString())
        tmp.renameTo(file)
    }

    private fun load() = runCatching {
        if (!file.exists()) return@runCatching
        val o = JSONObject(file.readText())
        settings = Settings.from(o.optJSONObject("settings"))
        val a = o.optJSONArray("items") ?: JSONArray()
        for (i in 0 until a.length()) {
            val j = a.getJSONObject(i)
            val st = runCatching { State.valueOf(j.optString("state").uppercase()) }.getOrDefault(State.QUEUED)
            val it = Item(j.getString("id"), if (j.optString("kind") == "torrent") Kind.TORRENT else Kind.HTTP, j.getString("source"), j.optString("name"),
                j.optLong("size", -1), j.optLong("done"), if (st == State.DONE || st == State.ERROR) st else State.QUEUED, j.optBoolean("paused"),
                j.optString("error"), j.optLong("added"), j.optLong("finished"), uploaded = j.optLong("uploaded"))
            items[it.id] = it; order.add(it.id)
        }
    }.onFailure { AppLog.w("downloads: could not read the list: ${it.message}") }

    private object Uri { fun decode(s: String): String = runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s) }
}
