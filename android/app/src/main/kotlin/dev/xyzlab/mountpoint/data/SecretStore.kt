package dev.xyzlab.mountpoint.data

import android.content.Context
import androidx.core.content.edit
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretStore {
    fun put(id: String, secret: String)
    fun get(id: String): String?
    fun remove(id: String)
}

class SecretBox(private val key: () -> SecretKey) {
    fun seal(plain: String, aad: String): String {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(aad.toByteArray())
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray())
        return java.util.Base64.getEncoder().encodeToString(sealed)
    }

    fun open(sealed: String, aad: String): String? = runCatching {
        val bytes = java.util.Base64.getDecoder().decode(sealed)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV))
        cipher.updateAAD(aad.toByteArray())
        String(cipher.doFinal(bytes, IV, bytes.size - IV))
    }.getOrNull()

    companion object {
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV = 12
    }
}

class KeystoreSecretStore(context: Context) : SecretStore {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)
    private val box = SecretBox(::key)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    override fun put(id: String, secret: String) {
        prefs.edit { putString(id, box.seal(secret, id)) }
    }

    override fun get(id: String): String? = prefs.getString(id, null)?.let { box.open(it, id) }

    override fun remove(id: String) {
        prefs.edit { remove(id) }
    }

    companion object {
        const val ALIAS = "mountpoint.secrets"
    }
}
