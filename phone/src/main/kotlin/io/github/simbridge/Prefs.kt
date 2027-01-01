package io.github.simbridge

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.sparkcyf.voicesipagent.sip.GatewayAlertKind
import io.github.sparkcyf.voicesipagent.voice.PinGuard
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Display theme: follow the system, force light, or AMOLED pure-black for OLED power savings. */
enum class DisplayMode(val stringRes: Int) {
    SYSTEM(R.string.dm_system),
    LIGHT(R.string.dm_light),
    DARK(R.string.dm_dark),
    AMOLED_BLACK(R.string.dm_amoled_black);
}

/** The gateway this phone is paired with: its random id, pinned TLS key, password and port. */
data class PairedGateway(val id: String, val fingerprint: String, val password: String, val tlsPort: Int) {
    companion object {
        /** Parses `simbridge://pair?v=2&id=…&fp=…&pw=…&port=…` from the gateway's QR code. */
        fun parse(link: String): PairedGateway? {
            val u = runCatching { Uri.parse(link.trim()) }.getOrNull() ?: return null
            if (u.scheme != "simbridge" || u.host != "pair") return null
            val id = u.getQueryParameter("id") ?: return null
            val fp = u.getQueryParameter("fp")?.takeIf { it.length == 43 } ?: return null
            val pw = u.getQueryParameter("pw")?.takeIf { it.length >= 8 } ?: return null
            val port = u.getQueryParameter("port")?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            return PairedGateway(id, fp, pw, port)
        }
    }
}

class Prefs(context: Context) {
    private val p = context.getSharedPreferences("link", Context.MODE_PRIVATE)

    var gatewayNotifications: Boolean
        get() = p.getBoolean("gateway_notifications", true)
        set(value) = p.edit().putBoolean("gateway_notifications", value).apply()

    fun gatewayAlertEnabled(kind: GatewayAlertKind): Boolean =
        p.getBoolean("gateway_notification_${kind.id}", true)

    fun setGatewayAlertEnabled(kind: GatewayAlertKind, enabled: Boolean) {
        p.edit().putBoolean("gateway_notification_${kind.id}", enabled).apply()
    }

    /** Pairing secrets are encrypted with a key in the Android Keystore (never stored in clear). */
    var paired: PairedGateway?
        get() {
            val raw = p.getString("pairing_sealed", null)?.let(::unseal) ?: return null
            val f = raw.split('\n')
            return if (f.size == 4) PairedGateway(f[0], f[1], f[2], f[3].toIntOrNull() ?: return null) else null
        }
        set(v) {
            val e = p.edit().remove("password")   // 1.x stored the password in clear: drop it
            if (v == null) e.remove("pairing_sealed") else e.putString("pairing_sealed",
                seal(listOf(v.id, v.fingerprint, v.password, v.tlsPort.toString()).joinToString("\n")))
            e.apply()
        }

    /** True if an older (unencrypted, password-only) setup is waiting to be re-paired. */
    val needsRepair: Boolean get() = p.contains("password") && !p.contains("pairing_sealed")

    /** The setup guide is still open: set by the first pairing, cleared when the guide is finished. */
    var setupOpen: Boolean
        get() = p.getBoolean("setup_open", false)
        set(v) = p.edit().putBoolean("setup_open", v).apply()

    /** The demo without a SIM phone is running, see [Demo]. */
    var demo: Boolean
        get() = p.getBoolean("demo", false)
        set(v) = p.edit().putBoolean("demo", v).apply()

    /** Last address the SIM phone answered on, tried first after a restart. */
    var lastHost: String?
        get() = p.getString("last_host", null)
        set(v) = p.edit().putString("last_host", v).apply()

    /** SIP user, unique per phone so the SIM phone can ring several main phones. */
    val user: String get() = p.getString("sip_user", null) ?: ("phone-" + java.util.UUID.randomUUID().toString().take(6))
        .also { p.edit().putString("sip_user", it).apply() }

    /** Also copy texts into the system SMS database (shows them in the default Messages app). */
    var mirrorToSystem: Boolean
        get() = p.getBoolean("mirror_system", true)
        set(v) = p.edit().putBoolean("mirror_system", v).apply()

