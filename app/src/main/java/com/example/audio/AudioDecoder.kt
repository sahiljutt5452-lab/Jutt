package com.example.audio

import android.util.Base64
import com.example.diagnostics.PipelineLogger
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class AudioFormatMetadata(
    val mimeType: String,
    val sampleRate: Int,
    val channelCount: Int,
)

data class DecodedAudioBuffer(
    val pcmBytes: ByteArray,
    val floatSamples: FloatArray,
    val sampleRate: Int,
    val channelCount: Int,
    val durationMs: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedAudioBuffer) return false
        return pcmBytes.contentEquals(other.pcmBytes) &&
            sampleRate == other.sampleRate &&
            channelCount == other.channelCount
    }

    override fun hashCode(): Int {
        var result = pcmBytes.contentHashCode()
        result = 31 * result + sampleRate
        result = 31 * result + channelCount
        return result
    }
}

object AudioDecoder {
    private const val TAG = "AudioDecoder"
    private const val DEFAULT_OUTPUT_SAMPLE_RATE = 24_000
    private const val DEFAULT_CHANNELS = 1

    fun parseMimeType(mimeType: String?): AudioFormatMetadata {
        val normalized = mimeType?.trim().orEmpty().ifEmpty { "audio/pcm;rate=$DEFAULT_OUTPUT_SAMPLE_RATE" }
        var sampleRate = DEFAULT_OUTPUT_SAMPLE_RATE
        var channels = DEFAULT_CHANNELS

        val parts = normalized.split(";")
        for (part in parts) {
            val trimmed = part.trim().lowercase()
            if (trimmed.startsWith("rate=")) {
                trimmed.removePrefix("rate=").toIntOrNull()?.let { parsed ->
                    if (parsed in 8_000..48_000) sampleRate = parsed
                }
            } else if (trimmed.startsWith("channels=")) {
                trimmed.removePrefix("channels=").toIntOrNull()?.let { parsed ->
                    if (parsed in 1..2) channels = parsed
                }
            }
        }
        PipelineLogger.info(TAG, "Audio MIME type=$normalized sampleRate=$sampleRate channels=$channels")
        return AudioFormatMetadata(mimeType = normalized, sampleRate = sampleRate, channelCount = channels)
    }

    fun decodeBase64Pcm16(
        base64Data: String,
        mimeType: String?,
    ): Result<DecodedAudioBuffer> {
        return runCatching {
            val metadata = parseMimeType(mimeType)
            PipelineLogger.info(TAG, "Base64 decoding started (chars=${base64Data.length})")
            val decodedBytes = Base64.decode(base64Data, Base64.DEFAULT)
            require(decodedBytes.isNotEmpty()) { "Decoded audio byte array is empty" }
            PipelineLogger.info(TAG, "Base64 decoding successful (bytes=${decodedBytes.size})")
            decodeRawPcm16(decodedBytes, metadata.sampleRate, metadata.channelCount)
        }.onFailure { err ->
            PipelineLogger.error(TAG, "Audio decoding error", err)
        }
    }

    fun decodeRawPcm16(
        pcmBytes: ByteArray,
        sampleRate: Int = DEFAULT_OUTPUT_SAMPLE_RATE,
        channelCount: Int = DEFAULT_CHANNELS,
    ): DecodedAudioBuffer {
        PipelineLogger.info(TAG, "PCM decoding started (bytes=${pcmBytes.size})")
        // Align to 2-byte boundary for signed 16-bit PCM without corrupting binary data
        val alignedLength = pcmBytes.size - (pcmBytes.size % 2)
        require(alignedLength >= 2) { "PCM buffer too small: ${pcmBytes.size} bytes" }

        val sampleCount = alignedLength / 2
        val shortBuffer = ByteBuffer
            .wrap(pcmBytes, 0, alignedLength)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
        val shorts = ShortArray(sampleCount)
        shortBuffer.get(shorts)
        PipelineLogger.info(TAG, "Int16 conversion successful (samples=$sampleCount)")

        val floats = FloatArray(sampleCount) { idx ->
            (shorts[idx] / 32768.0f).coerceIn(-1.0f, 1.0f)
        }
        PipelineLogger.info(TAG, "Float32 conversion successful (samples=${floats.size})")

        val frames = sampleCount / channelCount.coerceAtLeast(1)
        val durationMs = ((frames * 1000L) / sampleRate.coerceAtLeast(1)).coerceAtLeast(1L)
        val alignedBytes = if (alignedLength == pcmBytes.size) pcmBytes else pcmBytes.copyOf(alignedLength)
        PipelineLogger.info(TAG, "AudioBuffer created (duration=${durationMs}ms, rate=$sampleRate)")

        return DecodedAudioBuffer(
            pcmBytes = alignedBytes,
            floatSamples = floats,
            sampleRate = sampleRate,
            channelCount = channelCount,
            durationMs = durationMs,
        )
    }
}
