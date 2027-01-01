package io.github.simbridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class ModelStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var dir: File
    private val server = HashMap<String, ByteArray>()
    private val asked = ArrayList<String>()
    private val model = ByteArray(50_000) { (it * 31).toByte() }
    private val vocab = "vocabulary".toByteArray()

    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun file(path: String, b: ByteArray) = ModelFile(path, b.size.toLong(), gz(b).size.toLong(), sha(b))
    private fun open(url: String): InputStream { asked += url; return ByteArrayInputStream(server[url] ?: throw IOException("404 $url")) }
    private fun store() = ModelStore(dir, "https://x", mapOf(
        "en-tr" to mapOf("model" to file("m/tr.gz", model), "vocab" to file("v/tr.gz", vocab)),
        "tr-en" to mapOf("model" to file("m/en.gz", model))), ::open)

    @Before fun setUp() {
        dir = File(tmp.root, "models")
        server["https://x/m/tr.gz"] = gz(model); server["https://x/v/tr.gz"] = gz(vocab); server["https://x/m/en.gz"] = gz(model)
    }

    @Test fun downloadsChecksAndKeeps() {
        val s = store()
        assertFalse(s.ready("en-tr"))
        var bytes = 0L
        s.download("en-tr") { bytes = it }
        assertTrue(s.ready("en-tr"))
        assertEquals((gz(model).size + gz(vocab).size).toLong(), bytes)
        assertArrayEquals(model, s.files("en-tr").getValue("model").readBytes())
        assertArrayEquals(vocab, s.files("en-tr").getValue("vocab").readBytes())
        assertEquals(listOf("en-tr"), s.downloaded())
        assertEquals((model.size + vocab.size).toLong(), s.usedBytes("en-tr"))
        asked.clear(); s.download("en-tr") {}
        assertTrue("already there: nothing to fetch", asked.isEmpty())
        assertTrue("a new start finds it", store().ready("en-tr"))
    }

    private fun refuses(what: String) {
        val s = store()
        try { s.download("en-tr") {}; throw AssertionError("accepted: $what") } catch (e: IOException) { /* right */ }
        assertFalse(what, s.ready("en-tr"))
        assertTrue("nothing half finished stays", dir.walk().none { it.isFile && it.name.endsWith(".part") })
        assertFalse("a refused file is not kept", File(dir, "en-tr/model").let { it.exists() && !it.readBytes().contentEquals(model) })
    }

    @Test fun refusesAChangedFile() { server["https://x/m/tr.gz"] = gz(model.copyOf().also { it[100] = 1 }); refuses("changed") }
    @Test fun refusesATruncatedFile() { server["https://x/m/tr.gz"] = gz(model).copyOf(500); refuses("cut off") }
    @Test fun refusesWhatIsNotGzip() { server["https://x/m/tr.gz"] = "<html>login</html>".toByteArray(); refuses("a login page") }
    @Test fun refusesAMissingFile() { server.remove("https://x/v/tr.gz"); refuses("missing") }

    @Test fun stopsAtTheKnownSize() {
        // A tiny download that unpacks to far more than the model: must stop early, not fill the phone.
        val bomb = gz(ByteArray(20_000_000)); server["https://x/m/tr.gz"] = bomb
        refuses("zip bomb")
        // An endless answer.
        var served = 0L
        val s = ModelStore(dir, "https://x", mapOf("en-tr" to mapOf("model" to file("m/tr.gz", model)))) {
            object : InputStream() {
                override fun read(): Int { served++; return 0x1f }
                override fun read(b: ByteArray, o: Int, n: Int): Int { served += n; b.fill(0x1f, o, o + n); return n }
            }
        }
        try { s.download("en-tr") {}; throw AssertionError("accepted endless") } catch (e: IOException) { /* right */ }
        assertTrue("read $served", served < 1_000_000)
    }

    @Test fun carriesOnAfterAFailure() {
        server.remove("https://x/v/tr.gz")
        val s = store()
        runCatching { s.download("en-tr") {} }
        server["https://x/v/tr.gz"] = gz(vocab); asked.clear()
        s.download("en-tr") {}
        assertTrue(s.ready("en-tr"))
        assertEquals("the finished model isn't fetched twice", listOf("https://x/v/tr.gz"), asked)
    }

    @Test fun deletesAndTidies() {
        val s = store()
        s.download("en-tr") {}; s.download("tr-en") {}
        s.delete("en-tr")
        assertFalse(s.ready("en-tr")); assertTrue(s.ready("tr-en"))
        assertEquals(0L, s.usedBytes("en-tr"))
        File(dir, "xx-en").mkdirs(); File(dir, "xx-en/model").writeText("old"); File(dir, "tr-en/model.part").writeText("half")
        s.tidy()
        assertFalse("a pair the app doesn't know any more", File(dir, "xx-en").exists())
        assertFalse(File(dir, "tr-en/model.part").exists())
        assertTrue(s.ready("tr-en"))
    }

    @Test fun aNewerModelReplacesTheOldOne() {
        store().download("tr-en") {}
        val newer = ByteArray(40_000) { 7 }; server["https://x/m/en2.gz"] = gz(newer)
        val s = ModelStore(dir, "https://x", mapOf("tr-en" to mapOf("model" to file("m/en2.gz", newer))), ::open)
        assertFalse("the old file is not the new model", s.ready("tr-en"))
        s.download("tr-en") {}
        assertArrayEquals(newer, s.files("tr-en").getValue("model").readBytes())
    }

    @Test fun unknownPairs() {
        val s = store()
        assertFalse(s.ready("en-xx"))
        try { s.download("../../etc") {}; throw AssertionError() } catch (e: IOException) { /* right */ }
        s.delete("../../etc")
    }
}