    /** Calls ring on SimBridge's own screen even though this device says it has a Phone app (see [Telecom.selfManaged]). */
    var ownCallScreen: Boolean
        get() = p.getBoolean("own_call_screen", false)
        set(v) = p.edit().putBoolean("own_call_screen", v).apply()

    /** Tablets: a call opens the full call screen (true) or only shows a notification, like WhatsApp. */
    var fullScreenCalls: Boolean
        get() = p.getBoolean("full_screen_calls", true)
        set(v) = p.edit().putBoolean("full_screen_calls", v).apply()

    /** Install new versions from GitHub by themselves (off in the F-Droid build). */
    var autoUpdate: Boolean
        get() = !privateMode && p.getBoolean("auto_update", BuildConfig.UPDATE_CHECK_DEFAULT)
        set(v) = p.edit().putBoolean("auto_update", v).apply()

    /** Photo backup was removed in 2.14: forgets its settings and returns the folders it could read. */
    fun takeOldBackupFolders(): Set<String> {
        val folders = p.getStringSet("backup_folders", null)?.toSet() ?: emptySet()
        if (p.contains("backup_on") || folders.isNotEmpty())
            p.edit().apply { listOf("backup_on", "backup_folders", "backup_target", "backup_asked", "last_backup").forEach(::remove) }.apply()
        return folders
    }

    /** Texts kept on this phone, in days (0 = all). Older ones stay on the SIM phone. */
    var keepMessagesDays: Int
        get() = p.getInt("keep_messages_days", 0)
        set(v) = p.edit().putInt("keep_messages_days", v).apply()

    /** Ad blocking: the Pi-hole's address, e.g. http://100.64.0.5 (its Tailscale IP) or http://pi.hole. */
    var piholeUrl: String
        get() = p.getString("pihole_url", null) ?: ""
        set(v) = p.edit().putString("pihole_url", v.trim().trimEnd('/')).apply()

    /** Ad blocking: a Pi-hole app password (Settings > Web interface / API > app password). */
    var piholePassword: String
        get() = sealed("pihole_sealed")
        set(v) = sealed("pihole_sealed", v)

    /** Updates: also offer betas and release candidates (testers). */
    var updateBeta: Boolean
        get() = p.getBoolean("update_beta", false)
        set(v) = p.edit().putBoolean("update_beta", v).apply()

    /** The SIM phone hasn't confirmed the last change of [updateBeta] yet. */
    var betaUnsent: Boolean
        get() = p.getBoolean("update_beta_unsent", false)
        set(v) = p.edit().putBoolean("update_beta_unsent", v).apply()

    /** This phone gave us the microphone during a call although the app was never opened since the restart. */
    var micInCalls: Boolean
        get() = p.getBoolean("mic_in_calls", false)
        set(v) { if (v != micInCalls) p.edit().putBoolean("mic_in_calls", v).apply() }

    /** Updates: a version the user chose to skip. */
    var skippedVersion: String
        get() = p.getString("skipped_version", null) ?: ""
        set(v) = p.edit().putString("skipped_version", v).apply()

    /** Keep SimBridge out of the Recents screen (icon, notifications and connection stay). */
    var hideFromRecents: Boolean
        get() = p.getBoolean("hide_recents", false)
        set(v) = p.edit().putBoolean("hide_recents", v).apply()

    /** The microphone source that last worked in a call (null = not known yet). */
    var micSource: Int?
        get() = p.getInt("mic_source", -1).takeIf { it >= 0 }
        set(v) = p.edit().putInt("mic_source", v ?: -1).apply()

    /** Keep a transcript of every translated call (Calls > Call transcripts). */
    var saveTranscripts: Boolean
        get() = p.getBoolean("save_transcripts", true)
        set(v) = p.edit().putBoolean("save_transcripts", v).apply()

    var autoRecord: Boolean
        get() = p.getBoolean("auto_record", false)
        set(v) = p.edit().putBoolean("auto_record", v).apply()

    /** Calls: ring this phone only for SIM 1/2, or both (null). */
    var outgoingSim: Int
        get() = p.getInt("outgoing_sim", 0)   // 0 = SIM phone's default
        set(v) = p.edit().putInt("outgoing_sim", v).apply()

    /** SIM slot for calls started in SimBridge; 0 = always ask. */
    var callSim: Int
        get() = p.getInt("call_sim", 0)
        set(v) = p.edit().putInt("call_sim", v).apply()

