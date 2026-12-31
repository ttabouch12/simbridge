package io.github.simbridge

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts what SimBridge keeps on this phone with a key in the Android Keystore, which never leaves it. */
object Vault {
    private const val ALIAS = "simbridge-texts"

    @Synchronized private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }

    fun seal(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return c.iv + c.doFinal(plain)
    }

    fun open(sealed: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12))
        return c.doFinal(sealed, 12, sealed.size - 12)
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("vault", Context.MODE_PRIVATE)

    /** The database key in SQLCipher's raw form, or null when it was never made or can't be opened. */
    fun databaseKey(ctx: Context): String? {
        val sealed = prefs(ctx).getString("db", null) ?: return null
        repeat(5) { n ->   // the Keystore can be busy right after a restart
            try { return raw(open(Base64.decode(sealed, Base64.NO_WRAP))) }
            catch (e: Exception) { Log.w("database key: try ${n + 1} failed", e); Thread.sleep(300) }
        }
        return null
    }

    /** Makes a new database key; an old one that can't be opened is kept aside. Null when it can't be stored. */
    fun newDatabaseKey(ctx: Context): String? = runCatching {
        val k = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val sealed = Base64.encodeToString(seal(k), Base64.NO_WRAP)
        val p = prefs(ctx)
        val e = p.edit().putString("db", sealed)
        p.getString("db", null)?.let { e.putString("db_old", it) }
        // Only a key that is on the disk and opens again may lock up someone's texts.
        check(e.commit() && databaseKey(ctx) == raw(k)) { "key not stored" }
        raw(k)
    }.onFailure { Log.w("database key: can't make one", it) }.getOrNull()

    private fun raw(k: ByteArray) = "x'" + k.joinToString("") { "%02x".format(it) } + "'"
}