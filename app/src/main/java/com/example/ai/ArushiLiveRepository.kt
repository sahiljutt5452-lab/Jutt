package com.example.ai

import com.example.audio.MicAudioChunk
import com.example.diagnostics.PipelineLogger
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface LiveSessionEvent {
    data object Connected : LiveSessionEvent
    data class Disconnected(val reason: String? = null) : LiveSessionEvent
    data class AudioOutputReceived(val base64Pcm: String, val mimeType: String) : LiveSessionEvent
    data class SamplePreviewNotice(val headline: String, val detail: String) : LiveSessionEvent
    data class ToolCallRequested(
        val callId: String,
        val toolName: String,
        val arguments: Map<String, String>,
    ) : LiveSessionEvent
    data object TurnCompleted : LiveSessionEvent
    data object Interrupted : LiveSessionEvent
    data class Error(val message: String, val cause: Throwable? = null) : LiveSessionEvent
}

/**
 * Clean abstraction for Arushi's live voice-to-voice session.
 * Backed by [PlaceholderArushiLiveRepository] until Firebase AI Logic is enabled.
 */
interface ArushiLiveRepository {
    val isConnected: StateFlow<Boolean>
    val isFirebaseRequiredNoticeActive: Boolean
    val events: Flow<LiveSessionEvent>

    suspend fun connect(): Result<Unit>
    suspend fun sendAudioChunk(chunk: MicAudioChunk)
    suspend fun sendToolResponse(callId: String, toolName: String, payloadJson: String)
    suspend fun notifyInterruption()
    suspend fun disconnect()
}

/**
 * Placeholder implementation used when Firebase setup was declined.
 * Never embeds API keys, never calls Gemini REST directly, and never fakes voice with TTS.
 * Keeps microphone capture, audio diagnostics, and Android device actions testable while
 * clearly surfacing that live Gemini voice AI requires Firebase.
 */
class PlaceholderArushiLiveRepository : ArushiLiveRepository {
    companion object {
        private const val TAG = "LiveSession"
    }

    private val _isConnected = MutableStateFlow(false)
    override val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    override val isFirebaseRequiredNoticeActive: Boolean = true

    private val _events = MutableSharedFlow<LiveSessionEvent>(extraBufferCapacity = 32)
    override val events: Flow<LiveSessionEvent> = _events.asSharedFlow()

    private var sentChunksCount = 0
    private var previewShownForTurn = false

    override suspend fun connect(): Result<Unit> {
        return runCatching {
            PipelineLogger.info(
                TAG,
                "Initializing session (model=${ArushiConfig.PREFERRED_LIVE_MODEL}, Firebase AI Logic not provisioned)",
            )
            delay(280)
            sentChunksCount = 0
            previewShownForTurn = false
            _isConnected.value = true
            PipelineLogger.warn(
                TAG,
                "Session connected in Sample Preview mode — enable Firebase AI Logic for live Gemini voice output",
            )
            _events.emit(LiveSessionEvent.Connected)
            _events.emit(
                LiveSessionEvent.SamplePreviewNotice(
                    headline = "Sample Preview • Firebase Required for Live Voice",
                    detail = "Microphone capture & Android actions are live. Enable Firebase to stream real Gemini audio from Arushi.",
                ),
            )
        }
    }

    override suspend fun sendAudioChunk(chunk: MicAudioChunk) {
        if (!_isConnected.value) return
        sentChunksCount++
        if (sentChunksCount == 1 || sentChunksCount % 30 == 0) {
            PipelineLogger.info(
                TAG,
                "User audio chunk #$sentChunksCount ready (${chunk.pcmBytes.size}B PCM16 @ ${chunk.sampleRate}Hz) — awaiting Firebase AI Logic backend",
            )
        }
        if (!previewShownForTurn && chunk.rmsLevel > 0.14f) {
            previewShownForTurn = true
            _events.emit(
                LiveSessionEvent.SamplePreviewNotice(
                    headline = "Sample Response (Firebase Required)",
                    detail = "\"Hey! Mic input is crisp and live. Connect Firebase AI Logic whenever you want my real voice back!\"",
                ),
            )
        }
    }

    override suspend fun sendToolResponse(callId: String, toolName: String, payloadJson: String) {
        PipelineLogger.info(TAG, "Structured tool response prepared ($toolName/$callId): $payloadJson")
    }

    override suspend fun notifyInterruption() {
        previewShownForTurn = false
        PipelineLogger.info(TAG, "User interruption signaled to session")
        _events.emit(LiveSessionEvent.Interrupted)
    }

    override suspend fun disconnect() {
        if (_isConnected.value) {
            _isConnected.value = false
            PipelineLogger.info(TAG, "Session disconnected cleanly")
            _events.emit(LiveSessionEvent.Disconnected("User ended session"))
        }
    }
}
