package io.github.sparkcyf.voicesipagent.privileged.shell

import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest

/**
 * Live screen and touch for remote control, the way scrcpy does it: the screen is encoded as
 * H.264 by the system encoder (screenrecord) and streamed over one LAN socket; touches and keys
 * come back on the same socket and are injected straight into the input system (no `input`
 * process per tap).
 *
 * The socket only accepts the main phone that knows the one-time key sent over the authenticated
 * SIP control channel, and everything on it is encrypted with that key (AES-CTR, one IV per
 * direction).
 */
internal object ScreenStream {
    private const val TAG = "VsaScreen"
    /** Sent to the main phone, which offers pinch, rotation etc. only when the gateway knows them. */
    private const val PROTOCOL = 2
    @Volatile private var server: ServerSocket? = null
    @Volatile private var live: Session? = null
    @Volatile private var worker: Thread? = null

    /** One connection. Nothing here is shared, so a session that is still closing can't disturb the next. */
    private class Session(val socket: Socket, val down: GcmFrames) {
        val out = DataOutputStream(java.io.BufferedOutputStream(socket.getOutputStream(), 64 * 1024))
        @Volatile var proc: Process? = null
        /** The recorder was stopped on purpose and starts again. */
        @Volatile var restarting = false
        val closed get() = socket.isClosed
        fun close() { runCatching { socket.close() }; runCatching { proc?.destroy() } }

        fun restartVideo() { restarting = true; runCatching { proc?.destroy() } }

        /** One frame: [type][payload]. */
        fun packet(type: Byte, data: ByteArray, len: Int = data.size) {
            val b = ByteArray(len + 1); b[0] = type; System.arraycopy(data, 0, b, 1, len)
            down.write(out, b)
        }
    }

    const val FLAG_SCREEN_OFF = 1
    const val FLAG_AUDIO = 2
    /** Follow the SIM phone's rotation instead of holding it upright. */
    const val FLAG_ROTATE = 4
    private const val VIDEO: Byte = 0
    private const val AUDIO: Byte = 1
    private const val CLIP: Byte = 2
    private const val SIZE: Byte = 3
    private const val PONG: Byte = 4
    private const val QUIET_MS = 8L

    /** [arg] = "port keyHex ivDownHex ivUpHex maxWidth bitRate flags". Returns "listening" or throws. */
    fun start(arg: String): String {
        val p = arg.split(' ')
        require(p.size >= 5) { "bad arguments" }
        val port = p[0].toInt().also { require(it in 1024..65535) }
        val key = hex(p[1]).also { require(it.size == 16) }
        val ivDown = hex(p[2]).also { require(it.size == 16) }
        val ivUp = hex(p[3]).also { require(it.size == 16) }
        val opts = Opts(p[4].toInt().coerceIn(360, 2160), p.getOrNull(5)?.toIntOrNull()?.coerceIn(500_000, 20_000_000) ?: 6_000_000,
            p.getOrNull(6)?.toIntOrNull() ?: 0)
        stop()
        val ss = ServerSocket().apply { reuseAddress = true; soTimeout = 15_000; bind(InetSocketAddress(port)) }
        server = ss
        worker = Thread({ serve(ss, key, ivDown, ivUp, opts) }, "screen-stream").apply { isDaemon = true; start() }
        return "listening"
    }

    private class Opts(val maxW: Int, val bitRate: Int, val flags: Int)

    fun stop(): String {
        runCatching { server?.close() }
        live?.close()
        // The old session puts rotation and panel back first; otherwise the next one saves its values.
        worker?.join(2500)
        server = null; live = null; worker = null
        return "stopped"
    }

