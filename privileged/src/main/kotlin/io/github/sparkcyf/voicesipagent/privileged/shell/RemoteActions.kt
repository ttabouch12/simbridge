package io.github.sparkcyf.voicesipagent.privileged.shell

import android.content.Context
import android.util.Log
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Shell-level switches the main phone may flip remotely. Only these fixed actions exist; the
 * argument is checked, never passed to a shell unvalidated.
 */
internal object RemoteActions {
    private const val TAG = "VsaRemote"
    private val PKG = Regex("[A-Za-z0-9_.]+")
    private val APN_SAFE = Regex("[A-Za-z0-9_.,@\\- ]{0,64}")
    private val AP_IFACES = listOf("ap0", "swlan0", "wlan1", "softap0", "wlan2")

    // Bit = 1 << (TelephonyManager.NETWORK_TYPE_x - 1)
    private fun bits(vararg t: Int) = t.fold(0L) { m, x -> m or (1L shl (x - 1)) }
    private val G2 = bits(1, 2, 4, 7, 11, 16)                       // GPRS EDGE CDMA 1xRTT IDEN GSM
    private val G3 = bits(3, 5, 6, 8, 9, 10, 12, 14, 15, 17)        // UMTS EVDO HSPA(+) EHRPD TD-SCDMA
    private val G4 = bits(13, 18, 19)                               // LTE IWLAN LTE-CA
    private val NR = bits(20)
    private val NET_MASKS = linkedMapOf("5g" to (G2 or G3 or G4 or NR), "4g" to (G2 or G3 or G4), "3g" to (G2 or G3), "2g" to G2)

    /**
     * The highest generation allowed ("5g" to "2g"), with "-no2g" at the end when 2G isn't; "?" when unknown.
     * Phones print the types as a bit mask or by name (GPRS|EDGE|UMTS|...|LTE).
     */
    internal fun networkMode(out: String): String {
        val mask = Regex("[01]{8,}").find(out)?.value?.toLongOrNull(2)
        val names = out.trim().uppercase().split('|').map { it.trim() }
        fun any(bits: Long, vararg n: String) = if (mask != null) mask and bits != 0L else n.any { it in names }
        val g2 = any(G2, "GSM", "GPRS", "EDGE")
        val mode = when {
            any(NR, "NR") -> "5g"
            any(bits(13, 19), "LTE", "LTE_CA") -> "4g"
            any(G3, "UMTS", "HSDPA", "HSUPA", "HSPA", "HSPA+", "TD_SCDMA") -> "3g"
            g2 -> "2g"
            else -> return "?"
        }
        return if (g2) mode else "$mode-no2g"
    }

