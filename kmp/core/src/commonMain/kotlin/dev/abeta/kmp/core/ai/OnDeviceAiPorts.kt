@file:Suppress("ktlint:standard:filename", "MatchingDeclarationName")

package dev.abeta.kmp.core.ai

import dev.abeta.kmp.core.result.AppResult
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/**
 * Execution routing tier indicating where AI inference is performed.
 */
@Serializable
enum class AiRouteTier {
    ON_DEVICE_ZERO_COST,
    LAN_BRIDGE,
    CLOUD_BYOK,
}

/**
 * Incremental text chunk emitted during streaming AI inference.
 */
@Serializable
data class InferenceChunk(
    val text: String,
    val isFinal: Boolean = false,
    val routeTier: AiRouteTier = AiRouteTier.ON_DEVICE_ZERO_COST,
)

/**
 * Normalized text-generation request passed to a [StreamingTextInferencePort].
 */
@Serializable
data class TextInferenceRequest(
    val prompt: String,
    val systemPrompt: String = "",
    val maxTokens: Int = DEFAULT_MAX_TOKENS,
    val temperature: Double = DEFAULT_TEMPERATURE,
) {
    companion object {
        const val DEFAULT_MAX_TOKENS: Int = 512
        const val DEFAULT_TEMPERATURE: Double = 0.2
    }
}

/**
 * Dependency-inverted port for streaming text inference across on-device, LAN, or BYOK cloud engines.
 */
interface StreamingTextInferencePort {
    /** Routing tier provided by this inference engine. */
    val tier: AiRouteTier

    /** Human-readable identifier for diagnostics and telemetry. */
    val engineName: String

    /** Returns `true` when the engine is ready to serve requests on the current device. */
    suspend fun isAvailable(): Boolean

    /** Streams incremental [InferenceChunk] tokens for [request]. */
    fun stream(request: TextInferenceRequest): Flow<InferenceChunk>
}

/**
 * Metadata describing a downloadable on-device AI model artifact and its hardware footprint.
 */
@Serializable
data class ModelArtifactSpec(
    val id: String,
    val displayName: String,
    val downloadUrl: String,
    val downloadSizeMb: Int,
    val runtimeRamMb: Int,
    val minDeviceRamMb: Int,
    val expectedSha256: String = "",
    val companionArtifactUrl: String = "",
)

/**
 * Policy guardrails evaluated before initiating an on-device model OTA download or load.
 */
@Serializable
data class ModelOtaPolicy(
    val maxRuntimeRamMb: Int = DEFAULT_MAX_RUNTIME_RAM_MB,
    val minFreeStorageMultiplier: Int = DEFAULT_MIN_FREE_STORAGE_MULTIPLIER,
    val requireHttps: Boolean = true,
    val requireWifiOnly: Boolean = true,
    val lowBatteryUnloadPct: Int = DEFAULT_LOW_BATTERY_UNLOAD_PCT,
) {
    companion object {
        const val DEFAULT_MAX_RUNTIME_RAM_MB: Int = 2560
        const val DEFAULT_MIN_FREE_STORAGE_MULTIPLIER: Int = 2
        const val DEFAULT_LOW_BATTERY_UNLOAD_PCT: Int = 15
    }
}

/**
 * Deterministic preflight decision returned by [ModelOtaPreflightEvaluator.evaluate].
 */
@Serializable
data class ModelOtaPreflightResult(
    val allowed: Boolean,
    val reasons: List<String>,
)

/**
 * Pure multiplatform policy evaluator deciding whether an on-device model OTA download/load is safe.
 */
object ModelOtaPreflightEvaluator {
    /**
     * Evaluates [spec] against current device hardware/environment telemetry and [policy].
     *
     * Returns [ModelOtaPreflightResult.allowed] `== true` only when every policy constraint passes;
     * otherwise lists every human-readable blocking reason.
     */
    @Suppress("LongParameterList")
    fun evaluate(
        spec: ModelArtifactSpec,
        deviceRamMb: Int,
        freeStorageMb: Int,
        isWifiConnected: Boolean,
        batteryPct: Int,
        isThermalThrottled: Boolean,
        policy: ModelOtaPolicy = ModelOtaPolicy(),
    ): ModelOtaPreflightResult {
        val reasons = mutableListOf<String>()
        validateArtifactUrls(spec = spec, policy = policy, reasons = reasons)
        validateHardwareBudgets(
            spec = spec,
            deviceRamMb = deviceRamMb,
            freeStorageMb = freeStorageMb,
            policy = policy,
            reasons = reasons,
        )
        validateDeviceEnvironment(
            isWifiConnected = isWifiConnected,
            batteryPct = batteryPct,
            isThermalThrottled = isThermalThrottled,
            policy = policy,
            reasons = reasons,
        )
        return ModelOtaPreflightResult(allowed = reasons.isEmpty(), reasons = reasons.toList())
    }

