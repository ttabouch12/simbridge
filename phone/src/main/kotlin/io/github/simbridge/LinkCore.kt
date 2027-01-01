package io.github.simbridge

import io.github.sparkcyf.voicesipagent.sip.DirectLinkKeys
import io.github.sparkcyf.voicesipagent.sip.LinkMux
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import io.github.sparkcyf.voicesipagent.sip.SipAccount
import io.github.sparkcyf.voicesipagent.sip.GatewayAlertKind
import io.github.sparkcyf.voicesipagent.sip.SipConfig
import io.github.sparkcyf.voicesipagent.sip.SipLog
import io.github.sparkcyf.voicesipagent.sip.SipUserAgent
import io.github.sparkcyf.voicesipagent.sip.SrtpMode
import io.github.sparkcyf.voicesipagent.opus.AndroidOpus
import io.github.sparkcyf.voicesipagent.sip.media.AudioCodec
import io.github.sparkcyf.voicesipagent.sip.TlsPinning
import io.github.sparkcyf.voicesipagent.sip.TlsSettings
import io.github.sparkcyf.voicesipagent.sip.TextMeta
import io.github.sparkcyf.voicesipagent.voice.CallLeg
import io.github.sparkcyf.voicesipagent.voice.HangupCause
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

enum class LinkState { NEEDS_PASSWORD, NO_WIFI, SEARCHING, CONNECTED }

data class LinkStatus(
    val state: LinkState,
    val host: String? = null,
    /** "hotspot" or "Wi-Fi". */
    val network: String? = null,
    val detail: String = "",
)

/** Everything this phone side does: find the SIM phone, stay registered, route calls and texts. */
class LinkCore(val context: Context) {
    val prefs = Prefs(context)
    val sims = SimCards(prefs)
    val store = MessageStore(context)
    private val seen = SeenIds(context)
    val contacts = Contacts(context)
    val notifier = Notifier(context, this)
    val control = PhoneControl(this)
    /** Texts in a browser on the LAN (off unless turned on in Settings). */
    val web by lazy { TextsWebServer(context, this) }

    private val _status = MutableStateFlow(LinkStatus(LinkState.SEARCHING))
    val status: StateFlow<LinkStatus> = _status

    @Volatile var ua: SipUserAgent? = null
        private set
    val legs = ConcurrentHashMap<String, CallLeg>()
    @Volatile var lastIncomingLeg: String? = null
    @Volatile private var activeCalls = 0

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val kicks = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var networkChanged = false
    private val discovery = Discovery(context, { !prefs.vpnOnly }) { verify = true; kick() }
    /** Something changed on the network: check that the SIM phone still answers where we think it is. */
    @Volatile private var verify = false
    private val direct = DirectClient(context)
    @Volatile private var curHost: String? = null
    private val bt = BtClient(context)
    private var btNext = 0L
    private var btPause = 10_000L
    /** Where the SIM phone answers right now. */
    val onSimPhonesHotspot: Boolean get() = curHost != null && curHost == discovery.wifiGateway()
    val linkHost: String? get() = curHost ?: prefs.lastHost
    private val onBt get() = LinkMux.isMuxHost(curHost)
    private var directNext = 0L
    private var directPause = 30_000L
    private var started = false

    private val sipLog = object : SipLog {
        override fun info(msg: String) = Log.i("sip: $msg")
        override fun warn(msg: String, t: Throwable?) {
            if (msg.contains("doesn't match the paired one") || t?.message?.contains("doesn't match the paired one") == true) keyMismatch = true
            Log.w("sip: $msg", t)
        }
    }

    @Synchronized fun start() {
        if (started) return
        started = true
        Telecom.register(context)
        discovery.start()
        watchNetwork()
        WakeKeeper.start(context)
        val startedAt = System.currentTimeMillis()
        // Nothing is on its way right after a start: texts still "sending" were cut off, so offer a retry.
        scope.launch(Dispatchers.IO) {
            store.failInterrupted(startedAt)
            WakeKeeper.scheduleTexts(context, store)
        }
        if (BuildConfig.PLAY) Demo.resume(this)
        scope.launch { connectLoop() }
        scope.launch { status.collect { offlineSince = if (it.state == LinkState.CONNECTED) 0 else offlineSince.takeIf { t -> t > 0 } ?: System.currentTimeMillis() } }
    }

