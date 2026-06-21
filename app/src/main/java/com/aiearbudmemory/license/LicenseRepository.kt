package com.aiearbudmemory.license

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.security.MessageDigest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.licenseDataStore by preferencesDataStore(name = "license")

enum class LicenseTier(val label: String) {
    Free("Free"),
    Pro("Pro")
}

data class LicenseState(
    val tier: LicenseTier = LicenseTier.Free,
    val activatedAt: Long? = null,
    val activationFingerprint: String = "",
    val activationLabel: String = ""
) {
    val isPro: Boolean
        get() = tier == LicenseTier.Pro

    fun displayName(): String =
        if (isPro) "Pro 买断版" else "Free 体验版"
}

data class LicenseActivationResult(
    val success: Boolean,
    val message: String,
    val state: LicenseState
)

object LicensePolicy {
    const val FREE_DOMAIN_LIMIT = 1
    const val FREE_MEMORY_LIMIT = 20
    const val FREE_ARTIFACT_LIMIT = 5

    fun freeLimitSummary(): String =
        "Free：1 个领域、20 条长期记忆、5 个成果；Pro 解锁本地无限使用。"
}

class LicenseRepository {
    private val dataStore: DataStore<Preferences>
    private val clock: () -> Long

    constructor(context: Context) : this(context.licenseDataStore)

    internal constructor(
        dataStore: DataStore<Preferences>,
        clock: () -> Long = { System.currentTimeMillis() }
    ) {
        this.dataStore = dataStore
        this.clock = clock
    }

    private val tierKey = stringPreferencesKey("license_tier")
    private val activatedAtKey = longPreferencesKey("activated_at")
    private val activationFingerprintKey = stringPreferencesKey("activation_fingerprint")
    private val activationLabelKey = stringPreferencesKey("activation_label")

    val licenseState: Flow<LicenseState>
        get() = dataStore.data.map { preferences -> preferences.toLicenseState() }

    suspend fun snapshot(): LicenseState =
        licenseState.first()

    suspend fun activate(code: String): LicenseActivationResult {
        val normalized = code.trim().uppercase()
        val current = snapshot()
        if (!isValidBetaProCode(normalized)) {
            return LicenseActivationResult(
                success = false,
                message = "授权码无效。当前仍为 Free 体验版。",
                state = current
            )
        }
        val activated = LicenseState(
            tier = LicenseTier.Pro,
            activatedAt = clock(),
            activationFingerprint = normalized.sha256().take(16),
            activationLabel = "Local beta Pro"
        )
        dataStore.edit { preferences ->
            preferences[tierKey] = LicenseTier.Pro.name
            preferences[activatedAtKey] = activated.activatedAt ?: 0L
            preferences[activationFingerprintKey] = activated.activationFingerprint
            preferences[activationLabelKey] = activated.activationLabel
        }
        return LicenseActivationResult(
            success = true,
            message = "已激活 Pro 买断版，本地领域、记忆和成果限制已解除。",
            state = activated
        )
    }

    suspend fun resetToFree(): LicenseState {
        val free = LicenseState()
        dataStore.edit { preferences ->
            preferences[tierKey] = LicenseTier.Free.name
            preferences.remove(activatedAtKey)
            preferences.remove(activationFingerprintKey)
            preferences.remove(activationLabelKey)
        }
        return free
    }

    private fun Preferences.toLicenseState(): LicenseState {
        val tier = when (this[tierKey]) {
            LicenseTier.Pro.name -> LicenseTier.Pro
            else -> LicenseTier.Free
        }
        return LicenseState(
            tier = tier,
            activatedAt = this[activatedAtKey]?.takeIf { it > 0L },
            activationFingerprint = this[activationFingerprintKey].orEmpty(),
            activationLabel = this[activationLabelKey].orEmpty()
        )
    }

    private fun isValidBetaProCode(code: String): Boolean =
        code in VALID_BETA_PRO_CODES

    companion object {
        private val VALID_BETA_PRO_CODES = setOf(
            "AEM-PRO-LOCAL-2026",
            "AEM-PRO-BETA-2026"
        )
    }
}

private fun String.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(toByteArray(Charsets.UTF_8))
    return digest.joinToString(separator = "") { "%02x".format(it.toInt() and 0xff) }
}
