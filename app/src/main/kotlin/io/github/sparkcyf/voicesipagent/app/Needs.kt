package io.github.sparkcyf.voicesipagent.app

import io.github.sparkcyf.voicesipagent.privileged.CallAccess
import io.github.sparkcyf.voicesipagent.privileged.ShizukuConnector.State

/**
 * Something the user has to do on this phone, the most important first. [urgent]: calls or texts
 * don't reach the main phone until it is done, so the first page turns red.
 */
enum class Need(val urgent: Boolean) {
    RESTRICTED(true), SHIZUKU_MISSING(true), SHIZUKU_OFF(true), SHIZUKU_ASK(true), SHIZUKU_ERROR(true),
    PERMISSIONS(true), NO_SIM(true), DIALER(true), CALLS(true), AUDIO(true), ECHO_TEST(true),
    PAIR(true), NETWORK(true), MAIN_AWAY(true), SERVER(true), DIALER_STUCK(true), OTHER(true),
    DIALER_WAIT(false), MORE_PERMISSIONS(false), BACKGROUND(false), BATTERY(false),
}

/** What [needs] looks at, apart from the runtime's own health. */
data class Facts(
    val h: HealthState,
    val play: Boolean = false,
    val shizukuInstalled: Boolean = true,
    /** The permissions for calls and texts, and all of them. */
    val phonePermissions: Boolean = true,
    val allPermissions: Boolean = true,
    /** Active SIM cards; null when this app may not look. */
    val sims: Int? = 1,
    val serverMode: Boolean = true,
    val paired: Boolean = true,
    val network: Boolean = true,
    val keepDialer: Boolean = false,
    /** Battery use is set to Restricted. */
    val restricted: Boolean = false,
    /** Android doesn't stop this app to save battery. */
    val background: Boolean = true,
    val batteryLow: Boolean = false,
    /** Started or switched on seconds ago: Shizuku may still be answering. */
    val young: Boolean = false,
    /** Started or switched on less than a minute ago: the main phone may still be on its way. */
    val waiting: Boolean = false,
) {
    /** Nothing is wrong yet, but it isn't working yet either. */
    val starting: Boolean get() = h.takeover && !h.cellularReady && (young || h.shizuku == State.BINDING || (waiting && !h.sip.ready) ||
        (h.shizuku == State.CONNECTED && h.privileged == null && h.privilegedDetail.isBlank()))
}

fun needs(f: Facts): List<Need> = buildList {
    val h = f.h
    val changing = h.dialerChangePending || h.dialerChangeRunning
    if (f.restricted) add(Need.RESTRICTED)
    if (!h.takeover) {
        if (changing) add(Need.DIALER_WAIT) else if (h.holdsDialer && !f.keepDialer || h.dialerChangeFailed) add(Need.DIALER_STUCK)
        return@buildList
    }
    val connected = h.shizuku == State.CONNECTED
    when (h.shizuku) {
        State.CONNECTED, State.BINDING -> Unit
        State.PERMISSION_REQUIRED, State.PERMISSION_DENIED -> add(Need.SHIZUKU_ASK)
        State.ERROR -> if (!f.young) add(Need.SHIZUKU_ERROR)
        State.STOPPED, State.SHIZUKU_NOT_RUNNING -> if (!f.shizukuInstalled) add(Need.SHIZUKU_MISSING) else if (!f.young) add(Need.SHIZUKU_OFF)
    }
    // In the GitHub edition Shizuku gives the permissions, so they are only missing after its setup ran.
    val checked = connected && h.privileged != null
    if (!f.phonePermissions && (f.play || checked)) add(Need.PERMISSIONS)
    if (f.sims == 0) add(Need.NO_SIM)
    if (h.effectiveCallAccess == CallAccess.DIALER && !h.holdsDialer) { if (!changing) add(Need.DIALER) }
    else if (checked && !h.callAccessReady && f.phonePermissions) add(Need.CALLS)
    if (checked && !h.audioReady) add(Need.AUDIO)
    if (h.loopbackTest) add(Need.ECHO_TEST)
    else if (!h.sip.ready) when {
        !f.serverMode -> if (!f.waiting) add(Need.SERVER)
        !f.paired -> add(Need.PAIR)
        !f.network -> add(Need.NETWORK)
        !f.waiting -> add(Need.MAIN_AWAY)
    }
    if (none { it.urgent } && !h.cellularReady && !f.starting && !changing) add(Need.OTHER)
    if (changing) add(Need.DIALER_WAIT)
    if (f.play && f.phonePermissions && !f.allPermissions) add(Need.MORE_PERMISSIONS)
    if (!f.background && (f.play || checked)) add(Need.BACKGROUND)
    if (f.batteryLow) add(Need.BATTERY)
}
