package io.github.simbridge

import android.media.AudioManager
import android.media.ToneGenerator
import android.provider.CallLog
import android.net.Uri
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import io.github.sparkcyf.voicesipagent.voice.CallLeg
import io.github.sparkcyf.voicesipagent.voice.HangupCause
import io.github.sparkcyf.voicesipagent.voice.LegState
import io.github.sparkcyf.voicesipagent.voice.MediaPort
import io.github.sparkcyf.voicesipagent.voice.Party

/** Telecom's view of relayed SIM calls; the system Phone app draws the UI. */
class GatewayConnectionService : ConnectionService() {

    override fun onCreateIncomingConnection(account: PhoneAccountHandle?, request: ConnectionRequest): Connection {
        val core = LinkApp.core(this)
        val id = request.extras?.getString(Telecom.EXTRA_LEG) ?: core.lastIncomingLeg
        val leg = id?.let { core.legs[it] }
        if (leg == null || leg.state == LegState.ENDED) {
            Log.w("telecom: incoming call vanished before Telecom picked it up")
            return Connection.createFailedConnection(DisconnectCause(DisconnectCause.MISSED))
        }
        val sim = leg.remote.sim ?: 0
        val c = GatewayConnection(core, leg, incoming = true, sim)
        // The SIM's own account is turned off, so the call rings on another one: name the SIM here.
        core.sims.tag(sim)?.takeIf { Telecom.slotOf(this, account?.id) != sim }?.let { c.statusHints = android.telecom.StatusHints(it, null, null) }
        val num = leg.remote.number
        c.setAddress(Uri.fromParts("tel", num ?: "", null),
            if (num.isNullOrBlank()) TelecomManager.PRESENTATION_UNKNOWN else TelecomManager.PRESENTATION_ALLOWED)
        leg.remote.displayName?.takeIf { it.isNotBlank() && it != num }
            ?.let { c.setCallerDisplayName(it, TelecomManager.PRESENTATION_ALLOWED) }
        c.setRinging()
        c.watch()
        c.ringAfterFiltering()
        return c
    }

    override fun onCreateIncomingConnectionFailed(account: PhoneAccountHandle?, request: ConnectionRequest) {
        val core = LinkApp.core(this)
        val id = request.extras?.getString(Telecom.EXTRA_LEG) ?: core.lastIncomingLeg
        Log.w("telecom: refused incoming call (busy?)")
        id?.let { core.legs.remove(it) }?.hangup(HangupCause.BUSY)
    }

    override fun onCreateOutgoingConnection(account: PhoneAccountHandle?, request: ConnectionRequest): Connection {
        val core = LinkApp.core(this)
        val number = request.address?.schemeSpecificPart?.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        val ua = core.ua
        if (number.isNullOrBlank()) {
            return Connection.createFailedConnection(DisconnectCause(DisconnectCause.ERROR, "Invalid number",
                "This number can't be called", "invalid number"))
        }
        if (ua == null || !ua.status.ready) {
            core.kick()
            return Connection.createFailedConnection(DisconnectCause(DisconnectCause.ERROR, "SIM phone not connected",
                "Your SIM phone isn't reachable. Check Wi-Fi or the SIM phone's hotspot.", "gateway offline"))
        }
        val sim = request.extras?.getInt(Telecom.EXTRA_SIM)?.takeIf { it in 1..4 } ?: Telecom.slotOf(this, account?.id)
        val leg = ua.dial(number, Party(null, sim = sim.takeIf { it > 0 }))
        core.legs[leg.id] = leg
        val c = GatewayConnection(core, leg, incoming = false, sim)
        c.setAddress(request.address, TelecomManager.PRESENTATION_ALLOWED)
        c.setDialing()
        c.watch()
        Log.i("telecom: dialing via the SIM phone")
        return c
    }

    override fun onCreateOutgoingConnectionFailed(account: PhoneAccountHandle?, request: ConnectionRequest) {
        Log.w("telecom: outgoing call refused by Telecom")
    }
}

