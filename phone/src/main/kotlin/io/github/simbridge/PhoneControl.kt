package io.github.simbridge

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.BlockedNumberContract
import android.provider.CallLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One SIM card on the SIM phone, as reported by its dashboard. */
data class SimInfo(val slot: Int, val name: String, val carrier: String, val level: Int, val dbm: Int, val network: String,
                   val roaming: Boolean, val number: String = "", val esim: Boolean = false, val mode: String = "")

data class HotspotClient(val ip: String, val mac: String, val simbridge: Boolean)
data class Apn(val id: Long, val name: String, val apn: String, val type: String, val preferred: Boolean)
data class GatewayLocation(val ok: Boolean, val lat: Double, val lon: Double, val accuracy: Double, val at: Long)

data class Risks(val lockedRestartAt: Long, val lockedWaitMin: Long, val unrestricted: Boolean?, val wifiCalling: Boolean?,
                 val shizukuVersion: String, val shizukuAutostart: Boolean, val btAddr: String = "", val btName: String = "")

data class GatewayStatus(
    val at: Long,
    val battery: Int?,
    val charging: Boolean,
    /** Minutes until empty (from real drain) or until full; null while not known yet. */
    val batteryMin: Int? = null,
    val chargeMin: Int? = null,
    /** The SIM phone's last ping to the internet in ms; -1 = no internet; null = unknown. */
    val pingMs: Int? = null,
    /** Samsung battery protection: "off", or the percent charging stops at. Null when unknown. */
    val chargeLimit: String? = null,
    val dailyReport: Boolean = true,
    /** SimBridge voicemail on the SIM phone, call screening (0 off, 1 unknown, 2 hidden) and the spoken texts. */
    val vmOn: Boolean = false,
    /** Hotspot band: 2 (2.4 GHz), 5 (5 GHz), 0 both; null when unknown. Offload: tethering hardware acceleration. */
    val apBand: Int? = null,
    val smartHotspot: Boolean = false,
    /** The SIM phone also takes beta versions; null: an app too old to say. */
    val beta: Boolean? = null,
    val smartNet: Boolean = false,
    /** Night mode on the SIM phone: on, start/end (minutes of the day), data off, battery saver on. */
    val night: NightMode = NightMode(),
    val dataLimitGb: Double = 0.0,
    val proxy: Boolean = false,
    val proxyPort: Int = 8118,
    /** Main phones registered now (addresses). */
    val phones: List<String> = emptyList(),
    /** The SIM phone's own Wi-Fi link when it is on Wi-Fi. */
    val wifi: WifiLink? = null,
    val apChannel: Int = 0,
    val offload: Boolean = true,
    val screenMode: Int = 0,
    val greeting: String = "",
    val screenPrompt: String = "",
    val powerSaver: Boolean,
    val dataOn: Boolean,
    val hotspot: Boolean,
    val uptimeMin: Long,
    val version: String,
    val sims: List<SimInfo>,
    val model: String = "",
    val deviceName: String = "",
    val androidVersion: String = "",
    val dataToday: Long? = null,
    val dataMonth: Long? = null,
    val clients: List<HotspotClient> = emptyList(),
    val smsApp: Boolean = false,
    val noAnswerSec: Int = 0,
    val btBackup: Boolean = false,
    val wifiDirect: Boolean = true,
    val directUp: Boolean = false,
    val directError: String = "",
    /** What can stop calls reaching this phone (SIM phone's view): see the gateway's checkRisks. */
    val risks: Risks? = null,
    val voicemail: String = "",
) {
    companion object {
        fun parse(o: JSONObject) = GatewayStatus(
            at = System.currentTimeMillis(),
            battery = if (o.has("battery")) o.optInt("battery") else null,
            charging = o.optBoolean("charging"),
            batteryMin = if (o.has("batteryMin")) o.optInt("batteryMin") else null,
            chargeMin = if (o.has("chargeMin")) o.optInt("chargeMin") else null,
            pingMs = if (o.has("pingMs")) o.optInt("pingMs") else null,
            chargeLimit = o.optString("chargeLimit").ifBlank { null },
            dailyReport = o.optBoolean("dailyReport", true),
            vmOn = o.optBoolean("vmOn"),
            apBand = if (o.has("apBand")) o.optInt("apBand") else null,
            smartHotspot = o.optBoolean("smartHotspot"),
            beta = if (o.has("beta")) o.optBoolean("beta") else null,
            smartNet = o.optBoolean("smartNet"),
            night = o.optJSONObject("night")?.let { n -> NightMode(n.optBoolean("on"), n.optInt("start", 60), n.optInt("end", 420), n.optBoolean("data", true), n.optBoolean("saver", true)) } ?: NightMode(),
            dataLimitGb = o.optDouble("dataLimitGb", 0.0),
            proxy = o.optBoolean("proxy"),
            proxyPort = o.optInt("proxyPort", 8118),
            phones = o.optJSONArray("phones")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
            wifi = o.optJSONObject("wifi")?.let { w -> WifiLink(w.optString("ssid"), w.optInt("freq"), w.optInt("rssi"), w.optInt("tx"), w.optInt("rx")) },
            apChannel = o.optInt("apChannel"),
            offload = o.optBoolean("offload", true),
            screenMode = o.optInt("screenMode"),
            greeting = o.optString("greeting"),
            screenPrompt = o.optString("screenPrompt"),
            powerSaver = o.optBoolean("powerSaver"),
            dataOn = o.optBoolean("dataOn"),
            hotspot = o.optBoolean("hotspot"),
            uptimeMin = o.optLong("uptimeMin"),
            version = o.optString("version"),
            sims = (o.optJSONArray("sims") ?: JSONArray()).let { a ->
                (0 until a.length()).map { i -> a.getJSONObject(i).let { s ->
                    SimInfo(s.optInt("slot", i + 1), s.optString("name"), s.optString("carrier"), s.optInt("level", -1),
                        s.optInt("dbm"), s.optString("network"), s.optBoolean("roaming"), s.optString("number"),
                        s.optBoolean("esim"), s.optString("mode"))
                } }
            },
            model = o.optString("model"),
            deviceName = o.optString("deviceName"),
            androidVersion = o.optString("android"),
            dataToday = if (o.has("dataToday")) o.optLong("dataToday") else null,
            dataMonth = if (o.has("dataMonth")) o.optLong("dataMonth") else null,
            clients = (o.optJSONArray("clients") ?: JSONArray()).let { a ->
                (0 until a.length()).map { i -> a.getJSONObject(i).let { HotspotClient(it.optString("ip"), it.optString("mac"), it.optBoolean("simbridge")) } }
            },
            smsApp = o.optBoolean("smsApp"),
            noAnswerSec = o.optInt("noAnswerSec"),
            btBackup = o.optBoolean("btBackup"),
            wifiDirect = o.optBoolean("wifiDirect", true),
            directUp = o.optBoolean("directUp"),
            directError = o.optString("directError"),
            risks = o.optJSONObject("risks")?.let { r ->
                Risks(r.optLong("lockedRestartAt"), r.optLong("lockedWaitMin"), if (r.has("unrestricted")) r.optBoolean("unrestricted") else null,
                    if (r.has("wifiCalling")) r.optBoolean("wifiCalling") else null, r.optString("shizukuVersion"), r.optBoolean("shizukuAutostart"),
                    r.optString("btAddr"), r.optString("btName"))
            },
            voicemail = o.optString("voicemail"),
        )
    }
}

