package io.github.sparkcyf.voicesipagent.privileged.shell

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class ScreenStreamTest {
    private fun nal(vararg b: Int) = byteArrayOf(0, 0, 0, 1) + ByteArray(b.size) { b[it].toByte() }

    @Test fun splitsAtLongAndShortStartCodes() {
        val got = ArrayList<ByteArray>()
        ScreenStream.splitNals((nal(0x67, 1, 0, 2) + byteArrayOf(0, 0, 1, 0x68, 3) + nal(0x65, 9)).inputStream()) { got += it }
        assertEquals(3, got.size)
        assertArrayEquals(nal(0x67, 1, 0, 2), got[0])
        assertArrayEquals(nal(0x68, 3), got[1])
        assertArrayEquals(nal(0x65, 9), got[2])
    }

    /** The last frame before the screen goes still must arrive without waiting for the next change. */
    @Test fun sendsAFrameWhenTheStreamGoesQuiet() {
        val out = PipedOutputStream()
        val inp = PipedInputStream(out, 64 * 1024)
        val got = LinkedBlockingQueue<ByteArray>()
        val t = Thread { ScreenStream.splitNals(inp) { got += it } }.apply { start() }
        out.write(nal(0x41, 7)); out.flush()
        assertArrayEquals(nal(0x41, 7), got.poll(3, TimeUnit.SECONDS))
        out.write(nal(0x41, 8)); out.close()
        assertArrayEquals(nal(0x41, 8), got.poll(3, TimeUnit.SECONDS))
        t.join(1000)
    }
}
