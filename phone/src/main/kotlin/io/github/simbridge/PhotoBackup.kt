package io.github.simbridge

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest

/**
 * Backs up chosen folders (photos, videos, any files) to the SIM phone, like a photo backup app:
 * on Wi-Fi while charging, only new or changed files, each copy checked by SHA-256. Space is freed
 * only for copies the SIM phone confirms it still has, and only when the user says so.
 */
object PhotoBackup {
    data class State(val running: Boolean = false, val done: Int = 0, val total: Int = 0, val message: String? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    @Volatile private var cancel = false
    private const val JOB = 4242
    private const val ID_DONE = 44
    const val ACTION_FREE = "io.github.simbridge.BACKUP_FREE"
    const val ACTION_NO = "io.github.simbridge.BACKUP_NO"

    /** Runs by itself every 6 hours when on unmetered Wi-Fi and charging; off removes the job. */
    fun schedule(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java)
        val prefs = LinkApp.core(ctx).prefs
        if (!prefs.backupOn || prefs.backupFolders.isEmpty()) { js.cancel(JOB); return }
        js.schedule(JobInfo.Builder(JOB, ComponentName(ctx, PhotoBackupJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresCharging(true)
            .setPeriodic(6 * 3_600_000L).setPersisted(true).build())
    }

    fun stop() { cancel = true }

    private data class Item(val doc: Uri, val rel: String, val size: Long, val mtime: Long)

    /** Every file in the chosen folders, with paths like "Camera/2026/IMG_1.jpg". */
    private fun scan(ctx: Context, tree: Uri): List<Item> {
        val out = ArrayList<Item>()
        val cr = ctx.contentResolver
        val top = DocumentsContract.getTreeDocumentId(tree)
        val topName = top.substringAfterLast(':').substringAfterLast('/').ifBlank { "files" }
        fun walk(docId: String, path: String) {
            val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            cr.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0); val name = c.getString(1) ?: continue
                    if (name.startsWith(".") || name.endsWith(".part")) continue
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) walk(id, "$path/$name")
                    else out += Item(DocumentsContract.buildDocumentUriUsingTree(tree, id), "$path/$name", c.getLong(3), c.getLong(4))
                }
            }
        }
        walk(top, topName)
        return out
    }

    /** One backup pass. [manual]: from "Back up now" (any network, not only while charging). */
    fun run(ctx: Context, manual: Boolean = false) {
        if (_state.value.running) return
        cancel = false
        val core = LinkApp.core(ctx)
        val prefs = core.prefs
        val index = BackupIndex.get(ctx)
        _state.value = State(running = true, message = ctx.getString(R.string.bk_scanning))
        var sent = 0; var bytes = 0L
        try {
            val todo = prefs.backupFolders.flatMap { runCatching { scan(ctx, Uri.parse(it)) }.getOrDefault(emptyList()) }
                .filter { !index.has(it.doc.toString(), it.size, it.mtime) }
            if (todo.isEmpty()) { _state.value = State(message = ctx.getString(R.string.bk_up_to_date)); return }
            val offer = core.control.startBackup(Build.MODEL) ?: error(ctx.getString(R.string.bk_no_gateway))
            check(offer.ok) { ctx.getString(R.string.bk_no_access) }
            val root = if (prefs.backupTarget == "sd" && offer.roots.contains("sd")) "sd" else "internal"
            val host = prefs.lastHost ?: error(ctx.getString(R.string.bk_no_gateway))
            Socket().use { s ->
                s.connect(InetSocketAddress(host, offer.port), 5000); s.soTimeout = 120_000
                val out = DataOutputStream(s.getOutputStream().buffered(256 * 1024))
                val inp = DataInputStream(s.getInputStream())
                out.write(offer.token.toByteArray()); out.flush()
                val buf = ByteArray(256 * 1024)
                for ((i, it) in todo.withIndex()) {
                    if (cancel) break
                    _state.value = State(true, i, todo.size, it.rel)
                    val md = MessageDigest.getInstance("SHA-256")
                    val stream = runCatching { ctx.contentResolver.openInputStream(it.doc) }.getOrNull() ?: continue
                    out.write('f'.code); out.writeUTF(root); out.writeUTF(it.rel); out.writeLong(it.size); out.writeLong(it.mtime)
                    var left = it.size
                    stream.use { src ->
                        while (left > 0) {
                            val n = src.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                            if (n < 0) break
                            out.write(buf, 0, n); md.update(buf, 0, n); left -= n
                        }
                    }
                    // A file that shrank while reading: pad, the hash check then fails and it is retried next time.
                    while (left > 0) { val n = minOf(buf.size.toLong(), left).toInt(); java.util.Arrays.fill(buf, 0, n, 0); out.write(buf, 0, n); left -= n }
                    out.flush()
                    val reply = inp.readUTF()
                    val mine = md.digest().joinToString("") { b -> "%02x".format(b) }
                    if (reply == mine) { index.put(it.doc.toString(), it.rel, it.size, it.mtime, mine, root); sent++; bytes += it.size }
                    else Log.w("backup: ${it.rel} not confirmed (${reply.take(60)})")
                }
                out.write('x'.code); out.flush()
            }
            prefs.lastBackup = System.currentTimeMillis()
            _state.value = State(message = ctx.getString(R.string.bk_done, sent, bytes / 1_048_576))
            Log.i("backup: sent $sent file(s), ${bytes / 1_048_576} MB")
            if (sent > 0 && !prefs.backupAsked) askToFree(ctx)
        } catch (t: Throwable) {
            Log.w("backup failed", t)
            _state.value = State(message = ctx.getString(R.string.bk_failed, t.message ?: ""))
        }
    }

    /** Backed-up files still on this phone and their total size. */
    fun freeable(ctx: Context): Pair<Int, Long> = BackupIndex.get(ctx).all().let { l -> l.size to l.sumOf { it.size } }

    /**
     * Removes from this phone the files the SIM phone confirms it has (same size and SHA-256).
     * Returns how many bytes were freed.
     */
    fun freeUp(ctx: Context): Long {
        val core = LinkApp.core(ctx)
        val index = BackupIndex.get(ctx)
        val entries = index.all()
        if (entries.isEmpty()) return 0
        val offer = core.control.startBackup(Build.MODEL) ?: error(ctx.getString(R.string.bk_no_gateway))
        val host = core.prefs.lastHost ?: error(ctx.getString(R.string.bk_no_gateway))
        var freed = 0L
        Socket().use { s ->
            s.connect(InetSocketAddress(host, offer.port), 5000); s.soTimeout = 30_000
            val out = DataOutputStream(s.getOutputStream().buffered())
            val inp = DataInputStream(s.getInputStream())
            out.write(offer.token.toByteArray()); out.flush()
            for (e in entries) {
                out.write('q'.code); out.writeUTF(e.root); out.writeUTF(e.rel); out.flush()
                val size = inp.readLong(); val sha = inp.readUTF()
                if (size != e.size || sha != e.sha) continue           // not safely on the SIM phone: keep it
                val gone = runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, Uri.parse(e.uri)) }.getOrDefault(false)
                if (gone) { freed += e.size; index.forget(e.uri) }
            }
            out.write('x'.code); out.flush()
        }
        Log.i("backup: freed ${freed / 1_048_576} MB")
        return freed
    }

    /** After the first backup: one question, never again if the answer is no. */
    private fun askToFree(ctx: Context) = runCatching {
        val (n, size) = freeable(ctx)
        if (n == 0) return@runCatching
        fun act(a: String, req: Int) = PendingIntent.getBroadcast(ctx, req, Intent(ctx, BackupReceiver::class.java).setAction(a),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note = Notification.Builder(ctx, Notifier.CH_ALERTS)
            .setSmallIcon(R.drawable.ic_link)
            .setContentTitle(ctx.getString(R.string.bk_ask_title))
            .setContentText(ctx.getString(R.string.bk_ask_text, n, size / 1_048_576))
            .addAction(Notification.Action.Builder(null, ctx.getString(R.string.bk_free), act(ACTION_FREE, 46)).build())
            .addAction(Notification.Action.Builder(null, ctx.getString(R.string.bk_keep), act(ACTION_NO, 47)).build())
            .setAutoCancel(true).build()
        ctx.getSystemService(NotificationManager::class.java).notify(ID_DONE, note)
    }

    internal fun onAnswer(ctx: Context, free: Boolean) {
        LinkApp.core(ctx).prefs.backupAsked = true
        ctx.getSystemService(NotificationManager::class.java).cancel(ID_DONE)
        if (free) Thread({ runCatching { freeUp(ctx) } }, "backup-free").start()
    }
}