    fun run(ctx: Context, self: String, action: String, arg: String): String = when (action) {
        // Silent self-update: install a downloaded APK of this same app. Only from the app's own
        // external files folder; Android still refuses an APK not signed with the installed key.
        // Runs in the foreground so a failure comes back as text: the detached version lost the
        // reason and left the SIM phone on "installing" for ever. On success Android replaces the
        // app (and stops this service) after pm has committed, so nothing is lost by waiting.
        "self-update" -> {
            val f = java.io.File(arg)
            when {
                !f.canonicalPath.contains("/Android/data/$self/") || !f.name.endsWith(".apk") -> "error: bad update file"
                !f.isFile || !f.canRead() -> "error: the shell can't read ${f.canonicalPath}"
                else -> {
                    val r = ShellEnv.run("pm", "install", "-r", f.canonicalPath, timeoutSec = 180)
                    val out = r.out.trim().lines().lastOrNull { it.isNotBlank() }.orEmpty()
                    if (r.exit == 0 && out.startsWith("Success")) "ok" else "error: pm install: ${out.ifEmpty { "exit ${r.exit}" }.take(300)}"
                }
            }
        }
        "mobile-data" -> {
            val on = arg == "on"
            val r = ShellEnv.run("svc", "data", if (on) "enable" else "disable")
            if (r.exit == 0) "mobile data ${if (on) "on" else "off"}" else "error: ${r.out.trim()}"
        }
        "hotspot" -> {
            var r = hotspot(ctx, arg == "on")
            // Most phones can't host a hotspot while joined to Wi-Fi: leave Wi-Fi and try once more.
            if (arg == "on" && r.contains("on Wi-Fi")) {
                ShellEnv.run("svc", "wifi", "disable")
                Thread.sleep(1500)
                r = hotspot(ctx, true).let { if (it.startsWith("error")) it else "on (Wi-Fi turned off for it)" }
            }
            r
        }
        // The Bluetooth link needs Bluetooth on, also after the power saver turned it off.
        "bt-on" -> ShellEnv.run("svc", "bluetooth", "enable").let { if (it.exit == 0) "ok" else "error: ${it.out.trim()}" }
        "grant-bluetooth" -> { ShellEnv.run("pm", "grant", self, "android.permission.BLUETOOTH_CONNECT"); "granted" }
        // Bluetooth tethering, used by versions before 2.14: now only turned off.
        "bt-tether" -> {
            val on = arg == "on"
            if (on) { ShellEnv.run("svc", "bluetooth", "enable"); Thread.sleep(1500) }
            tether(ctx, on, TETHERING_BLUETOOTH, "bluetooth tethering")
        }
        // One settings value: "<global|secure|system> <key>" (read only, keys checked).
        "setting-get" -> {
            val (ns, key) = arg.split(' ', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            require(ns in setOf("global", "secure", "system") && Regex("[A-Za-z0-9_.]+").matches(key)) { "bad setting" }
            ShellEnv.run("settings", "get", ns, key).out.trim()
        }
        // Brings a settings page to the front on this phone (someone is next to it to tap).
        "open-page" -> {
            val r = when (arg) {
                "security" -> ShellEnv.run("am", "start", "-a", "android.settings.SECURITY_SETTINGS")
                "never-sleep" -> ShellEnv.run("am", "start", "-a", "com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY",
                    "-p", "com.samsung.android.lool", "--ei", "activity_type", "2").let { if (it.exit == 0) it else ShellEnv.run("am", "start", "-a", "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS") }
                "wifi-calling" -> ShellEnv.run("am", "start", "-a", "android.telephony.action.CONFIGURE_PHONE_ACCOUNT").let {
                    if (it.exit == 0) it else ShellEnv.run("am", "start", "-a", "android.settings.WIRELESS_SETTINGS") }
                else -> return "error: unknown page"
            }
            ShellEnv.run("input", "keyevent", "KEYCODE_WAKEUP")
            if (r.exit == 0) "opened on the SIM phone" else "error: ${r.out.trim().take(120)}"
        }
        // Wi-Fi radio on (not joining anything): Wi-Fi Direct needs it.
        "wifi-enable" -> if (ShellEnv.run("svc", "wifi", "enable").exit == 0) "ok" else "error: could not turn Wi-Fi on"
        // Hotspot radio: "band" = 2 (2.4 GHz), 5 (5 GHz) or 0 (both / let the phone pick); answer "band,channel".
        "softap-info" -> softApInfo(ctx)
        // Ad blocking: tunnel / upstream state, and hotspot devices with host names.
        "router-state" -> RouterTunnel.state()
        "router-clients" -> RouterTunnel.clients(ctx, shellTethering(ctx))
        "softap-band" -> setSoftApBand(ctx, arg.toInt())
        // Tethering hardware offload: on some chips it stalls the hotspot until a reboot.
        "tether-offload" -> {
            ShellEnv.run("settings", "put", "global", "tether_offload_disabled", if (arg == "off") "1" else "0")
            "ok"
        }
        "tether-offload-get" -> if (ShellEnv.run("settings", "get", "global", "tether_offload_disabled").out.trim() == "1") "off" else "on"
        "notif-access" -> {
            require(Regex("[a-z0-9._]+/[A-Za-z0-9._]+").matches(arg)) { "bad component" }
            val r = ShellEnv.run("cmd", "notification", "allow_listener", arg)
            if (r.exit == 0) "ok" else "error: ${r.out.trim()}"
        }
        // Samsung battery protection: "off", or the percent charging stops at (80..95).
        "charge-limit" -> {
            if (arg == "off") ShellEnv.run("settings", "put", "global", "protect_battery", "0")
            else {
                val pct = arg.toInt().coerceIn(80, 95)
                ShellEnv.run("settings", "put", "global", "battery_protection_threshold", pct.toString())
                ShellEnv.run("settings", "put", "global", "protect_battery", "1")
            }
            "ok"
        }
        "charge-limit-get" -> {
            val on = ShellEnv.run("settings", "get", "global", "protect_battery").out.trim()
            val pct = ShellEnv.run("settings", "get", "global", "battery_protection_threshold").out.trim()
            if (on == "0" || on == "null" || on.isEmpty()) "off" else pct.ifEmpty { "80" }
        }
        "screen-stream" -> ScreenStream.start(arg)
        "screen-stop" -> ScreenStream.stop()
        "ussd-dial" -> ussdDial(arg)
        "ussd-reply" -> ussdAnswer(arg)
        "ussd-cancel" -> { ussdButton("button2") || run { ShellEnv.run("input", "keyevent", "KEYCODE_BACK"); true }; "ok" }
        // Networks saved on this phone, one SSID per line.
        "wifi-saved" -> ShellEnv.run("cmd", "wifi", "list-networks").out.lineSequence().drop(1)
            .mapNotNull { l -> l.trim().split(Regex("\\s{2,}")).getOrNull(1)?.takeIf { it.isNotBlank() } }.distinct().joinToString("\n")
        // "ssid\npassword[\nwpa3]" (empty password: a network this phone has saved).
        "wifi-connect" -> {
            val parts = arg.split('\n', limit = 3)
            val ssid = parts[0]; val pw = parts.getOrElse(1) { "" }
            val security = if (parts.getOrNull(2) == "wpa3") "wpa3" else "wpa2"
            require(ssid.length in 1..32 && pw.length <= 63 && '\n' !in pw) { "bad network" }
            ShellEnv.run("svc", "wifi", "enable")
            // No password: the network is saved on this phone, which joins it once Wi-Fi is on.
            if (pw.isEmpty()) return "connecting"
            val r = ShellEnv.run("cmd", "wifi", "connect-network", ssid, security, pw)
            if (r.exit == 0) "connecting" else "error: ${r.out.trim()}"
        }
        "end-call" -> { ShellEnv.run("input", "keyevent", "KEYCODE_ENDCALL"); "call ended" }
        "wifi-disable" -> { ShellEnv.run("svc", "wifi", "disable"); "wifi off" }
        // Wi-Fi names in range, one per line. Works with Wi-Fi off when "scanning always available"
        // is on (Android's default), so the hotspot keeps running.
        "wifi-scan" -> {
            ShellEnv.run("cmd", "wifi", "start-scan")
            Thread.sleep(4000)
            ShellEnv.run("cmd", "wifi", "list-scan-results").out.lineSequence().drop(1)
                .mapNotNull { l -> l.trim().split(Regex("\\s+"), limit = 5).getOrNull(4)?.substringBeforeLast(" [")?.trim()?.takeIf { it.isNotBlank() } }
                .distinct().joinToString("\n")
        }
        "wifi-ssid" -> Regex("connected to \"([^\"]*)\"").find(ShellEnv.run("cmd", "wifi", "status").out)?.groupValues?.get(1).orEmpty()
        // Make [arg] (this app, or the previous holder when restoring) the default SMS app.
        "sms-role" -> {
            require(PKG.matches(arg)) { "bad package" }
            val r = ShellEnv.run("cmd", "role", "add-role-holder", "--user", "0", "android.app.role.SMS", arg, "0")
            if (r.exit == 0) "sms app: $arg" else "error: ${r.out.trim()}"
        }
        "role-holder" -> ShellEnv.run("cmd", "role", "get-role-holders", "--user", "0", "android.app.role.SMS").out.trim()
        // Devices on the hotspot: the neighbour table of the soft-AP interfaces.
        "hotspot-clients" -> {
            val seen = ShellEnv.run("ip", "neigh", "show").out.lineSequence()
                .filter { l -> AP_IFACES.any { " dev $it " in l } && ("REACHABLE" in l || "STALE" in l || "DELAY" in l || "PROBE" in l) }.toList()
            // A device that left stays listed as STALE for good. Knock: it is gone from the list by the
            // next look unless it answers (a sleeping phone still does, its Wi-Fi chip answers).
            seen.filter { "STALE" in it }.take(8).forEach { l ->
                val ip = l.substringBefore(' ')
                if (':' in ip) ShellEnv.run("ping6", "-c", "1", "-W", "1", ip + "%" + l.substringAfter(" dev ").substringBefore(' '))
                else ShellEnv.run("ping", "-c", "1", "-W", "1", ip)
            }
            // One line per device, by its IPv4 address when it has one.
            seen.sortedBy { ':' in it.substringBefore(' ') }.distinctBy { it.substringAfter("lladdr ", it).substringBefore(' ') }.joinToString("\n")
        }
        // arg "slot:mode" or "slot:mode:no2g", slot 0-based, mode 5g / 4g / 3g / 2g = highest generation allowed.
        "network-mode" -> {
            val a = arg.split(':')
            val slot = a[0].toInt(); val mode = a.getOrElse(1) { "" }
            var mask = NET_MASKS[mode] ?: error("bad mode")
            if (a.getOrNull(2) == "no2g" && mode != "2g") mask = mask and G2.inv()
            val r = ShellEnv.run("cmd", "phone", "set-allowed-network-types-for-users", "-s", slot.toString(),
                java.lang.Long.toBinaryString(mask))
            if (r.exit == 0) "network: $mode" else "error: ${r.out.trim()}"
        }
        "network-mode-get" -> {
            networkMode(ShellEnv.run("cmd", "phone", "get-allowed-network-types-for-users", "-s", arg.toInt().toString()).out)
        }
        "apn-list" -> ShellEnv.run("content", "query", "--uri", "content://telephony/carriers/current",
            "--projection", "_id:name:apn:type:numeric:current").out.trim()
        "apn-preferred" -> ShellEnv.run("content", "query", "--uri", "content://telephony/carriers/preferapn",
            "--projection", "_id:name:apn").out.trim()
        "apn-select" -> {
            val id = arg.toLong()
            val r = ShellEnv.run("content", "insert", "--uri", "content://telephony/carriers/preferapn", "--bind", "apn_id:l:$id")
            if (r.exit == 0) "apn: $id" else "error: ${r.out.trim()}"
        }
        // arg "name|apn|mcc|mnc|type|user|password"
        "apn-add" -> {
            val f = arg.split('|')
            require(f.size >= 4 && f.all { v -> APN_SAFE.matches(v) }) { "bad APN fields" }
            val binds = mutableListOf("name:s:${f[0]}", "apn:s:${f[1]}", "mcc:s:${f[2]}", "mnc:s:${f[3]}",
                "numeric:s:${f[2]}${f[3]}", "type:s:${f.getOrElse(4) { "default,supl,mms" }.ifBlank { "default,supl,mms" }}")
            f.getOrNull(5)?.takeIf { it.isNotBlank() }?.let { binds += "user:s:$it" }
            f.getOrNull(6)?.takeIf { it.isNotBlank() }?.let { binds += "password:s:$it" }
            val r = ShellEnv.run("content", "insert", "--uri", "content://telephony/carriers", *binds.flatMap { listOf("--bind", it) }.toTypedArray())
            if (r.exit == 0) "apn added" else "error: ${r.out.trim()}"
        }
        // Location for "find my SIM phone": on for the fix, then back as it was.
        "location" -> {
            val r = ShellEnv.run("cmd", "location", "set-location-enabled", if (arg == "on") "true" else "false")
            if (r.exit == 0) "location $arg" else "error: ${r.out.trim()}"
        }
        "location-state" -> ShellEnv.run("cmd", "location", "is-location-enabled").out.trim()
        // Lets the gateway read data usage and its own location (once, idempotent).
        "grant-extras" -> {
            ShellEnv.run("appops", "set", self, "GET_USAGE_STATS", "allow")
            for (p in listOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION",
                "android.permission.ACCESS_BACKGROUND_LOCATION", "android.permission.NEARBY_WIFI_DEVICES", "android.permission.BLUETOOTH_CONNECT")) ShellEnv.run("pm", "grant", self, p)
            "granted"
        }
        else -> "error: unknown action"
    }

