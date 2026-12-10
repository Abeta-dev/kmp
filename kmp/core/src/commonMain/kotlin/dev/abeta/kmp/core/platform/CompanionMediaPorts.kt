@file:Suppress("ktlint:standard:filename", "MatchingDeclarationName")

package dev.abeta.kmp.core.platform

import dev.abeta.kmp.core.error.ForbiddenError
import dev.abeta.kmp.core.result.AppResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.Serializable

/**
 * Preferred camera lens direction for [CameraCaptureRequest].
 */
@Serializable
enum class CameraLensFacing {
    BACK,
    FRONT,
}

/**
 * Parameters describing a native camera capture request.
 */
@Serializable
data class CameraCaptureRequest(
    val lensFacing: CameraLensFacing = CameraLensFacing.BACK,
    val maxDimensionPx: Int? = null,
    val jpegQuality: Int = DEFAULT_JPEG_QUALITY,
) {
    companion object {
        const val DEFAULT_JPEG_QUALITY: Int = 85
    }
}

/**
 * Captured photo metadata returned by [CameraCapturePort.capturePhoto].
 */
@Serializable
data class CapturedPhoto(
    val uri: String,
    val mimeType: String = "image/jpeg",
    val widthPx: Int? = null,
    val heightPx: Int? = null,
    val sizeBytes: Long? = null,
    val capturedAtEpochMillis: Long? = null,
)

/**
 * Dependency-inverted port abstracting native OS camera photo capture.
 */
interface CameraCapturePort {
    /** Captures a still photo matching [request] and returns its [CapturedPhoto] metadata. */
    suspend fun capturePhoto(request: CameraCaptureRequest = CameraCaptureRequest()): AppResult<CapturedPhoto>
}

/** Fallback [CameraCapturePort] when native camera capture is not bound on the host. */
object UnavailableCameraCapturePort : CameraCapturePort {
    override suspend fun capturePhoto(request: CameraCaptureRequest): AppResult<CapturedPhoto> =
        AppResult.Failure(
            ForbiddenError(resource = "camera_capture", message = "Camera capture is not bound on this host."),
        )
}

/**
 * Parameters describing a multi-page native document scan session.
 */
@Serializable
data class DocumentScanRequest(
    val maxPages: Int = DEFAULT_MAX_PAGES,
    val allowGalleryImport: Boolean = true,
    val extractText: Boolean = false,
) {
    companion object {
        const val DEFAULT_MAX_PAGES: Int = 10
    }
}

/**
 * Single scanned page metadata returned inside [ScannedDocumentResult].
 */
@Serializable
data class ScannedDocumentPage(
    val pageIndex: Int,
    val imageUri: String,
    val mimeType: String = "image/jpeg",
    val ocrText: String? = null,
)

/**
 * Completed document scan output containing page images and an optional merged PDF URI.
 */
@Serializable
data class ScannedDocumentResult(
    val pages: List<ScannedDocumentPage>,
    val pdfUri: String? = null,
)

/**
 * Dependency-inverted port abstracting native OS document scanners (VisionKit / ML Kit).
 */
interface DocumentScannerPort {
    /** Launches the host document scanner matching [request] and returns the scanned pages. */
    suspend fun scanDocument(request: DocumentScanRequest = DocumentScanRequest()): AppResult<ScannedDocumentResult>
}

/** Fallback [DocumentScannerPort] when document scanning is unavailable on the host. */
object UnavailableDocumentScannerPort : DocumentScannerPort {
    override suspend fun scanDocument(request: DocumentScanRequest): AppResult<ScannedDocumentResult> =
        AppResult.Failure(
            ForbiddenError(resource = "document_scanner", message = "Document scanner is not bound on this host."),
        )
}

/**
 * Configuration passed to [BackgroundAudioRecorderPort.startRecording].
 */
@Serializable
data class BackgroundRecordingRequest(
    val sampleRateHz: Int = AudioCaptureConfig.DEFAULT_SAMPLE_RATE_HZ,
    val channels: Int = AudioCaptureConfig.DEFAULT_CHANNELS,
    val maxDurationSeconds: Int? = null,
    val notificationTitle: String = "Recording audio",
)

/**
 * Completed background audio recording output returned by [BackgroundAudioRecorderPort.stopRecording].
 */
@Serializable
data class BackgroundRecordingResult(
    val sessionId: String,
    val fileUri: String,
    val mimeType: String = "audio/mp4",
    val durationMillis: Long,
    val sizeBytes: Long? = null,
)

/**
 * Dependency-inverted port for foreground-service / background-capable OS audio recording.
 */
interface BackgroundAudioRecorderPort {
    /** Reactive indicator of whether a background audio recording session is active. */
    val isRecording: StateFlow<Boolean>

    /** Starts a background recording session and returns its unique session identifier. */
    suspend fun startRecording(request: BackgroundRecordingRequest = BackgroundRecordingRequest()): AppResult<String>

