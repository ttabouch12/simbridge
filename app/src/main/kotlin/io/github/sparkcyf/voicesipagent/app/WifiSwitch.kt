package io.github.sparkcyf.voicesipagent.app

/** What [WifiSwitch] needs from the phone. An interface so the switching logic is tested without a radio. */
interface Radio {
    fun hotspotOn(): Boolean
    /** Asks for the hotspot on or off; the answer starts with "error" when refused. */
    fun hotspot(on: Boolean): String
    /** Name of the Wi-Fi this phone is on, "" when on none. */
    fun ssid(): String
    /** This phone has an address on that Wi-Fi, so others can reach it. */
    fun hasAddress(): Boolean
    /** Starts joining; [wpa3] for networks that refuse WPA2. */
    fun connect(ssid: String, password: String, wpa3: Boolean): String
    fun wifi(on: Boolean)
    fun pause(ms: Long)
}

/**
 * Moves this phone between a saved Wi-Fi and its own hotspot. Every automatic switch goes through
 * here, one at a time, and each step is checked: a switch either ends on the new network or puts
 * the hotspot back, so the main phone always has a way to reach this one.
 */
class WifiSwitch(private val radio: Radio, private val log: (String) -> Unit) {
    @Volatile var busy = false
        private set
    private val failures = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val retryAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** A place that just failed is left alone for a while (2, 10, then 30 minutes). */
    fun mayTry(ssid: String, now: Long): Boolean = now >= (retryAt[ssid] ?: 0)

    /** The places were edited (a corrected password, say): try them again at once. */
    fun forget() { failures.clear(); retryAt.clear() }

    /** Joins [ssid] and turns the hotspot off. False: could not join; the hotspot is as before. */
    fun join(ssid: String, password: String, now: Long): Boolean = exclusive(false) {
        if (joined(ssid)) { dropHotspot(); return@exclusive true }
        val hadHotspot = radio.hotspotOn()
        log("Wi-Fi switch: joining a saved place")
        radio.connect(ssid, password, false)
        var ok = waitJoined(ssid, 12)
        if (!ok && radio.hotspotOn()) {
            // Many phones can't be on a Wi-Fi while they run a hotspot.
            log("Wi-Fi switch: not joined next to the hotspot, trying without it")
            radio.hotspot(false); radio.pause(1500)
            radio.connect(ssid, password, false)
            ok = waitJoined(ssid, 20)
        }
        if (!ok && password.isNotEmpty()) { radio.connect(ssid, password, true); ok = waitJoined(ssid, 12) }
        if (ok) {
            failures.remove(ssid); retryAt.remove(ssid)
            dropHotspot()
            log("Wi-Fi switch: joined")
        } else {
            val n = (failures[ssid] ?: 0) + 1
            failures[ssid] = n
            retryAt[ssid] = now + longArrayOf(2, 10, 30)[minOf(n, 3) - 1] * 60_000
            log("Wi-Fi switch: could not join (try $n)" + if (hadHotspot) ", hotspot back on" else "")
            if (hadHotspot && !radio.hotspotOn()) startHotspot()
        }
        ok
    }

    /** Turns the hotspot on and makes sure it runs: up to three tries. Returns the last answer. */
    fun hotspotOn(): String = exclusive("error: Wi-Fi is switching") { startHotspot() }

    private fun startHotspot(): String {
        var r = ""
        for (i in 1..3) {
            if (radio.hotspotOn()) return "hotspot on"
            r = radio.hotspot(true)
            repeat(5) { if (radio.hotspotOn()) return "hotspot on"; radio.pause(1000) }
            log("hotspot: did not start (try $i): $r")
            // Refused by the chip while Wi-Fi is on but unused: free the radio.
            if (radio.ssid().isEmpty()) { radio.wifi(false); wifiOff = true } else return r
            radio.pause(1500L * i)
        }
        return if (r.startsWith("error")) r else "error: the hotspot did not start"
    }

    /** Hotspot off, and Wi-Fi back on when it was turned off to make room for it. */
    fun hotspotOff(): String {
        val r = radio.hotspot(false)
        if (wifiOff) { wifiOff = false; radio.pause(1000); radio.wifi(true) }
        return r
    }

    @Volatile private var wifiOff = false

    private fun dropHotspot() { if (radio.hotspotOn()) radio.hotspot(false) }
    private fun joined(ssid: String) = radio.ssid() == ssid && radio.hasAddress()
    private fun waitJoined(ssid: String, seconds: Int): Boolean {
        repeat(seconds) { if (joined(ssid)) return true; radio.pause(1000) }
        return joined(ssid)
    }

    private inline fun <T> exclusive(whenBusy: T, block: () -> T): T {
        synchronized(this) { if (busy) return whenBusy; busy = true }
        try { return block() } finally { busy = false }
    }
}