    /** The calling accounts the user was already sent to turn on from the Calls tab, so it doesn't ask again. */
    var accountsAsked: String
        get() = p.getString("accounts_asked", "")!!
        set(v) = p.edit().putString("accounts_asked", v).apply()

    /** The SIM phone's SIMs as last seen, and the names the user gave them (JSON, see [SimCards]). */
    var simCards: String
        get() = p.getString("sim_cards", "[]")!!
        set(v) = p.edit().putString("sim_cards", v).apply()
    var simNames: String
        get() = p.getString("sim_names", "[]")!!
        set(v) = p.edit().putString("sim_names", v).apply()

    /** Numbers whose calls and texts are refused at the SIM phone. */
    var blocked: Set<String>
        get() = p.getStringSet("blocked", emptySet()).orEmpty().toSortedSet()
        set(v) = p.edit().putStringSet("blocked", v.toSet()).apply()

    /** Home / work Wi-Fi networks (name, SSID, password), kept encrypted like the pairing. */
    var places: List<Place>
        get() = runCatching {
            val a = org.json.JSONArray(p.getString("places", null)?.let { unseal(it) } ?: "[]")
            (0 until a.length()).map { i -> a.getJSONObject(i).let { Place(it.optString("name"), it.optString("ssid"), it.optString("pw")) } }
        }.getOrDefault(emptyList())
        set(v) = p.edit().putString("places", seal(org.json.JSONArray(v.map {
            org.json.JSONObject().put("name", it.name).put("ssid", it.ssid).put("pw", it.password) }).toString())).apply()

    var placesAuto: Boolean
        get() = p.getBoolean("places_auto", false)
        set(v) = p.edit().putBoolean("places_auto", v).apply()

    /** Message rules (JSON, see [Rules]), spam filter, quiet hours (minutes of the day) and VIP numbers. */
    var rules: String
        get() = p.getString("rules", "[]")!!
        set(v) = p.edit().putString("rules", v).apply()
    var spamFilter: Boolean
        get() = p.getBoolean("spam_filter", true)
        set(v) = p.edit().putBoolean("spam_filter", v).apply()
    var quietOn: Boolean
        get() = p.getBoolean("quiet_on", false)
        set(v) = p.edit().putBoolean("quiet_on", v).apply()
    var quietStart: Int
        get() = p.getInt("quiet_start", 23 * 60)
        set(v) = p.edit().putInt("quiet_start", v).apply()
    var quietEnd: Int
        get() = p.getInt("quiet_end", 7 * 60)
        set(v) = p.edit().putInt("quiet_end", v).apply()
    var vip: Set<String>
        get() = p.getStringSet("vip", emptySet()).orEmpty().toSortedSet()
        set(v) = p.edit().putStringSet("vip", v.toSet()).apply()
    fun isVip(number: String?) = vip.any { io.github.sparkcyf.voicesipagent.voice.PhoneNumbers.same(number, it) }
    /** Ask for the fingerprint before remote screen, USSD and switches on the SIM phone. */
    var lockControls: Boolean
        get() = p.getBoolean("lock_controls", false)
        set(v) = p.edit().putBoolean("lock_controls", v).apply()

