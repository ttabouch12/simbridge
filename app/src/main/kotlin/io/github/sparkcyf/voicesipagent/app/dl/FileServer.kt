package io.github.sparkcyf.voicesipagent.app.dl

import io.github.sparkcyf.voicesipagent.app.AppLog
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Hands finished downloads to the main phone: GET /f/<token>/<download id>/<file index>, with
 * Range support so an interrupted copy resumes. Tokens come over the authenticated control link
 * and expire; only the Wi-Fi and hotspot interfaces are served, never the mobile network.
 */
object FileServer {
    private val lan = io.github.sparkcyf.voicesipagent.sip.LanSourceFilter(io.github.sparkcyf.voicesipagent.sip.LanSourceFilter::notMobile)
    const val PORT = 8081
    private const val TOKEN_MS = 6 * 60 * 60_000L
    private var server: ServerSocket? = null
    private val tokens = ConcurrentHashMap<String, Long>()
    private val pool = Executors.newFixedThreadPool(4) { r -> Thread(r, "file-http").apply { isDaemon = true } }
    private val rnd = SecureRandom()

    /** A token valid for a few hours, and the addresses the main phone can try. */
    @Synchronized fun grant(): Pair<String, List<String>> {
        start()
        val now = System.currentTimeMillis()
        tokens.entries.removeIf { it.value < now }
        val t = ByteArray(18).also(rnd::nextBytes).joinToString("") { "%02x".format(it) }
        tokens[t] = now + TOKEN_MS
        return t to bases()
    }

    fun bases(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { local(it.name) }
            .flatMap { i -> i.inetAddresses.toList().filterIsInstance<Inet4Address>() }
            .map { "http://${it.hostAddress}:$PORT" }
    }.getOrDefault(emptyList())

    fun path(token: String, id: String, i: Int, name: String) = "/f/$token/$id/$i/" + URLEncoder.encode(name, "UTF-8").replace("+", "%20")

    private fun local(name: String) = name.startsWith("wlan") || name.startsWith("swlan") || name.startsWith("ap") || name.startsWith("softap")

    @Synchronized private fun start() {
        if (server != null) return
        val ss = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(PORT), 16) } }
            .onFailure { AppLog.w("file server: ${it.message}") }.getOrNull() ?: return
        server = ss
        Thread({
            while (!ss.isClosed) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                // Home Wi-Fi, hotspot, Wi-Fi Direct and VPN only: never mobile data or a public address.
                if (!lan(s.inetAddress)) { runCatching { s.close() }; continue }
                pool.execute { runCatching { serve(s) }; runCatching { s.close() } }
            }
        }, "file-accept").apply { isDaemon = true }.start()
    }

    private fun serve(s: Socket) {
        val ifName = runCatching { NetworkInterface.getByInetAddress(s.localAddress)?.name }.getOrNull().orEmpty()
        if (!s.localAddress.isLoopbackAddress && !local(ifName)) return
        s.soTimeout = 30_000
        val head = readHead(BufferedInputStream(s.getInputStream())) ?: return
        val lines = head.split("\r\n")
        val parts = lines[0].split(' ')
        if (parts.size < 2) return
        val method = parts[0]
        val headers = lines.drop(1).mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim().lowercase() to l.substring(it + 1).trim() } }.toMap()
        val out = s.getOutputStream()
        val seg = parts[1].substringBefore('?').split('/').filter { it.isNotEmpty() }
        if (seg == listOf("ping")) return reply(out, 200, "pong")
        if (method != "GET" && method != "HEAD") return reply(out, 400, "bad request")
        if (seg.size < 4 || seg[0] != "f") return reply(out, 404, "not found")
        val until = tokens[seg[1]]
        if (until == null || until < System.currentTimeMillis()) return reply(out, 401, "expired, open the download again on your phone")
        val file = Downloads.list(seg[2]).getOrNull(seg[3].toIntOrNull() ?: -1) ?: return reply(out, 404, "not found")
        val len = file.length()
        var from = 0L; var to = len - 1; var partial = false
        Regex("bytes=(\\d*)-(\\d*)").find(headers["range"].orEmpty())?.let { m ->
            val a = m.groupValues[1].toLongOrNull(); val b = m.groupValues[2].toLongOrNull()
            if (a != null) { from = a; if (b != null) to = minOf(b, len - 1) } else if (b != null) { from = maxOf(0, len - b) }
            partial = true
        }
        if (from > to && len > 0) {
            out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$len\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); return
        }
        val n = if (len == 0L) 0 else to - from + 1
        val type = java.net.URLConnection.guessContentTypeFromName(file.name) ?: "application/octet-stream"
        val disp = "attachment; filename*=UTF-8''" + URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
        val sb = StringBuilder(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
        sb.append("Content-Type: $type\r\nContent-Length: $n\r\nAccept-Ranges: bytes\r\nContent-Disposition: $disp\r\nConnection: close\r\n")
        if (partial) sb.append("Content-Range: bytes $from-$to/$len\r\n")
        sb.append("\r\n")
        out.write(sb.toString().toByteArray())
        if (method == "HEAD") { out.flush(); return }
        RandomAccessFile(file, "r").use { f ->
            f.seek(from)
            val buf = ByteArray(256 * 1024)
            var left = n
            while (left > 0) {
                val r = f.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (r < 0) break
                out.write(buf, 0, r); left -= r
            }
        }
        out.flush()
    }

    private fun reply(out: OutputStream, code: Int, text: String) {
        val b = text.toByteArray()
        out.write("HTTP/1.1 $code X\r\nContent-Type: text/plain\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); out.write(b); out.flush()
    }

    private fun readHead(inp: BufferedInputStream): String? {
        val b = ByteArrayOutputStream()
        var last4 = 0
        while (b.size() < 8192) {
            val c = inp.read(); if (c < 0) return null
            b.write(c); last4 = (last4 shl 8) or c
            if (last4 == 0x0D0A0D0A) return b.toString("ISO-8859-1").trimEnd()
        }
        return null
    }
}
