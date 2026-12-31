package io.github.sparkcyf.voicesipagent.app

import androidx.compose.ui.graphics.Color
import io.github.sparkcyf.voicesipagent.app.ui.harmonise
import io.github.sparkcyf.voicesipagent.app.ui.hueOf
import io.github.sparkcyf.voicesipagent.privileged.CallAccess
import io.github.sparkcyf.voicesipagent.privileged.ShizukuConnector.State
import io.github.sparkcyf.voicesipagent.voice.EndpointStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NeedsTest {
    private val good = HealthState(shizuku = State.CONNECTED, privileged = mapOf("x" to true), sip = EndpointStatus(true, "phone registered"),
        effectiveCallAccess = CallAccess.COMPANION, callAccessReady = true, audioReady = true, cellularReady = true)
    private val noPhone = good.copy(sip = EndpointStatus(false, "waiting"), cellularReady = false)

    @Test fun nothingToDoWhenAllWorks() = assertEquals(emptyList<Need>(), needs(Facts(good)))

    @Test fun shizukuStoppedIsFirstAndHidesWhatFollowsFromIt() {
        val off = good.copy(shizuku = State.SHIZUKU_NOT_RUNNING, privileged = null, callAccessReady = false, audioReady = false, cellularReady = false)
        assertEquals(listOf(Need.SHIZUKU_OFF), needs(Facts(off)))
        assertEquals(listOf(Need.SHIZUKU_MISSING), needs(Facts(off, shizukuInstalled = false)))
        assertEquals(listOf(Need.SHIZUKU_ASK), needs(Facts(off.copy(shizuku = State.PERMISSION_DENIED))))
        // GitHub edition: Shizuku gives the permissions. Play edition: the user does.
        assertEquals(listOf(Need.SHIZUKU_OFF), needs(Facts(off, phonePermissions = false)))
        assertEquals(listOf(Need.SHIZUKU_OFF, Need.PERMISSIONS), needs(Facts(off, play = true, phonePermissions = false)))
    }

    @Test fun noAlarmWhileStarting() {
        val f = Facts(good.copy(shizuku = State.SHIZUKU_NOT_RUNNING, privileged = null, sip = EndpointStatus(false, ""), cellularReady = false), young = true, waiting = true)
        assertEquals(emptyList<Need>(), needs(f))
        assertTrue(f.starting)
        assertFalse(Facts(good, young = true, waiting = true).starting)
    }

    @Test fun mainPhoneProblemsNameTheCause() {
        assertEquals(listOf(Need.MAIN_AWAY), needs(Facts(noPhone)))
        assertEquals(emptyList<Need>(), needs(Facts(noPhone, waiting = true)))
        assertEquals(listOf(Need.PAIR), needs(Facts(noPhone, paired = false, waiting = true)))
        assertEquals(listOf(Need.NETWORK), needs(Facts(noPhone, network = false)))
        assertEquals(listOf(Need.SERVER), needs(Facts(noPhone, serverMode = false, paired = false)))
        // Connected over Bluetooth: no Wi-Fi needed.
        assertEquals(emptyList<Need>(), needs(Facts(good, network = false)))
    }

    @Test fun simAndPermissions() {
        assertEquals(listOf(Need.NO_SIM), needs(Facts(good, sims = 0)))
        assertEquals(emptyList<Need>(), needs(Facts(good, sims = null)))
        assertEquals(listOf(Need.PERMISSIONS), needs(Facts(good.copy(callAccessReady = false, cellularReady = false), phonePermissions = false, allPermissions = false)))
        assertEquals(listOf(Need.MORE_PERMISSIONS), needs(Facts(good, play = true, allPermissions = false)))
    }

    @Test fun offOnlyMindsTheDialer() {
        val off = noPhone.copy(takeover = false, shizuku = State.STOPPED)
        assertEquals(emptyList<Need>(), needs(Facts(off, sims = 0)))
        assertEquals(listOf(Need.DIALER_STUCK), needs(Facts(off.copy(holdsDialer = true))))
        assertEquals(emptyList<Need>(), needs(Facts(off.copy(holdsDialer = true), keepDialer = true)))
        assertEquals(listOf(Need.DIALER_WAIT), needs(Facts(off.copy(holdsDialer = true, dialerChangePending = true))))
    }

    @Test fun somethingUnknownIsStillShown() {
        val odd = good.copy(cellularReady = false)
        assertEquals(listOf(Need.OTHER), needs(Facts(odd)))
        assertEquals(listOf(Need.CALLS), needs(Facts(odd.copy(callAccessReady = false))))
        assertEquals(listOf(Need.AUDIO), needs(Facts(odd.copy(audioReady = false))))
        assertEquals(listOf(Need.DIALER), needs(Facts(odd.copy(effectiveCallAccess = CallAccess.DIALER, callAccessReady = false))))
        assertEquals(listOf(Need.ECHO_TEST), needs(Facts(noPhone.copy(loopbackTest = true))))
    }

    @Test fun iconColoursTurnTowardsTheWallpaper() {
        assertEquals(230f, harmonise(215f, 268f), 0.1f)
        assertEquals(200f, harmonise(215f, 135f), 0.1f)
        assertEquals(350f, harmonise(5f, 300f), 0.1f)
        assertEquals(215f, harmonise(215f, null), 0.1f)
        assertEquals(120f, hueOf(Color(0f, 1f, 0f))!!, 0.1f)
        assertNull(hueOf(Color(0.5f, 0.5f, 0.5f)))
    }
}