    /**
     * Wi-Fi hotspot through TetheringManager (a system API the shell user may call). Experimental:
     * some vendors block it. Uses the hotspot settings already saved on the phone.
     */
    private fun hotspot(ctx: Context, on: Boolean): String = tether(ctx, on, TETHERING_WIFI, "hotspot")

    private const val TETHERING_WIFI = 0
    private const val TETHERING_BLUETOOTH = 2

    private fun tether(ctx: Context, on: Boolean, type: Int, what: String): String {
        val tm = runCatching { shellTethering(ctx) }.onFailure { Log.w(TAG, "own TetheringManager failed", it) }.getOrNull()
            ?: ctx.getSystemService("tethering") ?: return "error: no tethering service"
        val cls = tm.javaClass
        if (!on) {
            cls.getMethod("stopTethering", Int::class.javaPrimitiveType).invoke(tm, type)
            return "$what off"
        }
        val builder = Class.forName("android.net.TetheringManager\$TetheringRequest\$Builder")
            .getConstructor(Int::class.javaPrimitiveType).newInstance(type)
        // Skip the carrier "may you tether?" check: on many phones it fails or waits for a dialog
        // nobody sees, so the hotspot never starts. The shell user holds TETHER_PRIVILEGED.
        runCatching { builder.javaClass.getMethod("setExemptFromEntitlementCheck", Boolean::class.javaPrimitiveType).invoke(builder, true) }
        runCatching { builder.javaClass.getMethod("setShouldShowEntitlementUi", Boolean::class.javaPrimitiveType).invoke(builder, false) }
        val request = builder.javaClass.getMethod("build").invoke(builder)
        val cbType = Class.forName("android.net.TetheringManager\$StartTetheringCallback")
        val result = AtomicReference("error: no answer")
        val done = CountDownLatch(1)
        val cb = Proxy.newProxyInstance(cbType.classLoader, arrayOf(cbType)) { _, m, args ->
            when (m.name) {
                "onTetheringStarted" -> { result.set("$what on"); done.countDown() }
                "onTetheringFailed" -> {
                    val code = args?.firstOrNull()
                    // 5 = the Wi-Fi chip refused; most phones cannot host a hotspot while joined to Wi-Fi.
                    val wifi = Regex("connected to \"([^\"]*)\"").find(ShellEnv.run("cmd", "wifi", "status").out)?.groupValues?.get(1)
                    result.set(if (type == TETHERING_WIFI && code == 5 && !wifi.isNullOrEmpty()) "error: the SIM phone is on Wi-Fi ($wifi); turn its Wi-Fi off first"
                        else "error: tethering failed ($code)")
                    done.countDown()
                }
            }
            null
        }
        val exec = Executor { it.run() }
        cls.getMethod("startTethering", request.javaClass, Executor::class.java, cbType).invoke(tm, request, exec, cb)
        done.await(8, TimeUnit.SECONDS)
        Log.i(TAG, "$what: ${result.get()}")
        return result.get()
    }


