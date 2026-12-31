package io.github.sparkcyf.voicesipagent.app

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.security.MessageDigest

/**
 * Receives a main phone's photo and file backup over one TCP connection, opened with a one-time
 * token sent over the authenticated control channel (like [SpeedServer]). Files land in
 * "SimBridge Backup/<phone>/" on this phone's storage or its SD card, and each one is answered
 * with the SHA-256 of what was written, so the main phone only frees space for verified copies.
 *
 * Commands: 'f' root, path, size, mtime, bytes -> sha256 | "ERR ...";
 * 'q' root, path -> size (-1 if missing) and sha256; 'x' ends the session.
 */
object BackupServer {
    const val PORT = 5068
    private const val INDEX = ".simbridge-backup.tsv"
    @Volatile private var server: ServerSocket? = null
    private val lan = io.github.sparkcyf.voicesipagent.sip.LanSourceFilter(io.github.sparkcyf.voicesipagent.sip.LanSourceFilter::notMobile)

    /** Where backups can go: this phone's storage and, if one is in, the SD card. */
    fun roots(ctx: Context): JSONArray {
        val out = JSONArray()
        fun add(id: String, dir: File?) {
            if (dir == null) return
            out.put(JSONObject().put("id", id).put("free", runCatching { dir.usableSpace }.getOrDefault(0L)))
        }
        add("internal", Environment.getExternalStorageDirectory())
        add("sd", sdCard(ctx))
        return out
    }

    private fun sdCard(ctx: Context): File? = runCatching {
        ctx.getSystemService(StorageManager::class.java).storageVolumes
            .firstOrNull { it.isRemovable && it.state == Environment.MEDIA_MOUNTED }?.directory
    }.getOrNull()

    /** The backup folders on this phone and its SD card (for a wipe). */
    fun folders(ctx: Context): List<File> = listOfNotNull(Environment.getExternalStorageDirectory(), sdCard(ctx)).map { File(it, "SimBridge Backup") }

    private fun base(ctx: Context, root: String, device: String): File {
        val top = if (root == "sd") sdCard(ctx) ?: error("no SD card") else Environment.getExternalStorageDirectory()
        val dev = device.replace(Regex("[^A-Za-z0-9 _.-]"), "_").take(40).ifBlank { "phone" }
        return File(top, "SimBridge Backup/$dev").apply { mkdirs() }
    }

    /** A path inside the backup folder: no "..", no absolute paths. */
    private fun safe(rel: String): String {
        val parts = rel.replace('\\', '/').split('/').filter { it.isNotBlank() && it != "." }
        require(parts.isNotEmpty() && parts.none { it == ".." }) { "bad path" }
        return parts.joinToString("/")
    }

    fun start(ctx: Context, token: String, device: String) {
        runCatching { server?.close() }
        val ss = ServerSocket().apply { reuseAddress = true; soTimeout = 20_000; bind(InetSocketAddress(PORT)) }
        server = ss
        Thread({
            try {
                ss.accept().use { s ->
                    ss.close()
                    if (!lan(s.inetAddress)) return@use  // same LAN-only guard as the other servers; the token alone is not the only gate
                    s.soTimeout = 120_000
                    val inp = DataInputStream(s.getInputStream().buffered(256 * 1024))
                    val out = DataOutputStream(s.getOutputStream().buffered())
                    val got = ByteArray(token.length).also { inp.readFully(it) }
                    if (!MessageDigest.isEqual(got, token.toByteArray())) return@use
                    val indexes = HashMap<String, MutableMap<String, String>>()
                    fun index(root: String): MutableMap<String, String> = indexes.getOrPut(root) {
                        val f = File(base(ctx, root, device), INDEX)
                        val m = LinkedHashMap<String, String>()
                        if (f.isFile) f.forEachLine { l -> l.split('\t').takeIf { it.size >= 4 }?.let { m[it[0]] = it[3] } }
                        m
                    }
                    val buf = ByteArray(256 * 1024)
                    var files = 0; var bytes = 0L
                    try { while (true) {
                        when (inp.read()) {
                            'f'.code -> {
                                val root = inp.readUTF(); val rel = inp.readUTF(); val size = inp.readLong(); val mtime = inp.readLong()
                                val reply = runCatching {
                                    val path = safe(rel)
                                    val dir = base(ctx, root, device)
                                    val dest = File(dir, path); dest.parentFile?.mkdirs()
                                    val tmp = File(dest.path + ".part")
                                    val md = MessageDigest.getInstance("SHA-256")
                                    tmp.outputStream().use { o ->
                                        var left = size
                                        while (left > 0) {
                                            val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                                            if (n < 0) error("connection closed")
                                            o.write(buf, 0, n); md.update(buf, 0, n); left -= n
                                        }
                                        o.fd.sync()
                                    }
                                    val sha = md.digest().joinToString("") { "%02x".format(it) }
                                    check(tmp.renameTo(dest)) { "could not save" }
                                    dest.setLastModified(mtime)
                                    index(root)[path] = sha
                                    File(dir, INDEX).appendText("$path\t$size\t$mtime\t$sha\n")
                                    files++; bytes += size
                                    sha
                                }.getOrElse { "ERR ${it.message}" }
                                out.writeUTF(reply); out.flush()
                            }
                            'q'.code -> {
                                val root = inp.readUTF(); val rel = inp.readUTF()
                                val r = runCatching {
                                    val path = safe(rel)
                                    val f = File(base(ctx, root, device), path)
                                    if (f.isFile) f.length() to index(root)[path].orEmpty() else -1L to ""
                                }.getOrDefault(-1L to "")
                                out.writeLong(r.first); out.writeUTF(r.second); out.flush()
                            }
                            else -> return@use
                        }
                    } } finally { if (files > 0) AppLog.i("backup: received $files file(s), ${bytes / 1_048_576} MB") }
                }
            } catch (t: Throwable) {
                AppLog.i("backup session ended: ${t.message}")
            } finally { runCatching { ss.close() } }
        }, "backup").apply { isDaemon = true; start() }
    }
}
