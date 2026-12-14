package dev.obdscan.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small secrets (the cloud AI API key), encrypted with an AES key that never leaves the Android
 * Keystore. Only the ciphertext is in shared preferences, and it is excluded from backups.
 */
class SecretStore(context: Context) {
    private val sp = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
    }

    fun put(name: String, value: String?) {
        if (value.isNullOrEmpty()) { sp.edit().remove(name).apply(); return }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.iv + c.doFinal(value.toByteArray())
        sp.edit().putString(name, Base64.encodeToString(out, Base64.NO_WRAP)).apply()
    }

    /** Null when unset – or unreadable (e.g. the keystore key was wiped), then the user enters it again. */
    fun get(name: String): String? = runCatching {
        val raw = Base64.decode(sp.getString(name, null) ?: return null, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        }
        String(c.doFinal(raw, 12, raw.size - 12))
    }.getOrNull()

    companion object {
        private const val ALIAS = "obdscan_secrets"
        const val OPENROUTER_KEY = "openrouter_key"
    }
}
