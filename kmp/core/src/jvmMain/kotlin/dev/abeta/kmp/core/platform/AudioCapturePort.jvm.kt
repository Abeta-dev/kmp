@file:Suppress("ktlint:standard:filename", "MatchingDeclarationName")

package dev.abeta.kmp.core.platform

import dev.abeta.kmp.core.coroutines.ioDispatcher
import dev.abeta.kmp.core.error.ForbiddenError
import dev.abeta.kmp.core.error.UnexpectedError
import dev.abeta.kmp.core.error.ValidationError
import dev.abeta.kmp.core.result.AppResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.TargetDataLine

private const val JVM_AUDIO_LEVEL_CAPACITY = 64
private const val PCM_CHUNK_BYTES = 1024

internal class JvmAudioCapturePort(
    private val captureScope: CoroutineScope = CoroutineScope(SupervisorJob() + ioDispatcher),
    private val maxCaptureBytes: Int = DEFAULT_MAX_CAPTURE_BYTES,
) : AudioCapturePort,
    AutoCloseable {
    init {
        require(maxCaptureBytes > 0) { "maxCaptureBytes must be positive." }
    }

    private val lock = Any()
    private val _state = MutableStateFlow(AudioCaptureState.IDLE)
    override val state: StateFlow<AudioCaptureState> = _state.asStateFlow()

    private val _levels =
        MutableSharedFlow<AudioLevelSample>(
            extraBufferCapacity = JVM_AUDIO_LEVEL_CAPACITY,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    override val levels: Flow<AudioLevelSample> = _levels.asSharedFlow()

    private var activeLine: TargetDataLine? = null
    private var readerJob: Job? = null
    private var capturedBytes: ByteArrayOutputStream? = null
    private var closed: Boolean = false

    override suspend fun startCapture(config: AudioCaptureConfig): AppResult<Unit> {
        val validationError = validateConfig(config)
        return if (validationError != null) {
            AppResult.Failure(validationError)
        } else {
            withContext(ioDispatcher) {
                synchronized(lock) {
                    startCaptureLocked(config)
                }
            }
        }
    }

    override suspend fun stopCapture(): AppResult<ByteArray> {
        val stopped =
            withContext(ioDispatcher) {
                synchronized(lock) {
                    if (_state.value != AudioCaptureState.RECORDING) {
                        null
                    } else {
                        closeLineLocked()
                        val job = readerJob
                        readerJob = null
                        val output = capturedBytes
                        capturedBytes = null
                        _state.value = AudioCaptureState.IDLE
                        job to output
                    }
                }
            }
                ?: return AppResult.Failure(
                    ForbiddenError(resource = "audio_capture", message = "No active audio capture session to stop."),
                )
        stopped.first?.join()
        return AppResult.Success(stopped.second?.toByteArray() ?: ByteArray(0))
    }

    override fun cancelCapture() {
        synchronized(lock) {
            closeLineLocked()
            readerJob?.cancel()
            readerJob = null
            capturedBytes = null
            _state.value = AudioCaptureState.IDLE
        }
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            closeLineLocked()
            readerJob?.cancel()
            readerJob = null
            capturedBytes = null
            _state.value = AudioCaptureState.IDLE
        }
        captureScope.cancel()
    }

    private fun startCaptureLocked(config: AudioCaptureConfig): AppResult<Unit> {
        val format =
            AudioFormat(
                config.sampleRateHz.toFloat(),
                config.bitDepth,
                config.channels,
                true,
                false,
            )
        val info = DataLine.Info(TargetDataLine::class.java, format)
        return when {
            closed -> {
                AppResult.Failure(
                    ForbiddenError(resource = "audio_capture", message = "Audio capture port has been closed."),
                )
            }

            _state.value == AudioCaptureState.RECORDING -> {
                AppResult.Failure(
                    ForbiddenError(resource = "audio_capture", message = "Audio capture is already active."),
                )
            }

            !AudioSystem.isLineSupported(info) -> {
                AppResult.Failure(
                    ForbiddenError(
                        resource = "audio_capture",
                        message = "No JVM audio input line supports ${config.sampleRateHz}Hz/${config.bitDepth}-bit.",
                    ),
                )
            }

            else -> {
                openAndStartLineLocked(info, format, config.bitDepth)
            }
        }
    }

    private fun validateConfig(config: AudioCaptureConfig): ValidationError? =
        when {
            config.sampleRateHz <= 0 -> {
                ValidationError(field = "sampleRateHz", message = "Sample rate must be positive.")
            }

            config.channels <= 0 -> {
                ValidationError(field = "channels", message = "Channel count must be positive.")
            }

            config.bitDepth != PCM_16_BIT_DEPTH && config.bitDepth != PCM_8_BIT_DEPTH -> {
                ValidationError(field = "bitDepth", message = "Unsupported PCM bit depth: ${config.bitDepth}.")
            }

            else -> {
                null
            }
        }

    @Suppress("TooGenericExceptionCaught")
    private fun openAndStartLineLocked(
        info: DataLine.Info,
        format: AudioFormat,
        bitDepth: Int,
    ): AppResult<Unit> =
        try {
            val line = AudioSystem.getLine(info) as TargetDataLine
            line.open(format)
            line.start()
            val output = ByteArrayOutputStream()
            activeLine = line
            capturedBytes = output
            _state.value = AudioCaptureState.RECORDING
            readerJob =
                captureScope.launch {
                    readAudioLoop(line = line, output = output, bitDepth = bitDepth, isLoopActive = { isActive })
                }
            AppResult.Success(Unit)
        } catch (err: LineUnavailableException) {
            closeLineLocked()
            AppResult.Failure(
                ForbiddenError(
                    resource = "audio_capture",
                    message = "Audio capture device unavailable: ${err.message}",
                    cause = err,
                ),
            )
        } catch (err: SecurityException) {
            closeLineLocked()
            AppResult.Failure(
                ForbiddenError(
                    resource = "audio_capture",
                    message = "Audio capture permission denied: ${err.message}",
                    cause = err,
                ),
            )
        } catch (err: Throwable) {
            closeLineLocked()
            AppResult.Failure(
                UnexpectedError(message = "Unable to start JVM audio capture: ${err.message}", cause = err),
            )
        }

    @Suppress("TooGenericExceptionCaught")
    internal fun readAudioLoop(
        line: TargetDataLine,
        output: ByteArrayOutputStream,
        bitDepth: Int,
        isLoopActive: () -> Boolean,
    ) {
        val chunk = ByteArray(PCM_CHUNK_BYTES)
        var totalWritten = 0
        try {
            while (isLoopActive() && line.isOpen && totalWritten < maxCaptureBytes) {
                val read = line.read(chunk, 0, chunk.size)
                if (read <= 0) break
                val allowed = minOf(read, maxCaptureBytes - totalWritten)
                if (allowed > 0) {
                    output.write(chunk, 0, allowed)
                    totalWritten += allowed
                    _levels.tryEmit(computePcmAudioLevel(buffer = chunk, length = allowed, bitDepth = bitDepth))
                }
            }
        } catch (_: Throwable) {
            // Line closed by stopCapture/cancelCapture or disconnected mid-stream.
        } finally {
            synchronized(lock) {
                if (activeLine === line) {
                    closeLineLocked()
                    readerJob = null
                    capturedBytes = null
                    _state.value = AudioCaptureState.IDLE
                } else {
                    runCatching { line.stop() }
                    runCatching { line.close() }
                }
            }
        }
    }

    private fun closeLineLocked() {
        val line = activeLine
        activeLine = null
        runCatching { line?.stop() }
        runCatching { line?.close() }
    }

    companion object {
        /** Default maximum buffered PCM payload size (16 MiB) per capture session. */
        internal const val DEFAULT_MAX_CAPTURE_BYTES: Int = 16_777_216
    }
}

/** Creates a JVM `javax.sound.sampled` [TargetDataLine]-backed [AudioCapturePort]. */
actual fun createPlatformAudioCapturePort(): AudioCapturePort = JvmAudioCapturePort()
