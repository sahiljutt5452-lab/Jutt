package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Base64
import com.example.diagnostics.PipelineLogger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class MicAudioChunk(
    val pcmBytes: ByteArray,
    val base64Pcm: String,
    val sampleRate: Int,
    val channelCount: Int,
    val rmsLevel: Float,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MicAudioChunk) return false
        return pcmBytes.contentEquals(other.pcmBytes) && sampleRate == other.sampleRate
    }

    override fun hashCode(): Int = pcmBytes.contentHashCode()
}

class AudioCaptureManager(
    private val scope: CoroutineScope,
) {
    companion object {
        private const val TAG = "AudioCapture"
        const val SAMPLE_RATE = 16_000
        const val CHANNELS = 1
        private const val CHUNK_SAMPLES = 1_600 // 100ms at 16kHz
        private const val VAD_SPEECH_THRESHOLD = 0.085f
    }

    private var audioRecord: AudioRecord? = null
    private var captureJob: Job? = null
    private var chunkLogCounter = 0

    private val _isCapturing = MutableStateFlow(false)
    val isCapturing: StateFlow<Boolean> = _isCapturing.asStateFlow()

    private val _inputLevel = MutableStateFlow(0f)
    val inputLevel: StateFlow<Float> = _inputLevel.asStateFlow()

    private val _waveformBars = MutableStateFlow(List(9) { 0.12f })
    val waveformBars: StateFlow<List<Float>> = _waveformBars.asStateFlow()

    private val _audioChunks = MutableSharedFlow<MicAudioChunk>(extraBufferCapacity = 32)
    val audioChunks: SharedFlow<MicAudioChunk> = _audioChunks.asSharedFlow()

    private val _speechDetected = MutableSharedFlow<Float>(extraBufferCapacity = 8)
    val speechDetected: SharedFlow<Float> = _speechDetected.asSharedFlow()

    @SuppressLint("MissingPermission")
    fun startCapture(): Result<Unit> {
        if (_isCapturing.value) {
            return Result.success(Unit)
        }

        return runCatching {
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            require(minBuffer > 0) { "Microphone hardware unavailable (minBuffer=$minBuffer)" }

            val bufferBytes = maxOf(minBuffer * 2, CHUNK_SAMPLES * 2 * 2)
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes,
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                error("Failed to initialize AudioRecord at ${SAMPLE_RATE}Hz mono PCM16")
            }

            audioRecord = recorder
            recorder.startRecording()
            _isCapturing.value = true
            chunkLogCounter = 0
            PipelineLogger.info(TAG, "Microphone started (${SAMPLE_RATE}Hz, 16-bit PCM, Mono)")

            captureJob = scope.launch(Dispatchers.IO) {
                val sampleBuffer = ShortArray(CHUNK_SAMPLES)
                val byteBuffer = ByteBuffer.allocate(CHUNK_SAMPLES * 2).order(ByteOrder.LITTLE_ENDIAN)

                try {
                    while (isActive && _isCapturing.value) {
                        val readCount = recorder.read(sampleBuffer, 0, sampleBuffer.size)
                        if (readCount > 0) {
                            byteBuffer.clear()
                            var sumSquares = 0.0
                            for (i in 0 until readCount) {
                                val s = sampleBuffer[i]
                                byteBuffer.putShort(s)
                                val normalized = s / 32768.0
                                sumSquares += normalized * normalized
                            }
                            val rms = sqrt(sumSquares / readCount).toFloat().coerceIn(0f, 1f)
                            val boostedLevel = (rms * 3.8f).coerceIn(0f, 1f)
                            _inputLevel.value = boostedLevel
                            _waveformBars.value = computeBars(sampleBuffer, readCount)

                            if (boostedLevel >= VAD_SPEECH_THRESHOLD) {
                                _speechDetected.tryEmit(boostedLevel)
                            }

                            val pcmBytes = ByteArray(readCount * 2)
                            byteBuffer.flip()
                            byteBuffer.get(pcmBytes)
                            val base64 = Base64.encodeToString(pcmBytes, Base64.NO_WRAP)

                            chunkLogCounter++
                            if (chunkLogCounter == 1 || chunkLogCounter % 25 == 0) {
                                PipelineLogger.info(
                                    TAG,
                                    "Microphone audio chunk #$chunkLogCounter created (bytes=${pcmBytes.size}, rms=${"%.3f".format(rms)})",
                                )
                            }

                            _audioChunks.tryEmit(
                                MicAudioChunk(
                                    pcmBytes = pcmBytes,
                                    base64Pcm = base64,
                                    sampleRate = SAMPLE_RATE,
                                    channelCount = CHANNELS,
                                    rmsLevel = boostedLevel,
                                ),
                            )
                        } else if (readCount < 0) {
                            PipelineLogger.error(TAG, "AudioRecord read error code=$readCount")
                            break
                        }
                    }
                } finally {
                    _inputLevel.value = 0f
                    _waveformBars.value = List(9) { 0.12f }
                }
            }
        }.onFailure { err ->
            _isCapturing.value = false
            PipelineLogger.error(TAG, "Failed to start microphone capture", err)
        }
    }

    suspend fun stopCapture() {
        if (!_isCapturing.value && audioRecord == null) return
        _isCapturing.value = false
        captureJob?.cancelAndJoin()
        captureJob = null
        try {
            audioRecord?.let { rec ->
                if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    rec.stop()
                }
                rec.release()
            }
        } catch (e: Exception) {
            PipelineLogger.error(TAG, "Error stopping AudioRecord", e)
        } finally {
            audioRecord = null
            _inputLevel.value = 0f
            _waveformBars.value = List(9) { 0.12f }
            PipelineLogger.info(TAG, "Microphone stopped")
        }
    }

    private fun computeBars(samples: ShortArray, count: Int): List<Float> {
        val barCount = 9
        val step = (count / barCount).coerceAtLeast(1)
        return List(barCount) { b ->
            val start = b * step
            val end = minOf(start + step, count)
            var peak = 0f
            for (i in start until end) {
                val amp = kotlin.math.abs(samples[i] / 32768f)
                if (amp > peak) peak = amp
            }
            (0.12f + peak * 2.4f).coerceIn(0.12f, 1f)
        }
    }
}
