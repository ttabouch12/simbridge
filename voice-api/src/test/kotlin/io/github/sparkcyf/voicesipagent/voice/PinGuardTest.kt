package io.github.sparkcyf.voicesipagent.voice

import io.github.sparkcyf.voicesipagent.voice.PinGuard.Entry
import io.github.sparkcyf.voicesipagent.voice.PinGuard.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinGuardTest {
    private val lock = PinHash.make("2580")
    private val wipe = PinHash.make("987654")
    private fun check(pin: String, s: State, now: Long = 0, boot: Int = 1, erase: Int = 0) = PinGuard.check(pin, lock, wipe, s, now, boot, erase)

    /** [n] wrong PINs, each typed as soon as it is allowed. */
    private fun wrong(n: Int, erase: Int = 0): Triple<Entry, State, Long> {
        var s = State(); var now = 0L; var e = Entry.OK
        repeat(n) { now += PinGuard.left(s, now, 1).second; check("0000", s, now, erase = erase).let { e = it.first; s = it.second } }
        return Triple(e, s, now)
    }

    @Test fun waitStartsAtTheFifthWrongPin() {
        assertEquals(0L, wrong(4).second.ms)
        assertEquals(30_000L, wrong(5).second.ms)
        assertEquals(60_000L, wrong(6).second.ms)
        assertEquals(3_600_000L, wrong(20).second.ms)
    }

    @Test fun onlyTheWipePinWorksDuringAWait() {
        val (_, s, now) = wrong(5)
        assertEquals(Entry.WAIT, check("2580", s, now + 1000).first)
        assertEquals(s.fails, check("0000", s, now + 1000).second.fails)
        assertEquals(Entry.WIPE, check("987654", s, now + 1000).first)
        assertEquals(Entry.OK to State(), check("2580", s, now + 30_000))
    }

    @Test fun aRestartStartsTheWaitAgain() {
        val (_, s, _) = wrong(5)
        assertEquals(30_000L, PinGuard.left(s, 5_000, 2).second)
        assertEquals(10_000L, PinGuard.left(PinGuard.left(s, 5_000, 2).first, 25_000, 2).second)
    }

    @Test fun erasesAfterTenWrongPinsOnlyWhenAsked() {
        assertEquals(Entry.WRONG, wrong(9, erase = 10).first)
        assertEquals(Entry.WIPE, wrong(10, erase = 10).first)
        assertEquals(Entry.WRONG, wrong(30).first)
    }

    @Test fun theSamePinForBothUnlocks() {
        assertEquals(Entry.OK, PinGuard.check("2580", lock, PinHash.make("2580"), State(), 0, 1).first)
    }

    @Test fun noPinSetNeverMatches() {
        assertTrue(PinGuard.check("", "", "", State(), 0, 1).first == Entry.WRONG)
    }
}