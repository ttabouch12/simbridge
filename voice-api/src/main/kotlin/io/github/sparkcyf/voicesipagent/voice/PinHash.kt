package io.github.sparkcyf.voicesipagent.voice

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** A PIN kept as "salt:hash" (PBKDF2), so the PIN itself is never stored or sent between the phones. */
object PinHash {
    private const val ROUNDS = 120_000

    fun make(pin: String, salt: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }): String =
        Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(derive(pin, salt))

    /** False for a wrong PIN and for a [stored] value that is blank or damaged. */
    fun matches(pin: String, stored: String): Boolean = runCatching {
        val (salt, hash) = stored.split(':').map { Base64.getDecoder().decode(it) }
        pin.isNotEmpty() && hash.size == 32 && MessageDigest.isEqual(hash, derive(pin, salt))
    }.getOrDefault(false)

    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ROUNDS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded.also { spec.clearPassword() }
    }
}
