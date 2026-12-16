package io.github.sparkcyf.voicesipagent.app

import android.content.Context
import org.json.JSONObject
import java.security.SecureRandom

/**
 * Accounts for other SIP apps (Linphone…), one per app, so an app never holds the pairing
 * password and can be cut off without re-pairing the SimBridge phones. Stored sealed with the
 * same keystore key as the pairing password.
 */
class SipAppAccounts(context: Context, private val store: SettingsStore) {
    private val prefs = context.getSharedPreferences("sip_apps", Context.MODE_PRIVATE)
    @Volatile private var cache: Map<String, String>? = null

    /** username -> password. */
    fun all(): Map<String, String> = cache ?: synchronized(this) {
        cache ?: (prefs.getString("sealed", null)?.let(store::unseal)?.let { json ->
            val o = JSONObject(json)
            o.keys().asSequence().associateWith { o.getString(it) }
        } ?: emptyMap()).also { cache = it }
    }

    /** A new account for one app: (username, password). */
    @Synchronized fun add(): Pair<String, String> {
        val user = "sipapp-" + ByteArray(3).also(rnd::nextBytes).joinToString("") { "%02x".format(it) }
        val pw = Pairing.newPassword()
        save(all() + (user to pw))
        return user to pw
    }

    /** Removes every app account; apps still registered lose access at their next request. */
    @Synchronized fun clear() = save(emptyMap())

    private fun save(m: Map<String, String>) {
        cache = m
        prefs.edit().putString("sealed", store.seal(JSONObject(m).toString())).apply()
    }

    private companion object { val rnd = SecureRandom() }
}
