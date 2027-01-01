package io.github.simbridge

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager

/**
 * The calling accounts, named after the SIMs. Once enabled (Phone app > Settings > Calling accounts),
 * Google's Phone app rings for SIM calls with its own call screen, logs them in its history, shows
 * contact names, and dials out through the SIM phone from its keypad.
 */
object Telecom {
    const val EXTRA_LEG = "io.github.simbridge.LEG"
    /** Outgoing call: the SIM slot to use, whatever account the call is on. */
    const val EXTRA_SIM = "io.github.simbridge.SIM"

    /**
     * Tablets and other devices without Google's Phone app: SimBridge runs its own call screen
     * (a self-managed account, like WhatsApp's). Phones keep the account in the Phone app, unless
     * the user chose otherwise: some tablet ROMs claim to be phones but offer no calling accounts.
     */
    fun selfManaged(context: Context): Boolean = LinkApp.core(context).prefs.ownCallScreen || noPhoneApp(context)

    /** Switches between SimBridge's own call screen and the account in the Phone app. */
    fun setOwnCallScreen(context: Context, on: Boolean) {
        LinkApp.core(context).prefs.ownCallScreen = on
        register(context)
    }

    /** This device can't ring through a Phone app at all. */
    fun noPhoneApp(context: Context): Boolean {
        // Asked on every notification and screen: keep the answer for 30 s (the dialer rarely changes).
        val now = android.os.SystemClock.elapsedRealtime()
        cachedSelf?.let { if (now - cachedAt < 30_000) return it }
        return runCatching {
            !voiceCapable(context.getSystemService(android.telephony.TelephonyManager::class.java)) ||
                context.getSystemService(TelecomManager::class.java).defaultDialerPackage == null
        }.getOrDefault(false).also { cachedSelf = it; cachedAt = now }
    }
    @Volatile private var cachedSelf: Boolean? = null
    @Volatile private var cachedAt = 0L

    fun handle(context: Context) =
        PhoneAccountHandle(ComponentName(context, GatewayConnectionService::class.java), if (selfManaged(context)) "simbridge-app" else "simbridge")