/** A USSD answer; [session] = the network waits for a menu choice. */
data class UssdReply(val code: String, val ok: Boolean, val text: String, val session: Boolean = false, val at: Long = System.currentTimeMillis())

/**
 * The main phone's side of the SimBridge control channel: asks the SIM phone for its status,
 * runs USSD codes and remote switches, keeps its block list in sync, and records the calls it
 * reports (missed while this phone was unreachable, or blocked by rule).
 */
class PhoneControl(private val core: LinkCore) {
    private val ctx: Context get() = core.context
    private val _status = MutableStateFlow<GatewayStatus?>(null)
    val status: StateFlow<GatewayStatus?> = _status
    private val _ussd = MutableStateFlow<UssdReply?>(null)
    val ussd: StateFlow<UssdReply?> = _ussd
    private val _apns = MutableStateFlow<List<Apn>?>(null)
    val apns: StateFlow<List<Apn>?> = _apns
    private val _location = MutableStateFlow<GatewayLocation?>(null)
    val location: StateFlow<GatewayLocation?> = _location
    private val _notice = MutableStateFlow<String?>(null)
    private val _movingTo = MutableStateFlow<String?>(null)
    /** The Wi-Fi the SIM phone is joining right now; the link drops for some seconds meanwhile. */
    val movingTo: StateFlow<String?> = _movingTo
    /** One-off text for the UI (a failed remote switch). */
    val notice: StateFlow<String?> = _notice

    fun clearNotice() { _notice.value = null }