/** Runs [PhotoBackup] when Android's conditions (Wi-Fi, charging) are met. */
class PhotoBackupJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread({ PhotoBackup.run(applicationContext); jobFinished(params, false) }, "backup-job").start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { PhotoBackup.stop(); return true }
}

/** The "free up space?" notification's buttons. */
class BackupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = PhotoBackup.onAnswer(context, intent.action == PhotoBackup.ACTION_FREE)
}

/** Which files are on the SIM phone already: their uri, size, date and hash. */
class BackupIndex private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "backup.db", null, 1) {
    data class Entry(val uri: String, val rel: String, val size: Long, val sha: String, val root: String)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE f (uri TEXT PRIMARY KEY, rel TEXT NOT NULL, size INTEGER NOT NULL, mtime INTEGER NOT NULL, " +
            "sha TEXT NOT NULL, root TEXT NOT NULL, at INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun has(uri: String, size: Long, mtime: Long): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM f WHERE uri=? AND size=? AND mtime=?", arrayOf(uri, size.toString(), mtime.toString())).use { it.moveToFirst() }

    fun put(uri: String, rel: String, size: Long, mtime: Long, sha: String, root: String) {
        writableDatabase.insertWithOnConflict("f", null, ContentValues().apply {
            put("uri", uri); put("rel", rel); put("size", size); put("mtime", mtime); put("sha", sha); put("root", root)
            put("at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun all(): List<Entry> = readableDatabase.rawQuery("SELECT uri, rel, size, sha, root FROM f", null).use { c ->
        ArrayList<Entry>().apply { while (c.moveToNext()) add(Entry(c.getString(0), c.getString(1), c.getLong(2), c.getString(3), c.getString(4))) }
    }

    fun forget(uri: String) { writableDatabase.delete("f", "uri=?", arrayOf(uri)) }

    companion object {
        @Volatile private var one: BackupIndex? = null
        fun get(ctx: Context) = one ?: synchronized(this) { one ?: BackupIndex(ctx.applicationContext).also { one = it } }
    }
}