    /**
     * USSD the way the dialer does it, for networks that reject the background USSD API ("-1"):
     * dial the code, read the answer from the phone's USSD dialog, close it. [arg] = "slot:code".
     */
    private fun ussdDial(arg: String): String {
        val (slot, code) = arg.split(':', limit = 2).let { it[0].toInt() to it[1] }
        require(Regex("[0-9*#+]{2,40}").matches(code)) { "bad code" }
        ShellEnv.run("input", "keyevent", "KEYCODE_WAKEUP")
        ShellEnv.run("am", "start", "-a", "android.intent.action.CALL", "-d", "tel:" + code.replace("#", "%23"),
            "--ei", "com.android.phone.extra.slot", slot.toString(), "--ei", "simSlot", slot.toString(), "--ei", "slot", slot.toString())
        return awaitUssd(null)
    }

    /** Types [arg] into the open USSD menu and presses Send. */
    private fun ussdAnswer(arg: String): String {
        require(Regex("[0-9*#+]{1,40}").matches(arg)) { "bad reply" }
        val xml = dump()
        val before = ussdText(xml)
        val field = nodes(xml).firstOrNull { attr(it, "class") == "android.widget.EditText" } ?: return "error: no USSD menu is open"
        center(field)?.let { (x, y) -> ShellEnv.run("input", "tap", "$x", "$y") }
        ShellEnv.run("input", "text", arg)
        if (!ussdButton("button1")) ShellEnv.run("input", "keyevent", "KEYCODE_ENTER")
        return awaitUssd(before)
    }

