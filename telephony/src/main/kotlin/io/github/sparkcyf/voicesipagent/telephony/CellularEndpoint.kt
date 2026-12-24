package io.github.sparkcyf.voicesipagent.telephony

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.Call
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import io.github.sparkcyf.voicesipagent.voice.CallEndpoint
import io.github.sparkcyf.voicesipagent.voice.CallLeg
import io.github.sparkcyf.voicesipagent.voice.EndpointStatus
import io.github.sparkcyf.voicesipagent.voice.EndpointStatusListener
import io.github.sparkcyf.voicesipagent.voice.HangupCause
import io.github.sparkcyf.voicesipagent.voice.IncomingCallHandler
import io.github.sparkcyf.voicesipagent.voice.LegDirection
import io.github.sparkcyf.voicesipagent.voice.LegState
import io.github.sparkcyf.voicesipagent.voice.Party
import io.github.sparkcyf.voicesipagent.voice.redactNumber
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.Executor

/**
 * The phone's cellular line as a [CallEndpoint], driven through the companion InCallService.
 *
 * Only calls this endpoint owns are touched: inbound calls offered to the gateway, and outbound
 * calls it placed itself. Calls the user dials by hand, or that arrive while such a call is in
 * progress, are left to the stock phone app.
 */
class CellularEndpoint(
    context: Context,
    internal val audioOpener: CallAudioOpener,
    private val logger: (String) -> Unit,
    private val main: Handler = Handler(Looper.getMainLooper()),
    internal val audioExecutor: Executor = CellularLeg.audioExecutor,
) : CallEndpoint {
    override val name = "cellular"

    private val app = context.applicationContext
    private val telecom = app.getSystemService(TelecomManager::class.java)
    private val telephony = app.getSystemService(TelephonyManager::class.java)
    private val statusListeners = CopyOnWriteArrayList<EndpointStatusListener>()
    private val ids = AtomicInteger(1)
    @Volatile private var handler: IncomingCallHandler? = null

    /** Legs we own, keyed by Telecom call. Main thread only. */
    private val legs = HashMap<Call, CellularLeg>()
    private val observed = LinkedHashMap<Call, Call.Callback>()
    private val mute = MuteLease<CellularLeg, GatewayInCallService>(
        { it.microphoneMuted }, { svc, value -> svc.setMuted(value) })
    @Volatile private var closed = false
    @Volatile var hasCalls = false; private set
    var onCallsChanged: ((CallSnapshot) -> Unit)? = null

    /** Outbound placements waiting for Telecom's onCallAdded. Main thread only. */
    private val pending = ArrayList<Pending>()

    private class Pending(val leg: CellularLeg, val digits: String, val atMs: Long, val lineWasIdle: Boolean)

    /** A call we placed runs, but no call service showed it to us: the app has to end it another way. */
    @Volatile var onUnseenCall: (() -> Unit)? = null

    @Volatile override var status = EndpointStatus(false, "companion not configured")
        private set

    init {
        current = this
    }

    fun close() {
        closed = true
        if (current === this) current = null
        main.post { clearCalls("endpoint closed") }
    }

    internal fun log(msg: String) = logger(msg)

    /** Readiness is decided by the privileged health check (companion override etc.). */
    fun setReadiness(ready: Boolean, detail: String) {
        val s = EndpointStatus(ready, detail)
        if (s == status) return
        status = s
        statusListeners.forEach { it.onStatusChanged(this, s) }
        if (ready) main.post { if (status.ready) offerWaiting() }
        else main.post {
            // A call that is still ringing stays: the main phone is often back a second later. It
            // ends by itself if no phone takes it.
            if (!status.ready) (legs.values + pending.map { it.leg }).distinct().filterNot { it.direction == LegDirection.INBOUND && it.state < LegState.CONNECTED && it.call?.telecomState == Call.STATE_RINGING }.forEach {
                it.abortAudio("gateway unavailable: $detail")
            }
        }
    }

    override fun setIncomingCallHandler(handler: IncomingCallHandler?) {
        this.handler = handler
    }

    override fun addStatusListener(listener: EndpointStatusListener) {
        statusListeners.addIfAbsent(listener)
    }

    override fun removeStatusListener(listener: EndpointStatusListener) {
        statusListeners.remove(listener)
    }

    fun isEmergencyNumber(number: String): Boolean = try {
        telephony.isEmergencyNumber(number)
    } catch (e: Exception) {
        // Fail closed: if we cannot tell, treat it as emergency and refuse to dial.
        true
    }

    override fun dial(target: String, caller: Party): CallLeg {
        val leg = CellularLeg("c${ids.getAndIncrement()}", LegDirection.OUTBOUND, Party(target), target, this, main)
        val digits = target.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        when {
            digits.isEmpty() -> leg.failPlacement(HangupCause.NOT_FOUND)
            isEmergencyNumber(digits) -> {
                log("refusing emergency number from gateway")
                leg.failPlacement(HangupCause.FORBIDDEN)
            }
            app.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED -> {
                log("CALL_PHONE not granted")
                leg.failPlacement(HangupCause.INTERNAL_ERROR)
            }
            else -> main.post { place(leg, digits, caller.sim) }
        }
        return leg
    }

    private fun place(leg: CellularLeg, digits: String, sim: Int? = null) {
        if (leg.stopping) return
        if (closed) { leg.failPlacement(HangupCause.UNAVAILABLE); return }
        if (!status.ready) { leg.failPlacement(HangupCause.UNAVAILABLE); return }
        // Permission can be revoked between dial() and this main-thread placement.
        if (app.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            leg.failPlacement(HangupCause.FORBIDDEN)
            return
        }
        if (hasCalls || pending.isNotEmpty()) {
            log("line busy with a non-gateway call")
            leg.failPlacement(HangupCause.BUSY)
            return
        }
        val idle = runCatching { @Suppress("DEPRECATION", "MissingPermission") (telephony.callState == TelephonyManager.CALL_STATE_IDLE) }.getOrDefault(false)
        val p = Pending(leg, digits, SystemClock.elapsedRealtime(), idle)
        pending += p
        reportCalls()
        try {
            val extras = Bundle()
            sim?.let { s -> runCatching { simResolver?.handleFor(s) }.getOrNull() }?.let {
                extras.putParcelable(android.telecom.TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it)
                log("placing on SIM $sim")
            }
            telecom.placeCall(Uri.fromParts("tel", digits, null), extras)
            log("placeCall ${redactNumber(digits)} (leg ${leg.id})")
        } catch (e: SecurityException) {
            pending -= p
            reportCalls()
            log("placeCall permission denied")
            leg.failPlacement(HangupCause.FORBIDDEN)
            return
        } catch (e: Exception) {
            pending -= p
            reportCalls()
            log("placeCall failed: $e")
            leg.failPlacement(HangupCause.NETWORK_ERROR)
            return
        }
        main.postDelayed({
            if (pending.remove(p)) {
                reportCalls()
                // Never leave a call running that nobody can hear or end from the main phone.
                val ours = observed.keys.firstOrNull { it !in legs && it.telecomState != Call.STATE_DISCONNECTED &&
                    it.details.callDirection == Call.Details.DIRECTION_OUTGOING && sameNumber(p.digits, it.details.handle?.schemeSpecificPart.orEmpty()) }
                log("leg ${leg.id}: Telecom never reported the call (service bound=${service != null}, calls seen=${observed.size}, ours=${ours != null})")
                if (ours != null) runCatching { ours.disconnect() }
                else if (p.lineWasIdle) onUnseenCall?.invoke()
                leg.failPlacement(HangupCause.NETWORK_ERROR)
            }
        }, PLACEMENT_TIMEOUT_MS)
    }

    // ------------------------------------------------------------ InCallService callbacks (main thread)

    /** Dual SIM: maps calling accounts to 1-based SIM slots and back (set by the app). */
    interface SimResolver {
        fun slotOf(handle: android.telecom.PhoneAccountHandle?): Int?
        fun handleFor(slot: Int): android.telecom.PhoneAccountHandle?
    }
    @Volatile var simResolver: SimResolver? = null

    /** Optional number -> contact name lookup (set by the app; needs READ_CONTACTS). */
    @Volatile var contactResolver: ((String) -> String?)? = null

    internal fun onCallAdded(source: GatewayInCallService, call: Call) {
        if (source !== service || closed) return
        if (observed.containsKey(call)) return
        val watcher = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) { claimPlaced(call); reconcileCalls(); reportCalls() }
            override fun onDetailsChanged(call: Call, details: Call.Details) { claimPlaced(call); reconcileCalls(); reportCalls() }
        }
        observed[call] = watcher
        call.registerCallback(watcher, main)
        hasCalls = true
        val details = call.details
        val number = details.handle?.schemeSpecificPart.orEmpty()
        when (details.callDirection) {
            Call.Details.DIRECTION_OUTGOING -> {
                if (!claimPlaced(call)) {
                    log(if (pending.isEmpty()) "ignoring user-placed outgoing call"
                        else "outgoing call not matched yet (number=${number.isNotEmpty()}, account=${details.accountHandle != null})")
                    reconcileCalls(); reportCalls()
                    return
                }
            }
            Call.Details.DIRECTION_INCOMING -> {
                if (!takeIncoming(call)) {
                    if (!status.ready) unoffered += call
                    log("leaving incoming call ${redactNumber(number)} to the phone app")
                }
            }
            else -> log("ignoring call with unknown direction")
        }
        reconcileCalls(); reportCalls()
    }

    /** Incoming calls that rang here while the main phone was not connected. Main thread only. */
    private val unoffered = HashSet<Call>()

    /** An incoming call ended unanswered without the main phone ever hearing of it. */
    @Volatile var onUnofferedCall: ((number: String?, sim: Int?) -> Unit)? = null

    private fun takeIncoming(call: Call): Boolean {
        val h = handler ?: return false
        val details = call.details
        val number = details.handle?.schemeSpecificPart.orEmpty()
        if (!status.ready || call.telecomState != Call.STATE_RINGING || legs.isNotEmpty() ||
            pending.isNotEmpty() || hasForeignCall(except = call) || !isCellular(call) ||
            (number.isNotEmpty() && isEmergencyNumber(number))) return false
        val shownName = details.callerDisplayName?.takeIf { it.isNotBlank() }
            ?: number.takeIf { it.isNotEmpty() }?.let { n -> runCatching { contactResolver?.invoke(n) }.getOrNull() }
        val sim = runCatching { simResolver?.slotOf(details.accountHandle) }.getOrNull()
        val leg = CellularLeg("c${ids.getAndIncrement()}", LegDirection.INBOUND, Party(number.ifEmpty { null }, shownName, sim), null, this, main)
        legs[call] = leg
        leg.bind(call)
        log("incoming cellular call ${redactNumber(number)} -> gateway (leg ${leg.id})")
        h.onIncomingCall(leg)
        return true
    }

    /** The main phone is back: a call still ringing here goes to it. */
    private fun offerWaiting() {
        val call = unoffered.firstOrNull { it in observed && it.telecomState == Call.STATE_RINGING } ?: return
        if (takeIncoming(call)) { unoffered -= call; reconcileCalls(); reportCalls() }
    }

    /**
     * Takes over the call we placed. Tried again on every change: some phones report an outgoing
     * call before its number or SIM is known, and it was then mistaken for a call dialed by hand.
     */
    private fun claimPlaced(call: Call): Boolean {
        if (pending.isEmpty() || call in legs || call.telecomState == Call.STATE_DISCONNECTED) return false
        val details = call.details
        if (details.callDirection != Call.Details.DIRECTION_OUTGOING || !isCellular(call)) return false
        val number = details.handle?.schemeSpecificPart.orEmpty()
        val match = pending.firstOrNull { sameNumber(it.digits, number) } ?: return false
        pending -= match
        if (!match.leg.stopping) legs[call] = match.leg
        match.leg.bind(call)
        return true
    }

    internal fun onCallRemoved(source: GatewayInCallService, call: Call) {
        if (source !== service) return
        observed.remove(call)?.let { runCatching { call.unregisterCallback(it) } }
        legs.remove(call)?.onRemoved()
        // connectTimeMillis stays 0 for a call nobody answered on the SIM phone either.
        if (unoffered.remove(call) && call.details.connectTimeMillis == 0L) onUnofferedCall?.invoke(
            call.details.handle?.schemeSpecificPart?.ifEmpty { null }, runCatching { simResolver?.slotOf(call.details.accountHandle) }.getOrNull())
        reportCalls()
    }

    internal fun onLegEnded(leg: CellularLeg) {
        legs.entries.removeAll { it.value === leg }
        // Keep a cancelled placement match until Telecom reports it or the timeout expires,
        // so a late owned call is disconnected rather than mistaken for a manual call.
        reportCalls()
    }

    /** True if Telecom has a live call we do not own (e.g. the user's own conversation). */
    private fun hasForeignCall(except: Call? = null): Boolean {
        return observed.keys.any { it !== except && it !in legs && it.telecomState != Call.STATE_DISCONNECTED }
    }

    internal fun owns(leg: CellularLeg) = leg.call?.let { legs[it] === leg } == true

    /** App-controlled service changes wait for all calls; role loss still invalidates readiness. */
    fun setPreferredDialerService(dialer: Boolean) {
        main.post {
            preferDialerService = dialer
            selectManagedService()
        }
    }

    internal fun canTap(leg: CellularLeg): Boolean = !closed && !leg.stopping && status.ready && service != null &&
        leg.call?.let { legs[it] === leg && it.telecomState == Call.STATE_ACTIVE && isCellular(it) } == true &&
        observed.keys.count { it.telecomState != Call.STATE_DISCONNECTED } == 1

    /** Like [canTap], for an outgoing call that is still dialing (early media). */
    internal fun canTapEarly(leg: CellularLeg): Boolean = !closed && !leg.stopping && status.ready && service != null &&
        leg.call?.let { legs[it] === leg && it.telecomState == Call.STATE_DIALING && isCellular(it) } == true &&
        observed.keys.count { it.telecomState != Call.STATE_DISCONNECTED } == 1

    internal fun acquireMute(leg: CellularLeg): Boolean {
        if (!canTap(leg)) return false
        val svc = service ?: return false
        return mute.acquire(leg, svc)
    }

    internal fun releaseMute(leg: CellularLeg) {
        mute.release(leg)
    }

    private fun reconcileCalls() {
        if (observed.keys.count { it.telecomState != Call.STATE_DISCONNECTED } > 1) {
            legs.values.toList().forEach { it.abortAudio("additional call makes telephony routing unsafe") }
        }
        legs.values.toList().filter { it.call?.let(::isCellular) != true }.forEach {
            it.abortAudio("call is outside the cellular gateway scope")
        }
    }

    private fun isCellular(call: Call): Boolean {
        val details = call.details
        if (details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED) ||
            details.hasProperty(Call.Details.PROPERTY_IS_EXTERNAL_CALL)) return false
        val account = details.accountHandle ?: return false
        // A managed VoIP ConnectionService can also appear in InCallService. Only SIM accounts
        // are eligible for the global modem tap, even if their handle uses the tel scheme.
        return runCatching { telecom.getPhoneAccount(account)?.hasCapabilities(
            android.telecom.PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION) == true }.getOrDefault(false)
    }

    private fun clearCalls(reason: String) {
        (legs.values + pending.map { it.leg }).distinct().forEach {
            runCatching { it.onServiceLost(reason) }.onFailure { log("call cleanup failed: ${it.javaClass.simpleName}") }
        }
        legs.clear()
        observed.forEach { (call, callback) -> runCatching { call.unregisterCallback(callback) } }
        observed.clear()
        // Retain cancelled placement matches until their existing timeout or a late call report.
        reportCalls()
    }

    private fun reportCalls() {
        val live = observed.keys.filter { it.telecomState != Call.STATE_DISCONNECTED }
        hasCalls = live.isNotEmpty() || pending.isNotEmpty()
        onCallsChanged?.invoke(CallSnapshot(live.size, live.any { it.telecomState == Call.STATE_RINGING },
            live.count { it in legs }, if (live.isEmpty()) "No cellular call" else
                live.joinToString { if (it in legs) "Gateway call: ${stateLabel(it.telecomState)}" else "Other call: ${stateLabel(it.telecomState)}" }))
    }

    private fun sameNumber(a: String, b: String): Boolean {
        val da = a.filter(Char::isDigit)
        val db = b.filter(Char::isDigit)
        if (da.isEmpty() || db.isEmpty()) return false
        val n = minOf(da.length, db.length, 8)
        return da.takeLast(n) == db.takeLast(n)
    }

    companion object {
        private const val PLACEMENT_TIMEOUT_MS = 10_000L

        @Volatile internal var current: CellularEndpoint? = null
        @Volatile private var service: GatewayInCallService? = null
        private val managedServices = LinkedHashMap<GatewayInCallService, Boolean>()
        private var preferDialerService = false

        val isInCallServiceBound: Boolean get() = service != null

        /** Current Telecom audio route of the cellular call (CallAudioState.ROUTE_*), or null. */
        @Suppress("DEPRECATION")
        val callRoute: Int? get() = service?.callAudioState?.route

        /**
         * Asks Telecom to move the cellular call to [route] (CallAudioState.ROUTE_*). Returns false
         * when no InCallService is bound or the route is not available right now.
         */
        fun setCallRoute(route: Int): Boolean {
            val s = service ?: return false
            @Suppress("DEPRECATION")
            val mask = s.callAudioState?.supportedRouteMask
            if (mask != null && mask and route == 0) return false
            return runCatching { s.setAudioRoute(route) }.isSuccess
        }
        val boundServiceDescription: String? get() = service?.serviceDescription

        internal fun attachManagedService(s: GatewayInCallService, dialer: Boolean) {
            managedServices[s] = dialer
            selectManagedService()
        }

        internal fun detachManagedService(s: GatewayInCallService) {
            managedServices.remove(s)
            detachService(s)
            selectManagedService()
        }

        private fun selectManagedService() {
            if (current?.hasCalls == true && service != null) return
            val candidate = managedServices.entries.lastOrNull { it.value == preferDialerService }?.key ?: return
            if (service === candidate) return
            attachService(candidate)
            // A standby service may already have reported calls while the old service was retained.
            // Reconcile them without claiming existing active calls as new gateway arrivals.
            candidate.calls.toList().forEach { current?.onCallAdded(candidate, it) }
        }

        /**
         * Enables or disables our InCallService component. Disabled, Telecom never binds us and the
         * phone behaves as if the app were not installed.
         */
        fun setCompanionComponentEnabled(context: Context, enabled: Boolean) {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, GatewayInCallService::class.java),
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }

        fun attachService(s: GatewayInCallService) {
            if (service === s) return
            if (service != null) current?.clearCalls("InCallService replaced")
            service = s
            current?.log("${s.serviceDescription} bound")
        }

        fun detachService(s: GatewayInCallService) {
            if (service !== s) return
            service = null
            current?.clearCalls("InCallService disconnected")
            current?.log("${s.serviceDescription} unbound")
        }

        private fun stateLabel(state: Int) = when (state) {
            Call.STATE_RINGING -> "incoming"
            Call.STATE_ACTIVE -> "active"
            Call.STATE_HOLDING -> "held"
            else -> "connecting"
        }
    }
}

data class CallSnapshot(val count: Int = 0, val incoming: Boolean = false, val owned: Int = 0,
    val summary: String = "No cellular call")
