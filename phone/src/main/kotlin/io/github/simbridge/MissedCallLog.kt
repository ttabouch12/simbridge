package io.github.simbridge

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import org.json.JSONArray
import org.json.JSONObject

/** Recent missed calls from this phone's call log (every call here comes through the SIM phone). */
object MissedCallLog {
    data class Call(val number: String, val name: String?, val at: Long)

    fun recent(ctx: Context, limit: Int): List<Call> {
        if (BuildConfig.PLAY) return own(ctx).filter { it.type == CallLog.Calls.MISSED_TYPE }.take(limit).map { Call(it.number, it.name, it.at) }
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return emptyList()
        return runCatching {
            ctx.contentResolver.query(CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE),
                "${CallLog.Calls.TYPE}=?", arrayOf(CallLog.Calls.MISSED_TYPE.toString()),
                "${CallLog.Calls.DATE} DESC")?.use { c ->
                buildList {
                    while (c.moveToNext() && size < limit) add(Call(c.getString(0).orEmpty(), c.getString(1)?.ifBlank { null }, c.getLong(2)))
                }
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    /** A call in this phone's log; [type] is a CallLog.Calls type (incoming, outgoing, missed…). */
    data class Entry(val number: String, val name: String?, val at: Long, val type: Int, val durationSec: Long,
                     /** SIM slot, 0 = not known. */ val sim: Int = 0)

    // The Play edition doesn't touch Android's call log: it keeps the last 200 calls itself.
    private const val KEEP = 200
    private fun file(ctx: Context) = ctx.getSharedPreferences("calls", Context.MODE_PRIVATE)

    @Synchronized fun add(ctx: Context, number: String, name: String?, at: Long, type: Int, durationSec: Long, sim: Int = 0) {
        val old = JSONArray(file(ctx).getString("log", "[]"))
        val new = JSONArray().put(JSONObject().put("n", number).put("name", name ?: "").put("at", at).put("t", type).put("d", durationSec).put("s", sim))
        for (i in 0 until minOf(old.length(), KEEP - 1)) new.put(old.get(i))
        file(ctx).edit().putString("log", new.toString()).apply()
    }

    /** Only the app's own list (Play edition). */
    @Synchronized fun clear(ctx: Context) = file(ctx).edit().clear().apply()

    @Synchronized private fun own(ctx: Context): List<Entry> {
        val a = JSONArray(file(ctx).getString("log", "[]"))
        return (0 until a.length()).map { a.getJSONObject(it) }
            .map { Entry(it.getString("n"), it.getString("name").ifBlank { null }, it.getLong("at"), it.getInt("t"), it.getLong("d"), it.optInt("s")) }
            .sortedByDescending { it.at }
    }

    fun all(ctx: Context, limit: Int): List<Entry> {
        if (BuildConfig.PLAY) return own(ctx).take(limit)
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return emptyList()
        return runCatching {
            ctx.contentResolver.query(CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE, CallLog.Calls.TYPE, CallLog.Calls.DURATION,
                    CallLog.Calls.PHONE_ACCOUNT_ID),
                null, null, "${CallLog.Calls.DATE} DESC")?.use { c ->
                buildList {
                    while (c.moveToNext() && size < limit)
                        add(Entry(c.getString(0).orEmpty(), c.getString(1)?.ifBlank { null }, c.getLong(2), c.getInt(3), c.getLong(4), Telecom.slotOf(ctx, c.getString(5))))
                }
            }.orEmpty()
        }.getOrDefault(emptyList())
    }
}