    /** Waits for a new, stable USSD dialog text (not [previous]); leaves menus open, closes final answers. */
    private fun awaitUssd(previous: String?): String {
        val deadline = System.currentTimeMillis() + 25_000
        var last = ""
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(1000)
            val xml = dump()
            val text = ussdText(xml)?.takeIf { it != previous } ?: continue
            if (text == last) {          // stable twice in a row: the network's answer, not "Running USSD…"
                val menu = nodes(xml).any { attr(it, "class") == "android.widget.EditText" }
                if (menu) return "session:$text"
                if (!ussdButton("button1")) ShellEnv.run("input", "keyevent", "KEYCODE_BACK")
                return text
            }
            last = text
        }
        return if (last.isNotEmpty()) last else "error: no answer from the network"
    }

    private fun dump() = ShellEnv.run("sh", "-c", "uiautomator dump /data/local/tmp/sb_ui.xml >/dev/null && cat /data/local/tmp/sb_ui.xml", timeoutSec = 8).out

    private val PHONE_PKG = Regex("package=\"(com\\.android\\.phone|com\\.samsung[^\"]*tele[^\"]*|com\\.android\\.mms[^\"]*)\"")
    private fun nodes(xml: String) = Regex("<node [^>]*>").findAll(xml).map { it.value }.filter { PHONE_PKG.containsMatchIn(it) }.toList()
    private fun attr(n: String, k: String) = Regex("$k=\"([^\"]*)\"").find(n)?.groupValues?.get(1).orEmpty()
    private fun center(n: String) = Regex("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]").find(attr(n, "bounds"))?.groupValues
        ?.let { g -> (g[1].toInt() + g[3].toInt()) / 2 to (g[2].toInt() + g[4].toInt()) / 2 }

    /** Taps the USSD dialog's button1 (Send/OK) or button2 (Cancel). */
    private fun ussdButton(id: String): Boolean {
        val n = nodes(dump()).firstOrNull { attr(it, "resource-id").endsWith("id/$id") } ?: return false
        val (x, y) = center(n) ?: return false
        ShellEnv.run("input", "tap", "$x", "$y")
        return true
    }

    /** The message of a USSD dialog in a uiautomator dump, if one is showing. */
    internal fun ussdText(xml: String): String? {
        val nodes = nodes(xml)
        val msg = nodes.firstOrNull { attr(it, "resource-id").endsWith("id/message") }?.let { attr(it, "text") }
            ?: nodes.filter { attr(it, "class") != "android.widget.EditText" }.map { attr(it, "text") }.filter { it.length > 12 }.maxByOrNull { it.length }
        return msg?.takeIf { it.isNotBlank() }?.replace("&#10;", "\n")?.replace("&amp;", "&")?.replace("&lt;", "<")?.replace("&gt;", ">")?.replace("&quot;", "\"")?.replace("&apos;", "'")
    }

    /**
     * A TetheringManager that names "com.android.shell" as the caller. The system one reports this
     * helper's context package, which does not match the shell uid, so tethering answers error 14
     * (no permission) even though the shell holds TETHER_PRIVILEGED.
     */
    private fun shellTethering(ctx: Context): Any {
        val shellCtx = asShell(ctx)
        val getService = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
        val ctor = Class.forName("android.net.TetheringManager")
            .getDeclaredConstructor(Context::class.java, java.util.function.Supplier::class.java).apply { isAccessible = true }
        return ctor.newInstance(shellCtx, java.util.function.Supplier { getService.invoke(null, "tethering") as android.os.IBinder })
    }

    /** [ctx], naming the package that really belongs to this process. */
    private fun asShell(ctx: Context) = object : android.content.ContextWrapper(ctx) {
        override fun getOpPackageName() = "com.android.shell"
        override fun getPackageName() = "com.android.shell"
        override fun getAttributionTag(): String? = null
        override fun getApplicationContext(): Context = this
    }

    /**
     * WifiManager names its context's package as the caller. That is "android" here, which isn't ours, so
     * changing the hotspot settings failed: "Package android does not belong to 2000" (#35).
     */
    private fun wifi(ctx: Context) = ctx.getSystemService(android.net.wifi.WifiManager::class.java).also { w ->
        if (android.os.Process.myUid() == android.os.Process.SHELL_UID) runCatching {
            android.net.wifi.WifiManager::class.java.getDeclaredField("mContext").apply { isAccessible = true }.set(w, asShell(ctx))
        }.onFailure { Log.w(TAG, "wifi caller name", it) }
    }

    private fun softApConfig(ctx: Context): Any = wifi(ctx).javaClass.getMethod("getSoftApConfiguration").invoke(wifi(ctx))!!

    /** SoftApConfiguration band bits: 1 = 2.4 GHz, 2 = 5 GHz, 4 = 6 GHz. */
    private fun softApInfo(ctx: Context): String = runCatching {
        val c = softApConfig(ctx)
        val band = c.javaClass.getMethod("getBand").invoke(c) as Int
        val ch = runCatching { c.javaClass.getMethod("getChannel").invoke(c) as Int }.getOrDefault(0)
        val label = when {
            band and 2 != 0 && band and 1 != 0 -> 0
            band and 2 != 0 -> 5
            else -> 2
        }
        "$label,$ch"
    }.getOrElse { "error: ${it.message}" }

    private fun setSoftApBand(ctx: Context, want: Int): String = runCatching {
        val c = softApConfig(ctx)
        val bits = when (want) { 5 -> 2; 2 -> 1; else -> 3 }
        val b = Class.forName("android.net.wifi.SoftApConfiguration\$Builder")
            .getConstructor(c.javaClass).newInstance(c)
        b.javaClass.getMethod("setBand", Int::class.javaPrimitiveType).invoke(b, bits)
        val cfg = b.javaClass.getMethod("build").invoke(b)
        val ok = wifi(ctx).javaClass.getMethod("setSoftApConfiguration", cfg.javaClass).invoke(wifi(ctx), cfg) as Boolean
        if (ok) "ok (applies when the hotspot next starts)" else "error: the phone refused the change"
    }.getOrElse { "error: ${(it.cause ?: it).message}" }
}
