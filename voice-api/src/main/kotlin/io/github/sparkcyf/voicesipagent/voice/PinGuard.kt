package io.github.sparkcyf.voicesipagent.voice

/** What a typed PIN does on a lock screen: used by both apps, so they behave the same. */
object PinGuard {
    enum class Entry { OK, WRONG, WAIT, WIPE }

    /**
     * [fails] wrong PINs in a row, and the wait they caused: [ms] long, over at [until], counted from
     * the phone's start (changing the date must not skip it), in phone start number [boot].
     */
    data class State(val fails: Int = 0, val ms: Long = 0, val until: Long = 0, val boot: Int = 0)

    /** The state now, and the milliseconds left to wait. After a restart the whole wait starts again. */
    fun left(s: State, now: Long, boot: Int): Pair<State, Long> {
        if (s.ms <= 0) return s to 0L
        val c = if (s.boot != boot) s.copy(until = now + s.ms, boot = boot) else s
        val left = c.until - now
        return if (left > 0) c to left else c.copy(ms = 0, until = 0, boot = 0) to 0L
    }

    /**
     * Checks [pin] against the hashes [lock] and [wipe]. The wipe PIN also works during a wait; nothing
     * else does, and a try then isn't counted. From the fifth wrong PIN on: 30 s, 1 min, 2 min, up to
     * an hour. [eraseAfter]: that many wrong PINs erase too (0 = never). Slow on purpose (PBKDF2).
     */
    fun check(pin: String, lock: String, wipe: String, s: State, now: Long, boot: Int, eraseAfter: Int = 0): Pair<Entry, State> {
        val right = PinHash.matches(pin, lock)
        // If both PINs are ever the same, unlocking wins: erasing by surprise would be worse.
        if (!right && PinHash.matches(pin, wipe)) return Entry.WIPE to s
        val (c, left) = left(s, now, boot)
        if (left > 0) return Entry.WAIT to c
        if (right) return Entry.OK to State()
        val n = c.fails + 1
        if (eraseAfter in 1..n) return Entry.WIPE to c.copy(fails = n)
        if (n < 5) return Entry.WRONG to State(n)
        val ms = minOf(30_000L shl minOf(n - 5, 7), 3_600_000L)
        return Entry.WRONG to State(n, ms, now + ms, boot)
    }
}