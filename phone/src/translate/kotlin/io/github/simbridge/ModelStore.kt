package io.github.simbridge

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** One file of a model pair: unpacked size, packed (.gz) download size and its SHA-256. */
data class ModelFile(val path: String, val size: Long, val packed: Long, val sha256: String)

/**
 * Keeps downloaded model files on disk. A file counts as finished only when it exists, has the
 * expected length and a matching <name>.sha256 marker, so a half or wrong download is never used.
 */
class ModelStore(
    private val dir: File,
    private val base: String,
    private val pairs: Map<String, Map<String, ModelFile>>,
    private val open: (String) -> InputStream,
) {
    private fun marker(f: File) = File(f.parentFile, "${f.name}.sha256")

    private fun finished(f: File, m: ModelFile) = f.isFile && f.length() == m.size &&
        marker(f).takeIf { it.isFile }?.readText() == m.sha256

    /** Files of a known pair by name; empty for an unknown pair so callers need no check. */
    fun files(pair: String): Map<String, File> = pairs[pair]?.mapValues { File(File(dir, pair), it.key) }.orEmpty()

    /** True when the pair is known and every file passed its size and checksum check. */
    fun ready(pair: String): Boolean = pairs[pair]?.all { (name, m) -> finished(File(File(dir, pair), name), m) } == true

    /**
     * Fetches and checks every missing file of a pair; [onBytes] gets the download's bytes so far.
     * Throws IOException on any problem, and then keeps only the files that are complete.
     */
    @Synchronized
    fun download(pair: String, onBytes: (Long) -> Unit) {
        val files = pairs[pair] ?: throw IOException("unknown pair $pair")
        val folder = File(dir, pair).apply { mkdirs() }
        var before = 0L
        for ((name, m) in files) {
            val target = File(folder, name)
            if (!finished(target, m)) {
                val part = File(folder, "$name.part")
                try {
                    fetch("$base/${m.path}", m, part) { onBytes(before + it) }
                    marker(target).delete()   // an older model may be there: never pair it with the new checksum
                    target.delete()
                    if (!part.renameTo(target)) throw IOException("can't store $name")
                    marker(target).writeText(m.sha256)
                } catch (e: Exception) {
                    part.delete()
                    throw e as? IOException ?: IOException("download failed: $name", e)
                }
            }
            before += m.packed
            onBytes(before)
        }
    }

    /** Unpacks one download into [part]. Both sizes are known, so nothing can fill the phone. */
    private fun fetch(url: String, m: ModelFile, part: File, onBytes: (Long) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        Limited(open(url), m.packed).use { packed ->
            part.outputStream().use { out ->
                val gz = GZIPInputStream(packed, BUF)
                val buf = ByteArray(BUF)
                while (true) {
                    val n = gz.read(buf)
                    if (n < 0) break
                    size += n
                    if (size > m.size) throw IOException("larger than expected: $url")
                    digest.update(buf, 0, n)
                    out.write(buf, 0, n)
                    onBytes(packed.total)
                }
                out.fd.sync()   // on the disk before the checksum file says it is complete
            }
        }
        if (size != m.size || digest.digest().joinToString("") { "%02x".format(it) } != m.sha256) throw IOException("not the expected file: $url")
    }

    fun delete(pair: String) {
        if (pair in pairs) File(dir, pair).deleteRecursively()
    }

    /** Space the finished models of a pair take. */
    fun usedBytes(pair: String): Long =
        pairs[pair]?.entries?.sumOf { (name, m) -> File(File(dir, pair), name).let { if (finished(it, m)) it.length() else 0L } } ?: 0L

    fun downloaded(): List<String> = pairs.keys.filter(::ready).sorted()

    /** Removes pairs this version doesn't know and downloads that were cut off. */
    fun tidy() {
        dir.listFiles()?.forEach { f -> if (f.name !in pairs) f.deleteRecursively() }
        dir.walk().filter { it.isFile && it.name.endsWith(".part") }.toList().forEach { it.delete() }
    }

    /** Counts what is read and stops at [limit]. */
    private class Limited(private val src: InputStream, private val limit: Long) : InputStream() {
        var total = 0L
            private set

        private fun count(n: Int): Int {
            if (n > 0) total += n
            if (total > limit) throw IOException("download larger than expected")
            return n
        }

        override fun read(): Int = src.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, o: Int, n: Int): Int = count(src.read(b, o, n))
        override fun available(): Int = src.available()
        override fun close() = src.close()
    }

    private companion object { const val BUF = 64 * 1024 }
}
