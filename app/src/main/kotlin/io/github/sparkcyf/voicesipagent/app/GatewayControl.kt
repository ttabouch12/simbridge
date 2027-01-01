package io.github.sparkcyf.voicesipagent.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.wifi.WifiManager
import android.os.Handler
import io.github.sparkcyf.voicesipagent.sip.GatewayAlertKind
import io.github.sparkcyf.voicesipagent.sip.DirectLinkKeys
import io.github.sparkcyf.voicesipagent.sip.LinkMux
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import io.github.sparkcyf.voicesipagent.voice.redactNumber
import io.github.sparkcyf.voicesipagent.app.dl.Downloads
import io.github.sparkcyf.voicesipagent.app.dl.FileServer
import org.json.JSONArray
import org.json.JSONObject

/**
 * The SimBridge control channel on the SIM phone: JSON messages to and from the main phone over
 * the authenticated SIP link (status dashboard, USSD, remote switches, block rules), plus the
 * events this phone reports (missed and blocked calls, SMS delivery). Events wait in a small
 * persistent queue while no phone is registered.
 */
/** Control operations that change something on this phone; each is written to the [Audit] log. */
private val AUDITED = setOf("hotspot-band", "tether-offload", "machine", "control", "ussd", "ussd-reply", "screen-start", "network-mode", "no-2g", "apn-select", "apn-add", "sms-app",
    "at-place", "charge-limit", "locate", "block-rules", "voicemail", "dl-add", "fwd-set")

/** Who changed what on this phone, and when (the last 200 entries). */
object Audit {
    private const val MAX = 200
    @Synchronized fun note(ctx: android.content.Context, what: String, from: String?) {
        val p = ctx.getSharedPreferences("audit", android.content.Context.MODE_PRIVATE)
        val a = runCatching { JSONArray(p.getString("log", "[]")) }.getOrDefault(JSONArray())
        a.put(JSONObject().put("t", System.currentTimeMillis()).put("what", what).put("from", from ?: ""))
        while (a.length() > MAX) a.remove(0)
        p.edit().putString("log", a.toString()).apply()
    }
    @Synchronized fun recent(ctx: android.content.Context): JSONArray =
        runCatching { JSONArray(ctx.getSharedPreferences("audit", android.content.Context.MODE_PRIVATE).getString("log", "[]")) }.getOrDefault(JSONArray())
}

class GatewayControl(private val app: Context, private val rt: GatewayRuntime) {
    private val prefs = app.getSharedPreferences("control", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    // ------------------------------------------------------------ incoming from the phone

    /** Calls and texts: what every edition does. Everything else in [handle] is not in the Play edition. */
    private fun handleCore(op: String, o: JSONObject, from: java.net.InetSocketAddress?): Boolean {
        when (op) {
            "block-rules" -> saveRules(o)
            "mms-send" -> MmsGateway.sendFromPhone(app, o) { st, detail -> o.optString("ref").ifBlank { null }?.let { smsStatus(it, st, detail) } }
            "contacts" -> ContactNames.importFromPhone(app, o.optJSONArray("list"))
            // A main phone asks for a test call (rings all main phones, echoes the mic) after a delay,
            // so its owner can lock the screen first. No second SIM needed.
            "test-call" -> android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                { rt.testCall("+905550000002") }, o.optInt("delay", 10).coerceIn(0, 60) * 1000L)
            "contacts-get" -> rt.worker {
                val all = ContactNames.everyNumber(app)
                val parts = all.chunked(300).ifEmpty { listOf(emptyList()) }
                parts.forEachIndexed { i, part ->
                    send(JSONObject().put("op", "contacts-list").put("part", i).put("of", parts.size)
                        .put("list", JSONArray(part.map { (name, n) -> JSONObject().put("name", name).put("n", n) })), from)
                }
            }
            // A main phone asks for older texts of one conversation (it keeps only recent ones).
            "history" -> rt.worker {
                val limit = o.optInt("limit", 40).coerceIn(1, 100)
                val items = smsHistory(o.optString("addr"), o.optLong("before", Long.MAX_VALUE), limit)
                val parts = items.chunked(20).ifEmpty { listOf(emptyList()) }
                parts.forEachIndexed { i, part ->
                    send(JSONObject().put("op", "history-part").put("addr", o.optString("addr")).put("part", i).put("of", parts.size)
                        .put("more", items.size >= limit).put("items", JSONArray(part)), from)
                }
            }
            "status" -> { if (o.has("mhz")) mainMhz = o.optInt("mhz"); send(status(), from) }
            // Private mode and the wipe PIN, set on a main phone.
            "privacy" -> rt.worker {
                val was = Privacy.on(app)
                send(Privacy.set(app, o), from)
                if (was != Privacy.on(app)) { SmsForward.syncLocked(app); pingMs = null; rt.privateChanged() }
            }
            "wipe" -> Privacy.wipe(app, this)
            // A main phone read a conversation: tell every main phone, so the others drop its notification.
            "read" -> send(JSONObject().put("op", "read").put("key", o.optString("key").take(200)))
            "audit" -> send(JSONObject().put("op", "audit").put("list", Audit.recent(app)), from)
            else -> return false
        }
        return true
    }

    fun handle(json: String, from: java.net.InetSocketAddress? = null) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        val op = o.optString("op")
        if (op in AUDITED) Audit.note(app, op + (o.optString("action").ifBlank { "" }.let { if (it.isEmpty()) "" else " $it" }) +
            (if (o.has("on")) (if (o.optBoolean("on")) " on" else " off") else ""), from?.address?.hostAddress)
        if (handleCore(op, o, from) || BuildConfig.PLAY) return
        when (op) {
            "apps" -> rt.worker { send(JSONObject().put("op", "apps").put("list", launchableApps()).put("chosen", JSONArray(AppNotifications.chosen(app).toList())), from) }
            "notif-apps" -> rt.worker {
                val set = (o.optJSONArray("list") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                AppNotifications.choose(app, set)
                // Notification access, granted through Shizuku (same as a tap in Settings).
                if (set.isNotEmpty()) privilegedRaw("notif-access", AppNotifications.COMPONENT)
                send(JSONObject().put("op", "control-result").put("action", "notif-apps").put("ok", true), from)
            }
            "machine" -> {
                prefs.edit().apply {
                    if (o.has("voicemail")) putBoolean("vm_on", o.optBoolean("voicemail"))
                    if (o.has("screen")) putInt("screen_mode", o.optInt("screen").coerceIn(0, 2))
                    o.optString("greeting").takeIf { it.isNotBlank() }?.let { putString("vm_greeting", it.take(300)) }
                    o.optString("screenPrompt").takeIf { it.isNotBlank() }?.let { putString("screen_prompt", it.take(300)) }
                }.apply()
                prompts.prepare(greeting); prompts.prepare(screenPrompt)
                send(status(), from)
            }
            "hotspot-band" -> rt.worker {
                privileged("softap-band", o.optInt("band", 5).toString())
                // Restart a running hotspot so the new band is used now.
                if (hotspotOn()) { privilegedRaw("hotspot", "off"); Thread.sleep(1500); startHotspot() }
                send(status(), from)
            }
            "tether-offload" -> rt.worker { privileged("tether-offload", if (o.optBoolean("on")) "on" else "off"); send(status(), from) }
            // This phone's own internet speed (for comparing with the main phone's, through the hotspot).
            "smart-net" -> { prefs.edit().putBoolean("smart_net", o.optBoolean("on")).apply(); smartNetApplied = null; smartNet(); send(status(), from) }
            "smart-hotspot" -> { prefs.edit().putBoolean("smart_hotspot", o.optBoolean("on")).apply(); send(status(), from) }
            "night" -> {
                prefs.edit().putBoolean("night_on", o.optBoolean("on")).putInt("night_start", o.optInt("start", 60))
                    .putInt("night_end", o.optInt("end", 420)).putBoolean("night_data", o.optBoolean("data", true))
                    .putBoolean("night_saver", o.optBoolean("saver", true)).apply()
                send(status(), from)
            }
            "data-limit" -> { prefs.edit().putFloat("data_limit_gb", o.optDouble("gb", 0.0).toFloat()).putInt("data_warned", 0).apply(); send(status(), from) }
            "proxy" -> { prefs.edit().putBoolean("proxy_on", o.optBoolean("on")).apply(); applyProxy(); send(status(), from) }
            "charge-limit" -> rt.worker {
                privileged("charge-limit", o.optString("value", "off"))
                send(status(), from)
            }
            "report" -> prefs.edit().putBoolean("daily_report", o.optBoolean("on", true)).apply()
            "ussd" -> ussd(o.optString("code"), o.optInt("sim", 0).takeIf { it > 0 }, from)
            "ussd-reply" -> rt.worker { ussdReply("", privilegedRaw("ussd-reply", o.optString("text").take(40)), from) }
            "ussd-cancel" -> rt.worker { privilegedRaw("ussd-cancel", "") }
            "speed-start" -> {
                val token = java.util.UUID.randomUUID().toString().replace("-", "")
                runCatching { SpeedServer.start(token) }.onSuccess {
                    send(JSONObject().put("op", "speed-ready").put("port", SpeedServer.PORT).put("token", token), from)
                }.onFailure { AppLog.w("speed test: ${it.message}") }
            }
            "control" -> control(o.optString("action"), o.optBoolean("on", true), from)
            "sms-app" -> smsApp(o.optBoolean("on", true))
            "network-mode" -> {
                val slot = o.optInt("sim", 1)
                // A choice made by hand wins over the automatic 4G/5G switching.
                if (prefs.getBoolean("smart_net", false)) { prefs.edit().putBoolean("smart_net", false).apply(); AppLog.i("smart network: off (set by hand)") }
                val mode = o.optString("mode")
                if (mode == "2g") prefs.edit().putBoolean("no_2g_$slot", false).apply()
                privileged("network-mode", networkArg(slot - 1, mode))
                main.postDelayed({ send(status(), from) }, 3000)
            }
            "no-2g" -> rt.worker {
                val slot = o.optInt("sim", 1)
                prefs.edit().putBoolean("no_2g_$slot", o.optBoolean("on")).apply()
                val now = privilegedRaw("network-mode-get", "${slot - 1}").removeSuffix("-no2g")
                privileged("network-mode", networkArg(slot - 1, now.takeIf { it in setOf("5g", "4g", "3g") } ?: "5g"))
                main.postDelayed({ send(status(), from) }, 3000)
            }
            "apn-list" -> send(apns(), from)
            "apn-select" -> { privileged("apn-select", o.optLong("id").toString()); send(apns(), from) }
            "apn-add" -> {
                val f = listOf("name", "apn", "mcc", "mnc", "type", "user", "password").joinToString("|") { o.optString(it).replace("|", "") }
                privileged("apn-add", f); send(apns(), from)
            }
            "locate" -> locate(from)
            "voicemail" -> { prefs.edit().putInt("no_answer_sec", o.optInt("seconds").coerceIn(0, 120)).apply(); send(status(), from) }
            // A main phone asks the SIM phone to update SimBridge Gateway now.
            "self-update" -> {
                // Only ever turns beta on: "off" here just means the main phone isn't a tester. "update-channel" turns it off.
                if (o.optBoolean("beta")) GatewayUpdater.setBeta(app, true)
                updateNow()
            }
            // The beta switch was changed on a main phone.
            "update-channel" -> {
                GatewayUpdater.setBeta(app, o.optBoolean("beta"))
                send(status(), from)
                if (o.optBoolean("beta")) updateNow()
            }
            "data-detail" -> send(dataDetail(), from)
            "adblock-state" -> rt.worker { send(adblockState(), from) }
            "adblock-set" -> rt.worker {
                io.github.sparkcyf.voicesipagent.app.router.AdblockRouter.setEnabled(o.optBoolean("on"))
                Thread.sleep(1500)
                send(adblockState(), from)
            }
            "dl-state" -> rt.worker { send(Downloads.state(), from) }
            "dl-add" -> rt.worker {
                val err = Downloads.add(o.optString("src"))
                send(Downloads.state().put("error", err ?: ""), from)
            }
            "dl-act" -> rt.worker { Downloads.act(o.optString("id"), o.optString("act")); send(Downloads.state(), from) }
            "dl-set" -> rt.worker { Downloads.setSettings(o.optJSONObject("settings") ?: JSONObject()); send(Downloads.state(), from) }
            "dl-files" -> rt.worker {
                val id = o.optString("id")
                val (token, bases) = FileServer.grant()
                val files = Downloads.files(id)
                for (i in 0 until files.length()) files.getJSONObject(i).let { f -> f.put("url", FileServer.path(token, id, f.getInt("i"), f.getString("path").substringAfterLast('/'))) }
                send(JSONObject().put("op", "dl-files").put("id", id).put("bases", JSONArray(bases)).put("files", files), from)
            }
            "fwd-get" -> rt.worker { send(JSONObject().put("op", "fwd-state").put("config", SmsForward.config(app)), from) }
            "fwd-set" -> rt.worker {
                SmsForward.setConfig(app, o.optJSONObject("config") ?: JSONObject())
                send(JSONObject().put("op", "fwd-state").put("config", SmsForward.config(app)), from)
            }
            "fwd-test" -> rt.worker {
                val err = SmsForward.test(app, o.optJSONObject("target") ?: JSONObject())
                send(JSONObject().put("op", "fwd-test").put("id", o.optJSONObject("target")?.optString("id").orEmpty()).put("ok", err == null).put("error", err ?: ""), from)
            }
            "screen-start" -> screenStart(o.optInt("w", 1080), o.optInt("bitrate", 6_000_000), o.optInt("flags", 1), from)
            "screen-stop" -> privilegedRaw("screen-stop", "")
            "wifi-saved" -> send(JSONObject().put("op", "wifi-saved").put("list",
                JSONArray(privilegedRaw("wifi-saved", "").takeUnless { it.startsWith("error") }.orEmpty().lines().filter { it.isNotBlank() })), from)
            "places" -> {
                if (prefs.getString("places", "") != o.toString()) wifiSwitch.forget()
                prefs.edit().putString("places", o.toString()).apply()
            }
            "at-place" -> atPlace(o.optString("ssid"), o.optString("pw"), from)
            else -> AppLog.w("control: unknown op ${o.optString("op").take(20)}")
        }
    }