    private fun serve(ss: ServerSocket, key: ByteArray, ivDown: ByteArray, ivUp: ByteArray, o: Opts) {
        val screenOff = o.flags and FLAG_SCREEN_OFF != 0
        val rotate = o.flags and FLAG_ROTATE != 0
        var session: Session? = null
        var restoreRotation: Pair<String, String>? = null
        try {
            val s = ss.accept()
            ss.close()
            s.tcpNoDelay = true
            // Proof of the key: SHA-256(key) prefix, sent in clear by the client.
            s.soTimeout = 5000
            val proof = ByteArray(16).also { DataInputStream(s.getInputStream()).readFully(it) }
            if (!MessageDigest.isEqual(proof, MessageDigest.getInstance("SHA-256").digest(key).copyOf(16))) {
                Log.w(TAG, "rejected a client without the key"); s.close(); return
            }
            s.soTimeout = 0
            val c = Session(s, GcmFrames(key, ivDown)).also { session = it; live = it }
            val inp = DataInputStream(java.io.BufferedInputStream(s.getInputStream()))
            val up = GcmFrames(key, ivUp)
            if (!rotate) { restoreRotation = Portrait.lock(); Thread.sleep(400) }
            val first = Size.of(o.maxW)
            c.down.write(c.out, first.bytes(PROTOCOL))
            Thread({ readInput(inp, up, c) }, "screen-input").apply { isDaemon = true; start() }
            // Shared clipboard: what's copied here appears on the main phone.
            Thread({
                var last = Clip.get()
                while (!c.closed) {
                    runCatching { Thread.sleep(1000) }
                    val now = Clip.get()
                    if (now != null && now != last && now != Clip.lastSet) runCatching { c.packet(CLIP, now.toByteArray()) }
                    last = now
                }
            }, "screen-clip").apply { isDaemon = true; start() }
            // Keep the phone awake while controlled (and its panel dark, if asked).
            Thread({
                while (!c.closed) {
                    runCatching { Thread.sleep(15_000) }
                    if (c.closed) break
                    key(KeyEvent.KEYCODE_WAKEUP, long = false)
                    if (screenOff) DisplayPower.set(false)
                }
            }, "screen-awake").apply { isDaemon = true; start() }
            if (o.flags and FLAG_AUDIO != 0) Thread({ audio(c) }, "screen-audio").apply { isDaemon = true; start() }
            pump(c, first, o, screenOff, rotate)
        } catch (t: Throwable) {
            Log.i(TAG, "stream ended: ${t.message}")
        } finally {
            session?.close()
            if (session != null && screenOff) DisplayPower.set(true)
            restoreRotation?.let { Portrait.restore(it) }
        }
    }

    /** The screen as it is turned right now, and the video size that fits it. */
    private data class Size(val w: Int, val h: Int, val vw: Int, val vh: Int) {
        fun bytes(extra: Int? = null): ByteArray = java.nio.ByteBuffer.allocate(if (extra == null) 16 else 20)
            .putInt(w).putInt(h).putInt(vw).putInt(vh).apply { extra?.let { putInt(it) } }.array()

        companion object {
            /** [maxW] limits the short side, so quality is the same upright and sideways. */
            fun of(maxW: Int): Size {
                val (w, h) = screenSize()
                val short = minOf(w, h)
                val target = minOf(maxW, short)
                fun fit(v: Int) = (v.toLong() * target / short).toInt() / 16 * 16
                return Size(w, h, fit(w), fit(h))
            }
        }
    }

