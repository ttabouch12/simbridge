package io.github.sparkcyf.voicesipagent.app

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Logcat plus a small in-memory tail for the UI. Callers must not log PCM, passwords or full numbers. */
object AppLog {
    private const val TAG = "VoiceSipAgent"
    private const val KEEP = 200
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val lines = ArrayDeque<String>()
    private val _tail = MutableStateFlow<List<String>>(emptyList())
    val tail: StateFlow<List<String>> = _tail

    fun i(msg: String) = add(msg) { Log.i(TAG, it) }

    fun w(msg: String, t: Throwable? = null) = add(if (t == null) msg else "$msg: $t") { Log.w(TAG, it, t) }

    /**
     * Also kept in a file that survives restarts (Android/data/<app>/files/logs/gateway.log,
     * readable with adb), so a missed call can still be traced the next day. Rotates at 1 MB.
     */
    @Volatile private var file: java.io.File? = null
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "applog").apply { isDaemon = true } }
    private val day = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    fun init(context: android.content.Context) {
        file = runCatching { java.io.File(context.getExternalFilesDir("logs") ?: java.io.File(context.filesDir, "logs"), "gateway.log").also { it.parentFile?.mkdirs() } }.getOrNull()
    }

    private fun persist(line: String) {
        val f = file ?: return
        writer.execute {
            runCatching {
                if (f.length() > 1_000_000) f.renameTo(java.io.File(f.parentFile, "gateway.1.log"))
                f.appendText(line + "\n")
            }
        }
    }

    private fun add(msg: String, sink: (String) -> Unit) {
        sink(msg)
        persist("${day.format(Date())} $msg")
        synchronized(lines) {
            lines.addLast("${fmt.format(Date())} $msg")
            while (lines.size > KEEP) lines.removeFirst()
            _tail.value = lines.toList()
        }
    }
}