    /** Ad blocking on this phone: switch, state, where the dashboard is, and a ready login. */
    private fun adblockState(): JSONObject {
        val r = io.github.sparkcyf.voicesipagent.app.router.AdblockRouter
        val on = runCatching { r.store.enabled }.getOrDefault(false)
        val o = JSONObject().put("op", "adblock-state").put("on", on).put("state", r.state.name.lowercase())
            .put("message", r.message)
        if (on) {
            val srv = io.github.sparkcyf.voicesipagent.app.router.AdminServer
            o.put("password", r.store.password()).put("urls", JSONArray(r.adminUrls())).put("sid", srv.newSession())
                .put("summary", srv.summary()).put("blocking", srv.blocking())
        }
        return o
    }

    /** Texts with [address] older than [before], newest first: what the SIM phone itself keeps. */
    private fun smsHistory(address: String, before: Long, limit: Int): List<JSONObject> = runCatching {
        val out = ArrayList<JSONObject>()
        app.contentResolver.query(android.provider.Telephony.Sms.CONTENT_URI,
            arrayOf("address", "body", "date", "type"),
            "date < ? AND PHONE_NUMBERS_EQUAL(address, ?, 0)", arrayOf(before.toString(), address),
            "date DESC LIMIT $limit")?.use { c ->
            while (c.moveToNext()) {
                val type = c.getInt(3)
                if (type != 1 && type != 2) continue    // received or sent only
                out += JSONObject().put("a", c.getString(0).orEmpty()).put("b", c.getString(1).orEmpty().take(2000))
                    .put("t", c.getLong(2)).put("o", type == 2)
            }
        }
        out
    }.getOrElse { AppLog.w("history: ${it.message}"); emptyList() }

    /** A reply (best effort), to the phone that asked when [to] is known. */
    fun send(o: JSONObject, to: java.net.InetSocketAddress? = null): Boolean = rt.sipAgent?.sendControl(o.toString(), to) == true

    /** Tells every main phone to erase itself; [done] says if all of them confirmed. False when none is connected. */
    fun sendWipe(done: (Boolean) -> Unit): Boolean =
        rt.sipAgent?.sendControl(JSONObject().put("op", "wipe").toString()) { code -> done(code in 200..299) } == true

    /**
     * An event that must not be lost: sent now if a phone confirms it (2xx), otherwise kept and
     * sent again when a phone registers. Big ones (MMS) wait as files.
     */
    fun deliver(o: JSONObject) {
        val big = o.toString().length > 32_000
        val ok = rt.sipAgent?.sendControl(o.toString()) { code -> if (code !in 200..299) keep(o, big) } == true
        if (!ok) keep(o, big)
    }

    /** A relayed text that no phone confirmed. */
    fun keepSms(from: String?, text: String, sim: Int?, id: String) =
        keep(JSONObject().put("op", "__sms").put("from", from ?: "").put("text", text).put("id", id).apply { sim?.let { put("sim", it) } }, false)

    fun keepApp(app: String, text: String, id: String) =
        keep(JSONObject().put("op", "__sms").put("from", "app").put("name", app).put("text", text).put("id", id), false)

    /** Queue entries being sent right now: two registrations a second apart must not send them twice. */
    private val inFlight = java.util.Collections.synchronizedSet(HashSet<Long>())

    private fun keep(o: JSONObject, big: Boolean) {
        if (big) { queueBig(o); return }
        synchronized(this) {
            val q = runCatching { JSONArray(prefs.getString("queue", "[]")) }.getOrDefault(JSONArray())
            q.put(o.put("qid", System.nanoTime()))
            while (q.length() > 200) q.remove(0)
            prefs.edit().putString("queue", q.toString()).apply()
        }
    }

    @Synchronized private fun unqueue(qid: Long) {
        val q = runCatching { JSONArray(prefs.getString("queue", "[]")) }.getOrDefault(JSONArray())
        val left = JSONArray()
        for (i in 0 until q.length()) q.getJSONObject(i).let { if (it.optLong("qid") != qid) left.put(it) }
        prefs.edit().putString("queue", left.toString()).apply()
    }

    // ------------------------------------------------------------ events to the phone

    /** Missed / blocked call while the main phone could not be reached (or by rule). */
    fun callEvent(kind: String, number: String?, sim: Int?) {
        val o = JSONObject().put("op", kind).put("from", number ?: "").put("at", System.currentTimeMillis())
        sim?.let { o.put("sim", it) }
        ContactNames.lookup(app, number)?.let { o.put("name", it) }
        deliver(o)
        AppLog.i("control: $kind call from ${redactNumber(number)}")
    }

    fun smsStatus(ref: String, status: String, detail: String? = null) {
        val o = JSONObject().put("op", "sms-status").put("ref", ref).put("status", status)
        detail?.let { o.put("detail", it) }
        deliver(o)
    }

    /** Large events (MMS) wait as files rather than in preferences. */
    fun queueBig(o: JSONObject) {
        val d = java.io.File(app.filesDir, "outbox").apply { mkdirs() }
        java.io.File(d, "${System.currentTimeMillis()}-${System.nanoTime() % 1000}.json").writeText(o.toString())
        d.listFiles()?.sortedBy { it.name }?.dropLast(30)?.forEach { it.delete() }
    }

