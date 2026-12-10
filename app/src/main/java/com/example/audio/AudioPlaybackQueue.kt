package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.diagnostics.PipelineLogger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AudioPlaybackQueue(
    private val scope: CoroutineScope,
) {
    companion object {
        private const val TAG = "AudioPlaybackQueue"
        private const val DEFAULT_SAMPLE_RATE = 24_000
    }

    private val trackMutex = Mutex()
    private var audioTrack: AudioTrack? = null
    private var currentSampleRate = DEFAULT_SAMPLE_RATE
    private var currentChannels = 1

    private var queueChannel = Channel<DecodedAudioBuffer>(Channel.UNLIMITED)
    private var consumerJob: Job? = null

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _outputLevel = MutableStateFlow(0f)
    val outputLevel: StateFlow<Float> = _outputLevel.asStateFlow()

    private val _outputStateLabel = MutableStateFlow("uninitialized")
    val outputStateLabel: StateFlow<String> = _outputStateLabel.asStateFlow()

    fun prepare() {
        scope.launch(Dispatchers.IO) {
            ensureTrackLocked(DEFAULT_SAMPLE_RATE, 1)
            startConsumerIfNeeded()
        }
    }

    fun enqueue(buffer: DecodedAudioBuffer) {
        startConsumerIfNeeded()
        queueChannel.trySend(buffer)
    }

    /**
     * Speaker Diagnostic Test: Plays a 440Hz tone through the exact same
     * persistent AudioTrack output pipeline and queue used for Arushi's voice.
     */
    fun playDiagnosticTone(frequencyHz: Double = 440.0, durationMs: Int = 550): Result<Unit> {
        return runCatching {
            val sampleRate = DEFAULT_SAMPLE_RATE
            val totalSamples = (sampleRate * durationMs) / 1000
            val byteBuffer = ByteBuffer.allocate(totalSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
            val fadeSamples = (sampleRate * 0.02).toInt().coerceAtLeast(1)

            for (i in 0 until totalSamples) {
                val env = when {
                    i < fadeSamples -> i.toDouble() / fadeSamples
                    i > totalSamples - fadeSamples -> (totalSamples - i).toDouble() / fadeSamples
                    else -> 1.0
                }
                val value = sin(2.0 * PI * frequencyHz * i / sampleRate) * env * 0.35
                val pcm = (value * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                byteBuffer.putShort(pcm)
            }
            val decoded = AudioDecoder.decodeRawPcm16(
                pcmBytes = byteBuffer.array(),
                sampleRate = sampleRate,
                channelCount = 1,
            )
            PipelineLogger.info(TAG, "Speaker diagnostic 440Hz tone queued through AudioTrack output graph")
            enqueue(decoded)
        }.onFailure { err ->
            PipelineLogger.error(TAG, "Speaker diagnostic failed", err)
        }
    }

    suspend fun interrupt() {
        PipelineLogger.warn(TAG, "Audio playback interrupted; clearing queued chunks")
        while (queueChannel.tryReceive().isSuccess) {
            // Drain pending audio chunks
        }
        trackMutex.withLock {
            audioTrack?.let { track ->
                try {
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        track.pause()
                    }
                    track.flush()
                    track.play()
                    _outputStateLabel.value = "running"
                } catch (e: Exception) {
                    PipelineLogger.error(TAG, "Error flushing AudioTrack during interruption", e)
                }
            }
        }
        _outputLevel.value = 0f
        _isPlaying.value = false
    }

    suspend fun release() {
        interrupt()
        consumerJob?.cancel()
        consumerJob = null
        queueChannel.close()
        queueChannel = Channel(Channel.UNLIMITED)
        trackMutex.withLock {
            audioTrack?.let { track ->
                try {
                    track.stop()
                    track.release()
                } catch (e: Exception) {
                    PipelineLogger.error(TAG, "Error releasing AudioTrack", e)
                }
            }
            audioTrack = null
            _outputStateLabel.value = "released"
        }
    }

    private fun startConsumerIfNeeded() {
        if (consumerJob?.isActive == true) return
        consumerJob = scope.launch(Dispatchers.IO) {
            for (chunk in queueChannel) {
                if (!isActive) break
                playChunkSequentially(chunk)
            }
        }
    }

    private suspend fun playChunkSequentially(chunk: DecodedAudioBuffer) {
        try {
            val track = ensureTrackLocked(chunk.sampleRate, chunk.channelCount)
            if (track == null) {
                PipelineLogger.error(TAG, "Audio playback error: AudioTrack unavailable")
                return
            }

            _isPlaying.value = true
            _outputLevel.value = computePeak(chunk.floatSamples)
            PipelineLogger.info(
                TAG,
                "Audio playback started (bytes=${chunk.pcmBytes.size}, duration=${chunk.durationMs}ms)",
            )

            var offset = 0
            while (offset < chunk.pcmBytes.size) {
                val written = track.write(
                    chunk.pcmBytes,
                    offset,
                    chunk.pcmBytes.size - offset,
                    AudioTrack.WRITE_BLOCKING,
                )
                if (written < 0) {
                    PipelineLogger.error(TAG, "AudioTrack write failed code=$written")
                    break
                }
                offset += written
            }

            PipelineLogger.info(TAG, "Audio playback ended (chunk bytes=$offset)")
        } catch (e: Exception) {
            PipelineLogger.error(TAG, "Audio playback error", e)
        } finally {
            if (queueChannel.isEmpty) {
                _outputLevel.value = 0f
                _isPlaying.value = false
            }
        }
    }

    private suspend fun ensureTrackLocked(sampleRate: Int, channelCount: Int): AudioTrack? {
        return trackMutex.withLock {
            val existing = audioTrack
            if (existing != null &&
                existing.state == AudioTrack.STATE_INITIALIZED &&
                currentSampleRate == sampleRate &&
                currentChannels == channelCount
            ) {
                if (existing.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    existing.play()
                    _outputStateLabel.value = "running"
                    PipelineLogger.info(TAG, "AudioTrack resumed (state=running)")
                }
                return@withLock existing
            }

            existing?.let {
                runCatching {
                    it.stop()
                    it.release()
                }
            }

            val channelMask = if (channelCount >= 2) {
                AudioFormat.CHANNEL_OUT_STEREO
            } else {
                AudioFormat.CHANNEL_OUT_MONO
            }
            val minBuffer = AudioTrack.getMinBufferSize(
                sampleRate,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(sampleRate / 5)

            val created = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(channelMask)
                        .build(),
                )
                .setBufferSizeInBytes(minBuffer * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            if (created.state != AudioTrack.STATE_INITIALIZED) {
                PipelineLogger.error(TAG, "AudioTrack initialization failed")
                created.release()
                _outputStateLabel.value = "error"
                return@withLock null
            }

            created.setVolume(1.0f)
            created.play()
            audioTrack = created
            currentSampleRate = sampleRate
            currentChannels = channelCount
            _outputStateLabel.value = "running"
            PipelineLogger.info(
                TAG,
                "AudioTrack initialized & connected to speaker (rate=$sampleRate, ch=$channelCount, volume=1.0)",
            )
            created
        }
    }

    private fun computePeak(samples: FloatArray): Float {
        var peak = 0f
        val step = (samples.size / 64).coerceAtLeast(1)
        var i = 0
        while (i < samples.size) {
            val v = abs(samples[i])
            if (v > peak) peak = v
            i += step
        }
        return (peak * 1.8f).coerceIn(0.15f, 1f)
    }
}