    /**
     * Calls [number] through the SIM phone: SimBridge's own screen on tablets, the Phone app otherwise.
     * [sim]: the slot to call with, 0 = ask when there are two; null = as chosen in the settings.
     */
    fun call(context: Context, number: String, sim: Int? = null) {
        val core = LinkApp.core(context)
        if (BuildConfig.PLAY && Demo.on(core)) { Demo.dial(number); return }
        val sims = core.sims.all.value
        val slot = (sim ?: core.prefs.callSim).takeIf { c -> sims.size > 1 && sims.any { it.slot == c } } ?: 0
        // The SIM goes along, in case the call has to run on another account.
        val extras = android.os.Bundle().apply { if (slot > 0) putInt(EXTRA_SIM, slot) }
        if (!selfManaged(context)) {
            val granted = context.checkSelfPermission(android.Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED
            val i = android.content.Intent(if (granted) android.content.Intent.ACTION_CALL else android.content.Intent.ACTION_DIAL,
                android.net.Uri.fromParts("tel", number, null)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            // No SIM chosen: Android asks, or uses the user's default calling account.
            if (slot > 0 && isEnabled(context)) i.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, usable(context, slot))
                .putExtra(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, extras)
            runCatching { context.startActivity(i) }
            return
        }
        if (sims.size > 1 && slot == 0) {
            // Nobody else asks here. From a notification there is no screen to ask on: the SIM phone's default.
            activity(context)?.let { a ->
                android.app.AlertDialog.Builder(a).setTitle(R.string.sim_pick)
                    .setItems(sims.map { it.label }.toTypedArray()) { _, i -> call(a, number, sims[i].slot) }.show()
                return
            }
        }
        register(context)
        runCatching {
            context.getSystemService(TelecomManager::class.java).placeCall(android.net.Uri.fromParts("tel", number, null),
                android.os.Bundle().apply {
                    putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle(context))
                    putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, extras)
                })
        }.onSuccess { CallActivity.open(context) }.onFailure { Log.w("telecom: can't place call", it) }
    }

    private fun activity(c: Context): android.app.Activity? =
        generateSequence(c) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()

    private fun account(context: Context, id: Int) =
        PhoneAccountHandle(ComponentName(context, GatewayConnectionService::class.java), if (id == SimNames.PLAIN) "simbridge" else "simbridge-$id")

    /** The calling account of the SIM in slot [sim] (see [SimNames.accountOf]); the plain one when it is 0 / null. */
    fun handle(context: Context, sim: Int?): PhoneAccountHandle =
        if (selfManaged(context)) handle(context)
        else account(context, SimNames.accountOf(sim ?: 0, LinkApp.core(context).sims.all.value.map { it.slot }))

    /** The SIM slot an account stands for, by its id (also as Android's call log keeps it); 0 = can't say. */
    fun slotOf(context: Context, id: String?): Int =
        if (id == "simbridge") LinkApp.core(context).sims.all.value.map { it.slot }.takeIf { it.size > 1 }?.min() ?: 0
        else id?.takeIf { it.startsWith("simbridge-") }?.removePrefix("simbridge-")?.toIntOrNull() ?: 0

    /**
     * An account that rings or dials right now, best first: the SIM's own, the plain one, any other. A
     * call on the wrong account shows the wrong name, a call on one that is turned off doesn't ring.
     */
    fun usable(context: Context, sim: Int?): PhoneAccountHandle {
        if (selfManaged(context)) return handle(context)
        val on = turnedOn(context).orEmpty()
        return on.firstOrNull { it == handle(context, sim) } ?: on.firstOrNull { it == handle(context) } ?: on.firstOrNull() ?: handle(context)
    }

    private val SLOTS = 1..4
    /** What each account was last registered as in this process; empty = removed. */
    private val written = HashMap<String, String>()

    /**
     * Brings the calling accounts in line with the SIM phone's SIMs and their names: one per SIM, so
     * the Phone app asks which one to use when there are two.
     *
     * An account is always replaced under its id, never removed first: Android then keeps it turned on
     * and keeps it as the default. Removed and added again it counts as new, and is turned off.
     */
    @Synchronized fun register(context: Context) {
        // The demo's SIMs are no calling accounts.
        if (BuildConfig.PLAY && Demo.on(LinkApp.core(context))) return
        if (selfManaged(context)) {
            // Android shows the app's name for such an account, whatever its label: only our own screens can name the SIM.
            put(context, handle(context), "SimBridge", 1)
            (listOf(SimNames.PLAIN) + SLOTS).forEach { drop(context, account(context, it)) }
            return
        }
        val sims = LinkApp.core(context).sims.all.value
        if (sims.isEmpty()) put(context, handle(context), "SimBridge", 1)
        for (s in sims) put(context, handle(context, s.slot), s.label, s.slot, s.card.number)
        drop(context, PhoneAccountHandle(handle(context).componentName, "simbridge-app"))
        // No SIM known yet (new pairing, first start of this version): leave the other accounts alone.
        if (sims.isEmpty()) return
        val want = sims.map { handle(context, it.slot) }
        val on = turnedOn(context).orEmpty()
        for (slot in SLOTS) {
            val h = account(context, slot)
            if (h in want) continue
            // The user turned on this one but not the plain one: without it no call would ring. It goes once the plain one is on.
            val s = sims.firstOrNull { it.slot == slot } ?: sims.first()
            if (h in on && on.none { it in want }) put(context, h, s.label, slot, s.card.number) else drop(context, h)
        }
    }

    private fun put(context: Context, h: PhoneAccountHandle, label: String, slot: Int, number: String = "") {
        // "SimBridge" is in the second line, so it can still be found in Android's list of calling accounts.
        val about = if (number.isNotBlank()) "$number · SimBridge" else context.getString(R.string.acct_through)
        val now = "$slot\n$label\n$about"
        if (written[h.id] == now) return
        val color = if (slot == 2) 0xFF188038.toInt() else 0xFF1A73E8.toInt()
        val account = PhoneAccount.builder(h, label)
            .setCapabilities(if (h.id == "simbridge-app") SELF_MANAGED else PhoneAccount.CAPABILITY_CALL_PROVIDER)
            .setShortDescription(about)
            .setSupportedUriSchemes(listOf(PhoneAccount.SCHEME_TEL))
            .setIcon(Icon.createWithResource(context, R.drawable.ic_link).setTint(color))
            .setHighlightColor(color)
            .build()
        runCatching { context.getSystemService(TelecomManager::class.java).registerPhoneAccount(account) }
            .onSuccess { written[h.id] = now; Log.i("telecom: account ${h.id} registered") }
            .onFailure { Log.w("telecom: register ${h.id} failed", it) }
    }

    private fun drop(context: Context, h: PhoneAccountHandle) {
        if (written[h.id] == "") return
        runCatching { context.getSystemService(TelecomManager::class.java).unregisterPhoneAccount(h) }.onSuccess { written[h.id] = "" }
    }

    /** Our accounts the user turned on: the ones Telecom lists as call-capable. Null without READ_PHONE_STATE. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun turnedOn(context: Context): List<PhoneAccountHandle>? = runCatching {
        context.getSystemService(TelecomManager::class.java).callCapablePhoneAccounts.filter { it.componentName.packageName == context.packageName }
    }.getOrNull()

    /** Calls can ring here: at least one of our accounts is turned on. */
    fun isEnabled(context: Context): Boolean = selfManaged(context) || !turnedOn(context).isNullOrEmpty()

    /** The names of our accounts that are registered but not turned on. A new one starts like that, and only the user can change it. */
    fun turnedOff(context: Context): List<String> {
        if (BuildConfig.PLAY && Demo.on(LinkApp.core(context))) return emptyList()
        if (selfManaged(context)) return emptyList()
        val on = turnedOn(context).orEmpty()
        val sims = LinkApp.core(context).sims.all.value
        return if (sims.isEmpty()) listOf("SimBridge").filter { handle(context) !in on }
            else sims.filter { handle(context, it.slot) !in on }.map { it.label }
    }

    /** Two SIMs, but the Phone app always calls with this one instead of asking: the user's default calling account. */
    @android.annotation.SuppressLint("MissingPermission")
    fun alwaysOn(context: Context): String? {
        val core = LinkApp.core(context)
        if (selfManaged(context) || core.sims.all.value.size < 2) return null
        return runCatching { context.getSystemService(TelecomManager::class.java).getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL) }.getOrNull()
            ?.takeIf { it.componentName.packageName == context.packageName }?.let { core.sims.label(slotOf(context, it.id)) }
    }

    fun openAccounts(context: Context) {
        runCatching { context.startActivity(android.content.Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

private fun voiceCapable(tm: android.telephony.TelephonyManager): Boolean =
    if (android.os.Build.VERSION.SDK_INT >= 35) tm.isDeviceVoiceCapable else @Suppress("DEPRECATION") tm.isVoiceCapable

/** Deprecated in favour of the Core-Telecom library; SimBridge's self-managed mode still uses the platform API. */
@Suppress("DEPRECATION")
private const val SELF_MANAGED = PhoneAccount.CAPABILITY_SELF_MANAGED