    /** Runs screenrecord (restarting it at its time limit or when the screen turns), one NAL unit per packet. */
    private fun pump(c: Session, first: Size, o: Opts, screenOff: Boolean, rotate: Boolean) {
        var noLimit = true
        var failures = 0
        var size = first
        if (rotate) Thread({
            while (!c.closed) {
                runCatching { Thread.sleep(400) }
                // Only stop the recorder here; the loop below starts it again with the new size.
                val (w, h) = screenSize()
                if (w != size.w || h != size.h) c.restartVideo()
            }
        }, "screen-rotation").apply { isDaemon = true; start() }
        while (!c.closed) {
            // screenrecord fails while the display is off: wake it first.
            key(KeyEvent.KEYCODE_WAKEUP, long = false)
            Thread.sleep(300)
            if (rotate) {
                val now = Size.of(o.maxW)
                if (now != size) { size = now; c.packet(SIZE, now.bytes()) }
            }
            val cmd = mutableListOf("screenrecord", "--output-format=h264", "--size", "${size.vw}x${size.vh}", "--bit-rate", o.bitRate.toString())
            if (noLimit) cmd += "--time-limit=0"
            cmd += "-"
            val p = ProcessBuilder(cmd).redirectErrorStream(false).start().also { c.restarting = false; c.proc = it }
            // Panel off only once recording runs: the picture keeps flowing, the glass stays dark.
            if (screenOff) Thread { Thread.sleep(800); if (!c.closed) DisplayPower.set(false) }.start()
            var sent = 0
            try {
                splitNals(p.inputStream) { nal -> c.packet(VIDEO, nal); sent++ }
            } catch (e: java.io.IOException) {
                if (!c.restarting) throw e   // stopping the recorder closes the pipe under the reader
            }
            p.destroy()
            if (sent > 0) { failures = 0; continue }
            // Older Android has no unlimited recording: retry with the 3-minute default.
            if (++failures == 2) noLimit = false
            if (failures > 4) throw IllegalStateException("screenrecord gave no video")
        }
    }

