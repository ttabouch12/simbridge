package io.github.sparkcyf.voicesipagent.app

/** Decides when a SIM without service is worth an alert: after [alertAfterMs], and not again within [quietMs]. */
class ServiceWatch(private val alertAfterMs: Long = 10 * 60_000, private val quietMs: Long = 6 * 3_600_000) {
    enum class Event { LOST, BACK }

    private class Sim(var lostSince: Long = -1, var alerted: Boolean = false, var lastAlert: Long = -1)
    private val sims = HashMap<Int, Sim>()

    /** [lost]: no service now; null: unknown or switched off on purpose, which starts over. */
    @Synchronized fun sample(slot: Int, lost: Boolean?, now: Long): Event? {
        val s = sims.getOrPut(slot) { Sim() }
        if (lost != true) {
            s.lostSince = -1
            val back = s.alerted && lost == false
            if (lost == false) s.alerted = false
            return if (back) Event.BACK else null
        }
        if (s.lostSince < 0) s.lostSince = now
        if (s.alerted || now - s.lostSince < alertAfterMs || (s.lastAlert >= 0 && now - s.lastAlert < quietMs)) return null
        s.alerted = true
        s.lastAlert = now
        return Event.LOST
    }
}
