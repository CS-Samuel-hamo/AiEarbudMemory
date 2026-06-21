package com.aiearbudmemory.settings

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretStore {
    fun putSecret(alias: String, value: String)
    fun getSecret(alias: String): String
    fun deleteSecret(alias: String)
}

class AndroidKeystoreSecretStore(context: Context) : SecretStore {
    private val preferences = context.applicationContext.getSharedPreferences(SECRET_PREFS, Context.MODE_PRIVATE)

    override fun putSecret(alias: String, value: String) {
        if (value.isBlank()) {
            deleteSecret(alias)
            return
        }
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        val iv = ByteArray(GCM_IV_BYTES).also { SecureRandom().nextBytes(it) }
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val payload = "${iv.base64()}:${encrypted.base64()}"
        preferences.edit().putString(alias, payload).apply()
    }

    override fun getSecret(alias: String): String {
        val payload = preferences.getString(alias, null).orEmpty()
        if (payload.isBlank()) return ""
        return runCatching {
            val parts = payload.split(":", limit = 2)
            if (parts.size != 2) return@runCatching ""
            val iv = Base64.getDecoder().decode(parts[0])
            val encrypted = Base64.getDecoder().decode(parts[1])
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        }.getOrDefault("")
    }

    override fun deleteSecret(alias: String) {
        preferences.edit().remove(alias).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
            generator.init(spec)
            generator.generateKey()
        }
        return keyStore.getKey(KEY_ALIAS, null) as SecretKey
    }

    private fun ByteArray.base64(): String =
        Base64.getEncoder().encodeToString(this)

    private companion object {
        private const val SECRET_PREFS = "provider_secrets"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "aiearbudmemory_provider_secrets_v1"
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
    }
}

class InMemorySecretStore : SecretStore {
    private val values = mutableMapOf<String, String>()

    override fun putSecret(alias: String, value: String) {
        if (value.isBlank()) {
            values.remove(alias)
        } else {
            values[alias] = value
        }
    }

    override fun getSecret(alias: String): String =
        values[alias].orEmpty()

    override fun deleteSecret(alias: String) {
        values.remove(alias)
    }
}