    /** App lock: ask for the fingerprint or [lockPin] when SimBridge is opened (see [AppLock]). */
    var appLock: Boolean
        get() = p.getBoolean("app_lock", false)
        set(v) = p.edit().putBoolean("app_lock", v).apply()
    /** App lock: seconds in the background before it locks. */
    var lockAfterSec: Int
        get() = p.getInt("lock_after", 0)
        set(v) = p.edit().putInt("lock_after", v).apply()
    /** App lock: still show who wrote and what in notifications. */
    var lockPreview: Boolean
        get() = p.getBoolean("lock_preview", true)
        set(v) = p.edit().putBoolean("lock_preview", v).apply()
    /** Hashes ([io.github.sparkcyf.voicesipagent.voice.PinHash]) of SimBridge's own PIN and of the PIN that erases everything. */
    var lockPin: String
        get() = sealed("lock_pin")
        set(v) = sealed("lock_pin", v)
    var wipePin: String
        get() = sealed("wipe_pin")
        set(v) = sealed("wipe_pin", v)
    /** The wipe PIN also works as a text to the SIM phone. */
    var wipeByText: Boolean
        get() = p.getBoolean("wipe_by_text", false)
        set(v) = p.edit().putBoolean("wipe_by_text", v).apply()
    /** The SIM phone hasn't confirmed the last change of the wipe PIN yet. */
    var wipeUnsent: Boolean
        get() = p.getBoolean("wipe_unsent", false)
        set(v) = p.edit().putBoolean("wipe_unsent", v).apply()
    /** Wrong PINs in a row and the wait they caused. */
    var lockState: PinGuard.State
        get() = PinGuard.State(p.getInt("lock_fails", 0), p.getLong("lock_wait", 0), p.getLong("lock_until", 0), p.getInt("lock_boot", 0))
        set(v) {
            if (v != lockState) p.edit().putInt("lock_fails", v.fails).putLong("lock_wait", v.ms).putLong("lock_until", v.until).putInt("lock_boot", v.boot).commit()
        }
    /** Ten wrong PINs in a row erase SimBridge on both phones. */
    var eraseAfterWrong: Boolean
        get() = p.getBoolean("erase_after_wrong", false)
        set(v) = p.edit().putBoolean("erase_after_wrong", v).apply()
    /** No screenshots, screen recording or preview in Recents. */
    var hideScreen: Boolean
        get() = p.getBoolean("hide_screen", false)
        set(v) = p.edit().putBoolean("hide_screen", v).apply()
    /** Texts, transcripts and recordings older than this many days are deleted (0 = never). */
    var autoDeleteDays: Int
        get() = p.getInt("auto_delete_days", 0)
        set(v) = p.edit().putInt("auto_delete_days", v).apply()
    /** Private mode: nothing is sent to an outside service. The settings it overrides keep their own values. */
    var privateMode: Boolean
        get() = p.getBoolean("private_mode", false)
        set(v) = p.edit().putBoolean("private_mode", v).apply()
    /** The SIM phone hasn't confirmed the last change of [privateMode] yet. */
    var privateUnsent: Boolean
        get() = p.getBoolean("private_unsent", false)
        set(v) = p.edit().putBoolean("private_unsent", v).apply()