    /** When the link was lost (0 = connected), so a short search doesn't look like a problem. */
    @Volatile var offlineSince = System.currentTimeMillis()
        private set

    private val power by lazy { context.getSystemService(android.os.PowerManager::class.java) }

    fun kick() { kicks.trySend(Unit); ua?.wake() }

    private val awake by lazy {
        context.getSystemService(android.os.PowerManager::class.java)
            .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "simbridge:link").apply { setReferenceCounted(false) }
    }

    /**
     * Keeps the CPU on for a moment. Timers stop while the phone sleeps, so without this a dropped
     * link stayed down until the next wake-up alarm, and calls in between never showed up here.
     */
    fun stayAwake(ms: Long) { runCatching { awake.acquire(ms) } }

    /** The app came to the front: check the link now instead of trusting the last known state. */
    fun checkNow() { verify = true; kick() }

    /** True when something answers at [host]:[port] within [ms]. */
    private fun answers(host: String, port: Int, ms: Int): Boolean =
        runCatching { java.net.Socket().use { it.connect(java.net.InetSocketAddress(host, port), ms) }; true }.getOrDefault(false)

    /**
     * The candidates that answer, in their order of preference. Asked all at once: one dead address
     * (the previous network's) no longer costs 7 seconds before the right one is tried.
     */
    private suspend fun reachable(all: List<Candidate>): List<Candidate> = kotlinx.coroutines.coroutineScope {
        all.map { c -> async(Dispatchers.IO) { c.takeIf { answers(c.host, c.port, 2_000) } } }.mapNotNull { it.await() }
    }

    /** Stores a pairing scanned from the SIM phone's QR code and connects to it. */
    fun pair(g: PairedGateway) {
        if (BuildConfig.PLAY) Demo.end(this)
        if (prefs.paired == null) prefs.setupOpen = true
        prefs.paired = g
        prefs.lastHost = null
        keyMismatch = false
        dropUa()
        discovery.restart()
        kick()
        Log.i("paired with gateway ${g.id} (key ${g.fingerprint.take(8)}…)")
    }

    fun unpair() {
        prefs.paired = null
        dropUa()
        kick()
    }

    @Volatile private var keyMismatch = false

    /** Wi-Fi Direct backup link on/off, on this phone and the SIM phone. */
    fun setDirectLink(on: Boolean) {
        prefs.directLink = on
        directNext = 0; directPause = 30_000L
        if (status.value.state == LinkState.CONNECTED) control.control("wifi-direct", on)
        if (!on) scope.launch { prefs.paired?.let { direct.leave(it) } }
        kick()
    }

    fun reconnect() {
        networkChanged = true
        discovery.restart()
        kick()
    }

    // ------------------------------------------------------------------ connection

    private suspend fun waitKick(ms: Long) { withTimeoutOrNull(ms) { kicks.receive() } }

    private suspend fun connectLoop() {
        var notReadySince = 0L
        var searchingSince = 0L
        while (true) {
            val pg = prefs.paired
            if (pg == null && BuildConfig.PLAY && Demo.on(this)) {
                _status.value = LinkStatus(LinkState.CONNECTED, network = "Wi-Fi")
                waitKick(60_000); continue
            }
            if (pg == null) {
                dropUa()
                _status.value = LinkStatus(LinkState.NEEDS_PASSWORD, detail =
                    context.getString(if (prefs.needsRepair) R.string.link_repair else R.string.link_pair))
                waitKick(60_000); continue
            }
            val cur = ua
            if (networkChanged && activeCalls == 0) {
                networkChanged = false
                if (cur != null) { Log.i("network changed: reconnecting"); dropUa() }
                continue
            }
            if (cur != null && verify && activeCalls == 0 && !onBt) {
                verify = false
                val host = curHost
                val port = pg.tlsPort
                // The SIM phone moved (other Wi-Fi, hotspot, new address): the old connection only
                // notices after minutes, so ask the address itself, twice, and search if it is silent.
                val gone = host != null && kotlinx.coroutines.withContext(Dispatchers.IO) { !answers(host, port, 1_500) && !answers(host, port, 2_500) }
                if (gone && ua === cur) { Log.i("the SIM phone no longer answers at $host: searching"); dropUa(); discovery.restart(); continue }
            }
            if (cur != null) {
                if (cur.status.ready) {
                    notReadySince = 0
                    publishConnected(cur)
                    // The SIM phone can leave the Wi-Fi without a goodbye. While the screen is on, ask it
                    // often: a dead link then shows in seconds instead of minutes.
                    if (withTimeoutOrNull(20_000) { kicks.receive() } == null && ua === cur && activeCalls == 0 && power.isInteractive) cur.wake()
                    if (onBt && ua === cur && activeCalls == 0 && betterThanBt(pg)) { Log.i("a faster link than Bluetooth is there: moving to it"); dropUa() }
                    if (ua === cur && activeCalls == 0 && curHost?.let(DirectLinkKeys::isDirectAddress) == true && onSameWifi(pg)) {
                        Log.i("both phones are on the same Wi-Fi again: leaving Wi-Fi Direct"); dropUa()
                    }
                    continue
                }
                // Lost registration (SIM phone rebooted, moved address...). Give it a moment, then rediscover.
                if (notReadySince == 0L) notReadySince = System.currentTimeMillis()
                if (System.currentTimeMillis() - notReadySince < 6_000 || activeCalls > 0) { waitKick(3_000); continue }
                Log.i("registration lost: searching again")
                dropUa()
                notReadySince = 0
            }
            val remoteHost = prefs.remoteHost
            val candidates = if (prefs.vpnOnly) {
                if (!discovery.canReachOverVpn(remoteHost)) {
                    _status.value = LinkStatus(LinkState.NO_WIFI, detail = context.getString(R.string.link_no_vpn))
                    waitKick(30_000); continue
                }
                listOf(Candidate(remoteHost, pg.tlsPort, "remote"))
            } else if (discovery.onWifi()) {
                discovery.candidates(pg.id, pg.tlsPort, prefs.lastHost, remoteHost)
            } else if (discovery.canReachOverVpn(remoteHost)) {
                listOf(Candidate(remoteHost, pg.tlsPort, "remote"))
            } else {
                // Our own Wi-Fi is gone: a radio busy with the direct link can keep failing to join it again.
                direct.leave(pg)
                if (tryBluetooth(pg)) continue
                val btOff = prefs.btLink && !BuildConfig.PLAY && !bt.on
                _status.value = LinkStatus(LinkState.NO_WIFI, detail = context.getString(if (btOff) R.string.link_bt_off else R.string.link_no_wifi))
                waitKick(if (prefs.btLink && bt.usable(prefs.btAddr)) (btNext - System.currentTimeMillis()).coerceIn(1_000, 30_000) else 30_000); continue
            }
            _status.value = LinkStatus(LinkState.SEARCHING, detail = context.getString(R.string.link_looking))
            val gw = discovery.wifiGateway()
            // Already in the SIM phone's Wi-Fi Direct group: try it after the normal network, so the
            // phones move back to plain Wi-Fi (and the group can go) when they meet there again.
            val inGroup = if (prefs.directLink && !prefs.vpnOnly) direct.ownerAddress(pg) else null
            if (searchingSince == 0L) searchingSince = System.currentTimeMillis()
            val searchedMs = System.currentTimeMillis() - searchingSince
            val answering = reachable((candidates + listOfNotNull(inGroup?.let { Candidate(it, pg.tlsPort, "direct") })).distinctBy { it.host })
            for (c in answering) {
                keyMismatch = false   // only this attempt's own answer counts
                val u = newUa(c.host, c.port, pg)
                if (awaitReady(u, 7_000)) {
                    ua = u
                    searchingSince = 0
                    curHost = c.host
                    // lastHost is where everything else (speed test, screen, backups) reaches the SIM phone.
                    prefs.lastHost = c.host
                    if (!DirectLinkKeys.isDirectAddress(c.host)) direct.leave(pg)
                    directPause = 30_000L
                    control.onConnected()
                    scope.launch(Dispatchers.IO) { sendDueScheduled() }
                    Log.i("connected to SIM phone at ${c.host}:${c.port} (${c.via})")
                    publishConnected(u, c.host == gw)
                    break
                }
                Log.i("no SIM phone at ${c.host}:${c.port} (${c.via}): ${u.status.detail}")
                if (u.status.detail.contains("403") || u.status.detail.contains("401")) {
                    _status.value = LinkStatus(LinkState.NEEDS_PASSWORD, c.host, detail = context.getString(R.string.link_rejected))
                } else if (keyMismatch) {
                    _status.value = LinkStatus(LinkState.NEEDS_PASSWORD, c.host, detail = context.getString(R.string.link_key_changed))
                }
                Thread { u.stop(500) }.start()
            }
            // On a Wi-Fi where the SIM phone isn't: Bluetooth first, it takes a few seconds and looking for a
            // Wi-Fi Direct group half a minute. Once connected, [betterThanBt] moves to Wi-Fi Direct if it can.
            if (ua == null && searchedMs > 10_000 && discovery.onWifi() && tryBluetooth(pg)) { searchingSince = 0; continue }
            // Different networks (this phone on another Wi-Fi): join the SIM phone's Wi-Fi Direct
            // group. Only with a working Wi-Fi of our own, so this phone keeps its internet; with
            // no Wi-Fi at all the SIM phone's hotspot is the better link.
            // Not in the first seconds: the SIM phone is often just changing networks, and looking for
            // a Wi-Fi Direct group keeps the radio busy.
            if (ua == null && searchedMs > 10_000 && prefs.directLink && !prefs.vpnOnly && inGroup == null && discovery.onWifi() && !discovery.onBluetooth()
                && System.currentTimeMillis() >= directNext) {
                _status.value = LinkStatus(LinkState.SEARCHING, detail = context.getString(R.string.link_direct))
                val tried = answering.map { it.host }
                val host = kotlinx.coroutines.coroutineScope {
                    val join = async { direct.join(pg) }
                    // Stop looking as soon as the SIM phone shows up on the normal network.
                    while (join.isActive) {
                        delay(2_000)
                        if (reachable(discovery.candidates(pg.id, pg.tlsPort, prefs.lastHost, remoteHost).filter { it.host !in tried }).isNotEmpty()) { join.cancel(); break }
                    }
                    if (join.isCancelled) null else join.await()
                }
                if (host != null) {
                    Log.i("direct link: joined, SIM phone at $host")
                    directPause = 30_000L
                    continue   // next round tries it first
                }
                directNext = System.currentTimeMillis() + directPause
                directPause = minOf(directPause * 2, 5 * 60_000L)
            }
            // Quick retries at first (a restart or a network change), then calmer.
            if (ua == null) waitKick(if (searchedMs < 60_000) 3_000 else 15_000)
        }
    }

    /** Connects over Bluetooth when it is set up and the SIM phone is near. Tries less often while it isn't. */
    private suspend fun tryBluetooth(pg: PairedGateway): Boolean {
        if (BuildConfig.PLAY || !prefs.btLink || prefs.vpnOnly || System.currentTimeMillis() < btNext || !bt.usable(prefs.btAddr)) return false
        _status.value = LinkStatus(LinkState.SEARCHING, detail = context.getString(R.string.link_looking))
        val m = kotlinx.coroutines.withContext(Dispatchers.IO) { bt.connect(prefs.btAddr, setOf(pg.tlsPort, LinkMux.SPEED_PORT)) { kick() } }
        if (m != null) {
            val u = newUa(LinkMux.HOST, pg.tlsPort, pg, m)
            if (awaitReady(u, 10_000)) {
                ua = u
                curHost = LinkMux.HOST
                btPause = 10_000L
                control.onConnected()
                scope.launch(Dispatchers.IO) { sendDueScheduled() }
                Log.i("connected to SIM phone over Bluetooth")
                publishConnected(u)
                return true
            }
            Log.i("no SIM phone over Bluetooth: ${u.status.detail}")
            Thread { u.stop(500); bt.close() }.start()
        }
        btNext = System.currentTimeMillis() + btPause
        btPause = minOf(btPause * 2, 5 * 60_000L)
        return false
    }

    /** While on Wi-Fi Direct: does the SIM phone answer on the normal network again (not through a VPN)? */
    private suspend fun onSameWifi(pg: PairedGateway): Boolean {
        if (!discovery.onWifi()) return false
        val found = reachable(discovery.candidates(pg.id, pg.tlsPort, prefs.lanHost.ifEmpty { null })
            .filter { !DirectLinkKeys.isDirectAddress(it.host) && it.host != prefs.remoteHost }).firstOrNull() ?: return false
        prefs.lastHost = found.host   // the search starts there
        return true
    }

    /** While on Bluetooth: is the SIM phone reachable over Wi-Fi again, or over Wi-Fi Direct? */
    private suspend fun betterThanBt(pg: PairedGateway): Boolean {
        if (!discovery.onWifi()) return false
        if (onSameWifi(pg)) return true
        if (reachable(discovery.candidates(pg.id, pg.tlsPort, prefs.lastHost, prefs.remoteHost)).isNotEmpty()) return true
        if (!prefs.directLink || System.currentTimeMillis() < directNext) return false
        val host = direct.join(pg)
        directNext = System.currentTimeMillis() + directPause
        directPause = minOf(directPause * 2, 5 * 60_000L)
        return host != null
    }

    private fun publishConnected(u: SipUserAgent, hotspot: Boolean? = null) {
        val host = curHost ?: prefs.lastHost
        val onHotspot = hotspot ?: (host != null && host == discovery.wifiGateway())
        val network = when {
            LinkMux.isMuxHost(host) -> "Bluetooth"
            DirectLinkKeys.isDirectAddress(host) -> "Wi-Fi Direct"
            discovery.isVpnAddress(u.tlsClientLocalAddress) -> "VPN"
            discovery.onBluetooth() -> "Bluetooth"
            onHotspot -> "hotspot"
            else -> "Wi-Fi"
        }
        val s = LinkStatus(LinkState.CONNECTED, host, network)
        if (_status.value != s) _status.value = s
    }

    private suspend fun awaitReady(u: SipUserAgent, ms: Long): Boolean {
        if (u.status.ready) return true
        val d = CompletableDeferred<Boolean>()
        val l = io.github.sparkcyf.voicesipagent.voice.EndpointStatusListener { _, st ->
            if (st.ready) d.complete(true)
            else if (st.detail.startsWith("registration failed") || st.detail == "unreachable") d.complete(false)
        }
        u.addStatusListener(l)
        if (u.status.ready) d.complete(true)
        val ok = withTimeoutOrNull(ms) { d.await() } ?: false
        u.removeStatusListener(l)
        return ok
    }

    private fun newUa(host: String, port: Int, pg: PairedGateway, mux: LinkMux? = null): SipUserAgent = SipUserAgent(
        SipConfig(
            account = SipAccount(server = host, port = port, username = prefs.user, password = pg.password,
                domain = host, displayName = "Phone"),
            localPort = 0,
            // Over TLS the CRLF keep-alive notices a dead link, so registration can be lazy (battery).
            registerExpiresSec = 600,
            keepAliveSec = 60,
            userAgent = "SimBridge/2.0",
            rtpTimeoutMs = 20_000,
            ringTimeoutMs = 90_000,
            acceptOnlyFromServer = true,
            tls = TlsSettings(TlsPinning.clientContext(pg.fingerprint), 0),
            srtp = SrtpMode.REQUIRED,
            // HD voice first (16 kHz linear PCM); G.711 if the gateway has it turned off.
            // Over Bluetooth that stutters: Opus, or if either phone can't, the same HD sound in half the data.
            codecs = listOf(if (mux != null) AudioCodec.PCMU_16K else AudioCodec.L16_16K, AudioCodec.PCMU),
            opus = if (mux != null) AndroidOpus.prepare() else null,
            rtpPortRange = if (mux != null) LinkMux.CLIENT_RTP else 10000..20000,
            onMedia = mux?.let { it::media },
        ),
        sipLog,
    ).apply {
        setIncomingCallHandler { leg -> onIncomingCall(leg) }
        incomingMessageHandler = { number, name, text, meta ->
            onIncomingText(number, name, text, meta.sim ?: 0, meta.ref, meta.gatewayAlert)
            true
        }
        controlHandler = { json, _ -> control.handle(json) }
        // Only the agent in use: a failing attempt would wake the search again in a tight loop.
        addStatusListener { u, st -> if (u === ua) { if (!st.ready) stayAwake(30_000); kick() } }
        start()
    }

    private fun dropUa() {
        val u = ua ?: return
        ua = null
        val m = if (onBt) bt.mux else null
        curHost = null
        Thread { u.stop(1000); m?.close() }.start()
    }

    private fun watchNetwork() {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            private var lastKey: String? = null
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                // IPv4 only: IPv6 adds and rotates addresses by itself, which cut a working link.
                val v4 = lp.linkAddresses.map { it.address }.filterIsInstance<java.net.Inet4Address>()
                if (v4.isEmpty() && lastKey?.startsWith(network.toString()) == true) return
                val key = network.toString() + v4.joinToString { it.hostAddress ?: "" }
                if (key != lastKey) {
                    if (lastKey != null) { networkChanged = true; discovery.restart() }
                    lastKey = key
                    stayAwake(30_000)
                    kick()
                }
            }
            override fun onLost(network: Network) {
                lastKey = null
                networkChanged = true
                stayAwake(30_000)
                kick()
            }
        })
    }

    // ------------------------------------------------------------------ calls

    private fun onIncomingCall(leg: CallLeg) {
        stayAwake(10_000)   // until Android shows the call and keeps the phone awake itself
        legs[leg.id] = leg
        lastIncomingLeg = leg.id
        val number = leg.remote.number ?: ""
        // Quiet hours: only VIP contacts ring; the others go on to voicemail or a missed call.
        if (Quiet.now(prefs) && !prefs.isVip(number)) {
            Log.i("quiet hours: call not rung")
            legs.remove(leg.id)
            leg.hangup(HangupCause.BUSY)
            return
        }
        // Not ringing yet: the SIM phone is told "ringing" only once Android shows the call
        // (GatewayConnection.ringOnce). Telling it earlier made the SIM phone's answering
        // machine pick up calls that never appeared on this phone.
        Log.i("incoming call relayed by the SIM phone")
        val tm = context.getSystemService(TelecomManager::class.java)
        val inner = Bundle().apply { putString(Telecom.EXTRA_LEG, leg.id) }
        val extras = Bundle().apply {
            putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, Uri.fromParts("tel", number, null))
            putBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS, inner)
        }
        val target = Telecom.usable(context, leg.remote.sim)
        runCatching { tm.addNewIncomingCall(target, extras) }.onFailure {
            Log.w("telecom: can't ring (is the SIM phone calling account turned on?)", it)
            legs.remove(leg.id)
            leg.hangup(HangupCause.UNAVAILABLE)
            notifier.callAccountOff()
        }
    }

    fun onCallActive() { activeCalls = legs.size }
    fun onCallEnded() { activeCalls = legs.size }

    // ------------------------------------------------------------------ texts

    /** A text that reached this phone's own SIM (only when it has one and SimBridge is the SMS app). */
    fun onLocalSms(from: String, body: String) {
        val time = System.currentTimeMillis()
        val id = store.add(from, body, outgoing = false, status = Msg.RECEIVED, time = time)
        SystemSms.insert(context, from, body, time, outgoing = false)?.let { store.setSystemId(id, it) }
        notifier.showMessages(MessageStore.keyOf(from), from)
    }

    /** Also used by adb tests (ControlReceiver op "test-in"). */
    fun onIncomingText(number: String?, name: String?, text: String, sim: Int = 0, id: String? = null,
                       gatewayAlert: GatewayAlertKind? = null) {
        // Same id = a resend of a text that already arrived (its confirmation was lost on the way).
        if (id != null && !seen.add(id)) { Log.i("resent text dropped"); return }
        if (number != "gateway" && prefs.isBlocked(number)) { Log.i("text from a blocked number dropped"); return }
        val address = when {
            number.isNullOrBlank() || number == "sms" -> name ?: "Unknown"
            number == "app" -> name ?: "App"   // a notification forwarded from an app on the SIM phone
            number == "gateway" -> GATEWAY_CONVERSATION
            else -> number
        }
        // Old gateways send no id: there, the same text again within minutes is taken for a resend.
        if (id == null && store.isRecentDuplicate(address, text)) { Log.i("duplicate text dropped"); return }
        val rule = if (number == "gateway" || number == "app") null
            else Rules.decide(prefs, address, contacts.lookup(address)?.name, text, sim)
        if (rule?.action == Rules.Action.BLOCK) { Log.i("text dropped by a rule"); return }
        val time = System.currentTimeMillis()
        val alert = if (number == "gateway") gatewayAlert ?: GatewayAlertKind.OTHER else null
        val msgId = store.add(address, text, outgoing = false, status = Msg.RECEIVED, time = time, sim = sim, gatewayAlert = alert)
        if (number != "gateway" && number != "app") mirror(msgId, address, text, time, outgoing = false)
        if (prefs.otpCopy) Otp.find(text)?.let { Otp.copy(context, it) }
        val key = MessageStore.keyOf(address)
        when (rule?.action) {
            Rules.Action.ARCHIVE -> { store.setArchived(setOf(key), true); Log.i("text archived (${rule.why})") }
            Rules.Action.SILENT -> notifier.showMessages(key, address, silent = true)
            else -> notifier.showMessages(key, address, newGatewayAlert = alert)
        }
    }

    private fun mirror(id: Long, address: String, text: String, time: Long, outgoing: Boolean) {
        if (!prefs.mirrorToSystem && !isDefaultSmsApp(context)) return
        SystemSms.insert(context, address, text, time, outgoing)?.let { store.setSystemId(id, it) }
    }

    /** A picture or group message relayed by the SIM phone. */
    fun onIncomingMms(o: org.json.JSONObject) {
        val from = o.optString("from").ifBlank { null }
        if (prefs.isBlocked(from)) { Log.i("picture message from a blocked number dropped"); return }
        val people = o.optJSONArray("participants")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        val address = if (people.size > 1) Group.address(people) else people.firstOrNull() ?: from ?: "Unknown"
        val files = Mms.saveIncoming(context, o.optJSONArray("parts"))
        val text = listOfNotNull(o.optString("subject").ifBlank { null }, o.optString("text").ifBlank { null }).joinToString("\n")
        val id = store.add(address, text, outgoing = false, status = Msg.RECEIVED, time = o.optLong("at", System.currentTimeMillis()),
            sim = o.optInt("sim", 0), att = MmsInfo(if (Group.isGroup(address)) from else null, files).toJson())
        Log.i("picture message: ${files.size} file(s)${if (Group.isGroup(address)) ", group" else ""} (#$id)")
        notifier.showMessages(MessageStore.keyOf(address), address)
    }

    /** Sends a picture and/or group message through the SIM phone (MMS). */
    fun sendMms(address: String, text: String, files: List<Attachment>, sim: Int = simFor(address)): Long {
        val id = store.add(address, text, outgoing = true, status = Msg.SENDING, sim = sim, att = MmsInfo(null, files).toJson())
        deliverMms(id, address, text, files, sim)
        return id
    }

    private fun deliverMms(id: Long, address: String, text: String, files: List<Attachment>, sim: Int) {
        if (BuildConfig.PLAY && Demo.on(this)) { Demo.deliver(this, id, address); return }
        val to = if (Group.isGroup(address)) Group.members(address) else listOf(address)
        val ok = control.sendMms(to, text, Mms.partsJson(context, files), "m$id", sim)
        if (!ok) { store.setStatus(id, Msg.FAILED); kick() }
    }

    /** Deletes a conversation here and its copies in the system Messages app. */
    fun deleteConversation(key: String) {
        store.attachmentsIn(key).forEach { Mms.deleteFiles(context, it) }
        SystemSms.delete(context, store.deleteConversation(key))
    }

    /** Deletes single messages here, their files, and their copies in the system Messages app. */
    fun deleteMessages(ids: Collection<Long>) {
        val sys = ids.mapNotNull { store.systemId(it) }
        store.deleteMessages(ids).forEach { if (it.att.isNotBlank()) Mms.deleteFiles(context, it.att) }
        SystemSms.delete(context, sys)
    }

    /** Sends the scheduled texts that are due. Waits while the SIM phone is out of reach. */
    @Synchronized fun sendDueScheduled() {
        if (status.value.state != LinkState.CONNECTED) return
        store.scheduled(System.currentTimeMillis()).forEach { s ->
            store.unschedule(s.id)
            sendText(s.address, s.body, if (s.sim > 0) s.sim else simFor(s.address))
            Log.i("scheduled text sent")
        }
    }

    /**
     * Marks a conversation read here and in the system Messages app. [share]: also tell the other
     * main phones (through the SIM phone), so their notification for it goes away too.
     */
    fun markRead(key: String, share: Boolean = true) {
        SystemSms.markRead(context, store.markRead(key))
        if (share) control.shareRead(key)
    }

    /** Another main phone read this conversation: mark it read and clear its notification here. */
    fun readElsewhere(key: String) {
        if (key.isBlank()) return
        markRead(key, share = false)
        notifier.cancel(key)
    }

    /** Sends a text through the SIM phone. Returns the new message id. */
    /** SIM to send a text on: the line the conversation last came in on, else the chosen default. */
    fun simFor(address: String): Int {
        if ((control.status.value?.sims?.size ?: 0) < 2) return 0
        return store.lastIncomingSim(MessageStore.keyOf(address)) ?: prefs.outgoingSim
    }

    fun sendText(address: String, text: String, sim: Int = simFor(address)): Long {
        if (Group.isGroup(address)) return sendMms(address, text, emptyList(), sim)   // group texts are MMS
        val id = store.add(address, text, outgoing = true, status = Msg.SENDING, sim = sim)
        deliver(id, address, text, sim)
        return id
    }

    fun retry(msg: Msg) {
        store.setStatus(msg.id, Msg.SENDING)
        val files = MmsInfo.parse(msg.att)?.files.orEmpty()
        if (files.isNotEmpty() || Group.isGroup(msg.address)) deliverMms(msg.id, msg.address, msg.body, files, msg.sim)
        else deliver(msg.id, msg.address, msg.body, msg.sim)
    }

    /** Block rules changed in the UI. */
    fun blockRulesChanged() = control.pushBlockRules()

    private fun deliver(id: Long, address: String, text: String, sim: Int) {
        if (BuildConfig.PLAY && Demo.on(this)) { Demo.deliver(this, id, address); return }
        val u = ua
        if (u == null || !u.status.ready) { store.setStatus(id, Msg.FAILED); kick(); return }
        // The ref brings back "sent" and "delivered" reports for this message.
        u.sendMessageTo(address, text, TextMeta(ref = "m$id", sim = sim.takeIf { it > 0 })) { code ->
            val ok = code != null && code in 200..299
            if (ok) store.advanceStatus(id, Msg.SENT) else store.setStatus(id, Msg.FAILED)
            if (ok) mirror(id, address, text, System.currentTimeMillis(), outgoing = true)
            if (code == null || code !in 200..299) Log.w("text not accepted by the SIM phone (${code ?: "timeout"})")
        }
    }
}
