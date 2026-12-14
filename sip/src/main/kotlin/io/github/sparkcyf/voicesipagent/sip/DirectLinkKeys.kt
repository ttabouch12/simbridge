package io.github.sparkcyf.voicesipagent.sip

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Wi-Fi Direct backup link between the SIM phone and the main phone. Both sides derive the
 * group name and passphrase from the pairing (gateway id + pairing password), so the main phone
 * can join without discovery dialogs and a new pairing changes both.
 */
object DirectLinkKeys {
    /** Android's Wi-Fi Direct group owner always uses this subnet. */
    const val SUBNET = "192.168.49."

    fun isDirectAddress(host: String?): Boolean = host?.startsWith(SUBNET) == true

    /** Must start with "DIRECT-" plus two characters (Android rule). */
    fun networkName(gatewayId: String): String {
        val h = MessageDigest.getInstance("SHA-256").digest("simbridge-direct-name|$gatewayId".toByteArray())
        return "DIRECT-SB-" + h.take(3).joinToString("") { "%02x".format(it) }
    }

    /** 32 characters, URL-safe base64 of an HMAC keyed with the pairing password. */
    fun passphrase(password: String, gatewayId: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password.toByteArray(), "HmacSHA256"))
        val d = mac.doFinal("simbridge-direct|$gatewayId".toByteArray())
        return Base64.getUrlEncoder().withoutPadding().encodeToString(d).take(32)
    }
}