    /** Phone sound as raw 48 kHz stereo PCM (plenty of room on a LAN; no encoder delay). */
    @Suppress("MissingPermission")
    private fun audio(c: Session) {
        val rate = 48_000
        val min = android.media.AudioRecord.getMinBufferSize(rate, android.media.AudioFormat.CHANNEL_IN_STEREO, android.media.AudioFormat.ENCODING_PCM_16BIT)
        val rec = runCatching {
            android.media.AudioRecord(android.media.MediaRecorder.AudioSource.REMOTE_SUBMIX, rate,
                android.media.AudioFormat.CHANNEL_IN_STEREO, android.media.AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 19_200) * 2)
        }.getOrNull()
        if (rec == null || rec.state != android.media.AudioRecord.STATE_INITIALIZED) { Log.w(TAG, "no audio capture"); return }
        val buf = ByteArray(3840)   // 20 ms
        try {
            rec.startRecording()
            while (!c.closed) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) c.packet(AUDIO, buf, n)
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { rec.stop() }; rec.release()
        }
    }

    /**
     * Splits an Annex-B H.264 byte stream at its start codes; each NAL is emitted with a 4-byte start
     * code. The encoder writes a frame in one go, so when the stream goes quiet the frame is complete:
     * it is sent then, not when the next one starts (that kept the picture one change behind).
     */
    internal fun splitNals(inp: InputStream, emit: (ByteArray) -> Unit) {
        val buf = java.io.ByteArrayOutputStream(64 * 1024)
        val start = byteArrayOf(0, 0, 0, 1)
        var zeros = 0
        var started = false
        val chunk = ByteArray(64 * 1024)
        fun flush(drop: Int) {
            val bytes = buf.toByteArray()
            if (started && bytes.size > drop) emit(start + bytes.copyOf(bytes.size - drop))
            buf.reset()
        }
        while (true) {
            val n = inp.read(chunk)
            if (n < 0) break
            for (i in 0 until n) {
                val b = chunk[i].toInt() and 0xff
                if (b == 1 && zeros >= 2) {
                    // The zeros of this start code were already buffered: cut them off.
                    flush(if (started) zeros else 0)
                    started = true; zeros = 0
                    continue
                }
                zeros = if (b == 0) zeros + 1 else 0
                if (started) buf.write(b)
            }
            if (started && buf.size() > 0 && inp.available() == 0) {
                Thread.sleep(QUIET_MS)
                if (inp.available() == 0) { flush(0); started = false; zeros = 0 }
            }
        }
        flush(0)
    }

    // ------------------------------------------------------------ input

    /**
     * One command per frame: "d x y" / "m x y" / "u x y" one finger, "p ACTION id x y [id x y ...]" any
     * number of fingers, "w x y v h" mouse wheel, "k CODE" key, "l CODE" long press, "s text",
     * "c text" clipboard, "v text" paste, "b notifications|settings|close" status bar,
     * "i" new key frame, "q token" ping.
     */
    private fun readInput(inp: DataInputStream, up: GcmFrames, s: Session) {
        var downAt = 0L
        try {
            while (true) {
                val line = up.read(inp).toString(Charsets.UTF_8)
                val c = line.firstOrNull() ?: continue
                val a = line.drop(2)
                when (c) {
                    'd', 'm', 'u' -> {
                        val (x, y) = a.split(' ').map { it.toFloat() }
                        val now = SystemClock.uptimeMillis()
                        if (c == 'd') downAt = now
                        val action = when (c) { 'd' -> MotionEvent.ACTION_DOWN; 'm' -> MotionEvent.ACTION_MOVE; else -> MotionEvent.ACTION_UP }
                        val e = MotionEvent.obtain(downAt, now, action, x, y, 0)
                        e.source = InputDevice.SOURCE_TOUCHSCREEN
                        inject(e); e.recycle()
                    }
                    'p' -> {
                        val f = a.split(' ')
                        val action = f[0].toInt()
                        val n = (f.size - 1) / 3
                        val now = SystemClock.uptimeMillis()
                        if (action == MotionEvent.ACTION_DOWN) downAt = now
                        val props = Array(n) { i -> MotionEvent.PointerProperties().apply { id = f[1 + i * 3].toInt(); toolType = MotionEvent.TOOL_TYPE_FINGER } }
                        val pos = Array(n) { i -> MotionEvent.PointerCoords().apply {
                            x = f[2 + i * 3].toFloat(); y = f[3 + i * 3].toFloat(); pressure = 1f; size = 1f } }
                        val e = MotionEvent.obtain(downAt, now, action, n, props, pos, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
                        inject(e); e.recycle()
                    }
                    'w' -> {
                        val f = a.split(' ').map { it.toFloat() }
                        val now = SystemClock.uptimeMillis()
                        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE })
                        val pos = arrayOf(MotionEvent.PointerCoords().apply { x = f[0]; y = f[1]
                            setAxisValue(MotionEvent.AXIS_VSCROLL, f[2]); setAxisValue(MotionEvent.AXIS_HSCROLL, f[3]) })
                        val e = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, props, pos, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
                        inject(e); e.recycle()
                    }
                    'b' -> ShellEnv.run("cmd", "statusbar", when (a) {
                        "notifications" -> "expand-notifications"; "settings" -> "expand-settings"; else -> "collapse" })
                    'i' -> s.restartVideo()
                    'q' -> s.packet(PONG, a.toByteArray())
                    'k', 'l' -> key(a.toInt(), long = c == 'l')
                    // Clipboard from the main phone: 'c' copies it here, 'v' copies and pastes.
                    'c' -> Clip.set(a)
                    'v' -> { Clip.set(a); key(KeyEvent.KEYCODE_PASTE, long = false) }
                    's' -> {
                        val keys = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(a.toCharArray())
                        if (keys != null) keys.forEach { inject(it) }
                        else {   // letters the key map doesn't have (ğ, ş, Arabic, emoji...): paste them
                            Clip.set(a); key(KeyEvent.KEYCODE_PASTE, long = false)
                            Thread.sleep(150)   // the app reads the clipboard before the next letter replaces it
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            s.close()
        }
    }

    private fun key(code: Int, long: Boolean) {
        val now = SystemClock.uptimeMillis()
        inject(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        if (long) {
            Thread.sleep(700)
            inject(KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, code, 1, 0, -1, 0, KeyEvent.FLAG_LONG_PRESS))
        }
        inject(KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0))
    }

    private val injector: (android.view.InputEvent) -> Unit by lazy {
        // Android 14+: InputManagerGlobal; older: InputManager.getInstance(). Mode 0 = async.
        val (target, cls) = runCatching {
            val c = Class.forName("android.hardware.input.InputManagerGlobal")
            c.getMethod("getInstance").invoke(null) to c
        }.getOrElse {
            val c = Class.forName("android.hardware.input.InputManager")
            c.getMethod("getInstance").invoke(null) to c
        }
        val m = cls.getMethod("injectInputEvent", android.view.InputEvent::class.java, Int::class.javaPrimitiveType)
        val f: (android.view.InputEvent) -> Unit = { e -> m.invoke(target, e, 0) }
        f
    }

    private fun inject(e: android.view.InputEvent) = runCatching { injector(e) }.onFailure { Log.w(TAG, "inject failed: ${it.message}") }

    /** Turns the panel off or on without changing the display state (what scrcpy's --turn-screen-off does). */
    private object DisplayPower {
        private val sc by lazy { Class.forName("android.view.SurfaceControl") }

        private fun token(): android.os.IBinder? = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                // Android 14+: the display tokens moved to DisplayControl in services.jar.
                val factory = Class.forName("com.android.internal.os.ClassLoaderFactory")
                val create = factory.getDeclaredMethod("createClassLoader", String::class.java, String::class.java, String::class.java,
                    ClassLoader::class.java, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, String::class.java)
                val loader = create.invoke(null, "/system/framework/services.jar", null, null, ClassLoader.getSystemClassLoader(), 0, true, null) as ClassLoader
                val dc = loader.loadClass("com.android.server.display.DisplayControl")
                Runtime::class.java.getDeclaredMethod("loadLibrary0", Class::class.java, String::class.java)
                    .apply { isAccessible = true }.invoke(Runtime.getRuntime(), dc, "android_servers")
                val ids = dc.getMethod("getPhysicalDisplayIds").invoke(null) as LongArray
                dc.getMethod("getPhysicalDisplayToken", Long::class.javaPrimitiveType).invoke(null, ids.first()) as android.os.IBinder
            } else sc.getMethod("getInternalDisplayToken").invoke(null) as android.os.IBinder
        }.onFailure { Log.w(TAG, "no display token: ${it.message}") }.getOrNull()

        private val display by lazy { token() }

        fun set(on: Boolean) {
            val t = display ?: return
            runCatching { sc.getMethod("setDisplayPowerMode", android.os.IBinder::class.java, Int::class.javaPrimitiveType).invoke(null, t, if (on) 2 else 0) }
                .onFailure { Log.w(TAG, "display power: ${it.message}") }
        }
    }

    // ------------------------------------------------------------ helpers

    /** Logical size of the main display: width and height swap when the phone is turned. */
    private fun screenSize(): Pair<Int, Int> {
        runCatching {
            val g = Class.forName("android.hardware.display.DisplayManagerGlobal").getMethod("getInstance").invoke(null)
            val info = g.javaClass.getMethod("getDisplayInfo", Int::class.javaPrimitiveType).invoke(g, 0)!!
            fun f(n: String) = info.javaClass.getField(n).getInt(info)
            return f("logicalWidth") to f("logicalHeight")
        }.onFailure { Log.w(TAG, "display info: ${it.message}") }
        val out = ShellEnv.run("wm", "size").out
        val m = Regex("(?:Override|Physical) size: (\\d+)x(\\d+)").findAll(out).lastOrNull() ?: return 1080 to 2340
        return m.groupValues[1].toInt() to m.groupValues[2].toInt()
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

/**
 * Authenticated frames for the remote-screen socket: AES-GCM, one 12-byte nonce per frame
 * (4-byte direction prefix + 8-byte counter), so a frame that was changed, replayed or dropped
 * on the Wi-Fi fails to open and ends the session. Wire format: [int length][ciphertext + tag].
 * The same class exists on the gateway side; keep both in step.
 */
internal class GcmFrames(key: ByteArray, prefix: ByteArray) {
    private val k = javax.crypto.spec.SecretKeySpec(key, "AES")
    private val pre = prefix.copyOf(4)
    private var sent = 0L
    private var got = 0L

    private fun nonce(n: Long) = java.nio.ByteBuffer.allocate(12).put(pre).putLong(n).array()
    private fun gcm(mode: Int, n: Long) = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        .apply { init(mode, k, javax.crypto.spec.GCMParameterSpec(128, nonce(n))) }

    @Synchronized fun write(out: java.io.DataOutputStream, data: ByteArray, off: Int = 0, len: Int = data.size) {
        val c = gcm(javax.crypto.Cipher.ENCRYPT_MODE, sent++).doFinal(data, off, len)
        out.writeInt(c.size); out.write(c); out.flush()
    }

    fun read(inp: java.io.DataInputStream): ByteArray {
        val len = inp.readInt()
        require(len in 16..(8 shl 20)) { "bad frame" }
        val c = ByteArray(len).also { inp.readFully(it) }
        return gcm(javax.crypto.Cipher.DECRYPT_MODE, got++).doFinal(c)   // throws AEADBadTagException if tampered
    }
}

/** Keeps the SIM phone upright while it is controlled, then puts its rotation settings back. */
internal object Portrait {
    fun lock(): Pair<String, String> {
        val auto = ShellEnv.run("settings", "get", "system", "accelerometer_rotation").out.trim()
        val user = ShellEnv.run("settings", "get", "system", "user_rotation").out.trim()
        ShellEnv.run("settings", "put", "system", "accelerometer_rotation", "0")
        ShellEnv.run("settings", "put", "system", "user_rotation", "0")
        return auto to user
    }

    fun restore(r: Pair<String, String>) {
        if (r.second.toIntOrNull() != null) ShellEnv.run("settings", "put", "system", "user_rotation", r.second)
        if (r.first.toIntOrNull() != null) ShellEnv.run("settings", "put", "system", "accelerometer_rotation", r.first)
    }
}

/**
 * The SIM phone's clipboard, reached as the shell user through the clipboard service (the same
 * way `cmd clipboard` would). Method signatures differ between Android versions, so arguments are
 * filled by type.
 */
internal object Clip {
    @Volatile var lastSet: String? = null

    private val service: Any? by lazy {
        runCatching {
            val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "clipboard")
            Class.forName("android.content.IClipboard\$Stub").getMethod("asInterface", android.os.IBinder::class.java).invoke(null, binder)
        }.getOrNull()
    }

    private fun args(m: java.lang.reflect.Method, first: Any?): Array<Any?> {
        var strings = 0
        return m.parameterTypes.mapIndexed { i, t ->
            when {
                i == 0 && first != null -> first
                t == String::class.java -> if (strings++ == 0) "com.android.shell" else null
                t == Int::class.javaPrimitiveType -> 0
                else -> null
            }
        }.toTypedArray()
    }

    private val getter by lazy { service?.javaClass?.methods?.first { it.name == "getPrimaryClip" } }
    private val setter by lazy { service?.javaClass?.methods?.first { it.name == "setPrimaryClip" } }

    fun get(): String? = runCatching {
        val svc = service ?: return null
        val m = getter ?: return null
        val clip = m.invoke(svc, *args(m, null)) as? android.content.ClipData ?: return null
        if (clip.itemCount == 0) null else clip.getItemAt(0).text?.toString()
    }.getOrNull()

    fun set(text: String) {
        runCatching {
            val svc = service ?: return
            val m = setter ?: return
            lastSet = text
            m.invoke(svc, *args(m, android.content.ClipData.newPlainText("SimBridge", text)))
        }.onFailure { android.util.Log.w("VsaScreen", "clipboard: ${it.message}") }
    }
}
