package io.github.simbridge

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/**
 * Translation on this phone with Mozilla's Firefox Translations models (MPL-2.0), no Google code and no
 * internet once the languages are downloaded. The models go to and from English, so Turkish to Arabic
 * runs through English and needs two of them.
 */
object OfflineTranslate {
    /** What the settings show: bytes fetched of the bytes wanted, or why it stopped. */
    data class Progress(val done: Long, val total: Long, val error: String? = null)

    private val _progress = MutableStateFlow<Progress?>(null)
    /** Null: no download is running. */
    val progress: StateFlow<Progress?> = _progress

    private val _changed = MutableStateFlow(0)
    /** Goes up when a language was added or deleted. */
    val changed: StateFlow<Int> = _changed

    private val work = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "translate-models").apply { isDaemon = true } }
    private var store: ModelStore? = null
    private var packed: Map<String, Long> = emptyMap()

    @Synchronized private fun store(ctx: Context): ModelStore = store ?: run {
        val o = JSONObject(ctx.assets.open("translate_models.json").use { it.readBytes().decodeToString() })
        val pairs = o.getJSONObject("pairs").let { p ->
            p.keys().asSequence().associateWith { pair ->
                val files = p.getJSONObject(pair)
                files.keys().asSequence().associateWith { name ->
                    files.getJSONObject(name).let { ModelFile(it.getString("path"), it.getLong("size"), it.getLong("packed"), it.getString("sha256")) }
                }
            }
        }
        packed = pairs.mapValues { (_, f) -> f.values.sumOf { it.packed } }
        // Not in backups: the models are large and can be downloaded again.
        ModelStore(File(ctx.noBackupFilesDir, "translate"), o.getString("base"), pairs, ::fetch).also { it.tidy(); store = it }
    }

    private fun fetch(url: String): java.io.InputStream {
        val c = URL(url).openConnection() as HttpsURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        c.instanceFollowRedirects = false
        if (c.responseCode != 200) { c.disconnect(); throw IOException("the server answered ${c.responseCode}") }
        return c.inputStream
    }

    /** The models needed for [from] to [to], in the order they run. */
    private fun steps(from: String, to: String): List<String> = when {
        from == to -> emptyList()
        from == "en" || to == "en" -> listOf("$from-$to")
        else -> listOf("$from-en", "en-$to")
    }

    // ------------------------------------------------------------ languages on this phone

    val available: Boolean get() = NativeTranslate.available

    /** Bytes still to download to translate between [a] and [b], both ways; 0 when ready. */
    fun missing(ctx: Context, a: String, b: String): Long {
        val s = store(ctx)
        return (steps(a, b) + steps(b, a)).filterNot(s::ready).sumOf { packed[it] ?: 0 }
    }

    /** Languages with a model on this phone, with the space they take. */
    fun languages(ctx: Context): List<Pair<String, Long>> {
        val s = store(ctx)
        return s.downloaded().groupBy { it.removePrefix("en-").removeSuffix("-en") }
            .map { (lang, pairs) -> lang to pairs.sumOf(s::usedBytes) }.sortedBy { it.first }
    }

    fun delete(ctx: Context, lang: String) = work.execute {
        closeAll()
        store(ctx).run { delete("en-$lang"); delete("$lang-en") }
        _changed.value++
    }

    /** Downloads both directions between two languages in the background. */
    fun prepare(ctx: Context, a: String, b: String) {
        if (!available || _progress.value?.error == null && _progress.value != null) return
        val app = ctx.applicationContext
        _progress.value = Progress(0, 1)
        work.execute {
            val s = store(app)
            val want = (steps(a, b) + steps(b, a)).filterNot(s::ready)
            val total = want.sumOf { packed[it] ?: 0 }
            var before = 0L
            runCatching {
                for (pair in want) {
                    s.download(pair) { _progress.value = Progress(before + it, total) }
                    before += packed[pair] ?: 0
                    _changed.value++
                }
            }.onSuccess { _progress.value = null; if (want.isNotEmpty()) Log.i("translate: downloaded ${want.joinToString()}") }
                .onFailure { Log.w("translate: download failed", it); _progress.value = Progress(before, total, it.message ?: "error") }
        }
    }

    // ------------------------------------------------------------ translating

    private val lock = Any()
    /** Loaded models by pair, the last used at the end. Two people talking through English need four. */
    private val loaded = LinkedHashMap<String, Long>()
    private var idle: ScheduledFuture<*>? = null

    private fun open(s: ModelStore, pair: String): Long {
        loaded.remove(pair)?.let { loaded[pair] = it; return it }
        while (loaded.size >= 4) loaded.entries.first().let { NativeTranslate.close(it.value); loaded.remove(it.key) }
        val f = s.files(pair).mapValues { it.value.absolutePath.toByteArray() }
        val source = f["vocab"] ?: f.getValue("src")
        return NativeTranslate.open(f.getValue("model"), f.getValue("lex"), source, f["trg"] ?: ByteArray(0)).also { loaded[pair] = it }
    }

    private fun closeAll() = synchronized(lock) { loaded.values.forEach(NativeTranslate::close); loaded.clear() }

    /** Worker thread only. Null when it can't translate; the captions then say why. */
    fun translate(ctx: Context, text: String, from: String, to: String): String? {
        val steps = steps(from, to)
        // Emoji, numbers and the like: nothing to translate, and the models invent words for them.
        if (steps.isEmpty() || text.none { it.isLetter() }) return text
        if (!available) { Captions.say("Offline translation doesn't work on this phone"); return null }
        val s = store(ctx)
        if (!steps.all(s::ready)) {
            // Private mode contacts no outside server by itself: the languages are downloaded in Settings then.
            val ask = LinkApp.core(ctx).prefs.privateMode
            Captions.say(if (ask) "Download the offline languages first: Settings > Call translation" else "Downloading the offline languages. Translation starts when they are here.")
            if (!ask) prepare(ctx, from, to)
            return null
        }
        return synchronized(lock) {
            runCatching {
                val m = steps.map { open(s, it) }
                NativeTranslate.translate(m[0], m.getOrElse(1) { 0L }, text.toByteArray()).decodeToString().trim()
            }.onFailure { Log.w("translate: on-device translation failed", it); Captions.say("On-device translation failed: ${it.message}") }.getOrNull()
        }.also {
            // The models hold about 40 MB each: let go of them a few minutes after the last line.
            idle?.cancel(false)
            idle = work.schedule({ closeAll() }, 5, TimeUnit.MINUTES)
        }
    }
}