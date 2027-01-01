package io.github.simbridge

import android.content.Context
import android.provider.CallLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * A look at the app without a SIM phone, for people with one phone (Play edition): invented people, a
 * pretend SIM phone, texts that answer themselves and calls that only look like calls. Nothing leaves
 * this phone. It is only offered while no SIM phone is paired and no texts are saved, and leaving it
 * or pairing removes everything it made.
 */
object Demo {
    /** A pretend call: [incoming] until it is answered. */
    data class Call(val number: String, val name: String, val incoming: Boolean, val answeredAt: Long = 0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val call = MutableStateFlow<Call?>(null)

    fun on(core: LinkCore) = BuildConfig.PLAY && core.prefs.demo && core.prefs.paired == null
    fun offered(core: LinkCore) = BuildConfig.PLAY && !core.prefs.demo && core.prefs.paired == null && core.store.conversations().isEmpty()

    private val PEOPLE = listOf("Elif Demo" to "+12025550143", "Mert Sample" to "+12025550178", "Nora Test" to "+12025550111",
        "Dentist (demo)" to "+12025550122", "Aylin Example" to "+12025550133")

    fun start(core: LinkCore) {
        if (!offered(core)) return
        core.prefs.demo = true
        core.contacts.setSimPhoneContacts(JSONArray(PEOPLE.map { (n, p) -> JSONObject().put("name", n).put("n", p) }))
        val now = System.currentTimeMillis(); val min = 60_000L; val day = 86_400_000L
        fun text(who: String, body: String, out: Boolean, ago: Long, sim: Int = 1, read: Boolean = true) =
            core.store.add(who, body, out, if (out) Msg.DELIVERED else Msg.RECEIVED, now - ago, sim, read = read || out)
        val (elif, mert, nora, dentist, aylin) = PEOPLE.map { it.second }
        text(aylin, "See you next week!", false, 3 * day, 2)
        text(dentist, "Your visit is on Friday at 10:30.", false, 2 * day)
        text(mert, "ok, see you there", true, 4 * 60 * min)
        text(elif, "Did you find the keys?", false, day + 40 * min); text(elif, "Yes, they were in the car", true, day + 30 * min)
        text("Example Bank", "Your code is 482913. Don't share it.", false, 20 * min, 2, read = false)
        text(elif, "Are you home at 7?", false, 5 * min, read = false)
        listOf(Triple(aylin, CallLog.Calls.OUTGOING_TYPE, 95L), Triple(nora, CallLog.Calls.INCOMING_TYPE, 720L), Triple(mert, CallLog.Calls.MISSED_TYPE, 0L))
            .forEachIndexed { i, (n, t, d) -> MissedCallLog.add(core.context, n, nameOf(n), now - (12 - i * 5) * 3_600_000L, t, d, 1 + i % 2) }
        resume(core)
        core.kick()
    }

    /** The pretend SIM phone; called again when the app starts. */
    fun resume(core: LinkCore) {
        if (!on(core)) return
        val sims = JSONArray(listOf("Lale" to "5G", "Kuzey" to "4G").mapIndexed { i, (name, net) ->
            JSONObject().put("slot", i + 1).put("name", name).put("carrier", "$name Mobil").put("level", 4 - i).put("network", net).put("number", "+1202555012${i + 1}") })
        val status = JSONObject().put("op", "status").put("battery", 82).put("batteryMin", 1680).put("dataOn", true).put("version", BuildConfig.VERSION_NAME)
            .put("model", "Demo").put("deviceName", "Demo").put("android", "16").put("sims", sims)
            .put("wifi", JSONObject().put("ssid", "Home").put("freq", 5180).put("rssi", -52).put("tx", 400).put("rx", 433))
        core.control.pretend(status)
        core.sims.seen(core.control.status.value?.sims.orEmpty())
    }

    /** Leaves the demo and removes what it made. */
    fun end(core: LinkCore) {
        if (!core.prefs.demo) return
        call.value = null
        core.store.scheduled().forEach { core.store.unschedule(it.id) }
        core.store.conversations().forEach { core.deleteConversation(it.key); core.notifier.cancel(it.key) }
        core.contacts.setSimPhoneContacts(JSONArray())
        MissedCallLog.clear(core.context)
        core.prefs.simCards = "[]"
        core.sims.load()
        core.control.pretend(null)
        core.prefs.demo = false
        core.kick()
    }

    private fun nameOf(number: String) = PEOPLE.firstOrNull { it.second == number }?.first ?: number

    /** A text written in the demo: "delivered" after a moment, and the other side answers. */
    fun deliver(core: LinkCore, id: Long, address: String) {
        core.store.setStatus(id, Msg.SENT)
        scope.launch {
            delay(1_200); if (on(core)) core.store.advanceStatus(id, Msg.DELIVERED)
            delay(2_000); if (!on(core) || Group.isGroup(address)) return@launch
            val answer = listOf(R.string.demo_reply_1, R.string.demo_reply_2, R.string.demo_reply_3)[(id % 3).toInt()]
            core.onIncomingText(address, null, core.context.getString(answer), 1, id = "demo$id")
        }
    }

    fun dial(number: String) {
        val c = Call(number, nameOf(number), incoming = false)
        call.value = c
        scope.launch { delay(2_500); call.compareAndSet(c, c.copy(answeredAt = System.currentTimeMillis())) }
    }

    fun ring() { PEOPLE.first().let { (n, p) -> call.value = Call(p, n, incoming = true) } }

    fun answer() { call.value = call.value?.copy(answeredAt = System.currentTimeMillis()) }

    fun hangUp(context: Context) {
        val c = call.value ?: return
        call.value = null
        val now = System.currentTimeMillis()
        val type = when { !c.incoming -> CallLog.Calls.OUTGOING_TYPE; c.answeredAt > 0 -> CallLog.Calls.INCOMING_TYPE; else -> CallLog.Calls.MISSED_TYPE }
        MissedCallLog.add(context, c.number, c.name, now, type, if (c.answeredAt > 0) (now - c.answeredAt) / 1000 else 0, 1)
        LinkApp.core(context).store.touch()
    }
}
