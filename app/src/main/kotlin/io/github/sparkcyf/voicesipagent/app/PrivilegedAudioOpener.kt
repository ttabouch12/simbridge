package io.github.sparkcyf.voicesipagent.app

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.telecom.CallAudioState
import io.github.sparkcyf.voicesipagent.privileged.IPrivilegedService
import io.github.sparkcyf.voicesipagent.privileged.AudioMethod
import io.github.sparkcyf.voicesipagent.privileged.PcmSocketPort
import io.github.sparkcyf.voicesipagent.privileged.ShizukuConnector
import io.github.sparkcyf.voicesipagent.telephony.CallAudioHandle
import io.github.sparkcyf.voicesipagent.telephony.CallAudioOpener
import io.github.sparkcyf.voicesipagent.telephony.CellularEndpoint
import io.github.sparkcyf.voicesipagent.voice.PcmFormat

/** Glue: the telephony layer's audio source, backed by the Shizuku shell service. */
class PrivilegedAudioOpener(
    private val shizuku: ShizukuConnector,
    private val method: () -> Int,
    private val muteEarpiece: () -> Boolean,
    private val format: () -> PcmFormat,
    private val createPort: (ParcelFileDescriptor, PcmFormat, (String) -> Unit) -> PcmSocketPort = ::PcmSocketPort,
) : CallAudioOpener {
    override val mutesMicrophone get() = method() == AudioMethod.INCALL_MUSIC

    private val lock = Any()
    private var generation = 0L
    /** Ticket of the tap that is open right now, 0 when none. */
    @Volatile private var liveTicket = 0L

    override fun open(onLost: (String) -> Unit): CallAudioHandle = open(early = false, onLost)

    override fun openEarly(onLost: (String) -> Unit): CallAudioHandle = open(early = true, onLost)

    private fun open(early: Boolean, onLost: (String) -> Unit): CallAudioHandle = synchronized(lock) {
        val svc = shizuku.service ?: error("privileged service not connected (${shizuku.state})")
        val pcm0 = format()
        val selectedMethod = method() or (if (early) AudioMethod.EARLY_FLAG else 0)
        val suppressLocal = muteEarpiece()
        val ticket = ++generation
        // HD voice: try the call's rate first; if this phone's tap can't do 16 kHz, fall back to
        // 8 kHz (the bridge resamples).
        var pcm = pcm0
        val pfd = try {
            svc.openCallAudio(selectedMethod, pcm.sampleRate)
        } catch (e: Exception) {
            if (pcm.sampleRate == 8000) throw e
            AppLog.w("16 kHz call audio unavailable (${e.message}); using 8 kHz")
            runCatching { svc.closeCallAudio() }
            pcm = PcmFormat.NARROWBAND
            svc.openCallAudio(selectedMethod, 8000)
        }
        var constructed: PcmSocketPort? = null
        val port = try {
            createPort(pfd, pcm, onLost).also { constructed = it; it.start() }
        } catch (e: Throwable) {
            runCatching { constructed?.close() }.exceptionOrNull()?.let(e::addSuppressed)
            runCatching { pfd.close() }
            runCatching { svc.closeCallAudio() }.exceptionOrNull()?.let(e::addSuppressed)
            throw e
        }
        // A diagnostic Binder transaction must never turn an open tap into an unowned resource.
        runCatching { AppLog.i("call audio tap opened: ${runCatching { svc.audioStats() }.getOrDefault("stats unavailable")}") }
        if (suppressLocal) {
            // Best effort: a failure here only means the handset stays audible.
            AppLog.i("earpiece mute: ${runCatching { svc.setLocalOutputMuted(true) }.getOrElse { "failed: ${it.message}" }}")
        }
        liveTicket = ticket
        if (!early) watchDeadDownlink(svc, ticket)
        object : CallAudioHandle {
            private var closed = false
            override val port = port
            override fun close() = synchronized(lock) closeHandle@{
                if (closed) return@closeHandle
                closed = true
                if (liveTicket == ticket) liveTicket = 0L
                try { port.close() } finally {
                    if (ticket == generation) runCatching { svc.closeCallAudio() }
                }
                AppLog.i("call audio tap closed: in=${port.framesIn} out=${port.framesOut} ${runCatching { svc.audioStats() }.getOrDefault("")}")
            }
        }
    }

    /**
     * Some Snapdragon Galaxy phones (A52, M52) sometimes fail to set up the call's own audio route
     * when the call goes active (audio policy logs "createAudioPatch returned -61"). The modem
     * voice path never starts: the tap reads pure silence both ways and some networks drop the
     * call after ~16 s without media. Moving the call to the speaker builds a fresh route, which
     * is what a working call on the same phone does. Try speaker-and-back first; if the downlink
     * is still dead, leave the call on the speaker (the local output stays muted).
     */
    private fun watchDeadDownlink(svc: IPrivilegedService, ticket: Long) = Thread({
        fun downPeak(): Int? = runCatching { svc.audioStats() }.getOrNull()
            ?.let { PEAK.find(it)?.groupValues?.get(1)?.toIntOrNull() }
        SystemClock.sleep(FIRST_CHECK_MS)
        for (attempt in 1..2) {
            if (ticket != liveTicket) return@Thread
            val peak = downPeak() ?: return@Thread
            if (peak >= SILENT_PEAK) {
                if (attempt > 1) AppLog.i("call audio: downlink came back after the route reset (peak $peak)")
                return@Thread
            }
            val before = CellularEndpoint.callRoute
            AppLog.w("call audio: downlink silent (peak $peak, route $before); resetting the call route, try $attempt")
            if (!CellularEndpoint.setCallRoute(CallAudioState.ROUTE_SPEAKER)) {
                AppLog.w("call audio: could not change the call route (no InCallService or no speaker route)")
                return@Thread
            }
            if (attempt == 1) {
                SystemClock.sleep(ROUTE_SWAP_MS)
                if (ticket != liveTicket) return@Thread
                CellularEndpoint.setCallRoute(CallAudioState.ROUTE_EARPIECE)
            }
            SystemClock.sleep(RECHECK_MS)
        }
        if (ticket == liveTicket) AppLog.w("call audio: downlink still silent after the route reset (${runCatching { svc.audioStats() }.getOrDefault("")})")
    }, "dead-downlink").apply { isDaemon = true; start() }

    private companion object {
        val PEAK = Regex("downPeak=(\\d+)")
        /** Same threshold as the tap's silence probe: real call audio always has some line noise. */
        const val SILENT_PEAK = 24
        const val FIRST_CHECK_MS = 3000L
        const val ROUTE_SWAP_MS = 700L
        const val RECHECK_MS = 3000L
    }
}