/** [sim]: the SIM slot the call runs on, 0 when not known. */
class GatewayConnection(private val core: LinkCore, private val leg: CallLeg, private val incoming: Boolean, private val sim: Int) : Connection() {
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var rang = false

    /** Tells the SIM phone this phone is ringing, once. */
    private fun ringOnce() {
        if (rang || leg.state == LegState.ENDED) return
        rang = true
        runCatching { leg.ring() }
        Log.i("telecom: ringing on this phone")
    }

    /**
     * Android checks an incoming call (spam filter, call screening, blocked numbers) right after
     * creating it, usually within ~0.3 s, and rejects it if it is blocked. Report "ringing" to the
     * SIM phone only after that check had time to run and only if the call is still ringing here,
     * so the SIM phone never starts its no-answer timer for a call the user can't see.
     */
    fun ringAfterFiltering() {
        main.postDelayed({
            if (state == STATE_RINGING) ringOnce()
            else if (!rang) Log.w("telecom: call no longer ringing after Android's checks (state $state), not ringing the SIM phone")
        }, 1500)
        // The SIM phone vanished while this rang: stop, or the next call finds the line busy.
        main.postDelayed({ if (state == STATE_RINGING) leg.hangup(HangupCause.UNAVAILABLE) }, 200_000)
    }
    private val audio = CallAudio(core.prefs) { core.notifier.micSilent() }
    private var boosted = false
    private var ringback: ToneGenerator? = null
    @Volatile private var done = false
    private val createdAt = System.currentTimeMillis()
    private var activeAt = 0L
    @Volatile private var recorder: CallRecorder? = null
    private val label: String get() = leg.remote.number?.takeIf { it.isNotBlank() } ?: leg.target ?: ""
    val isRecording get() = recorder != null
    /** Live translation of this call, for CaptionActivity's mode buttons. */
    val translator get() = audio.translator

    /** Main thread. Safe to call again: does nothing once translation runs for this call. */
    private fun startTranslator() {
        if (BuildConfig.PLAY || audio.translator != null) return
        val f = leg.media?.format ?: return Log.i("translate: waiting for call audio before starting")
        Captions.clear()
        audio.translator = CallTranslator(core.context, core.prefs, f.sampleRate, f.frameSamples)
            .also { it.early = leg.state != LegState.CONNECTED }
        if (core.prefs.captionBubble) bubble = CaptionBubble(core.context).also { it.show() }
        // The bubble can't draw over the lock screen: the call notification carries the newest
        // line too, and its Translate button opens the captions page over the lock screen.
        var lastShown = 0L
        Captions.onChange = { c ->
            val now = android.os.SystemClock.elapsedRealtime()
            if (ActiveCall.current === this && c.heard.isNotBlank() && (c.id >= 0 || now - lastShown > 1500)) {
                lastShown = now
                val who = if (c.fromCaller) "◀" else "▶"
                core.notifier.inCall(label, recorder != null, "$who ${c.translated?.takeIf { it.isNotBlank() } ?: c.heard}")
            }
        }
    }
    private var bubble: CaptionBubble? = null
    /** Operator messages before an outgoing call is answered. */
    private val early = EarlyAudio({ audio.translator }) { stopRingback() }

    /** Starts recording both sides to Recordings/SimBridge (Record button or auto-record). */
    @Synchronized fun startRecording() {
        if (BuildConfig.PLAY || recorder != null || done || leg.state != LegState.CONNECTED) return
        val rate = leg.media?.format?.sampleRate ?: 8000
        recorder = CallRecorder(core.context, rate, label).also { audio.recorder = it }
        core.notifier.inCall(label, recording = true)
        Log.i("recording started (${rate}Hz)")
    }

    @Synchronized fun stopRecording() {
        val r = recorder ?: return
        recorder = null
        audio.recorder = null
        if (!done) core.notifier.inCall(label, recording = false)
        val who = label
        Thread { r.stop()?.let { core.notifier.recordingSaved(who, it) } }.start()
    }

    /** True on tablets: SimBridge shows the call itself instead of the Phone app. */
    private val ownScreen = Telecom.selfManaged(core.context)