    /** Make this app the SIM phone's SMS app (for MMS), or give the role back. */
    fun smsApp(on: Boolean) {
        val svc = rt.shizuku.service
        if (svc == null) { AppLog.w("SMS app switch needs Shizuku; use the button on the SIM phone"); return }
        val current = runCatching { svc.remoteAction("role-holder", "") }.getOrDefault("").lineSequence().firstOrNull()?.trim().orEmpty()
        val target = if (on) {
            if (current.isNotEmpty() && current != app.packageName) prefs.edit().putString("prev_sms_app", current).apply()
            app.packageName
        } else prefs.getString("prev_sms_app", null) ?: "com.google.android.apps.messaging"
        AppLog.i("control: SMS app -> ${runCatching { svc.remoteAction("sms-role", target) }.getOrElse { "error: ${it.message}" }}")
    }

    /** Called when a phone registers: resend everything no phone has confirmed yet. */
    fun flush() {
        val ua = rt.sipAgent ?: return
        val q = synchronized(this) { runCatching { JSONArray(prefs.getString("queue", "[]")) }.getOrDefault(JSONArray()) }
        for (i in 0 until q.length()) {
            val o = q.getJSONObject(i)
            val qid = o.optLong("qid")
            if (!inFlight.add(qid)) continue
            if (o.optString("op") == "__sms") {
                val from = o.optString("from").ifBlank { null }
                val sent = ua.sendMessage(from, o.optString("text"), o.optString("name").ifBlank { null } ?: ContactNames.lookup(app, from),
                    io.github.sparkcyf.voicesipagent.sip.TextMeta(ref = o.optString("id").ifBlank { null }, sim = o.optInt("sim", 0).takeIf { it > 0 })) { ok ->
                    if (ok) unqueue(qid)
                    inFlight.remove(qid)
                }
                if (!sent) inFlight.remove(qid)
            } else {
                val body = JSONObject(o.toString()).apply { remove("qid") }.toString()
                val sent = ua.sendControl(body) { code -> if (code in 200..299) unqueue(qid); inFlight.remove(qid) }
                if (!sent) inFlight.remove(qid)
            }
        }
        java.io.File(app.filesDir, "outbox").listFiles()?.sortedBy { it.name }?.forEach { f ->
            val body = runCatching { f.readText() }.getOrNull() ?: return@forEach
            ua.sendControl(body) { code -> if (code in 200..299) f.delete() }
        }
    }

    /** Seconds an unanswered call rings before it goes to the carrier's voicemail (0 = off). */
    val noAnswerSec: Int get() = prefs.getInt("no_answer_sec", 0)

    // ------------------------------------------------------------ call blocking

    private fun saveRules(o: JSONObject) {
        val nums = o.optJSONArray("numbers") ?: JSONArray()
        val clean = JSONArray()
        for (i in 0 until minOf(nums.length(), 500)) normalize(nums.optString(i))?.let { clean.put(it) }
        prefs.edit().putString("blocked", clean.toString()).putBoolean("block_hidden", o.optBoolean("hidden", false)).apply()
        AppLog.i("control: ${clean.length()} blocked numbers, hidden=${o.optBoolean("hidden", false)}")
    }

    /** True if an incoming cellular call from [number] should be rejected without ringing the phone. */
    fun isBlocked(number: String?): Boolean {
        val n = normalize(number)
        if (n == null) return prefs.getBoolean("block_hidden", false)
        val list = runCatching { JSONArray(prefs.getString("blocked", "[]")) }.getOrDefault(JSONArray())
        for (i in 0 until list.length()) if (io.github.sparkcyf.voicesipagent.voice.PhoneNumbers.same(n, list.getString(i))) return true
        return false
    }

    private fun normalize(n: String?): String? = n?.filter { it.isDigit() || it == '+' }?.takeIf { it.count(Char::isDigit) >= 3 }


    // ------------------------------------------------------------ dashboard

    @SuppressLint("MissingPermission")
    fun status(): JSONObject {
        val o = JSONObject().put("op", "status").put("at", System.currentTimeMillis())
        BatteryInfo.read(app)?.let { b ->
            o.put("battery", b.percent).put("charging", b.charging)
            BatteryMeter.sample(app, b.charging)
            if (b.charging) BatteryMeter.minutesToFull(app, b.percent)?.let { o.put("chargeMin", it) }
            else (BatteryMeter.minutesLeft(app) ?: BatteryEstimate.minutesLeft(android.os.SystemClock.elapsedRealtime()))?.let { o.put("batteryMin", it) }
        }
        pingMs?.let { o.put("pingMs", it) }
        // Own thread: a ping can take seconds with no internet and must not hold up USSD or texts.
        if (System.currentTimeMillis() - pingAt > 20_000) netCheck.execute { if (checkInternet() != null) send(status()) }
        o.put("powerSaver", rt.companionPower.value).put("quiet", rt.quietFlags.value)
        o.put("uptimeMin", SystemClock.elapsedRealtime() / 60_000)
        o.put("version", runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "")
        o.put("phones", JSONArray(rt.sipAgent?.phoneAddresses ?: emptyList<String>()))
        ownWifi()?.let { o.put("wifi", it) }
        o.put("smsApp", MmsGateway.isDefaultSmsApp(app))
        if (hasPhoneState()) runCatching { app.getSystemService(TelephonyManager::class.java).voiceMailNumber }.getOrNull()?.let { o.put("voicemail", it) }
        o.put("model", "${android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${android.os.Build.MODEL}")
        // Marketing name ("Galaxy A56 5G") for the phone picture on the dashboard.
        runCatching { android.provider.Settings.Global.getString(app.contentResolver, "device_name") }.getOrNull()?.let { o.put("deviceName", it) }
        o.put("android", android.os.Build.VERSION.RELEASE)
        if (!BuildConfig.PLAY) putExtras(o)
        val tm = app.getSystemService(TelephonyManager::class.java)
        o.put("dataOn", runCatching { tm.isDataEnabled }.getOrDefault(false))
        o.put("sims", JSONArray().apply { Sims.list(app).forEach { s ->
            val t = runCatching { tm.createForSubscriptionId(s.subId) }.getOrDefault(tm)
            val sig = runCatching { t.signalStrength }.getOrNull()
            put(JSONObject()
                .put("slot", s.slot).put("name", s.name).put("carrier", runCatching { t.networkOperatorName }.getOrNull() ?: s.carrier)
                .put("level", sig?.level ?: -1)
                .put("dbm", sig?.cellSignalStrengths?.firstOrNull()?.dbm ?: 0)
                .put("network", if (hasPhoneState()) networkName(runCatching { t.dataNetworkType }.getOrDefault(0)) else "")
                .put("roaming", runCatching { t.isNetworkRoaming }.getOrDefault(false))
                .put("number", ownNumber(app, s.subId) ?: "")
                .put("esim", s.esim)
                .apply {
                    val mode = if (BuildConfig.PLAY) null else rt.shizuku.service?.let { svc -> runCatching { svc.remoteAction("network-mode-get", "${s.slot - 1}") }.getOrNull() }
                    put("mode", mode?.removeSuffix("-no2g") ?: "")
                    if (mode != null) put("no2g", mode.endsWith("-no2g"))
                })
        } })
        return o
    }

    /** State of everything the Play edition doesn't have. */
    private fun putExtras(o: JSONObject) {
        o.put("hotspot", hotspotOn())
        privilegedRaw("softap-info", "").takeUnless { it.startsWith("error") }?.split(',')?.let {
            o.put("apBand", it[0].toIntOrNull() ?: 0).put("apChannel", it.getOrNull(1)?.toIntOrNull() ?: 0)
        }
        o.put("offload", privilegedRaw("tether-offload-get", "") != "off")
        privilegedRaw("charge-limit-get", "").takeUnless { it.startsWith("error") }?.let { o.put("chargeLimit", it) }
        o.put("dailyReport", prefs.getBoolean("daily_report", true))
        o.put("beta", GatewayUpdater.beta(app))
        o.put("smartHotspot", prefs.getBoolean("smart_hotspot", false))
        o.put("night", JSONObject().put("on", prefs.getBoolean("night_on", false)).put("start", prefs.getInt("night_start", 60))
            .put("end", prefs.getInt("night_end", 420)).put("data", prefs.getBoolean("night_data", true)).put("saver", prefs.getBoolean("night_saver", true)))
        o.put("dataLimitGb", prefs.getFloat("data_limit_gb", 0f).toDouble())
        o.put("proxy", HttpProxy.running).put("proxyPort", HttpProxy.PORT)
        o.put("vmOn", voicemailOn).put("screenMode", screenMode).put("greeting", greeting).put("screenPrompt", screenPrompt)
        o.put("noAnswerSec", noAnswerSec)
        o.put("btBackup", prefs.getBoolean("bt_backup", false))
        o.put("wifiDirect", directEnabled()).put("directUp", directOurs())
        o.put("risks", risks)
        o.put("smartNet", prefs.getBoolean("smart_net", false))
        direct.lastError?.let { o.put("directError", it) }
        dataUsage()?.let { (today, month) -> o.put("dataToday", today).put("dataMonth", month) }
        o.put("clients", hotspotClients())
    }

