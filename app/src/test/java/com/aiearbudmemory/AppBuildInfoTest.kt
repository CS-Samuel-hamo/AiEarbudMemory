package com.aiearbudmemory

import com.aiearbudmemory.release.AppBuildInfoProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBuildInfoTest {
    @Test
    fun appVersionNoLongerUsesPhaseADemoIdentifier() {
        val info = AppBuildInfoProvider.current()

        assertTrue("versionCode should move past the first phase-a demo build", info.versionCode >= 2)
        assertFalse("versionName should not look like the old phase-a demo build", info.versionName.contains("phase-a", ignoreCase = true))
    }
}