    init {
        // Incoming: the Phone app's "Reply with message" sends the text through the SIM phone.
        connectionCapabilities = CAPABILITY_MUTE or (if (incoming) CAPABILITY_CAN_SEND_RESPONSE_VIA_CONNECTION else 0)
        setAudioModeIsVoip(true)
        if (ownScreen) {
            connectionProperties = PROPERTY_SELF_MANAGED
            ActiveCall.shown = this
            publish(if (incoming) CallUi.State.RINGING else CallUi.State.DIALING)
        }
    }

    private fun publish(state: CallUi.State, since: Long = ActiveCall.ui.value?.since ?: 0) {
        if (!ownScreen || ActiveCall.shown !== this) return
        val num = leg.remote.number?.takeIf { it.isNotBlank() } ?: leg.target ?: ""
        val name = leg.remote.displayName?.takeIf { it.isNotBlank() } ?: core.contacts.lookup(num)?.name ?: num
        ActiveCall.ui.value = CallUi(name, num, incoming, state, since, audio.muted, ActiveCall.ui.value?.speaker == true, core.sims.tag(sim))
    }

    /** Ringing on a tablet: a full-screen call notification with Answer and Decline. */
    override fun onShowIncomingCallUi() {
        core.notifier.incomingCall(ActiveCall.ui.value?.who ?: label, core.sims.tag(sim))
        // Without the full-screen permission Android only shows a small notification: open the
        // call screen directly (works while SimBridge is on screen).
        // Like WhatsApp: locked or screen off -> the full call screen; in use -> a pop-up notification.
        val ctx = core.context
        val locked = ctx.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked ||
            !ctx.getSystemService(android.os.PowerManager::class.java).isInteractive
        if (core.prefs.fullScreenCalls && locked) CallActivity.open(ctx)
    }

    fun answerFromScreen() { if (leg.state != LegState.CONNECTED) onAnswer() }
    fun endFromScreen() = if (incoming && leg.state != LegState.CONNECTED) onReject() else onDisconnect()
    fun toggleMute() { audio.muted = !audio.muted; publish(ActiveCall.ui.value?.state ?: CallUi.State.ACTIVE) }
    fun dtmf(c: Char) = leg.sendDtmf(c)
    @Suppress("DEPRECATION")
    fun setSpeaker(on: Boolean) {
        setAudioRoute(if (on) android.telecom.CallAudioState.ROUTE_SPEAKER else android.telecom.CallAudioState.ROUTE_WIRED_OR_EARPIECE)
        ActiveCall.ui.value = ActiveCall.ui.value?.copy(speaker = on)
    }