    /** Mobile data used today and this month (bytes), or null without usage access. */
    private fun dataUsage(): Pair<Long, Long>? = runCatching {
        val nsm = app.getSystemService(android.app.usage.NetworkStatsManager::class.java)
        val now = System.currentTimeMillis()
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }
        val day = cal.timeInMillis
        cal.set(java.util.Calendar.DAY_OF_MONTH, 1)
        fun used(from: Long) = nsm.querySummaryForDevice(MOBILE_NETWORK, null, from, now)
            .let { it.rxBytes + it.txBytes }
        used(day) to used(cal.timeInMillis)
    }.getOrNull()

    /** Devices on this phone's hotspot (IP, short MAC), marking the paired main phones. */
    private fun hotspotClients(): JSONArray {
        val out = JSONArray()
        val raw = runCatching { rt.shizuku.service?.remoteAction("hotspot-clients", "") }.getOrNull().orEmpty()
        raw.lineSequence().filter { it.isNotBlank() }.forEach { l ->
            val ip = l.substringBefore(' ')
            val mac = Regex("lladdr ([0-9a-f:]{17})").find(l)?.groupValues?.get(1) ?: ""
            out.put(JSONObject().put("ip", ip).put("mac", mac.takeLast(5))
                .put("simbridge", rt.sipAgent?.isRegisteredAddress(ip) == true))
        }
        return out
    }

    /** APNs of the active SIM: [{id,name,apn,type,current}] and the preferred one. */
    private fun apns(): JSONObject {
        val svc = rt.shizuku.service
        val rows = runCatching { svc?.remoteAction("apn-list", "") }.getOrNull().orEmpty()
        val pref = runCatching { svc?.remoteAction("apn-preferred", "") }.getOrNull().orEmpty()
        val prefId = Regex("_id=(\\d+)").find(pref)?.groupValues?.get(1)?.toLongOrNull()
        fun field(row: String, k: String) = Regex("(?:^|, )$k=([^,]*)").find(row)?.groupValues?.get(1)?.trim().orEmpty()
        val list = JSONArray()
        rows.lineSequence().filter { it.startsWith("Row:") }.forEach { r ->
            val id = field(r, "_id").toLongOrNull() ?: return@forEach
            list.put(JSONObject().put("id", id).put("name", field(r, "name")).put("apn", field(r, "apn"))
                .put("type", field(r, "type")).put("preferred", id == prefId))
        }
        return JSONObject().put("op", "apns").put("list", list).put("ok", svc != null)
    }

    /** "Find my SIM phone": one location fix, turning location on just for it. */
    @SuppressLint("MissingPermission")
    private fun locate(from: java.net.InetSocketAddress?) = findLocation { l ->
        send(if (l == null) JSONObject().put("op", "location").put("ok", false)
            else JSONObject().put("op", "location").put("ok", true).put("lat", l.latitude).put("lon", l.longitude)
                .put("acc", l.accuracy.toDouble()).put("at", l.time), from)
        AppLog.i("control: location ${if (l == null) "not found" else "sent"}")
    }

    @android.annotation.SuppressLint("MissingPermission")   // every call is in runCatching
    private fun findLocation(onFix: (android.location.Location?) -> Unit) {
        val svc = rt.shizuku.service
        runCatching { svc?.remoteAction("grant-extras", "") }
        val wasOn = runCatching { svc?.remoteAction("location-state", "") }.getOrNull()?.contains("true") != false
        if (!wasOn) runCatching { svc?.remoteAction("location", "on") }
        val lm = app.getSystemService(android.location.LocationManager::class.java)
        fun reply(l: android.location.Location?) {
            if (!wasOn) runCatching { svc?.remoteAction("location", "off") }
            onFix(l)
        }
        val provider = listOf("fused", android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER)
            .firstOrNull { runCatching { lm.isProviderEnabled(it) || it == "fused" }.getOrDefault(false) && lm.allProviders.contains(it) }
        if (provider == null) { reply(runCatching { lm.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER) }.getOrNull()); return }
        val cancel = android.os.CancellationSignal()
        var done = false
        main.postDelayed({ if (!done) { done = true; cancel.cancel(); reply(runCatching { lm.getLastKnownLocation(provider) }.getOrNull()) } }, 40_000)
        main.post {
            runCatching {
                lm.getCurrentLocation(provider, cancel, app.mainExecutor) { l -> if (!done) { done = true; reply(l) } }
            }.onFailure { if (!done) { done = true; reply(null) } }
        }
    }

    private fun hasPhoneState() = app.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    private fun hotspotOn(): Boolean = runCatching {
        val wm = app.getSystemService(WifiManager::class.java)
        wm.javaClass.getMethod("isWifiApEnabled").invoke(wm) as Boolean
    }.getOrDefault(false)

    private fun networkName(t: Int) = when (t) {
        TelephonyManager.NETWORK_TYPE_NR -> "5G"
        TelephonyManager.NETWORK_TYPE_LTE -> "4G"
        TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA, TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
        TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_GPRS -> "2G"
        TelephonyManager.NETWORK_TYPE_UNKNOWN -> ""
        else -> "?"
    }

    // ------------------------------------------------------------ USSD

    @SuppressLint("MissingPermission")
    private fun ussd(code: String, sim: Int?, from: java.net.InetSocketAddress?) {
        val clean = code.trim()
        if (!Regex("[0-9*#+]{2,40}").matches(clean) || !clean.endsWith("#")) { ussdReply(clean, "error: Not a USSD code", from); return }
        AppLog.i("control: USSD request")
        // Like the dialer: dial the code and read the network's dialog, so menus can be answered.
        if (rt.shizuku.service != null) { rt.worker { ussdReply(clean, privilegedRaw("ussd-dial", "${(sim ?: 1) - 1}:$clean"), from) }; return }
        // Without Shizuku: the background USSD API (single answers only).
        if (app.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            ussdReply(clean, "error: The SIM phone needs the Phone permission", from); return
        }
        val base = app.getSystemService(TelephonyManager::class.java)
        val tm = sim?.let { Sims.subIdForSlot(app, it) }?.let { runCatching { base.createForSubscriptionId(it) }.getOrNull() } ?: base
        main.post {
            runCatching {
                tm.sendUssdRequest(clean, object : TelephonyManager.UssdResponseCallback() {
                    override fun onReceiveUssdResponse(t: TelephonyManager, request: String, response: CharSequence) =
                        ussdReply(clean, response.toString(), from)
                    override fun onReceiveUssdResponseFailed(t: TelephonyManager, request: String, failureCode: Int) =
                        ussdReply(clean, "error: The network did not answer ($failureCode)", from)
                }, main)
            }.onFailure { ussdReply(clean, "error: ${it.message ?: "USSD failed"}", from) }
        }
    }

    /** [r]: the dialog text, "session:" + text when the network waits for a reply, or "error: …". */
    private fun ussdReply(code: String, r: String, from: java.net.InetSocketAddress?) {
        val err = r.startsWith("error")
        val session = r.startsWith("session:")
        send(JSONObject().put("op", "ussd-result").put("code", code).put("ok", !err).put("session", session)
            .put("text", r.removePrefix("error: ").removePrefix("session:")), from)
    }

    // ------------------------------------------------------------ remote switches

    private fun control(action: String, on: Boolean, from: java.net.InetSocketAddress? = null) {
        AppLog.i("control: $action ${if (on) "on" else "off"}")
        when (action) {
            "power-saver" -> rt.setCompanionPower(on)
            "mobile-data" -> privileged(action, if (on) "on" else "off")
            "hotspot" -> rt.worker {
                hotspotOffByHand = !on; hotspotOnByHand = on
                if (on) startHotspot(from) else { reportPrivileged(action, wifiSwitch.hotspotOff()); send(status(), from) }
            }
            "bt-backup" -> { prefs.edit().putBoolean("bt_backup", on).apply(); btLink() }
            "wifi-direct" -> { prefs.edit().putBoolean("wifi_direct", on).apply(); directTick() }
            // Opens a settings page on the SIM phone for the person standing next to it.
            "open-security" -> privileged("open-page", "security")
            "open-never-sleep" -> privileged("open-page", "never-sleep")
            "open-wifi-calling" -> privileged("open-page", "wifi-calling")
            "find" -> if (on) FindPhone.start(app) else FindPhone.stop()
            "restart" -> rt.restartSip()
            else -> return
        }
        if (action !in setOf("mobile-data", "hotspot", "bt-backup", "open-security", "open-never-sleep", "open-wifi-calling"))
            send(JSONObject().put("op", "control-result").put("action", action).put("ok", true), from)
        // Report the new state now, and again once things settle.
        send(status(), from)
        main.postDelayed({ send(status(), from) }, if (action == "hotspot") 4000 else 1500)
    }

    /** Runs a privileged action and always reports the outcome, so the phone's spinner stops. */
    private fun privileged(action: String, arg: String) {
        reportPrivileged(action, privilegedRaw(action, arg))
    }

    private fun reportPrivileged(action: String, r: String) {
        AppLog.i("control: $action -> $r")
        send(JSONObject().put("op", "control-result").put("action", action).put("ok", !r.startsWith("error")).put("text", r.removePrefix("error: ")))
    }

    /** Android placed our call but didn't show it to us: end it, renew the call access and say what to do. */
    fun callNotSeen() = rt.worker {
        val r = privilegedRaw("end-call", "")
        AppLog.w("a placed call was not shown to the gateway; ending it: $r")
        reportPrivileged("call", "error: " + app.getString(R.string.call_not_seen_where))
        rt.refreshCallAccess()
    }

    private fun privilegedRaw(action: String, arg: String): String {
        val svc = rt.shizuku.service ?: return "error: Shizuku is not running"
        return runCatching { svc.remoteAction(action, arg) }.getOrElse { "error: ${it.message}" }
    }

    /** Apps with a launcher icon on this phone: package and name, sorted by name. */
    private fun launchableApps(): JSONArray {
        val pm = app.packageManager
        val i = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        return JSONArray().apply {
            pm.queryIntentActivities(i, 0).map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                .distinctBy { it.first }.filter { it.first != app.packageName }.sortedBy { it.second.lowercase() }
                .forEach { (p, l) -> put(JSONObject().put("pkg", p).put("name", l)) }
        }
    }

    // ------------------------------------------------------------ daily report

    /** Once a day (9:00) a short health text: battery, signal, data used, texts kept for later. */
    private fun scheduleReport() {
        val c = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 9); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        main.postDelayed({ rt.worker { runCatching { sendReport() }; scheduleReport() } }, c.timeInMillis - System.currentTimeMillis())
    }

    private fun sendReport() {
        if (!prefs.getBoolean("daily_report", true)) return
        rt.alerts.post(GatewayAlertKind.DAILY_REPORT, "📋 SIM phone daily report\n" + statusLine())
    }

    /** Battery, SIMs, data use and waiting items in a few short lines (daily report, text commands). */
    fun statusLine(): String {
        val s = status()
        val lines = mutableListOf<String>()
        if (s.has("battery")) lines += "Battery ${s.optInt("battery")} %" + (if (s.optBoolean("charging")) ", charging" else "") +
            (s.optString("chargeLimit").takeIf { it.isNotEmpty() && it != "off" }?.let { ", stops at $it %" } ?: "")
        s.optJSONArray("sims")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { sim ->
            lines += "SIM ${i + 1}: " + listOf(sim.optString("carrier"), sim.optString("network"), sim.optInt("level", -1).let { if (it < 0) "" else "signal $it/4" })
                .filter { it.isNotBlank() }.joinToString(", ")
        } }
        if (s.has("dataToday")) lines += "Mobile data today: ${android.text.format.Formatter.formatShortFileSize(app, s.optLong("dataToday"))}, this month ${android.text.format.Formatter.formatShortFileSize(app, s.optLong("dataMonth"))}"
        val kept = runCatching { JSONArray(prefs.getString("queue", "[]")).length() }.getOrDefault(0)
        if (kept > 0) lines += "$kept items waiting for the main phone"
        lines += if (rt.sipRegisteredPhones() > 0) "Main phone connected" else "Main phone not connected"
        return lines.joinToString("\n")
    }

    /** "Check for updates" on the SIM phone itself. */
    fun updateNow() = if (BuildConfig.PLAY) Unit else GatewayUpdater.check(app, force = true, privileged = { a, x -> rt.shizuku.service?.let { privilegedRaw(a, x) } }) { rt.alerts.post(GatewayAlertKind.UPDATE, it) }

    /** The same switches the main phone has (hotspot, mobile-data, find, restart), for text commands. */
    fun remoteSwitch(action: String, on: Boolean) = rt.worker { control(action, on) }

    /** One location fix, as a map link, for a text command. */
    fun locateForText(reply: (String) -> Unit) = rt.worker {
        findLocation { l -> reply(if (l == null) "Location not found" else
            "https://maps.google.com/?q=${"%.5f".format(java.util.Locale.US, l.latitude)},${"%.5f".format(java.util.Locale.US, l.longitude)} (±${l.accuracy.toInt()} m)") }
    }

    // ------------------------------------------------------------ remote screen

    /** Opens the encrypted screen stream socket and tells the phone where and with which key. */
    private fun screenStart(w: Int, bitRate: Int, flags: Int, from: java.net.InetSocketAddress?) {
        val rnd = java.security.SecureRandom()
        fun hex() = ByteArray(16).also(rnd::nextBytes).joinToString("") { "%02x".format(it) }
        val key = hex(); val ivd = hex(); val ivu = hex()
        val port = 5066
        val r = privilegedRaw("screen-stream", "$port $key $ivd $ivu $w $bitRate $flags")
        if (r.startsWith("error")) {
            send(JSONObject().put("op", "control-result").put("action", "screen").put("ok", false).put("text", r.removePrefix("error: ")), from)
            return
        }
        send(JSONObject().put("op", "screen-ready").put("port", port).put("key", key).put("ivd", ivd).put("ivu", ivu), from)
    }

    // ------------------------------------------------------------ home / work Wi-Fi

    /**
     * The main phone sees a saved place's Wi-Fi: join it here too and turn the hotspot off, so
     * both phones meet on that network. When this phone loses Wi-Fi again, the hotspot comes back.
     */
    private fun atPlace(ssid: String, pw: String, from: java.net.InetSocketAddress?) {
        val now = System.currentTimeMillis()
        // Not in the middle of a call: the switch cuts the link for some seconds.
        if (ssid.isBlank() || rt.health.value.session != null || !wifiSwitch.mayTry(ssid, now)) return
        send(JSONObject().put("op", "place-start").put("name", ssid), from)
        switcher.execute {
            val ok = awake { wifiSwitch.join(ssid, pw, now) }
            if (ok) { rt.announceAgain(); prefs.edit().putString("at_place", ssid).apply(); hotspotOffByHand = false; watchWifiLoss() }
            // The main phone sees why nothing happened, instead of asking again and again.
            send(JSONObject().put("op", "place-result").put("ssid", ssid).put("ok", ok), from)
            send(status(), from)
        }
    }

    /** The hotspot was turned off by hand: the automation leaves it off until Wi-Fi was used again. */
    @Volatile private var hotspotOffByHand = false

    /** The hotspot was turned on by hand: then it isn't turned off only to bring the phones together on a Wi-Fi. */
    @Volatile private var hotspotOnByHand = false
    private val meet = HotspotMeet()

    /** Both phones could use the Wi-Fi this phone is on, but the main phone holds on to the hotspot: see [HotspotMeet]. */
    private fun meetOnWifi() {
        val on = hotspotOn()
        if (!on) hotspotOnByHand = false
        if (!prefs.getBoolean("smart_hotspot", false) || hotspotOnByHand || wifiSwitch.busy || rt.health.value.session != null || (!on && !meet.trying)) return
        val wifi = privilegedRaw("wifi-ssid", "").let { if (it.startsWith("error") || wifiClientIface() == null) "" else it }
        val clients = hotspotClients().let { a -> (0 until a.length()).map { a.getJSONObject(it).getBoolean("simbridge") } }
        val reached = rt.sipAgent?.phoneAddresses.orEmpty().any { !LinkMux.isMuxHost(it) }
        when (meet.tick(android.os.SystemClock.elapsedRealtime(), on, wifi, clients.isNotEmpty() && clients.all { it }, reached)) {
            HotspotMeet.Do.OFF -> { AppLog.i("smart hotspot: on a Wi-Fi again, turning the hotspot off so the main phone can follow"); reportPrivileged("hotspot", wifiSwitch.hotspotOff()) }
            HotspotMeet.Do.ON -> { AppLog.i("smart hotspot: the main phone didn't come to this Wi-Fi, hotspot on again"); startHotspot() }
            HotspotMeet.Do.NOTHING -> Unit
        }
    }

    /** Switching takes up to a minute: on its own thread, so calls and texts are not held up. */
    private val switcher = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun startHotspot(from: java.net.InetSocketAddress? = null) = switcher.execute {
        reportPrivileged("hotspot", awake { wifiSwitch.hotspotOn() })
        rt.announceAgain()
        send(status(), from)
    }

    private val wifiSwitch = WifiSwitch(object : Radio {
        override fun hotspotOn() = this@GatewayControl.hotspotOn()
        override fun hotspot(on: Boolean) = privilegedRaw("hotspot", if (on) "on" else "off")
        override fun ssid() = privilegedRaw("wifi-ssid", "").let { if (it.startsWith("error")) "" else it }
        override fun hasAddress() = wifiClientIface() != null
        override fun connect(ssid: String, password: String, wpa3: Boolean) = privilegedRaw("wifi-connect", "$ssid\n$password" + if (wpa3) "\nwpa3" else "")
        override fun wifi(on: Boolean) { privilegedRaw(if (on) "wifi-enable" else "wifi-disable", "") }
        override fun pause(ms: Long) = Thread.sleep(ms)
    }) { AppLog.i(it) }

    /** Keeps the CPU on for a network switch: the steps are timed and the phone usually sleeps. */
    private fun <T> awake(block: () -> T): T {
        val lock = app.getSystemService(android.os.PowerManager::class.java)
            .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "simbridge:wifi-switch")
        lock.acquire(120_000)
        try { return block() } finally { runCatching { lock.release() } }
    }

    private var wifiWatch: android.net.ConnectivityManager.NetworkCallback? = null

    // ------------------------------------------------------------ voicemail and call screening

    val prompts = Prompts(app)
    val voicemailOn: Boolean get() = !BuildConfig.PLAY && prefs.getBoolean("vm_on", false)
    /** 0 off, 1 numbers not in contacts (and hidden ones), 2 hidden numbers only. */
    val screenMode: Int get() = if (BuildConfig.PLAY) 0 else prefs.getInt("screen_mode", 0)
    val greeting: String get() = prefs.getString("vm_greeting", null)
        ?: "Hello. I can't take your call right now. Please leave a message after the tone."
    val screenPrompt: String get() = prefs.getString("screen_prompt", null)
        ?: "Hello. Please say your name and why you are calling, then wait a moment."

    fun shouldScreen(number: String?): Boolean = when (screenMode) {
        1 -> number.isNullOrBlank() || (ContactNames.lookup(app, number) == null && !isBlocked(number))
        2 -> number.isNullOrBlank()
        else -> false
    }

    /** A message left after no answer; kept until the main phone has it. */
    fun voicemailMessage(p: io.github.sparkcyf.voicesipagent.voice.Party, audio: ShortArray, rate: Int, at: Long) {
        AppLog.i("voicemail message: ${audio.size * 1000L / rate} ms")
        deliver(JSONObject().put("op", "voicemail-msg").put("from", p.number ?: "").put("name", ContactNames.lookup(app, p.number) ?: "")
            .put("sim", p.sim ?: 0).put("at", at).put("rate", rate)
            .put("wav", android.util.Base64.encodeToString(Wav.encode(audio, rate), android.util.Base64.NO_WRAP)))
    }

    /** What a screened caller said; only useful right now, so not kept. */
    fun screened(p: io.github.sparkcyf.voicesipagent.voice.Party, audio: ShortArray, rate: Int) {
        send(JSONObject().put("op", "screened").put("from", p.number ?: "").put("rate", rate)
            .put("wav", android.util.Base64.encodeToString(Wav.encode(audio, rate), android.util.Base64.NO_WRAP)))
    }

    // ------------------------------------------------------------ smart hotspot, night mode, data limit

    private fun applyProxy() {
        // Hotspot, Wi-Fi Direct and Bluetooth clients only: not other devices on the Wi-Fi this
        // phone joined (a café or hotel network), and never mobile data.
        HttpProxy.allowed = { sock -> proxyLan(sock.inetAddress) && localIface(sock)?.let { it != wifiClientIface() } == true }
        if (prefs.getBoolean("proxy_on", false)) HttpProxy.start() else HttpProxy.stop()
    }

    private val proxyLan = io.github.sparkcyf.voicesipagent.sip.LanSourceFilter(io.github.sparkcyf.voicesipagent.sip.LanSourceFilter::notMobile)

    private fun localIface(s: java.net.Socket): String? = runCatching { java.net.NetworkInterface.getByInetAddress(s.localAddress)?.name }.getOrNull()

    /** The interface of the Wi-Fi this phone is a client of, or null when it isn't on one. */
    private fun wifiClientIface(): String? = runCatching {
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
        cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true }
            ?.let { cm.getLinkProperties(it)?.interfaceName }
    }.getOrNull()

    /** This phone's Wi-Fi when it is a client (home Wi-Fi): name, band, link speeds, signal. */
    private fun ownWifi(): JSONObject? = runCatching {
        val wm = app.getSystemService(android.net.wifi.WifiManager::class.java)
        @Suppress("DEPRECATION") val i = wm.connectionInfo ?: return null
        if (i.networkId == -1 && i.rssi <= -127) return null
        JSONObject().put("ssid", i.ssid.trim('"')).put("freq", i.frequency).put("rssi", i.rssi)
            .put("tx", i.txLinkSpeedMbps).put("rx", i.rxLinkSpeedMbps)
            .put("ip", i.ipAddress.let { a -> if (a == 0) "" else "${a and 255}.${a shr 8 and 255}.${a shr 16 and 255}.${a shr 24 and 255}" })
    }.getOrNull()

    private var noClientsSince = 0L
    private var nightApplied = false

    /** Internet on the SIM phone: the last ping to 1.1.1.1 (or Google), in ms; -1 = no internet; null = not checked. */
    @Volatile var pingMs: Int? = null
    @Volatile private var pingAt = 0L
    private val netCheck = java.util.concurrent.ThreadPoolExecutor(0, 1, 30, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.ArrayBlockingQueue(1), java.util.concurrent.ThreadPoolExecutor.DiscardPolicy())

    /** Pings 1.1.1.1, then 8.8.8.8, then tries a TCP connection to Google, at most every 20 s. */
    @Synchronized fun checkInternet(): Int? {
        if (Privacy.on(app)) return null
        if (System.currentTimeMillis() - pingAt < 20_000) return pingMs
        pingAt = System.currentTimeMillis()
        fun ping(host: String): Int? = runCatching {
            val p = ProcessBuilder("ping", "-c", "1", "-W", "2", host).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            Regex("time=([0-9.]+)").find(out)?.groupValues?.get(1)?.toDouble()?.toInt()?.coerceAtLeast(1)
        }.getOrNull()
        fun tcp(host: String): Int? = runCatching {
            val t = System.nanoTime()
            java.net.Socket().use { it.connect(java.net.InetSocketAddress(host, 443), 3000) }
            ((System.nanoTime() - t) / 1_000_000).toInt().coerceAtLeast(1)
        }.getOrNull()
        pingMs = ping("1.1.1.1") ?: ping("8.8.8.8") ?: tcp("www.google.com") ?: -1
        return pingMs
    }

    /** Every minute: hotspot only when needed, night mode, the monthly data limit. */
    private var aloneSince = 0L
    private var lastPlaceScan = 0L

    /**
     * Back home, the main phone often joins the home Wi-Fi by itself and drops off the hotspot
     * before it can ask us to follow (at-place). Then nobody can reach anybody. So: hotspot on and
     * no main phone for 2 minutes -> look for a saved place's Wi-Fi and join it.
     */
    private fun rejoinPlace() {
        if (!hotspotOn() || rt.sipRegisteredPhones() > 0 || rt.health.value.session != null) { aloneSince = 0; return }
        val now = System.currentTimeMillis()
        if (aloneSince == 0L) { aloneSince = now; return }
        if (now - aloneSince < 120_000 || now - lastPlaceScan < 5 * 60_000) return
        lastPlaceScan = now
        val places = runCatching { JSONObject(prefs.getString("places", "{}")!!).optJSONArray("list") }.getOrNull() ?: return
        if (places.length() == 0) return
        val seen = privilegedRaw("wifi-scan", "").lines().toSet()
        for (i in 0 until places.length()) {
            val pl = places.getJSONObject(i)
            if (pl.optString("ssid") in seen) {
                AppLog.i("control: no main phone on the hotspot and a saved place is in range: joining it")
                atPlace(pl.optString("ssid"), pl.optString("pw"), null)
                return
            }
        }
    }

    /** Also run from the wake-up alarm (GatewayWake), as the CPU may sleep between calls. */
    fun housekeepingNow() = rt.worker { runCatching { housekeeping() }.onFailure { AppLog.w("housekeeping: ${it.message}") } }

    private val service = ServiceWatch()

    /** Tells the main phone when a SIM has had no service for a while: nothing arrives, and it can mean a SIM swap. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun checkService() {
        val airplane = android.provider.Settings.Global.getInt(app.contentResolver, android.provider.Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        val tm = app.getSystemService(TelephonyManager::class.java)
        Sims.list(app).forEach { s ->
            val state = runCatching {
                val t = tm.createForSubscriptionId(s.subId)
                (if (android.os.Build.VERSION.SDK_INT >= 33) t.getServiceState(TelephonyManager.INCLUDE_LOCATION_DATA_NONE) else t.serviceState)?.state
            }.getOrNull()
            val lost = when {
                airplane || state == null || state == android.telephony.ServiceState.STATE_POWER_OFF -> null
                else -> state != android.telephony.ServiceState.STATE_IN_SERVICE
            }
            val name = "SIM ${s.slot}" + s.carrier.ifBlank { s.name }.let { if (it.isBlank()) "" else " ($it)" }
            when (service.sample(s.slot, lost, android.os.SystemClock.elapsedRealtime())) {
                ServiceWatch.Event.LOST -> rt.alerts.post(GatewayAlertKind.SERVICE, "📵 $name has had no service for 10 minutes. Calls and texts can't arrive. " +
                    "If the coverage there is normally fine, call your carrier: someone may have moved your number to another SIM.")
                ServiceWatch.Event.BACK -> rt.alerts.post(GatewayAlertKind.SERVICE, "✅ $name has service again.")
                null -> Unit
            }
        }
    }

    private fun housekeeping() {
        runCatching { checkService() }.onFailure { AppLog.w("service check: ${it.message}") }
        if (BuildConfig.PLAY) { BatteryInfo.read(app)?.let { BatteryMeter.sample(app, it.charging) }; checkInternet(); return }
        directTick()
        runCatching { checkRisks() }
        runCatching { smartNet() }
        runCatching { rejoinPlace() }.onFailure { AppLog.w("rejoin place: ${it.message}") }
        btLink()
        // Once a day: install a newer SimBridge Gateway from GitHub by itself.
        GatewayUpdater.check(app, force = false, privileged = { a, x -> rt.shizuku.service?.let { privilegedRaw(a, x) } }) { rt.alerts.post(GatewayAlertKind.UPDATE, it) }
        BatteryInfo.read(app)?.let { BatteryMeter.sample(app, it.charging) }
        checkInternet()
        runCatching { meetOnWifi() }.onFailure { AppLog.w("smart hotspot: ${it.message}") }
        // Smart hotspot: off when the main phones reach us some other way and nobody uses it.
        if (prefs.getBoolean("smart_hotspot", false) && hotspotOn()) {
            // A phone on Bluetooth still needs the hotspot for its internet.
            val phones = rt.sipAgent?.phoneAddresses.orEmpty().filterNot(LinkMux::isMuxHost)
            val viaOther = phones.isNotEmpty() && phones.none { it.startsWith("10.") }
            val clients = hotspotClients().length()
            if (viaOther && clients == 0) {
                if (noClientsSince == 0L) noClientsSince = System.currentTimeMillis()
                if (System.currentTimeMillis() - noClientsSince > 10 * 60_000) {
                    AppLog.i("smart hotspot: not needed, turning it off"); reportPrivileged("hotspot", wifiSwitch.hotspotOff()); noClientsSince = 0
                }
            } else noClientsSince = 0
        } else hotspotIfNoWifi("no Wi-Fi")   // also repairs a hotspot that failed to start
        // Night mode: data off and/or battery saver between two times.
        if (prefs.getBoolean("night_on", false)) {
            val c = java.util.Calendar.getInstance()
            val m = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
            val s = prefs.getInt("night_start", 60); val e = prefs.getInt("night_end", 420)
            val night = if (s <= e) m in s until e else m >= s || m < e
            if (night != nightApplied) {
                nightApplied = night
                AppLog.i("night mode ${if (night) "starts" else "ends"}")
                if (prefs.getBoolean("night_data", true)) privileged("mobile-data", if (night) "off" else "on")
                if (prefs.getBoolean("night_saver", true)) rt.setCompanionPower(night)
            }
        }
        // Data limit: a text at 80 % and at 100 % of the month.
        val limit = prefs.getFloat("data_limit_gb", 0f)
        if (limit > 0) dataUsage()?.let { (_, month) ->
            val pct = (month / (limit * 1e9) * 100).toInt()
            val warned = prefs.getInt("data_warned", 0)
            val month0 = prefs.getInt("data_warned_month", -1); val nowMonth = java.util.Calendar.getInstance().get(java.util.Calendar.MONTH)
            if (month0 != nowMonth) prefs.edit().putInt("data_warned", 0).putInt("data_warned_month", nowMonth).apply()
            if (pct >= 100 && warned < 100) { prefs.edit().putInt("data_warned", 100).apply(); rt.alerts.post(GatewayAlertKind.DATA_LIMIT, "📶 Mobile data limit reached: ${"%.1f".format(month / 1e9)} GB of $limit GB this month.") }
            else if (pct >= 80 && warned < 80) { prefs.edit().putInt("data_warned", 80).apply(); rt.alerts.post(GatewayAlertKind.DATA_LIMIT, "📶 80 % of your mobile data limit used: ${"%.1f".format(month / 1e9)} GB of $limit GB.") }
        }
    }

    // ------------------------------------------------------------ 4G when idle, 5G when it pays off

    @Volatile private var smartNetApplied: String? = null
    private var smartNetBusyAt = 0L

    /** The argument for the "network-mode" action; keeps "never use 2G" for this SIM. [slot] is 0-based. */
    private fun networkArg(slot: Int, mode: String) = "$slot:$mode" + if (prefs.getBoolean("no_2g_${slot + 1}", false)) ":no2g" else ""

    /**
     * 5G costs 6-11 % more battery than 4G (Ookla), more on a weak 5G signal, and a SIM phone in a
     * bag mostly idles. So: 4G while idle, 5G while hotspot devices or downloads use the data,
     * back to 4G 3 minutes after they stop. Only the data SIM; a mode set by hand turns this off.
     */
    @android.annotation.SuppressLint("MissingPermission")   // in runCatching
    private fun smartNet() {
        if (!prefs.getBoolean("smart_net", false) || rt.shizuku.service == null) return
        val busy = (hotspotOn() && hotspotClients().length() > 0) || io.github.sparkcyf.voicesipagent.app.dl.Downloads.busy()
        val now = System.currentTimeMillis()
        if (busy) smartNetBusyAt = now
        val want = if (busy || now - smartNetBusyAt < 3 * 60_000) "5g" else "4g"
        if (want == smartNetApplied) return
        val sub = android.telephony.SubscriptionManager.getDefaultDataSubscriptionId()
        val slot = runCatching { app.getSystemService(android.telephony.SubscriptionManager::class.java).getActiveSubscriptionInfo(sub)?.simSlotIndex }.getOrNull() ?: 0
        val r = privilegedRaw("network-mode", networkArg(slot, want))
        AppLog.i("smart network: $want (${if (busy) "in use" else "idle"}) -> $r")
        if (!r.startsWith("error")) smartNetApplied = want
    }

    // ------------------------------------------------------------ things that stop calls reaching the main phone

    /** Read by the main phone's "Check everything". Refreshed every 10 minutes. */
    @Volatile private var risks = JSONObject()
    private var risksAt = 0L

    private fun checkRisks() {
        val now = System.currentTimeMillis()
        // A restart that waited locked (LockedBootReceiver wrote the time before the first unlock).
        val de = app.createDeviceProtectedStorageContext().getSharedPreferences("boot", android.content.Context.MODE_PRIVATE)
        val lockedAt = de.getLong("locked_at", 0)
        if (lockedAt > 0) {
            val waited = ((now - lockedAt) / 60_000).coerceAtLeast(0)
            de.edit().remove("locked_at").apply()
            // Under 3 minutes = someone restarted it and unlocked it right away: not worth a warning.
            if (waited >= 3) prefs.edit().putLong("locked_restart_at", lockedAt).putLong("locked_wait_min", waited).apply()
        }
        if (now - risksAt < 10 * 60_000 && risks.length() > 0) return
        risksAt = now
        val o = JSONObject()
        prefs.getLong("locked_restart_at", 0).takeIf { now - it < 30 * 86_400_000L && it > 0 }?.let {
            o.put("lockedRestartAt", it).put("lockedWaitMin", prefs.getLong("locked_wait_min", 0))
        }
        o.put("unrestricted", app.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(app.packageName))
        rt.shizuku.service?.let {
            // Samsung keeps Wi-Fi calling per SIM in system settings; on it can drop bridged calls.
            val wfc = (1..2).any { s -> privilegedRaw("setting-get", "system wifi_call_enable$s").trim() == "1" }
            o.put("wifiCalling", wfc)
            // For the main phone's one-tap Bluetooth pairing (apps can't read their own address).
            privilegedRaw("setting-get", "secure bluetooth_address").trim().takeIf { Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}", RegexOption.IGNORE_CASE).matches(it) }
                ?.let { o.put("btAddr", it.uppercase()) }
            privilegedRaw("setting-get", "secure bluetooth_name").trim().takeIf { it.isNotEmpty() && it != "null" }?.let { o.put("btName", it) }
        }
        val shizuku = runCatching { app.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0).versionName }.getOrNull().orEmpty()
        // Forks that start by themselves after a restart (watchdog + start on boot).
        o.put("shizukuVersion", shizuku).put("shizukuAutostart", Regex("thedjchi|next|plus|\\+", RegexOption.IGNORE_CASE).containsMatchIn(shizuku))
        risks = o
    }

    // ------------------------------------------------------------ Wi-Fi Direct backup link

    private val direct by lazy { DirectHost(app) }
    private var directSince = 0L      // our group came up in this alone period
    private var directUsedAt = 0L     // a main phone last reached us over it
    private var directNextTry = 0L
    private var directBackoff = 3 * 60_000L
    private var directFromHotspot = false
    private var directAloneSince = 0L
    private var directTries = 0
    /** The channel of the main phone's own Wi-Fi, as it last told us. */
    private var mainMhz: Int
        get() = prefs.getInt("main_mhz", 0)
        set(v) { if (v != mainMhz) prefs.edit().putInt("main_mhz", v).apply() }

    /**
     * The channel to open the group on: the main phone's, when it is a 5 GHz one that needs no radar
     * check and this phone isn't on a Wi-Fi itself. Every second try leaves the choice to Android.
     */
    private fun directMhz(): Int {
        @Suppress("DEPRECATION") val i = app.getSystemService(WifiManager::class.java).connectionInfo
        val onWifi = i != null && i.frequency > 0 && i.rssi > -127
        val m = mainMhz
        return if (!onWifi && directTries++ % 2 == 0 && (m in 5170..5250 || m in 5735..5835)) m else 0
    }
    @Volatile private var directStarting = 0L

    private fun directEnabled() = prefs.getBoolean("wifi_direct", true)
    private fun directName() = DirectLinkKeys.networkName(rt.pairing.gatewayId)
    private fun directOurs() = direct.groupName == directName()
    /** Our group is up or coming up: the hotspot automation must not take the Wi-Fi away. */
    private fun directActive() = directOurs() || System.currentTimeMillis() - directStarting < 20_000

    /** Every 20 s (and from housekeeping): reads the group state, then decides on the worker. */
    fun directTick(): Any = if (BuildConfig.PLAY) Unit else main.post { direct.refresh { rt.worker { runCatching { directDecide() }.onFailure { AppLog.w("direct link: ${it.message}") } } } }

    private fun directLoop() {
        main.postDelayed({ directTick(); directLoop() }, 20_000)
    }

    /**
     * Brings the Wi-Fi Direct group up when no main phone has reached us for 30 s, keeps it while
     * one uses it, and takes it down when they reach us another way. While nobody comes it runs
     * in windows (2 min, then a growing pause) so an absent phone doesn't cost battery all day.
     * The hotspot and Wi-Fi Direct can't run together here: the hotspot is only paused for a try
     * when nobody is on it and SimBridge runs it (Places), and comes back if nobody joins.
     */
    private fun directDecide() {
        val now = System.currentTimeMillis()
        val ours = directOurs()
        // Phones on the slow Bluetooth link are offered this faster one too.
        val here = rt.sipAgent?.phonesByName.orEmpty().filterNot { LinkMux.isMuxHost(it.second) }
        val phones = here.map { it.second }
        val viaDirect = phones.any { DirectLinkKeys.isDirectAddress(it) }
        if (viaDirect || (ours && direct.clients > 0)) directUsedAt = now
        val pw = rt.settings.registrarPassword
        if (!directEnabled() || pw.isEmpty() || !direct.supported) {
            if (ours) direct.stop("turned off")
            if (directFromHotspot) { directFromHotspot = false; startHotspot() }
            directSince = 0; return
        }
        // Phones that registered in the last 3 days count as expected: one missing is enough
        // to offer the link (a tablet on the LAN must not hide a main phone that is elsewhere).
        val names = here.map { it.first }
        val known = runCatching { JSONObject(prefs.getString("known_phones", "{}")!!) }.getOrDefault(JSONObject())
        names.forEach { known.put(it, now) }
        known.keys().asSequence().toList().forEach { if (now - known.optLong(it) > 3 * 86_400_000L) known.remove(it) }
        if (names.isNotEmpty()) prefs.edit().putString("known_phones", known.toString()).apply()
        val missing = known.keys().asSequence().any { it !in names }
        if (viaDirect) { directTries = 0; directAloneSince = 0; directNextTry = 0; directBackoff = 3 * 60_000L; directFromHotspot = false; directSince = 0; return }
        if ((phones.isNotEmpty() && !missing) || rt.health.value.session != null) {
            directAloneSince = 0; directNextTry = 0; directBackoff = 3 * 60_000L
            // Reached another way: no need for the group after a minute.
            if (ours && now - directUsedAt > 60_000) { direct.stop("main phone reachable another way"); directSince = 0 }
            return
        }
        if (directAloneSince == 0L) directAloneSince = now
        if (now - directAloneSince < 30_000) return
        if (ours) {
            if (directSince == 0L) directSince = now
            if (now - directSince < 120_000 || direct.clients > 0) return
            // Nobody came: pause, and give the hotspot back if we took it.
            direct.stop("no main phone joined")
            directSince = 0
            directNextTry = now + directBackoff
            directBackoff = minOf(directBackoff * 2, 30 * 60_000L)
            if (directFromHotspot) { directFromHotspot = false; AppLog.i("direct link: hotspot back on"); startHotspot() }
            else hotspotIfNoWifi("no main phone over Wi-Fi Direct")
            return
        }
        if (directFromHotspot && now - directSince > 60_000) {
            // The group never came up: give the hotspot back.
            directFromHotspot = false; directSince = 0
            directNextTry = now + directBackoff; directBackoff = minOf(directBackoff * 2, 30 * 60_000L)
            AppLog.i("direct link: did not start (${direct.lastError}), hotspot back on"); startHotspot()
            return
        }
        if (now < directNextTry || directActive() || wifiSwitch.busy) return
        if (hotspotOn()) {
            if (!autoHotspot() || hotspotClients().length() > 0) return
            AppLog.i("direct link: nobody on the hotspot: pausing it to try Wi-Fi Direct")
            directFromHotspot = true
            privilegedRaw("hotspot", "off")
            Thread.sleep(2000)
        }
        if (!direct.permitted()) privilegedRaw("grant-extras", "")
        if (!app.getSystemService(WifiManager::class.java).isWifiEnabled) { privilegedRaw("wifi-enable", ""); Thread.sleep(3000) }
        directStarting = now
        directSince = now
        directNextTry = now + 40_000   // a failed start is retried, not every tick
        direct.start(directName(), DirectLinkKeys.passphrase(pw, rt.pairing.gatewayId), directMhz())
    }

    // ------------------------------------------------------------ Bluetooth link

    private val bt by lazy { BtHost(app) { setOf(rt.pairing.tlsPort, SpeedServer.PORT) } }

    /** Offers the Bluetooth link while it is turned on, and keeps Bluetooth itself on for it. */
    fun btLink() {
        if (BuildConfig.PLAY) return
        if (!prefs.getBoolean("bt_backup", false)) { bt.stop(); return }
        if (rt.shizuku.service != null) {
            // Before 2.14 this used Android's Bluetooth tethering, which had to be connected by hand.
            if (!prefs.getBoolean("bt_tether_dropped", false)) {
                privilegedRaw("bt-tether", "off"); prefs.edit().putBoolean("bt_tether_dropped", true).apply()
            }
            if (!bt.enabled) privilegedRaw("bt-on", "")
            privilegedRaw("grant-bluetooth", "")
        }
        bt.start(); bt.poke()
    }

    private fun loop() {
        main.postDelayed({ rt.worker { runCatching { housekeeping() }.onFailure { AppLog.w("housekeeping: ${it.message}") }; loop() } }, 60_000)
    }

    /** Called once when the gateway starts. */
    fun start() {
        loop()
        if (!BuildConfig.PLAY) { applyProxy(); directLoop() }
        GatewayWake.schedule(app)
        if (!BuildConfig.PLAY) { prompts.prepare(greeting); prompts.prepare(screenPrompt) }
        scheduleReport()
        if (prefs.getBoolean("crashed", false)) {
            prefs.edit().putBoolean("crashed", false).apply()
            rt.alerts.post(GatewayAlertKind.RESTART, "♻️ SimBridge on the SIM phone stopped unexpectedly and restarted itself.")
        }
        if (BuildConfig.PLAY) return
        watchWifiLoss()
        // After a restart away from every saved place: make sure the main phone can reach us.
        main.postDelayed({ rt.worker { hotspotIfNoWifi("started without Wi-Fi") } }, 45_000)
    }

    /** "Hotspot only when needed" is on, or the Places switch with at least one place saved. */
    private fun autoHotspot(): Boolean = prefs.getBoolean("smart_hotspot", false) || runCatching {
        val p = JSONObject(prefs.getString("places", "{}")!!)
        p.optBoolean("auto", true) && (p.optJSONArray("list")?.length() ?: 0) > 0
    }.getOrDefault(false)

    private fun hotspotIfNoWifi(why: String) {
        if (!autoHotspot() || hotspotOffByHand || wifiSwitch.busy || hotspotOn() || directActive()) return
        val ssid = privilegedRaw("wifi-ssid", "")
        if (ssid.startsWith("error") || ssid.isNotEmpty()) return
        prefs.edit().remove("at_place").apply()
        AppLog.i("control: $why, hotspot on")
        startHotspot()
    }

    private fun watchWifiLoss() {
        if (wifiWatch != null) return
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
        val req = android.net.NetworkRequest.Builder().addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI).build()
        wifiWatch = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onLost(network: android.net.Network) {
                if (!autoHotspot()) return
                hotspotOffByHand = false
                // Brief drops happen; only act if Wi-Fi stays gone. Awake, or the wait takes minutes.
                Thread({ awake { Thread.sleep(12_000); rt.worker { hotspotIfNoWifi("Wi-Fi lost") }; Thread.sleep(3_000) } }, "wifi-lost").start()
            }
        }
        runCatching { cm.registerNetworkCallback(req, wifiWatch!!) }
    }

    // ------------------------------------------------------------ data usage detail

    /** Mobile bytes per day for the last 30 days and the top apps over the same period. */
    private fun dataDetail(): JSONObject {
        val o = JSONObject().put("op", "data-detail")
        runCatching {
            val nsm = app.getSystemService(android.app.usage.NetworkStatsManager::class.java)
            val cal = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                add(java.util.Calendar.DAY_OF_MONTH, -29)
            }
            val start = cal.timeInMillis
            val days = JSONArray()
            repeat(30) {
                val from = cal.timeInMillis
                cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
                val b = nsm.querySummaryForDevice(MOBILE_NETWORK, null, from, minOf(cal.timeInMillis, System.currentTimeMillis()))
                days.put(JSONObject().put("day", from).put("bytes", b.rxBytes + b.txBytes))
            }
            o.put("days", days)
            val perUid = HashMap<Int, Long>()
            nsm.querySummary(MOBILE_NETWORK, null, start, System.currentTimeMillis()).use { st ->
                val b = android.app.usage.NetworkStats.Bucket()
                while (st.hasNextBucket()) { st.getNextBucket(b); perUid.merge(b.uid, b.rxBytes + b.txBytes, Long::plus) }
            }
            val pm = app.packageManager
            o.put("apps", JSONArray().apply {
                perUid.entries.sortedByDescending { it.value }.take(10).forEach { (uid, bytes) ->
                    val name = when (uid) {
                        android.app.usage.NetworkStats.Bucket.UID_TETHERING -> "Hotspot"
                        android.app.usage.NetworkStats.Bucket.UID_REMOVED -> "Removed apps"
                        android.os.Process.SYSTEM_UID -> "System"
                        else -> pm.getPackagesForUid(uid)?.firstOrNull()?.let { p ->
                            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
                        } ?: "uid $uid"
                    }
                    put(JSONObject().put("name", name).put("bytes", bytes))
                }
            })
        }.onFailure { AppLog.w("control: data detail failed: ${it.message}") }
        return o
    }
}

