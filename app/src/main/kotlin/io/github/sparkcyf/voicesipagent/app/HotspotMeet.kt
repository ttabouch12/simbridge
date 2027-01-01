package io.github.sparkcyf.voicesipagent.app

/**
 * "Hotspot only when needed": this phone is on a Wi-Fi again, but the main phone stays on the hotspot and
 * so never looks for that Wi-Fi. Turns the hotspot off as a try. If no main phone comes back in time it
 * doesn't know this Wi-Fi: the hotspot goes on again, and stays on until this phone changes Wi-Fi.
 */
class HotspotMeet(private val settleMs: Long = 3 * 60_000L, private val backMs: Long = 150_000L) {
    enum class Do { NOTHING, OFF, ON }

    private var since = 0L
    private var offAt = 0L
    private var ssid = ""
    private var unknownThere = ""

    /** Waiting to see whether the main phone follows. */
    val trying: Boolean get() = offAt > 0L

    /**
     * [wifi] is the Wi-Fi this phone is on ("" = none), [onlyMain] whether main phones and nobody else use the
     * hotspot, [reached] whether a main phone is connected now (not over Bluetooth).
     */
    fun tick(now: Long, hotspot: Boolean, wifi: String, onlyMain: Boolean, reached: Boolean): Do {
        if (wifi != unknownThere) unknownThere = ""
        if (offAt > 0L) {
            // Without Wi-Fi the usual automation brings the hotspot back.
            if (hotspot || reached || wifi != ssid) { offAt = 0L; return Do.NOTHING }
            if (now - offAt < backMs) return Do.NOTHING
            offAt = 0L; unknownThere = ssid
            return Do.ON
        }
        if (!hotspot || !onlyMain || wifi.isEmpty() || wifi == unknownThere) { since = 0L; return Do.NOTHING }
        if (since == 0L || wifi != ssid) { since = now; ssid = wifi; return Do.NOTHING }
        if (now - since < settleMs) return Do.NOTHING
        since = 0L; offAt = now
        return Do.OFF
    }
}
