package io.github.sparkcyf.voicesipagent.app

import io.github.sparkcyf.voicesipagent.voice.CallEndpoint
import io.github.sparkcyf.voicesipagent.voice.CallLeg
import io.github.sparkcyf.voicesipagent.voice.EndpointStatus
import io.github.sparkcyf.voicesipagent.voice.EndpointStatusListener
import io.github.sparkcyf.voicesipagent.voice.HangupCause
import io.github.sparkcyf.voicesipagent.voice.IncomingCallHandler
import io.github.sparkcyf.voicesipagent.voice.LegDirection
import io.github.sparkcyf.voicesipagent.voice.LegState
import io.github.sparkcyf.voicesipagent.voice.MediaPort
import io.github.sparkcyf.voicesipagent.voice.Party
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The SIP side of the bridge when an iPhone is set up too: incoming calls ring the SimBridge
 * phones on [primary] (the local server) and the iPhone's Linphone through [secondary] (a free
 * sip.linphone.org account, which also works away from home). The first to answer gets the call,
 * the other stops ringing. Calls from either side reach the bridge unchanged.
 */
class ForkEndpoint(
    private val primary: CallEndpoint,
    private val secondary: CallEndpoint,
    /** The iPhone's address on the secondary account, e.g. "sip:alice@sip.linphone.org". */
    private val secondaryTarget: String,
    /** False when no SimBridge phone is registered: then only the iPhone is rung. */
    private val primaryHasPhones: () -> Boolean,
    /** Calls arriving on [secondary] are refused unless they come from the user's own iPhone. */
    private val secondaryCallerAllowed: (CallLeg) -> Boolean,
) : CallEndpoint {
    override val name = "sip+iphone"

    override val status: EndpointStatus
        get() {
            val a = primary.status; val b = secondary.status
            return EndpointStatus(a.ready || b.ready, "phones: ${a.detail}; iPhone: ${b.detail}")
        }

    override fun setIncomingCallHandler(handler: IncomingCallHandler?) {
        primary.setIncomingCallHandler(handler)
        secondary.setIncomingCallHandler(handler?.let { h -> IncomingCallHandler { leg ->
            if (secondaryCallerAllowed(leg)) h.onIncomingCall(leg) else leg.hangup(HangupCause.FORBIDDEN)
        } })
    }

    override fun addStatusListener(listener: EndpointStatusListener) {
        primary.addStatusListener { _, _ -> listener.onStatusChanged(this, status) }
        secondary.addStatusListener { _, _ -> listener.onStatusChanged(this, status) }
    }

    override fun removeStatusListener(listener: EndpointStatusListener) = Unit

    override fun dial(target: String, caller: Party): CallLeg {
        val legs = mutableListOf<CallLeg>()
        if (primary.status.ready && primaryHasPhones()) legs += primary.dial(target, caller)
        if (secondary.status.ready) legs += secondary.dial(secondaryTarget, caller)
        if (legs.isEmpty()) legs += primary.dial(target, caller)   // ends at once with the usual cause
        return if (legs.size == 1) legs[0] else ForkLeg(legs, caller, target)
    }
}

/** Several outbound legs ringing at once; behaves as one leg for the bridge. */
private class ForkLeg(private val legs: List<CallLeg>, override val remote: Party, override val target: String?) : CallLeg {
    override val id = "fork-" + legs.joinToString("+") { it.id }
    override val kind = "sip"
    override val direction = LegDirection.OUTBOUND
    private val listeners = CopyOnWriteArrayList<CallLeg.Listener>()
    @Volatile private var winner: CallLeg? = null
    @Volatile private var lastState = LegState.NEW
    @Volatile private var hungUp = false

    override val state: LegState get() = winner?.state ?: lastState
    override val endCause: HangupCause? get() = winner?.endCause ?: legs.firstNotNullOfOrNull { it.endCause }
    override val media: MediaPort? get() = winner?.media

    init {
        legs.forEach { leg -> leg.addListener(object : CallLeg.Listener {
            override fun onStateChanged(leg: CallLeg, state: LegState) = changed(leg, state)
            override fun onMediaChanged(leg: CallLeg, media: MediaPort?) {
                if (winner === leg) listeners.forEach { it.onMediaChanged(this@ForkLeg, media) }
            }
            override fun onDtmf(leg: CallLeg, digit: Char, durationMs: Int) {
                if (winner === leg) listeners.forEach { it.onDtmf(this@ForkLeg, digit, durationMs) }
            }
        }) }
    }

    @Synchronized private fun changed(leg: CallLeg, state: LegState) {
        val w = winner
        if (w != null) {
            if (leg === w) emit(state)
            return
        }
        when (state) {
            LegState.CONNECTED -> {
                winner = leg
                legs.filter { it !== leg }.forEach { runCatching { it.hangup(HangupCause.ANSWERED_ELSEWHERE) } }
                leg.media?.let { m -> listeners.forEach { it.onMediaChanged(this, m) } }
                emit(LegState.CONNECTED)
            }
            LegState.ENDED -> if (legs.all { it.state == LegState.ENDED }) {
                // Prefer a cause that says something (busy, declined) over "not reachable".
                winner = legs.firstOrNull { it.endCause != null && it.endCause != HangupCause.UNAVAILABLE } ?: leg
                emit(LegState.ENDED)
            }
            else -> if (state.ordinal > lastState.ordinal) emit(state)
        }
    }

    private fun emit(state: LegState) {
        lastState = state
        listeners.forEach { it.onStateChanged(this, state) }
    }

    override fun addListener(listener: CallLeg.Listener) { listeners += listener }
    override fun removeListener(listener: CallLeg.Listener) { listeners -= listener }
    override fun ring() = Unit
    override fun answer() = Unit
    override fun hangup(cause: HangupCause) {
        if (hungUp) return
        hungUp = true
        (winner?.let { listOf(it) } ?: legs).forEach { runCatching { it.hangup(cause) } }
    }
    override fun sendDtmf(digit: Char, durationMs: Int) { winner?.sendDtmf(digit, durationMs) }
}