/** Active SIM cards: 1-based slot numbers, as the user sees them. */
object Sims {
    data class Sim(val slot: Int, val subId: Int, val name: String, val carrier: String, val esim: Boolean = false)

    @SuppressLint("MissingPermission")
    fun list(ctx: Context): List<Sim> {
        if (ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val sm = ctx.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
        return runCatching { sm.activeSubscriptionInfoList.orEmpty() }.getOrDefault(emptyList()).map {
            Sim(it.simSlotIndex + 1, it.subscriptionId, it.displayName?.toString().orEmpty(), it.carrierName?.toString().orEmpty(), it.isEmbedded)
        }.sortedBy { it.slot }
    }

    fun subIdForSlot(ctx: Context, slot: Int): Int? = list(ctx).firstOrNull { it.slot == slot }?.subId
    fun slotForSubId(ctx: Context, subId: Int): Int? = list(ctx).firstOrNull { it.subId == subId }?.slot
    fun dual(ctx: Context) = list(ctx).size > 1
}

/** Loud ring on the SIM phone so it can be found; stops by itself after a minute. */
object FindPhone {
    private var player: MediaPlayer? = null
    private var savedVolume = -1
    private val main = Handler(Looper.getMainLooper())

    fun start(ctx: Context) = main.post {
        if (player != null) return@post
        val am = ctx.getSystemService(AudioManager::class.java)
        savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
        runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) }
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
                setDataSource(ctx, uri); isLooping = true; prepare(); start()
            }
        }.onFailure { AppLog.w("find: no sound", it) }.getOrNull()
        runCatching {
            val effect = VibrationEffect.createWaveform(longArrayOf(0, 800, 400), 0)
            val vibrator = vibrator(ctx)
            if (android.os.Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM))
            else @Suppress("DEPRECATION") vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
        main.postDelayed({ stop(ctx) }, 60_000)
        this.ctx = ctx.applicationContext
    }

    private var ctx: Context? = null

    @Suppress("DEPRECATION")
    private fun vibrator(c: Context): android.os.Vibrator =
        if (android.os.Build.VERSION.SDK_INT >= 31) c.getSystemService(VibratorManager::class.java).defaultVibrator
        else c.getSystemService(android.os.Vibrator::class.java)

    fun stop(c: Context? = ctx) = main.post {
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        c?.let {
            runCatching { vibrator(it).cancel() }
            if (savedVolume >= 0) runCatching { it.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0) }
        }
        savedVolume = -1
    }
}

/** Mobile data in NetworkStatsManager queries. Deprecated, but its replacement (NetworkTemplate) is a system API. */
@Suppress("DEPRECATION")
private const val MOBILE_NETWORK = android.net.ConnectivityManager.TYPE_MOBILE