    private fun validateArtifactUrls(
        spec: ModelArtifactSpec,
        policy: ModelOtaPolicy,
        reasons: MutableList<String>,
    ) {
        val primaryUrl = spec.downloadUrl.trim()
        if (primaryUrl.isEmpty()) {
            reasons.add("Model download URL must not be blank.")
        } else if (policy.requireHttps && !primaryUrl.startsWith("https://", ignoreCase = true)) {
            reasons.add("Model download URL must use HTTPS.")
        }

        val companionUrl = spec.companionArtifactUrl.trim()
        val invalidCompanionUrl =
            companionUrl.isNotEmpty() &&
                policy.requireHttps &&
                !companionUrl.startsWith("https://", ignoreCase = true)
        if (invalidCompanionUrl) {
            reasons.add("Companion artifact URL must use HTTPS.")
        }
    }

    private fun validateHardwareBudgets(
        spec: ModelArtifactSpec,
        deviceRamMb: Int,
        freeStorageMb: Int,
        policy: ModelOtaPolicy,
        reasons: MutableList<String>,
    ) {
        if (spec.runtimeRamMb <= 0) {
            reasons.add("Model runtime RAM requirement must be positive.")
        } else if (spec.runtimeRamMb > policy.maxRuntimeRamMb) {
            reasons.add(
                "Model runtime RAM (${spec.runtimeRamMb} MB) exceeds policy limit (${policy.maxRuntimeRamMb} MB).",
            )
        }

        if (deviceRamMb < spec.minDeviceRamMb) {
            reasons.add(
                "Device RAM ($deviceRamMb MB) is below model minimum (${spec.minDeviceRamMb} MB).",
            )
        }

        val multiplier = policy.minFreeStorageMultiplier.coerceAtLeast(1).toLong()
        if (spec.downloadSizeMb <= 0) {
            reasons.add("Model download size must be positive.")
        } else {
            val requiredStorageMb = spec.downloadSizeMb.toLong() * multiplier
            if (freeStorageMb.toLong() < requiredStorageMb) {
                reasons.add(
                    "Free storage ($freeStorageMb MB) is below required $requiredStorageMb MB " +
                        "(${multiplier}x ${spec.downloadSizeMb} MB).",
                )
            }
        }
    }

    private fun validateDeviceEnvironment(
        isWifiConnected: Boolean,
        batteryPct: Int,
        isThermalThrottled: Boolean,
        policy: ModelOtaPolicy,
        reasons: MutableList<String>,
    ) {
        if (policy.requireWifiOnly && !isWifiConnected) {
            reasons.add("Wi-Fi connection is required for model OTA download.")
        }
        if (batteryPct <= policy.lowBatteryUnloadPct) {
            reasons.add(
                "Battery level ($batteryPct%) is at or below unload threshold (${policy.lowBatteryUnloadPct}%).",
            )
        }
        if (isThermalThrottled) {
            reasons.add("Device is currently thermally throttled.")
        }
    }
}

/**
 * Structured text and barcode content extracted from an image or video artifact.
 */
@Serializable
data class ExtractedMediaPayload(
    val ocrText: String = "",
    val barcodes: List<String> = emptyList(),
    val audioTranscript: String = "",
    val frameCount: Int = 0,
)

/**
 * Dependency-inverted port for on-device OCR, barcode scanning, and video media extraction.
 */
interface OcrAndMediaExtractionPort {
    /** Extracts OCR text and barcodes from raw encoded image [bytes]. */
    suspend fun extractFromImage(bytes: ByteArray): AppResult<ExtractedMediaPayload>

    /** Extracts OCR text, barcodes, and optional audio transcript from a local video [uri]. */
    suspend fun extractFromVideoUri(
        uri: String,
        maxFrames: Int = DEFAULT_MAX_VIDEO_FRAMES,
    ): AppResult<ExtractedMediaPayload>

    companion object {
        const val DEFAULT_MAX_VIDEO_FRAMES: Int = 12
    }
}
