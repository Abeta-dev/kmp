package dev.abeta.kmp.core.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelOtaPreflightEvaluatorTest {
    private val validSpec =
        ModelArtifactSpec(
            id = "gemma-2b-q4",
            displayName = "Compact Local LLM",
            downloadUrl = "https://models.abeta.dev/gemma-2b-q4.bin",
            downloadSizeMb = 1_200,
            runtimeRamMb = 1_800,
            minDeviceRamMb = 6_144,
            expectedSha256 = "abcdef0123456789",
            companionArtifactUrl = "https://models.abeta.dev/tokenizer.json",
        )

    @Test
    fun allowsDownloadWhenAllConstraintsPass() {
        val result =
            ModelOtaPreflightEvaluator.evaluate(
                spec = validSpec,
                deviceRamMb = 8_192,
                freeStorageMb = 3_000,
                isWifiConnected = true,
                batteryPct = 75,
                isThermalThrottled = false,
            )

        assertTrue(result.allowed)
        assertTrue(result.reasons.isEmpty())
    }

    @Test
    fun rejectsNonHttpsPrimaryOrCompanionUrlWhenHttpsRequired() {
        val httpSpec =
            validSpec.copy(
                downloadUrl = "http://models.abeta.dev/model.bin",
                companionArtifactUrl = "http://models.abeta.dev/tokenizer.json",
            )
        val result =
            ModelOtaPreflightEvaluator.evaluate(
                spec = httpSpec,
                deviceRamMb = 8_192,
                freeStorageMb = 4_000,
                isWifiConnected = true,
                batteryPct = 80,
                isThermalThrottled = false,
            )

        assertFalse(result.allowed)
        assertEquals(2, result.reasons.size)

        val relaxed =
            ModelOtaPreflightEvaluator.evaluate(
                spec = httpSpec,
                deviceRamMb = 8_192,
                freeStorageMb = 4_000,
                isWifiConnected = true,
                batteryPct = 80,
                isThermalThrottled = false,
                policy = ModelOtaPolicy(requireHttps = false),
            )
        assertTrue(relaxed.allowed)
    }

    @Test
    fun rejectsExcessiveRuntimeRamLowDeviceRamAndInsufficientStorage() {
        val heavySpec =
            validSpec.copy(
                downloadSizeMb = 2_000,
                runtimeRamMb = 3_072,
                minDeviceRamMb = 8_192,
            )
        val result =
            ModelOtaPreflightEvaluator.evaluate(
                spec = heavySpec,
                deviceRamMb = 4_096,
                freeStorageMb = 3_999,
                isWifiConnected = true,
                batteryPct = 80,
                isThermalThrottled = false,
            )

        assertFalse(result.allowed)
        assertEquals(3, result.reasons.size)
        assertTrue(result.reasons.any { it.contains("policy limit") })
        assertTrue(result.reasons.any { it.contains("Device RAM") })
        assertTrue(result.reasons.any { it.contains("Free storage") })
    }

    @Test
    fun rejectsCellularLowBatteryAndThermalThrottling() {
        val result =
            ModelOtaPreflightEvaluator.evaluate(
                spec = validSpec,
                deviceRamMb = 8_192,
                freeStorageMb = 4_000,
                isWifiConnected = false,
                batteryPct = 15,
                isThermalThrottled = true,
            )

        assertFalse(result.allowed)
        assertEquals(3, result.reasons.size)
        assertTrue(result.reasons.any { it.contains("Wi-Fi") })
        assertTrue(result.reasons.any { it.contains("Battery") })
        assertTrue(result.reasons.any { it.contains("thermally throttled") })
    }

    @Test
    fun allowsCellularWhenPolicyPermitsNonWifiDownloads() {
        val result =
            ModelOtaPreflightEvaluator.evaluate(
                spec = validSpec,
                deviceRamMb = 8_192,
                freeStorageMb = 2_400,
                isWifiConnected = false,
                batteryPct = 16,
                isThermalThrottled = false,
                policy = ModelOtaPolicy(requireWifiOnly = false),
            )

        assertTrue(result.allowed)
        assertTrue(result.reasons.isEmpty())
    }
}