    /** Plain settings by key, for backups (strings, booleans and numbers only). */
    fun export(keys: List<String>): org.json.JSONObject = org.json.JSONObject().apply {
        keys.forEach { k -> p.all[k]?.let { v -> if (v is String || v is Boolean || v is Int || v is Long) put(k, v) } }
    }
    fun import(o: org.json.JSONObject, keys: List<String>) {
        val e = p.edit()
        keys.filter { o.has(it) }.forEach { k ->
            when (val v = o.get(k)) { is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v); is String -> e.putString(k, v) }
        }
        e.apply()
    }

    /** Audio health of the last call (see CallQuality). */
    var lastCall: String?
        get() = p.getString("last_call", null)
        set(v) = p.edit().putString("last_call", v).apply()

    /** What a swipe on a conversation does: "read", "archive", "delete", "pin" or "none". */
    var swipeRight: String
        get() = p.getString("swipe_right", "read")!!
        set(v) = p.edit().putString("swipe_right", v).apply()
    var swipeLeft: String
        get() = p.getString("swipe_left", "archive")!!
        set(v) = p.edit().putString("swipe_left", v).apply()

    /** Copy one-time codes from texts to the clipboard automatically. */
    var otpCopy: Boolean
        get() = p.getBoolean("otp_copy", true)
        set(v) = p.edit().putBoolean("otp_copy", v).apply()

    /** Remote screen: 0 fast, 1 balanced, 2 sharp; panel kept dark; sound forwarded. */
    var remoteQuality: Int
        get() = p.getInt("remote_quality", 1)
        set(v) = p.edit().putInt("remote_quality", v).apply()
    var remoteDark: Boolean
        get() = p.getBoolean("remote_dark", true)
        set(v) = p.edit().putBoolean("remote_dark", v).apply()
    var remoteRotate: Boolean
        get() = p.getBoolean("remote_rotate", true)
        set(v) = p.edit().putBoolean("remote_rotate", v).apply()
    var remoteSound: Boolean
        get() = p.getBoolean("remote_sound", false)
        set(v) = p.edit().putBoolean("remote_sound", v).apply()

    /** The SIM phone's VPN address for use away from home (Tailscale/WireGuard), or blank. */
    /** Wi-Fi Direct backup link to the SIM phone (when the two phones are on different networks). */
    var directLink: Boolean
        get() = !BuildConfig.PLAY && p.getBoolean("direct_link", true)
        set(v) = p.edit().putBoolean("direct_link", v).apply()

    var remoteHost: String
        get() = p.getString("remote_host", "") ?: ""
        set(v) = p.edit().putString("remote_host", v.trim()).apply()

    /** Texts in a browser on the local network (TextsWebServer). */
    var webTexts: Boolean
        get() = p.getBoolean("web_texts", false)
        set(v) = p.edit().putBoolean("web_texts", v).apply()

    /** Check GitHub once a day for a newer release. */
    var updateCheck: Boolean
        get() = !privateMode && p.getBoolean("update_check", BuildConfig.UPDATE_CHECK_DEFAULT)
        set(v) = p.edit().putBoolean("update_check", v).apply()

    /** The Bluetooth link: turned on, and the SIM phone's Bluetooth address, both as the SIM phone last said. */
    var btLink: Boolean
        get() = p.getBoolean("bt_link", false)
        set(v) { if (v != btLink) p.edit().putBoolean("bt_link", v).apply() }
    /** The SIM phone's address on its own Wi-Fi, as it last said: the way back from Bluetooth or Wi-Fi Direct. */
    var lanHost: String
        get() = p.getString("lan_host", "") ?: ""
        set(v) { if (v != lanHost) p.edit().putString("lan_host", v).apply() }
    var btAddr: String
        get() = p.getString("bt_addr", "") ?: ""
        set(v) { if (v != btAddr) p.edit().putString("bt_addr", v).apply() }

    /** Connect to the SIM phone only through the VPN ([remoteHost]), never directly over a Wi-Fi network. */
    var vpnOnly: Boolean
        get() = p.getBoolean("vpn_only", false)
        set(v) = p.edit().putBoolean("vpn_only", v).apply()

    /** Send contact names to the SIM phone so it can show who's calling. */
    var shareContacts: Boolean
        get() = p.getBoolean("share_contacts", true)
        set(v) = p.edit().putBoolean("share_contacts", v).putInt("contacts_hash", 0).apply()

    var contactsHash: Int
        get() = p.getInt("contacts_hash", 0)
        set(v) = p.edit().putInt("contacts_hash", v).apply()

    /** Also refuse calls with no caller ID. */
    var blockHidden: Boolean
        get() = p.getBoolean("block_hidden", false)
        set(v) = p.edit().putBoolean("block_hidden", v).apply()

    /** Display theme. Compose state, so changing it re-themes every screen at once (no app restart). */
    private val displayModeState = androidx.compose.runtime.mutableStateOf(
        runCatching { DisplayMode.valueOf(p.getString("display_mode", null) ?: "SYSTEM") }.getOrDefault(DisplayMode.SYSTEM))
    var displayMode: DisplayMode
        get() = displayModeState.value
        set(v) { displayModeState.value = v; p.edit().putString("display_mode", v.name).apply() }

    /** Calls: translation mode each call starts in (can be changed during the call). */
    var translateMode: TranslateMode
        get() = runCatching { TranslateMode.valueOf(p.getString("translate_mode", null) ?: "OFF") }.getOrDefault(TranslateMode.OFF)
        set(v) = p.edit().putString("translate_mode", v.name).apply()

    /** Translation: never send call audio to the cloud (less accurate). */
    var translateOnDevice: Boolean
        get() = privateMode || p.getBoolean("translate_on_device", false)
        set(v) = p.edit().putBoolean("translate_on_device", v).apply()

    /** Translation: Groq key (speech recognition and the Groq engines), encrypted like the pairing secrets. */
    var groqKey: String
        get() = sealed("groq_sealed")
        set(v) = sealed("groq_sealed", v)

    var cerebrasKey: String
        get() = sealed("cerebras_sealed")
        set(v) = sealed("cerebras_sealed", v)

    var geminiKey: String
        get() = sealed("gemini_sealed")
        set(v) = sealed("gemini_sealed", v)

    fun keyFor(e: Engine): String = when (e) {
        Engine.GROQ_120B, Engine.GROQ_20B -> groqKey
        Engine.CEREBRAS -> cerebrasKey
        Engine.GEMINI -> geminiKey
        Engine.ON_DEVICE -> ""
    }

    /** Translation: engine for text translation. */
    var translateEngine: Engine
        get() = if (privateMode) Engine.ON_DEVICE else runCatching { Engine.valueOf(p.getString("translate_engine", null) ?: "GROQ_20B") }.getOrDefault(Engine.GROQ_20B)
        set(v) = p.edit().putString("translate_engine", v.name).apply()

    /** Translation: model override for the engine (blank = the engine's default). */
    var translateModel: String
        get() = p.getString("translate_model", null)?.takeIf { it.isNotBlank() && it != "openai/gpt-oss-120b" } ?: ""
        set(v) = p.edit().putString("translate_model", v.trim()).apply()

    /** Translation: the caller's language and mine (ISO codes from [Langs]). */
    var callerLang: String
        get() = p.getString("caller_lang", null) ?: "tr"
        set(v) = p.edit().putString("caller_lang", v).apply()

    var myLang: String
        get() = p.getString("my_lang", null) ?: "en"
        set(v) = p.edit().putString("my_lang", v).apply()

    /** Translation: quiet time that ends a sentence. Shorter is faster but may split sentences. */
    var pauseMs: Int
        get() = p.getInt("pause_ms", 250)
        set(v) = p.edit().putInt("pause_ms", v).apply()

    /** Translation: show words while they are still being spoken (cloud speech only). */
    var liveCaptions: Boolean
        get() = p.getBoolean("live_captions", true)
        set(v) = p.edit().putBoolean("live_captions", v).apply()

    /** Translation: also read the caller's translated words to me in the earpiece. */
    var speakToMe: Boolean
        get() = p.getBoolean("speak_to_me", false)
        set(v) = p.edit().putBoolean("speak_to_me", v).apply()

    /** Translation: who reads translations aloud (the phone's voice or Gemini voices). */
    var voiceEngine: VoiceEngine
        get() = if (privateMode) VoiceEngine.SYSTEM else runCatching { VoiceEngine.valueOf(p.getString("voice_engine", null) ?: "SYSTEM") }.getOrDefault(VoiceEngine.SYSTEM)
        set(v) = p.edit().putString("voice_engine", v.name).apply()

    /** Translation: Gemini TTS model override (blank = the default). */
    var ttsModel: String
        get() = p.getString("tts_model", null) ?: ""
        set(v) = p.edit().putString("tts_model", v.trim()).apply()

    /** Translation: only translate the main talker (speech detector + level check), skip background voices. */
    var voiceFilter: Boolean
        get() = p.getBoolean("voice_filter", true)
        set(v) = p.edit().putBoolean("voice_filter", v).apply()

    /** Translation: Gemini Live Translate, speech to speech in a voice like the speaker's (experimental). */
    var liveTranslate: Boolean
        get() = !privateMode && p.getBoolean("live_translate", false)
        set(v) = p.edit().putBoolean("live_translate", v).apply()

    /** Translation: floating translate button over the call screen. */
    var captionBubble: Boolean
        get() = p.getBoolean("caption_bubble", true)
        set(v) = p.edit().putBoolean("caption_bubble", v).apply()

    /** Translation: larger caption text. */
    var captionLarge: Boolean
        get() = p.getBoolean("caption_large", false)
        set(v) = p.edit().putBoolean("caption_large", v).apply()

    private fun sealed(k: String): String = p.getString(k, null)?.let(::unseal) ?: ""
    private fun sealed(k: String, v: String) {
        if (v.isBlank()) p.edit().remove(k).apply() else p.edit().putString(k, seal(v.trim())).apply()
    }

    fun isBlocked(number: String?): Boolean {
        return blocked.any { io.github.sparkcyf.voicesipagent.voice.PhoneNumbers.same(number, it) }
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }

    private fun seal(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    private fun unseal(sealed: String): String? = try {
        val raw = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        String(c.doFinal(raw, 12, raw.size - 12))
    } catch (e: Exception) {
        Log.w("pairing data unreadable; pair again", e); null
    }

    companion object { private const val ALIAS = "simbridge-pairing" }
}
