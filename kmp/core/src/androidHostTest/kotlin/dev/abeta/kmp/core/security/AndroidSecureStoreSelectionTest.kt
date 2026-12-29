package dev.abeta.kmp.core.security

import dev.abeta.kmp.core.platform.AbetaAndroidContext
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AndroidSecureStoreSelectionTest {
    @Test
    fun artRuntimeIsDetectedAsAndroid() {
        assertTrue(isAndroidRuntime(vmName = "Dalvik", vendor = "The Android Project"))
        assertTrue(isAndroidRuntime(vmName = null, vendor = "The Android Project"))
    }

    @Test
    fun plainJvmIsNotAndroid() {
        assertFalse(isAndroidRuntime(vmName = "OpenJDK 64-Bit Server VM", vendor = "Eclipse Adoptium"))
        assertFalse(isAndroidRuntime(vmName = null, vendor = null))
    }

    @Test
    fun hostUnitTestsWithoutContextKeepTheFileFallback() {
        if (AbetaAndroidContext.applicationContextOrNull() != null) return
        assertIs<AndroidFileFallbackSecureStore>(createSecureKeyValueStore("abeta-host-test"))
    }
}