    fun handle(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        when (o.optString("op")) {
            "status" -> _status.value = GatewayStatus.parse(o).also {
                settle(it)
                if (!contactsAsked) { contactsAsked = true; send(JSONObject().put("op", "contacts-get")) }
                Telecom.syncSims(ctx, it.sims)
                if (!BuildConfig.PLAY) sendBeta(it.beta)
                sendPrivacy()
                if (!BuildConfig.PLAY) followUpdate(it.version)
                Log.i("SIM phone: battery ${it.battery}% data=${it.dataOn} hotspot=${it.hotspot} saver=${it.powerSaver} " +
                    it.sims.joinToString { s -> "SIM${s.slot} ${s.network} level ${s.level}" })
            }
            "ussd-result" -> _ussd.value = UssdReply(o.optString("code"), o.optBoolean("ok"), o.optString("text"), o.optBoolean("session")).also {
                Log.i("USSD ${if (it.ok) "answered" else "failed"} (${it.text.length} chars)")
            }
            "control-result" -> {
                clearPending(o.optString("action"))
                if (!o.optBoolean("ok", true)) _notice.value = o.optString("text").let { if (o.optString("action") == "call") it else "${o.optString("action")}: $it" }
            }
            "place-start" -> _movingTo.value = o.optString("name")
            "place-result" -> if (!BuildConfig.PLAY) { _movingTo.value = null; Places.result(o.optString("ssid"), o.optBoolean("ok")) }
            // The SIM phone got the wipe text, or another main phone was wiped with "both phones".
            "wipe" -> Wipe.run(core, both = false)
            "privacy-ok" -> {
                if (o.has("private") && o.optBoolean("private") == core.prefs.privateMode) core.prefs.privateUnsent = false
                if (o.has("wipePin") && o.optString("wipePin") == core.prefs.wipePin && o.optBoolean("wipeByText") == core.prefs.wipeByText) core.prefs.wipeUnsent = false
                refresh()   // the settings page looks again when a status arrives
            }
            "sms-status" -> smsStatus(o.optString("ref"), o.optString("status"))
            "missed", "blocked" -> callEvent(o)
            "mms" -> core.onIncomingMms(o)
            "read" -> core.readElsewhere(o.optString("key"))
            "backup-ready" -> {
                val roots = o.optJSONArray("roots") ?: JSONArray()
                val free = (0 until roots.length()).associate { roots.getJSONObject(it).optString("id") to roots.getJSONObject(it).optLong("free") }
                BackupOffer(o.optBoolean("ok"), o.optInt("port"), o.optString("token"), free).also { _backup.value = it; _backupRoots.value = free }
            }
            "history-part" -> {
                val a = o.optJSONArray("items") ?: JSONArray()
                for (i in 0 until a.length()) {
                    val m = a.getJSONObject(i)
                    val addr = m.optString("a").ifBlank { o.optString("addr") }
                    if (!core.store.hasExact(addr, m.optLong("t"), m.optString("b")))
                        core.store.add(addr, m.optString("b"), m.optBoolean("o"),
                            if (m.optBoolean("o")) Msg.SENT else Msg.RECEIVED, m.optLong("t"), read = true)
                }
                if (o.optInt("part") >= o.optInt("of", 1) - 1) {
                    val k = MessageStore.keyOf(o.optString("addr"))
                    _historyLoading.value = _historyLoading.value - k
                    if (!o.optBoolean("more")) _historyEnd.value = _historyEnd.value + k
                }
            }
            "contacts-list" -> {
                if (o.optInt("part") == 0) contactParts = JSONArray()
                o.optJSONArray("list")?.let { a -> for (i in 0 until a.length()) contactParts.put(a.get(i)) }
                if (o.optInt("part") >= o.optInt("of", 1) - 1) core.contacts.setSimPhoneContacts(contactParts)
            }
            "data-detail" -> _dataDetail.value = DataDetail.parse(o)
            "adblock-state" -> _adblock.value = o
            "dl-state" -> _downloads.value = o
            "dl-files" -> _dlFiles.value = o
            "fwd-state" -> _forward.value = o.optJSONObject("config")
            "fwd-test" -> _forwardTest.value = o
            "screen-ready" -> _screen.value = ScreenOffer.parse(o)
            "voicemail-msg" -> Voicemails.onMessage(core.context, core, o)
            "screened" -> Voicemails.onScreened(core.context, core, o)
            "apps" -> _apps.value = (o.optJSONArray("list") ?: JSONArray()).let { a ->
                (0 until a.length()).map { a.getJSONObject(it).let { e -> e.optString("pkg") to e.optString("name") } }
            } to (o.optJSONArray("chosen") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
            "audit" -> _audit.value = (o.optJSONArray("list") ?: JSONArray()).let { a ->
                (0 until a.length()).map { a.getJSONObject(it).let { e -> AuditEntry(e.optLong("t"), e.optString("what"), e.optString("from")) } }
            }
            "speed-net" -> _simSpeed.value = o.optDouble("mbps", 0.0)
            "speed-ready" -> _speed.value = o.optInt("port") to o.optString("token")
            "wifi-saved" -> _savedWifi.value = (o.optJSONArray("list") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) } }
            "apns" -> _apns.value = (o.optJSONArray("list") ?: JSONArray()).let { a ->
                (0 until a.length()).map { i -> a.getJSONObject(i).let {
                    Apn(it.optLong("id"), it.optString("name"), it.optString("apn"), it.optString("type"), it.optBoolean("preferred"))
                } }
            }
            "location" -> _location.value = GatewayLocation(o.optBoolean("ok"), o.optDouble("lat"), o.optDouble("lon"),
                o.optDouble("acc"), o.optLong("at", System.currentTimeMillis()))
        }
    }

    private fun send(o: JSONObject): Boolean {
        val u = core.ua ?: return false
        if (!u.status.ready) return false
        u.sendControl(o.toString())
        return true
    }

    fun refresh() = send(JSONObject().put("op", "status"))

    /** The SIM phone's contacts are fetched once per app start, in parts. */
    @Volatile private var contactsAsked = false
    private var contactParts = JSONArray()

    /** Asks the SIM phone to download and install the latest SimBridge Gateway now. */
    data class BackupOffer(val ok: Boolean, val port: Int, val token: String, val free: Map<String, Long>) {
        val roots: Set<String> get() = free.keys
    }
    private val _backup = kotlinx.coroutines.flow.MutableStateFlow<BackupOffer?>(null)
    private val _backupRoots = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Where the SIM phone can keep backups ("internal", "sd") and its free bytes, from the last session. */
    val backupRoots: kotlinx.coroutines.flow.StateFlow<Map<String, Long>> = _backupRoots

    /** Opens a backup session on the SIM phone; null when it doesn't answer in 10 s. Worker thread. */
    fun startBackup(device: String): BackupOffer? {
        _backup.value = null
        if (!send(JSONObject().put("op", "backup-start").put("device", device))) return null
        repeat(100) { _backup.value?.let { return it }; Thread.sleep(100) }
        return null
    }

    private val _historyLoading = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
    private val _historyEnd = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
    /** Conversations waiting for older texts from the SIM phone. */
    val historyLoading: kotlinx.coroutines.flow.StateFlow<Set<String>> = _historyLoading
    /** Conversations whose whole history is on this phone already. */
    val historyEnd: kotlinx.coroutines.flow.StateFlow<Set<String>> = _historyEnd

    /** Older texts of [address] than [before], from the SIM phone (it keeps them all). */
    fun loadOlder(address: String, before: Long): Boolean {
        _historyLoading.value = _historyLoading.value + MessageStore.keyOf(address)
        return send(JSONObject().put("op", "history").put("addr", address).put("before", before).put("limit", 40))
    }

    /** Asks the SIM phone to update now; [beta] lets it take a beta, like this phone. */
    fun updateGateway(beta: Boolean = false) = send(JSONObject().put("op", "self-update").put("beta", beta))

    /** The beta switch counts for both phones. Changed while the SIM phone is away: sent with its next status. */
    fun setBeta(on: Boolean) {
        core.prefs.updateBeta = on
        core.prefs.betaUnsent = true
        sendBeta(null)
    }

    private fun sendBeta(theirs: Boolean?) {
        if (!core.prefs.betaUnsent) return
        if (theirs == core.prefs.updateBeta) core.prefs.betaUnsent = false
        else send(JSONObject().put("op", "update-channel").put("beta", core.prefs.updateBeta))
    }

    /** Private mode on both phones; the SIM phone gets it as soon as it can be reached. */
    fun setPrivate(on: Boolean) { core.prefs.privateMode = on; core.prefs.privateUnsent = true; sendPrivacy() }

    /** The wipe PIN's hash (never the PIN) for the SIM phone, now or as soon as it can be reached. */
    fun setWipePin() { core.prefs.wipeUnsent = true; sendPrivacy() }

    /** Kept until the SIM phone answered: a wipe PIN that only works on one phone would be a bad surprise. */
    private fun sendPrivacy() {
        val p = core.prefs
        if (!p.privateUnsent && !p.wipeUnsent) return
        val o = JSONObject().put("op", "privacy")
        if (p.privateUnsent) o.put("private", p.privateMode)
        if (p.wipeUnsent) o.put("wipePin", p.wipePin).put("wipeByText", p.wipeByText)
        send(o)
    }

    /** Asks the SIM phone to erase itself; [done] runs when it confirmed. False when there is no link. */
    fun wipeSimPhone(done: () -> Unit): Boolean {
        val u = core.ua?.takeIf { it.status.ready } ?: return false
        u.sendControl(JSONObject().put("op", "wipe").toString()) { done() }
        return true
    }

    private var followAskedAt = 0L

    /**
     * The SIM phone follows this phone: when its SimBridge Gateway is older than this app, ask it
     * to update now (same channel), at most once an hour. It shows its own progress notification.
     */
    private fun followUpdate(gatewayVersion: String) {
        val mine = BuildConfig.VERSION_NAME
        if (gatewayVersion.isBlank() || !io.github.sparkcyf.voicesipagent.voice.GitHubRelease.newer(mine, gatewayVersion)) return
        val now = System.currentTimeMillis()
        if (now - followAskedAt < 3_600_000L) return
        followAskedAt = now
        Log.i("SIM phone has $gatewayVersion, this phone $mine: asking it to update")
        updateGateway(core.prefs.updateBeta || mine.contains('-'))
    }

    /** Asks the SIM phone for a test call in [delay] seconds (it echoes your voice back). */
    fun testCall(delay: Int = 10) = send(JSONObject().put("op", "test-call").put("delay", delay))

    /** Tells the other main phones this conversation was read here. */
    fun shareRead(key: String) = send(JSONObject().put("op", "read").put("key", key))

    /** Answers a USSD menu (the reply goes into the SIM phone's USSD dialog). */
    fun ussdReply(text: String): Boolean { _ussd.value = null; return send(JSONObject().put("op", "ussd-reply").put("text", text)) }
    fun ussdCancel() { _ussd.value = null; send(JSONObject().put("op", "ussd-cancel")) }

    fun ussd(code: String, sim: Int?): Boolean {
        _ussd.value = null
        return send(JSONObject().put("op", "ussd").put("code", code).apply { sim?.let { put("sim", it) } })
    }

    fun sendMms(to: List<String>, text: String, parts: JSONArray, ref: String, sim: Int): Boolean =
        send(JSONObject().put("op", "mms-send").put("to", JSONArray(to)).put("text", text).put("parts", parts).put("ref", ref)
            .apply { if (sim > 0) put("sim", sim) })

    fun networkMode(sim: Int, mode: String): Boolean {
        markPending("net:$sim", mode)
        return send(JSONObject().put("op", "network-mode").put("sim", sim).put("mode", mode))
    }

    // ---- pending actions: what the user asked for, shown at once, until the SIM phone confirms

    private val _pending = MutableStateFlow<Map<String, Any>>(emptyMap())
    /** action -> wanted value, while the SIM phone hasn't confirmed it yet. */
    val pending: StateFlow<Map<String, Any>> = _pending

    private fun markPending(key: String, value: Any) {
        _pending.value = _pending.value + (key to value)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ clearPending(key) }, 20_000)
    }

    fun clearPending(key: String) { _pending.value = _pending.value - key }

    /** Drops pending actions the new status confirms. */
    private fun settle(s: GatewayStatus) {
        val done = _pending.value.filter { (k, v) ->
            when (k) {
                "power-saver" -> s.powerSaver == v
                "mobile-data" -> s.dataOn == v
                "hotspot" -> s.hotspot == v
                "bt-backup" -> s.btBackup == v
                "wifi-direct" -> s.wifiDirect == v
                else -> k.startsWith("net:") && s.sims.firstOrNull { "net:${it.slot}" == k }?.mode == v
            }
        }.keys
        if (done.isNotEmpty()) _pending.value = _pending.value - done
    }

    // ---- detailed data usage

    private val _dataDetail = MutableStateFlow<DataDetail?>(null)
    val dataDetail: StateFlow<DataDetail?> = _dataDetail
    fun loadDataDetail() = send(JSONObject().put("op", "data-detail"))

    // ---- ad blocking on the SIM phone's hotspot
    private val _adblock = MutableStateFlow<JSONObject?>(null)
    /** Last "adblock-state" from the SIM phone: on, state, message, password, urls, sid, summary, blocking. */
    val adblock: StateFlow<JSONObject?> = _adblock
    fun loadAdblock() = send(JSONObject().put("op", "adblock-state"))
    fun setAdblock(on: Boolean) = send(JSONObject().put("op", "adblock-set").put("on", on))

    // ---- download manager on the SIM phone
    private val _downloads = MutableStateFlow<JSONObject?>(null)
    /** Last "dl-state": items [{id, kind, name, size, done, state, paused, error, down, up, peers, ...}], settings, blocked, free, error. */
    val downloads: StateFlow<JSONObject?> = _downloads
    private val _dlFiles = MutableStateFlow<JSONObject?>(null)
    /** Last "dl-files": id, bases (http://ip:port), files [{i, path, size, url}]. */
    val dlFiles: StateFlow<JSONObject?> = _dlFiles
    fun loadDownloads() = send(JSONObject().put("op", "dl-state"))
    fun addDownload(src: String) = send(JSONObject().put("op", "dl-add").put("src", src))
    /** [act]: pause, resume, retry, remove (keep files), delete (with files). */
    fun downloadAction(id: String, act: String) = send(JSONObject().put("op", "dl-act").put("id", id).put("act", act))
    fun setDownloadSettings(settings: JSONObject) = send(JSONObject().put("op", "dl-set").put("settings", settings))
    fun loadDownloadFiles(id: String) { _dlFiles.value = null; send(JSONObject().put("op", "dl-files").put("id", id)) }

    // ---- SMS forwarding from the SIM phone
    private val _forward = MutableStateFlow<JSONObject?>(null)
    /** Forwarding config: {on, from, contains, sim, targets: [{id, type, name, on, ...fields}]}. */
    val forward: StateFlow<JSONObject?> = _forward
    private val _forwardTest = MutableStateFlow<JSONObject?>(null)
    /** Result of the last test: {id, ok, error}. */
    val forwardTest: StateFlow<JSONObject?> = _forwardTest
    fun loadForward() = send(JSONObject().put("op", "fwd-get"))
    fun setForward(config: JSONObject) = send(JSONObject().put("op", "fwd-set").put("config", config))
    fun testForward(target: JSONObject) { _forwardTest.value = null; send(JSONObject().put("op", "fwd-test").put("target", target)) }

    // ---- remote screen

    /** Speed test server on the SIM phone: port and one-time token. */
    private val _speed = MutableStateFlow<Pair<Int, String>?>(null)
    val speed: StateFlow<Pair<Int, String>?> = _speed
    fun startSpeed(): Boolean { _speed.value = null; return send(JSONObject().put("op", "speed-start")) }

    private val _screen = MutableStateFlow<ScreenOffer?>(null)
    val screen: StateFlow<ScreenOffer?> = _screen
    /** [flags]: 1 = keep the SIM phone's panel dark, 2 = forward its sound, 4 = follow its rotation. */
    fun startScreen(maxWidth: Int, bitRate: Int, flags: Int): Boolean {
        _screen.value = null
        return send(JSONObject().put("op", "screen-start").put("w", maxWidth).put("bitrate", bitRate).put("flags", flags))
    }
    fun stopScreen() { _screen.value = null; send(JSONObject().put("op", "screen-stop")) }

    /** Wi-Fi networks saved on the SIM phone (for picking a home/work network). */
    private val _savedWifi = MutableStateFlow<List<String>>(emptyList())
    val savedWifi: StateFlow<List<String>> = _savedWifi
    fun loadSavedWifi() = send(JSONObject().put("op", "wifi-saved"))

    // ---- places (home / work Wi-Fi)

    fun pushPlaces() = send(JSONObject().put("op", "places").put("auto", core.prefs.placesAuto)
        .put("list", org.json.JSONArray(core.prefs.places.map { JSONObject().put("name", it.name).put("ssid", it.ssid).put("pw", it.password) })))

    /** The main phone sees a saved place's Wi-Fi: ask the SIM phone to join it and drop the hotspot. */
    fun atPlace(p: Place) = send(JSONObject().put("op", "at-place").put("ssid", p.ssid).put("pw", p.password))
    fun loadApns() = send(JSONObject().put("op", "apn-list"))
    fun selectApn(id: Long) = send(JSONObject().put("op", "apn-select").put("id", id))
    fun addApn(name: String, apn: String, mcc: String, mnc: String, user: String, password: String) =
        send(JSONObject().put("op", "apn-add").put("name", name).put("apn", apn).put("mcc", mcc).put("mnc", mnc)
            .put("user", user).put("password", password))
    fun setNoAnswer(seconds: Int) = send(JSONObject().put("op", "voicemail").put("seconds", seconds))
    fun setMachine(voicemail: Boolean? = null, screen: Int? = null, greeting: String? = null, screenPrompt: String? = null) =
        send(JSONObject().put("op", "machine").apply {
            voicemail?.let { put("voicemail", it) }; screen?.let { put("screen", it) }
            greeting?.let { put("greeting", it) }; screenPrompt?.let { put("screenPrompt", it) }
        })
    fun setSmartHotspot(on: Boolean) = send(JSONObject().put("op", "smart-hotspot").put("on", on))
    fun setSmartNet(on: Boolean) = send(JSONObject().put("op", "smart-net").put("on", on))
    fun setNight(n: NightMode) = send(JSONObject().put("op", "night").put("on", n.on).put("start", n.start).put("end", n.end).put("data", n.data).put("saver", n.saver))
    fun setDataLimit(gb: Double) = send(JSONObject().put("op", "data-limit").put("gb", gb))
    fun setProxy(on: Boolean) = send(JSONObject().put("op", "proxy").put("on", on))

    /** The SIM phone's own download speed (Mb/s), measured on request; -1 while measuring. */
    private val _simSpeed = MutableStateFlow<Double?>(null)
    val simSpeed: StateFlow<Double?> = _simSpeed
    fun measureSimSpeed() { _simSpeed.value = -1.0; send(JSONObject().put("op", "speed-net")) }

    fun setHotspotBand(band: Int) = send(JSONObject().put("op", "hotspot-band").put("band", band))
    fun setTetherOffload(on: Boolean) = send(JSONObject().put("op", "tether-offload").put("on", on))
    fun setChargeLimit(value: String) = send(JSONObject().put("op", "charge-limit").put("value", value))
    fun setDailyReport(on: Boolean) = send(JSONObject().put("op", "report").put("on", on)).also { refresh() }

    /** Changes made on the SIM phone (who and when), newest last. */
    private val _audit = MutableStateFlow<List<AuditEntry>>(emptyList())
    val audit: StateFlow<List<AuditEntry>> = _audit
    fun loadAudit() = send(JSONObject().put("op", "audit"))

    /** Apps on the SIM phone (package, name) and those whose notifications are forwarded. */
    private val _apps = MutableStateFlow<Pair<List<Pair<String, String>>, Set<String>>?>(null)
    val apps: StateFlow<Pair<List<Pair<String, String>>, Set<String>>?> = _apps
    fun loadApps() { _apps.value = null; send(JSONObject().put("op", "apps")) }
    fun setNotifApps(pkgs: Set<String>) = send(JSONObject().put("op", "notif-apps").put("list", JSONArray(pkgs.toList())))

    private val _audioTest = MutableStateFlow<String?>(null)
    /** Result of the last audio self-test, in plain words. */
    val audioTest: StateFlow<String?> = _audioTest

    /**
     * "Does it work on my phone?": calls [number] (the voicemail by default) through the SIM
     * phone, listens for 12 seconds, hangs up and reports whether network audio came through.
     */
    @android.annotation.SuppressLint("MissingPermission")   // in runCatching
    fun runAudioTest(number: String) {
        _audioTest.value = "…"
        AudioMeter.reset()
        val tm = ctx.getSystemService(android.telecom.TelecomManager::class.java)
        runCatching {
            tm.placeCall(android.net.Uri.fromParts("tel", number, null), android.os.Bundle().apply {
                putParcelable(android.telecom.TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, Telecom.handle(ctx))
            })
        }.onFailure { _audioTest.value = "Couldn't place the call: ${it.message}"; return }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            ActiveCall.current?.onDisconnect()
            val down = AudioMeter.downMax; val up = AudioMeter.upMax
            val g = status.value
            _audioTest.value = when {
                down > 1500 -> "✅ Works: network audio came through (level $down, ${AudioMeter.rate / 1000} kHz)."
                down > 0 -> "⚠️ Very quiet audio (level $down). Try another Cellular audio method on the SIM phone."
                else -> "❌ No audio from the network. On the SIM phone: ⚙ → Cellular audio → try another method."
            } + " Mic level $up." + (g?.let { "\n${it.model}, Android ${it.androidVersion}, Gateway ${it.version}" } ?: "")
        }, 15_000)
    }

    fun locate(): Boolean { _location.value = null; return send(JSONObject().put("op", "locate")) }

    /** Contact names for caller ID on the SIM phone; sent when they changed. */
    fun syncContacts() {
        if (!core.prefs.shareContacts) return
        Thread {
            val list = core.contacts.all()
            val hash = list.hashCode()
            if (hash == core.prefs.contactsHash) return@Thread
            val a = JSONArray()
            list.forEach { a.put(JSONObject().put("n", it.number).put("name", it.name)) }
            if (send(JSONObject().put("op", "contacts").put("list", a))) core.prefs.contactsHash = hash
        }.start()
    }

    fun control(action: String, on: Boolean): Boolean {
        markPending(action, on)
        return send(JSONObject().put("op", "control").put("action", action).put("on", on)).also { if (!it) clearPending(action) }
    }

    /** Sends this phone's block list (its own plus Android's blocked numbers, when readable). */
    fun pushBlockRules() {
        val nums = LinkedHashSet(core.prefs.blocked)
        nums += systemBlocked()
        send(JSONObject().put("op", "block-rules").put("numbers", JSONArray(nums.toList())).put("hidden", core.prefs.blockHidden))
    }

    /** Android's own blocked numbers (Phone app → Blocked numbers); readable as the default SMS app. */
    private fun systemBlocked(): List<String> = runCatching {
        if (!BlockedNumberContract.canCurrentUserBlockNumbers(ctx) || !isDefaultSmsApp(ctx)) return emptyList()
        ctx.contentResolver.query(BlockedNumberContract.BlockedNumbers.CONTENT_URI,
            arrayOf(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER), null, null, null)?.use { c ->
            ArrayList<String>().apply { while (c.moveToNext()) c.getString(0)?.let(::add) }
        } ?: emptyList()
    }.getOrDefault(emptyList())

    /** Called after every (re)registration. */
    fun onConnected() { _movingTo.value = null;
        pushBlockRules()
        refresh()
        syncContacts()
    }

    private fun smsStatus(ref: String, status: String) {
        val id = ref.removePrefix("m").toLongOrNull() ?: return
        val st = when (status) { "delivered" -> Msg.DELIVERED; "sent" -> Msg.SENT; "failed" -> Msg.FAILED; else -> return }
        core.store.advanceStatus(id, st)
        core.store.get(id)?.let { SystemSms.setStatus(ctx, it) }
        if (st == Msg.FAILED) Log.w("text $ref not delivered")
    }

    private fun callEvent(o: JSONObject) {
        val blocked = o.optString("op") == "blocked"
        val number = o.optString("from")
        val at = o.optLong("at", System.currentTimeMillis())
        val sim = o.optInt("sim", 0)
        addToCallLog(number, at, if (blocked) CallLog.Calls.BLOCKED_TYPE else CallLog.Calls.MISSED_TYPE)
        if (!blocked) core.notifier.missedCall(number, core.contacts.lookup(number)?.name ?: o.optString("name").ifBlank { null }, at, sim)
        Log.i("${if (blocked) "blocked" else "missed"} call reported by the SIM phone")
    }

    /** Adds the call to the Phone app's history (needs the call log permission). */
    fun addToCallLog(number: String, at: Long, type: Int, durationSec: Long = 0) {
        if (BuildConfig.PLAY) { MissedCallLog.add(ctx, number, core.contacts.lookup(number)?.name, at, type, durationSec); core.store.touch(); return }
        if (ctx.checkSelfPermission(Manifest.permission.WRITE_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return
        val v = ContentValues().apply {
            put(CallLog.Calls.NUMBER, number.ifBlank { "" })
            put(CallLog.Calls.NUMBER_PRESENTATION,
                if (number.isBlank()) CallLog.Calls.PRESENTATION_RESTRICTED else CallLog.Calls.PRESENTATION_ALLOWED)
            put(CallLog.Calls.DATE, at)
            put(CallLog.Calls.DURATION, durationSec)
            put(CallLog.Calls.TYPE, type)
            put(CallLog.Calls.NEW, if (type == CallLog.Calls.MISSED_TYPE) 1 else 0)
            put(CallLog.Calls.IS_READ, if (type == CallLog.Calls.MISSED_TYPE) 0 else 1)
            Telecom.handle(ctx).let { h ->
                put(CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME, h.componentName.flattenToString())
                put(CallLog.Calls.PHONE_ACCOUNT_ID, h.id)
            }
        }
        runCatching { ctx.contentResolver.insert(CallLog.Calls.CONTENT_URI, v) }.onFailure { Log.w("call log write failed", it) }
    }
}

/** Mobile data per day (last 30 days, oldest first) and the apps that used most this month. */
data class DataDetail(val days: List<Pair<Long, Long>>, val apps: List<Pair<String, Long>>) {
    companion object {
        fun parse(o: JSONObject) = DataDetail(
            (o.optJSONArray("days") ?: JSONArray()).let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { it.optLong("day") to it.optLong("bytes") } } },
            (o.optJSONArray("apps") ?: JSONArray()).let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { it.optString("name") to it.optLong("bytes") } } },
        )
    }
}

