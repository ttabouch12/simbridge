package io.github.sparkcyf.voicesipagent.app

import org.junit.Assert.*
import org.junit.Test

class WifiSwitchTest {
    /** A phone whose Wi-Fi takes [joinAfter] seconds, and which may not manage Wi-Fi and hotspot together. */
    private class Fake(
        var ap: Boolean = true, val joinAfter: Int = 3, val both: Boolean = true, val inRange: Boolean = true,
        val wpa3Only: Boolean = false, var apFailures: Int = 0,
    ) : Radio {
        var clock = 0L; var wifiOn = true
        private var target: String? = null; private var since = 0L; private var security3 = false
        override fun hotspotOn() = ap
        override fun hotspot(on: Boolean): String {
            if (on && apFailures > 0) { apFailures--; return "error: tethering failed (5)" }
            ap = on; if (on && !both) target = null
            return "ok"
        }
        override fun ssid() = target?.takeIf {
            inRange && (both || !ap) && security3 == wpa3Only && clock - since >= joinAfter * 1000L }.orEmpty()
        override fun hasAddress() = ssid().isNotEmpty()
        override fun connect(ssid: String, password: String, wpa3: Boolean): String { target = ssid; since = clock; security3 = wpa3; return "connecting" }
        override fun wifi(on: Boolean) { wifiOn = on }
        override fun pause(ms: Long) { clock += ms }
    }

    private fun sw(f: Fake) = WifiSwitch(f) {}

    @Test fun joinsNextToTheHotspotThenTurnsItOff() { val f = Fake(); assertTrue(sw(f).join("Home", "pw", 0)); assertFalse(f.ap) }
    @Test fun slowNetworkIsNotGivenUpAfterTenSeconds() { val f = Fake(joinAfter = 11); assertTrue(sw(f).join("Home", "pw", 0)); assertFalse(f.ap) }
    @Test fun turnsTheHotspotOffWhenThePhoneCantDoBoth() { val f = Fake(both = false); assertTrue(sw(f).join("Home", "pw", 0)); assertEquals("Home", f.ssid()) }
    @Test fun fallsBackToWpa3() { val f = Fake(wpa3Only = true); assertTrue(sw(f).join("Home", "pw", 0)) }
    @Test fun failedJoinPutsTheHotspotBackAndWaits() {
        val f = Fake(inRange = false, apFailures = 1); val s = sw(f)
        assertFalse(s.join("Home", "pw", 0))
        assertTrue(f.ap)
        assertFalse(s.mayTry("Home", 60_000)); assertTrue(s.mayTry("Home", 120_000)); assertTrue(s.mayTry("Work", 0))
    }
    @Test fun hotspotIsRetried() { val f = Fake(ap = false, apFailures = 2); val s = sw(f); assertEquals("hotspot on", s.hotspotOn()); assertTrue(f.ap); assertFalse(f.wifiOn); s.hotspotOff(); assertTrue(f.wifiOn) }
    @Test fun hotspotReportsWhenItNeverStarts() { val f = Fake(ap = false, apFailures = 9); assertTrue(sw(f).hotspotOn().startsWith("error")) }
}
