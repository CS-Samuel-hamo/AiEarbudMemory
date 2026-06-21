package com.aiearbudmemory.release

import com.aiearbudmemory.BuildConfig

data class AppBuildInfo(
    val buildType: String,
    val buildChannel: String,
    val versionName: String,
    val versionCode: Int,
    val isDebuggable: Boolean,
    val releaseSigningConfigured: Boolean
) {
    val isReleaseBuild: Boolean
        get() = buildType.equals("release", ignoreCase = true) && !isDebuggable

    val isSignedReleaseCandidate: Boolean
        get() = isReleaseBuild && releaseSigningConfigured

    fun displayLabel(): String =
        "$buildChannel $versionName ($versionCode)"
}

object AppBuildInfoProvider {
    fun current(): AppBuildInfo =
        AppBuildInfo(
            buildType = BuildConfig.BUILD_TYPE,
            buildChannel = BuildConfig.BUILD_CHANNEL,
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            isDebuggable = BuildConfig.DEBUG,
            releaseSigningConfigured = BuildConfig.RELEASE_SIGNING_CONFIGURED
        )
}