    /** Stops the active session and returns the persisted [BackgroundRecordingResult]. */
    suspend fun stopRecording(): AppResult<BackgroundRecordingResult>

    /** Cancels and discards the active recording session. */
    suspend fun cancelRecording(): AppResult<Unit>
}

/** Fallback [BackgroundAudioRecorderPort] when background audio recording is unavailable on the host. */
object UnavailableBackgroundAudioRecorderPort : BackgroundAudioRecorderPort {
    private val idle = MutableStateFlow(false).asStateFlow()

    override val isRecording: StateFlow<Boolean> = idle

    override suspend fun startRecording(request: BackgroundRecordingRequest): AppResult<String> =
        AppResult.Failure(
            ForbiddenError(
                resource = "background_audio_recorder",
                message = "Background audio recording is not bound on this host.",
            ),
        )

    override suspend fun stopRecording(): AppResult<BackgroundRecordingResult> =
        AppResult.Failure(
            ForbiddenError(
                resource = "background_audio_recorder",
                message = "Background audio recording is not bound on this host.",
            ),
        )

    override suspend fun cancelRecording(): AppResult<Unit> = AppResult.Success(Unit)
}

/**
 * Geofence boundary transition events supported by [GeofenceMonitorPort].
 */
@Serializable
enum class GeofenceTransition {
    ENTER,
    EXIT,
    DWELL,
}

/**
 * Circular geographic region monitored by [GeofenceMonitorPort].
 */
@Serializable
data class GeofenceRegion(
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Float,
    val transitions: Set<GeofenceTransition> = setOf(GeofenceTransition.ENTER, GeofenceTransition.EXIT),
)

/**
 * Observed geofence boundary transition emitted by [GeofenceMonitorPort.events].
 */
@Serializable
data class GeofenceEvent(
    val regionId: String,
    val transition: GeofenceTransition,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val occurredAtEpochMillis: Long,
)

/**
 * Dependency-inverted port abstracting OS geofence registration and transition delivery.
 */
interface GeofenceMonitorPort {
    /** Stream of observed [GeofenceEvent] boundary transitions. */
    val events: Flow<GeofenceEvent>

    /** Registers or updates monitoring for [region]. */
    suspend fun registerRegion(region: GeofenceRegion): AppResult<Unit>

    /** Stops monitoring the region identified by [regionId]. */
    suspend fun unregisterRegion(regionId: String): AppResult<Unit>

    /** Returns the list of currently registered [GeofenceRegion] definitions. */
    suspend fun registeredRegions(): AppResult<List<GeofenceRegion>>
}

/** Fallback [GeofenceMonitorPort] when geofencing is unavailable on the host. */
object UnavailableGeofenceMonitorPort : GeofenceMonitorPort {
    override val events: Flow<GeofenceEvent> = emptyFlow()

    override suspend fun registerRegion(region: GeofenceRegion): AppResult<Unit> =
        AppResult.Failure(
            ForbiddenError(resource = "geofence_monitor", message = "Geofence monitor is not bound on this host."),
        )

    override suspend fun unregisterRegion(regionId: String): AppResult<Unit> =
        AppResult.Failure(
            ForbiddenError(resource = "geofence_monitor", message = "Geofence monitor is not bound on this host."),
        )

    override suspend fun registeredRegions(): AppResult<List<GeofenceRegion>> = AppResult.Success(emptyList())
}

/**
 * Service-discovery query parameters for local network mDNS / Bonjour / NSD peer browsing.
 */
@Serializable
data class LanDiscoveryRequest(
    val serviceType: String,
    val domain: String = "local.",
)

/**
 * Discovered local-network peer endpoint advertised over mDNS / Bonjour / NSD.
 */
@Serializable
data class DiscoveredLanPeer(
    val serviceName: String,
    val serviceType: String,
    val host: String,
    val port: Int,
    val txtRecords: Map<String, String> = emptyMap(),
)

/**
 * Dependency-inverted port abstracting mDNS / Bonjour / Android NSD peer discovery on the LAN.
 */
interface LanPeerDiscoveryPort {
    /** Emits updated snapshots of discovered local peers matching [request]. */
    fun discoverPeers(request: LanDiscoveryRequest): Flow<List<DiscoveredLanPeer>>

    /** Stops any active LAN service-discovery browse session. */
    suspend fun stopDiscovery()
}

/** Fallback [LanPeerDiscoveryPort] when LAN peer discovery is unavailable on the host. */
object UnavailableLanPeerDiscoveryPort : LanPeerDiscoveryPort {
    override fun discoverPeers(request: LanDiscoveryRequest): Flow<List<DiscoveredLanPeer>> = emptyFlow()

    override suspend fun stopDiscovery() {
        // No-op when LAN discovery is unavailable.
    }
}