    fun watch() {
        leg.addListener(object : CallLeg.Listener {
            override fun onStateChanged(leg: CallLeg, state: LegState) {
                when (state) {
                    LegState.RINGING -> if (!incoming) startRingback()
                    LegState.CONNECTED -> {
                        stopRingback()
                        setActive()
                        if (activeAt == 0L) activeAt = System.currentTimeMillis()
                        core.onCallActive()
                        // Take the microphone first (if the service started without it), then open audio.
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            early.stop()
                            audio.translator?.early = false
                            LinkService.onCallActive()
                            leg.media?.let(audio::start)
                            startTranslator()
                            ActiveCall.current = this@GatewayConnection
                            publish(CallUi.State.ACTIVE, System.currentTimeMillis())
                            core.notifier.cancelIncoming()
                            core.notifier.inCall(label, recording = false)
                            if (core.prefs.autoRecord) startRecording()
                            // Answered on the lock screen with translation on: the bubble sits under the
                            // lock screen, so open the captions page, which shows over it.
                            val km = core.context.getSystemService(android.app.KeyguardManager::class.java)
                            if (!BuildConfig.PLAY && km.isKeyguardLocked && core.prefs.translateMode != TranslateMode.OFF && !Telecom.selfManaged(core.context))
                                runCatching { core.context.startActivity(android.content.Intent(core.context, CaptionActivity::class.java)
                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                    }
                    LegState.ENDED -> remoteEnded(leg.endCause)
                    else -> Unit
                }
            }
            override fun onMediaChanged(leg: CallLeg, media: MediaPort?) {
                if (media != null && !incoming && leg.state < LegState.CONNECTED) {
                    // The SIM phone passes on what plays before answer (operator messages): listen and caption.
                    early.start(media)
                    android.os.Handler(android.os.Looper.getMainLooper()).post { if (!done) startTranslator() }
                    return
                }
                if (media != null && leg.state == LegState.CONNECTED) {
                    if (!boosted) { boosted = true; WifiBoost.acquire(core.context) }
                    audio.start(media)
                    // Call audio can arrive just after the call connects: start translation (and its
                    // floating button) then, or it never appears for this call.
                    android.os.Handler(android.os.Looper.getMainLooper()).post { if (!done) startTranslator() }
                }
            }
        })
        if (leg.state == LegState.ENDED) remoteEnded(leg.endCause)
    }

    override fun onAnswer() { leg.answer() }

    override fun onReject() = localEnd(HangupCause.REJECTED, DisconnectCause(DisconnectCause.REJECTED))
    override fun onReject(replyMessage: String?) {
        onReject()
        val to = leg.remote.number?.takeIf { it.isNotBlank() } ?: return
        if (!replyMessage.isNullOrBlank()) runCatching { core.sendText(to, replyMessage) }
            .onFailure { Log.w("telecom: reply text not sent", it) }
    }
    override fun onDisconnect() = localEnd(HangupCause.NORMAL, DisconnectCause(DisconnectCause.LOCAL))
    override fun onAbort() = localEnd(HangupCause.NORMAL, DisconnectCause(DisconnectCause.LOCAL))

    override fun onPlayDtmfTone(c: Char) { leg.sendDtmf(c) }
    override fun onStopDtmfTone() = Unit

    override fun onMuteStateChanged(isMuted: Boolean) { audio.muted = isMuted }

    private fun localEnd(cause: HangupCause, dc: DisconnectCause) {
        if (done) return
        done = true
        leg.hangup(cause)
        finish(dc)
    }

    private fun remoteEnded(cause: HangupCause?) {
        if (done) return
        done = true
        val dc = when (cause) {
            HangupCause.NORMAL, null -> DisconnectCause(DisconnectCause.REMOTE)
            HangupCause.BUSY -> DisconnectCause(DisconnectCause.BUSY)
            HangupCause.CANCELLED -> DisconnectCause(if (incoming) DisconnectCause.MISSED else DisconnectCause.CANCELED)
            HangupCause.ANSWERED_ELSEWHERE -> DisconnectCause(DisconnectCause.ANSWERED_ELSEWHERE)
            HangupCause.NO_ANSWER -> DisconnectCause(if (incoming) DisconnectCause.MISSED else DisconnectCause.REMOTE)
            HangupCause.REJECTED -> DisconnectCause(DisconnectCause.REMOTE)
            else -> DisconnectCause(DisconnectCause.ERROR, "Call failed", "The SIM phone couldn't complete the call", cause.name)
        }
        finish(dc)
    }

    /** On its own screen SimBridge keeps the history and announces missed calls: Android 17 no longer lists such calls. */
    private fun logCall(dc: DisconnectCause) {
        val number = leg.remote.number?.ifBlank { null } ?: if (incoming) "" else leg.target.orEmpty()
        val missed = incoming && activeAt == 0L && dc.code == DisconnectCause.MISSED
        val type = when {
            !incoming -> CallLog.Calls.OUTGOING_TYPE
            activeAt > 0 -> CallLog.Calls.INCOMING_TYPE
            missed -> CallLog.Calls.MISSED_TYPE
            dc.code == DisconnectCause.ANSWERED_ELSEWHERE -> CallLog.Calls.ANSWERED_EXTERNALLY_TYPE
            else -> CallLog.Calls.REJECTED_TYPE
        }
        if (!ownScreen && !BuildConfig.PLAY) return   // Android logs calls of its own Phone app
        val sec = if (activeAt > 0) (System.currentTimeMillis() - activeAt).coerceAtLeast(0) / 1000 else 0
        kotlin.concurrent.thread {
            core.control.addToCallLog(number, createdAt, type, sec, sim)
            if (missed && ownScreen) core.notifier.missedCall(number, core.contacts.lookup(number)?.name ?: leg.remote.displayName?.ifBlank { null },
                createdAt, sim, offline = false)
        }
    }

    private fun finish(dc: DisconnectCause) {
        logCall(dc)
        stopRecording()
        if (ActiveCall.current === this) { ActiveCall.current = null; core.notifier.cancelInCall() }
        if (ActiveCall.shown === this) {
            publish(CallUi.State.ENDED)
            ActiveCall.shown = null
            core.notifier.cancelIncoming()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (ActiveCall.shown == null) ActiveCall.ui.value = null }, 1500)
        }
        stopRingback()
        bubble?.let { b -> android.os.Handler(android.os.Looper.getMainLooper()).post { b.hide() } }
        bubble = null
        if (boosted) { boosted = false; WifiBoost.release() }
        audio.quality(core.context)?.takeIf { it.seconds >= 5 }?.let { q -> core.prefs.lastCall = q.json(); Log.i("call quality: ${q.seconds}s gaps=${q.gaps} late=${q.late}") }
        Captions.onChange = null
        // Keep the call's captions to read later (Calls > Call transcripts).
        if (!BuildConfig.PLAY && audio.translator != null && core.prefs.saveTranscripts) {
            val who = label; val num = leg.remote.number.orEmpty(); val start = audio.startedAt
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                val snap = Captions.lines.toList()
                Thread { Transcripts.save(core.context, who, num, start.takeIf { it > 0 } ?: System.currentTimeMillis(), snap) }.start()
            }
        }
        Thread { early.stop(); audio.stop(); audio.translator?.close(); audio.translator = null }.start()
        core.legs.remove(leg.id)
        setDisconnected(dc)
        destroy()
        core.onCallEnded()
    }

    @Synchronized private fun startRingback() {
        if (ringback != null) return
        ringback = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70).apply { startTone(ToneGenerator.TONE_SUP_RINGTONE) } }.getOrNull()
    }

    @Synchronized private fun stopRingback() {
        ringback?.let { runCatching { it.stopTone(); it.release() } }
        ringback = null
    }
}