/** One screenshot of the SIM phone (JPEG) and the real screen size, for remote control. */
/** Where and with which one-time key to open the SIM phone's screen stream. */
class ScreenOffer(val port: Int, val key: String, val ivDown: String, val ivUp: String) {
    companion object {
        fun parse(o: JSONObject) = ScreenOffer(o.optInt("port"), o.optString("key"), o.optString("ivd"), o.optString("ivu"))
    }
}

/** A Wi-Fi network where both phones should use Wi-Fi instead of the hotspot. */
data class Place(val name: String, val ssid: String, val password: String)

/** One change on the SIM phone: when, what, and from which address. */
data class AuditEntry(val at: Long, val what: String, val from: String)

data class NightMode(val on: Boolean = false, val start: Int = 60, val end: Int = 420, val data: Boolean = true, val saver: Boolean = true)

/** A Wi-Fi link: network name, frequency (MHz), signal (dBm) and link speeds (Mb/s). */
data class WifiLink(val ssid: String, val freq: Int, val rssi: Int, val tx: Int, val rx: Int, val std: Int = 0) {
    val band get() = when { freq >= 5925 -> "6 GHz"; freq >= 4900 -> "5 GHz"; freq > 0 -> "2.4 GHz"; else -> "" }
    /** Slow enough to hurt calls and browsing. */
    val weak get() = (tx in 1..29) || rssi < -75
    /** Wi-Fi 6 link with a strong signal but a stuck send rate: some Samsung hotspots do this with Pixels. */
    val stuckAx get() = std == 6 && tx in 1..29 && rssi > -60

