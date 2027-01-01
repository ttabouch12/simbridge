package io.github.simbridge

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.os.Bundle
import android.provider.CallLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Debug builds only, and never part of a release: a pretend SIM phone with invented people and numbers.
 * adb shell am start -n io.github.simbridge/.DemoActivity --es state ok|lost|battery|look
 */
class DemoActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val core = LinkApp.core(this)
        val state = intent.getStringExtra("state") ?: "ok"
        // The real link would only find out that there is no SIM phone.
        runCatching { (field(core, "scope") as CoroutineScope).cancel() }
        if (core.prefs.paired == null) core.prefs.paired = PairedGateway("demo00", "A".repeat(43), "demo-password", 5063)
        core.prefs.setupOpen = false
        fill(core)
        core.control.handle(status(state).toString())
        @Suppress("UNCHECKED_CAST") val link = field(core, "_status") as MutableStateFlow<LinkStatus>
        link.value = if (state == "lost") LinkStatus(LinkState.NO_WIFI, detail = getString(R.string.link_no_wifi)) else LinkStatus(LinkState.CONNECTED, "192.0.2.10", "Wi-Fi")
        core.javaClass.getDeclaredField("offlineSince").apply { isAccessible = true }.set(core, if (state == "lost") 1L else 0L)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    private fun field(o: Any, name: String): Any? = o.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(o)

    private fun status(state: String) = JSONObject().put("op", "status").put("battery", if (state == "battery") 9 else 82).put("charging", false).put("batteryMin", if (state == "battery") 95 else 1680)
        .put("pingMs", 23).put("chargeLimit", "85").put("night", JSONObject().put("on", true).put("start", 1380).put("end", 420)).put("vmOn", true)
        .put("smartHotspot", true).put("apBand", 5).put("dataLimitGb", 10.0).put("dataOn", true).put("hotspot", false).put("powerSaver", false).put("uptimeMin", 4400)
        .put("version", BuildConfig.VERSION_NAME).put("model", "Demo 1").put("deviceName", "Spare phone").put("android", "16").put("dataToday", 73L shl 20).put("dataMonth", 2150L shl 20)
        .put("phones", JSONArray(listOf("192.0.2.21", "192.0.2.22"))).put("voicemail", "+12025550100")
        .put("wifi", JSONObject().put("ssid", "Home").put("freq", 5180).put("rssi", -52).put("tx", 400).put("rx", 433))
        .put("risks", JSONObject().put("unrestricted", state != "look").put("shizukuVersion", "13").put("shizukuAutostart", true).put("lockedRestartAt", if (state == "look") System.currentTimeMillis() - 86_400_000 else 0))
        .put("sims", JSONArray().put(sim(1, "Lale", 4, "5G")).put(sim(2, "Kuzey", 2, "4G")))

    private fun sim(slot: Int, name: String, level: Int, net: String) = JSONObject().put("slot", slot).put("name", name).put("carrier", "$name Mobil").put("level", level)
        .put("dbm", -80).put("network", net).put("number", "+120255501$slot$slot").put("mode", net.lowercase()).put("no2g", false)

    private fun fill(core: LinkCore) {
        if (core.store.conversations().isNotEmpty()) return
        val people = listOf("Elif Demo" to "+12025550143", "Mert Sample" to "+12025550178", "Nora Test" to "+12025550111", "Dentist (demo)" to "+12025550122", "Aylin Example" to "+12025550133")
        core.contacts.setSimPhoneContacts(JSONArray(people.map { (n, p) -> JSONObject().put("name", n).put("n", p) }))
        val now = System.currentTimeMillis(); val min = 60_000L; val day = 86_400_000L
        fun text(who: String, body: String, out: Boolean, ago: Long, sim: Int = 1, read: Boolean = true) =
            core.store.add(who, body, out, if (out) Msg.DELIVERED else Msg.RECEIVED, now - ago, sim, read = read || out)
        val (elif, mert, nora, dentist, aylin) = people.map { it.second }
        text(aylin, "See you next week!", false, 3 * day, 2)
        text(dentist, "Your visit is on Friday at 10:30.", false, 2 * day)
        text(nora, "Photo", true, 2 * day)
        text(GATEWAY_CONVERSATION, "Charger unplugged. Battery 82 %.", false, 9 * 60 * min)
        text(mert, "ok, see you there", true, 4 * 60 * min)
        text(elif, "Did you find the keys?", false, day + 40 * min); text(elif, "Yes, they were in the car", true, day + 30 * min)
        text(elif, "Door code for tonight: 7315", false, 50 * min); text(elif, "Thanks!", true, 45 * min)
        text("Example Bank", "Your code is 482913. Don't share it.", false, 20 * min, 2, read = false)
        text(elif, "Are you home at 7?", false, 5 * min, read = false)
        Transcripts.save(this, "Nora Test", nora, now - 26 * 3_600_000L, listOf(Caption(1, true, "Merhaba, yarın geliyor musun?", "Hi, are you coming tomorrow?"), Caption(2, false, "Yes, at noon.", "Evet, öğlen.")))
        listOf(Triple(mert, CallLog.Calls.MISSED_TYPE, 0), Triple(elif, CallLog.Calls.OUTGOING_TYPE, 260), Triple("+12025550199", CallLog.Calls.INCOMING_TYPE, 55),
            Triple(nora, CallLog.Calls.INCOMING_TYPE, 720), Triple(aylin, CallLog.Calls.OUTGOING_TYPE, 95)).forEachIndexed { i, (n, t, d) ->
            if (BuildConfig.PLAY) MissedCallLog.add(this, n, people.firstOrNull { it.second == n }?.first, now - (i * 5 + 2) * 3_600_000L, t, d.toLong(), if (i == 1) 2 else 1)
            runCatching { contentResolver.insert(CallLog.Calls.CONTENT_URI, ContentValues().apply {
                put(CallLog.Calls.NUMBER, n); put(CallLog.Calls.TYPE, t); put(CallLog.Calls.DURATION, d); put(CallLog.Calls.DATE, now - (i * 5 + 2) * 3_600_000L); put(CallLog.Calls.NEW, 0)
                put(CallLog.Calls.CACHED_NAME, people.firstOrNull { it.second == n }?.first); put(CallLog.Calls.PHONE_ACCOUNT_ID, if (i == 1) "simbridge-2" else "simbridge")
            }) }
        }
    }
}