/** The call in progress, for the Record / Stop buttons in the notification. */
object ActiveCall {
    @Volatile var current: GatewayConnection? = null
    /** The call shown on SimBridge's own call screen (tablets), or null. */
    val ui = kotlinx.coroutines.flow.MutableStateFlow<CallUi?>(null)
    @Volatile var shown: GatewayConnection? = null
}

/** What SimBridge's own call screen shows. */
data class CallUi(
    val who: String, val number: String, val incoming: Boolean, val state: State,
    val since: Long = 0, val muted: Boolean = false, val speaker: Boolean = false,
    /** The SIM's name when there are two. */ val sim: String? = null,
) { enum class State { RINGING, DIALING, ACTIVE, ENDED } }

class RecordReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
        when (intent.action) {
            ANSWER -> { ActiveCall.shown?.answerFromScreen(); CallActivity.open(context) }
            DECLINE, HANG_UP -> ActiveCall.shown?.endFromScreen()
            CALL -> intent.getStringExtra("number")?.let { Telecom.call(context, it) }
            START -> if (!BuildConfig.PLAY) ActiveCall.current?.startRecording()
            STOP -> if (!BuildConfig.PLAY) ActiveCall.current?.stopRecording()
        }
    }

    companion object {
        const val START = "io.github.simbridge.REC_START"
        const val STOP = "io.github.simbridge.REC_STOP"
        const val ANSWER = "io.github.simbridge.ANSWER"
        const val DECLINE = "io.github.simbridge.DECLINE"
        const val HANG_UP = "io.github.simbridge.HANG_UP"
        const val CALL = "io.github.simbridge.CALL"
    }
}