    companion object {
        /** This phone's own Wi-Fi link, or null when not on Wi-Fi. */
        fun local(ctx: android.content.Context): WifiLink? = runCatching {
            // The active network's Wi-Fi details; the old connectionInfo is hidden on newer Android without location.
            val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
            // allNetworks is deprecated for callbacks, which can't answer synchronously here.
            @Suppress("DEPRECATION") val fromNet = cm.allNetworks.firstNotNullOfOrNull { n ->
                cm.getNetworkCapabilities(n)?.takeIf { it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) }
                    ?.transportInfo as? android.net.wifi.WifiInfo
            }
            @Suppress("DEPRECATION") val i = fromNet ?: ctx.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java).connectionInfo
            if (i == null || (i.networkId == -1 && i.frequency <= 0)) null
            else WifiLink(i.ssid.trim('"'), i.frequency, i.rssi, i.txLinkSpeedMbps, i.rxLinkSpeedMbps, i.wifiStandard)
        }.getOrNull()

        /** The Wi-Fi gateway's address (the SIM phone's, when this phone is on its hotspot). */
        fun gatewayIp(ctx: android.content.Context): String? = runCatching {
            val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
            cm.getLinkProperties(cm.activeNetwork)?.routes?.firstOrNull { it.isDefaultRoute && it.gateway != null }?.gateway?.hostAddress
        }.getOrNull()
    }
}
