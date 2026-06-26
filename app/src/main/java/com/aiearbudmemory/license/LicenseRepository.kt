package com.aiearbudmemory.license

/** Minimal stub — project is now open source with no commercial restrictions. */
data class LicenseState(
    val isPro: Boolean = true,
    val activationSource: ActivationSource = ActivationSource.OpenSource,
    val activatedAt: Long? = null,
    val activationFingerprint: String = ""
) {
    val isCommercialReleaseLicense: Boolean = false
    fun displayName(): String = "开源版"
    fun canCreate(currentCount: Int, freeLimit: Int): Boolean = true

    enum class ActivationSource {
        None, LocalBetaCode, ProductionPurchase, SignedLicense, OpenSource
    }

    companion object {
        val OpenSource = LicenseState()
    }
}

object LicensePolicy {
    const val FREE_DOMAIN_LIMIT = 999
    const val FREE_MEMORY_LIMIT = 99999
    const val FREE_ARTIFACT_LIMIT = 99999
}
