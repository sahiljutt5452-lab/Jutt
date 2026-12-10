package com.example.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.actions.ContactMatch
import com.example.actions.DeviceActionBridge
import com.example.actions.DeviceActionOutcome
import com.example.ai.ArushiLiveRepository
import com.example.ai.AssistantState
import com.example.ai.LiveSessionEvent
import com.example.ai.PlaceholderArushiLiveRepository
import com.example.audio.AudioCaptureManager
import com.example.audio.AudioDecoder
import com.example.audio.AudioPlaybackQueue
import com.example.diagnostics.PipelineLogEntry
import com.example.diagnostics.PipelineLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ArushiUiState(
    val assistantState: AssistantState = AssistantState.IDLE,
    val isSessionActive: Boolean = false,
    val isMicCapturing: Boolean = false,
    val audioOutputState: String = "uninitialized",
    val inputLevel: Float = 0f,
    val outputLevel: Float = 0f,
    val waveformBars: List<Float> = List(9) { 0.12f },
    val statusHeadline: String = "Tap the mic to wake Arushi",
    val statusDetail: String = "Understands Hindi, English, Hinglish & 12+ languages automatically.",
    val isFirebaseNoticeVisible: Boolean = true,
    val samplePreviewHeadline: String? = null,
    val samplePreviewDetail: String? = null,
    val lastActionFeedback: String? = null,
    val errorMessage: String? = null,
    val disambiguationQuery: String? = null,
    val disambiguationMatches: List<ContactMatch> = emptyList(),
)

class ArushiViewModel(application: Application) : AndroidViewModel(application) {
    companion object {
        private const val TAG = "ArushiVM"
    }

    private val appContext = application.applicationContext
    private val audioCapture = AudioCaptureManager(viewModelScope)
    private val playbackQueue = AudioPlaybackQueue(viewModelScope)
    private val liveRepository: ArushiLiveRepository = PlaceholderArushiLiveRepository()
    private val deviceActions = DeviceActionBridge(appContext)

    private val _uiState = MutableStateFlow(
        ArushiUiState(
            isFirebaseNoticeVisible = liveRepository.isFirebaseRequiredNoticeActive,
        ),
    )
    val uiState: StateFlow<ArushiUiState> = _uiState.asStateFlow()

    val pipelineLogs: StateFlow<List<PipelineLogEntry>> = PipelineLogger.entries

    private val _pendingMicPermissionRequest = MutableStateFlow(false)
    val pendingMicPermissionRequest: StateFlow<Boolean> = _pendingMicPermissionRequest.asStateFlow()

    private val _pendingContactsPermissionQuery = MutableStateFlow<String?>(null)
    val pendingContactsPermissionQuery: StateFlow<String?> = _pendingContactsPermissionQuery.asStateFlow()

    init {
        observeAudioStreams()
        observeSessionEvents()
    }

    private fun observeAudioStreams() {
        viewModelScope.launch {
            audioCapture.isCapturing.collect { capturing ->
                _uiState.update { it.copy(isMicCapturing = capturing) }
            }
        }
        viewModelScope.launch {
            audioCapture.inputLevel.collect { level ->
                _uiState.update { it.copy(inputLevel = level) }
            }
        }
        viewModelScope.launch {
            audioCapture.waveformBars.collect { bars ->
                _uiState.update { it.copy(waveformBars = bars) }
            }
        }
        viewModelScope.launch {
            audioCapture.audioChunks.collect { chunk ->
                liveRepository.sendAudioChunk(chunk)
            }
        }
        viewModelScope.launch {
            audioCapture.speechDetected.collect {
                if (_uiState.value.assistantState == AssistantState.SPEAKING) {
                    PipelineLogger.warn(TAG, "User voice detected while Arushi was speaking; interrupting")
                    interruptPlayback()
                }
            }
        }
        viewModelScope.launch {
            playbackQueue.outputLevel.collect { level ->
                _uiState.update { it.copy(outputLevel = level) }
            }
        }
        viewModelScope.launch {
            playbackQueue.outputStateLabel.collect { label ->
                _uiState.update { it.copy(audioOutputState = label) }
            }
        }
        viewModelScope.launch {
            playbackQueue.isPlaying.collect { playing ->
                _uiState.update { state ->
                    val nextState = when {
                        playing -> AssistantState.SPEAKING
                        state.isSessionActive && state.isMicCapturing -> AssistantState.LISTENING
                        state.errorMessage != null -> AssistantState.ERROR
                        else -> AssistantState.IDLE
                    }
                    val nextHeadline = when (nextState) {
                        AssistantState.SPEAKING -> "Arushi is speaking..."
                        AssistantState.LISTENING -> "Listening to you..."
                        AssistantState.CONNECTING -> "Connecting to Arushi..."
                        AssistantState.ERROR -> state.statusHeadline
                        AssistantState.IDLE -> "Tap the mic to wake Arushi"
                    }
                    state.copy(
                        assistantState = nextState,
                        statusHeadline = nextHeadline,
                    )
                }
            }
        }
    }

    private fun observeSessionEvents() {
        viewModelScope.launch {
            liveRepository.events.collect { event ->
                when (event) {
                    is LiveSessionEvent.Connected -> {
                        _uiState.update {
                            it.copy(
                                isSessionActive = true,
                                assistantState = if (it.isMicCapturing) AssistantState.LISTENING else AssistantState.CONNECTING,
                                errorMessage = null,
                            )
                        }
                    }
                    is LiveSessionEvent.Disconnected -> {
                        _uiState.update {
                            it.copy(
                                isSessionActive = false,
                                assistantState = AssistantState.IDLE,
                                statusHeadline = "Session ended",
                                statusDetail = event.reason ?: "Tap the mic whenever you want to talk.",
                            )
                        }
                    }
                    is LiveSessionEvent.AudioOutputReceived -> {
                        PipelineLogger.info(TAG, "Gemini audio response received (mime=${event.mimeType})")
                        val decoded = AudioDecoder.decodeBase64Pcm16(event.base64Pcm, event.mimeType)
                        decoded.onSuccess { buffer ->
                            playbackQueue.enqueue(buffer)
                        }.onFailure { err ->
                            reportError("Audio decode error: ${err.localizedMessage ?: "Invalid PCM audio"}")
                        }
                    }
                    is LiveSessionEvent.SamplePreviewNotice -> {
                        _uiState.update {
                            it.copy(
                                samplePreviewHeadline = event.headline,
                                samplePreviewDetail = event.detail,
                            )
                        }
                    }
                    is LiveSessionEvent.ToolCallRequested -> {
                        handleToolCall(event.callId, event.toolName, event.arguments)
                    }
                    is LiveSessionEvent.TurnCompleted -> {
                        if (!playbackQueue.isPlaying.value && _uiState.value.isSessionActive) {
                            _uiState.update { it.copy(assistantState = AssistantState.LISTENING) }
                        }
                    }
                    is LiveSessionEvent.Interrupted -> {
                        interruptPlayback()
                    }
                    is LiveSessionEvent.Error -> {
                        PipelineLogger.error(TAG, event.message, event.cause)
                        reportError(event.message)
                    }
                }
            }
        }
    }

    fun onMicPowerButtonClicked() {
        val current = _uiState.value
        if (current.isSessionActive ||
            current.assistantState == AssistantState.CONNECTING ||
            current.assistantState == AssistantState.LISTENING ||
            current.assistantState == AssistantState.SPEAKING
        ) {
            stopSession()
            return
        }

        // Initialize output audio system immediately on genuine user interaction
        playbackQueue.prepare()

        val hasRecordPermission = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasRecordPermission) {
            PipelineLogger.info(TAG, "Microphone permission requested")
            _pendingMicPermissionRequest.value = true
        } else {
            startSession()
        }
    }

    fun onMicPermissionResult(granted: Boolean) {
        _pendingMicPermissionRequest.value = false
        if (granted) {
            PipelineLogger.info(TAG, "Microphone permission granted")
            startSession()
        } else {
            PipelineLogger.warn(TAG, "Microphone permission denied by user")
            reportError("Microphone permission is needed so Arushi can hear you.")
        }
    }

    private fun startSession() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    assistantState = AssistantState.CONNECTING,
                    statusHeadline = "Connecting to Arushi...",
                    statusDetail = "Preparing audio input and output pipeline.",
                    errorMessage = null,
                    samplePreviewHeadline = null,
                    samplePreviewDetail = null,
                )
            }

            val connectResult = liveRepository.connect()
            if (connectResult.isFailure) {
                val err = connectResult.exceptionOrNull()
                reportError(err?.localizedMessage ?: "Failed to connect live session.")
                return@launch
            }

            val micResult = audioCapture.startCapture()
            if (micResult.isFailure) {
                liveRepository.disconnect()
                val err = micResult.exceptionOrNull()
                reportError(err?.localizedMessage ?: "Unable to start microphone capture.")
                return@launch
            }

            _uiState.update {
                it.copy(
                    isSessionActive = true,
                    assistantState = AssistantState.LISTENING,
                    statusHeadline = "Listening to you...",
                    statusDetail = "Speak naturally in Hindi, English, Hinglish, or any language.",
                )
            }
        }
    }

    fun stopSession() {
        viewModelScope.launch {
            audioCapture.stopCapture()
            playbackQueue.interrupt()
            liveRepository.disconnect()
            _uiState.update {
                it.copy(
                    isSessionActive = false,
                    assistantState = AssistantState.IDLE,
                    statusHeadline = "Tap the mic to wake Arushi",
                    statusDetail = "Understands Hindi, English, Hinglish & 12+ languages automatically.",
                    errorMessage = null,
                )
            }
        }
    }

    fun interruptPlayback() {
        viewModelScope.launch {
            playbackQueue.interrupt()
            liveRepository.notifyInterruption()
            _uiState.update {
                val nextState = if (it.isSessionActive && it.isMicCapturing) {
                    AssistantState.LISTENING
                } else {
                    AssistantState.IDLE
                }
                it.copy(
                    assistantState = nextState,
                    statusHeadline = if (nextState == AssistantState.LISTENING) "Listening to you..." else "Tap the mic to wake Arushi",
                )
            }
        }
    }

    fun runSpeakerDiagnosticTest() {
        playbackQueue.prepare()
        val result = playbackQueue.playDiagnosticTone(frequencyHz = 440.0, durationMs = 550)
        result.onSuccess {
            _uiState.update {
                it.copy(
                    lastActionFeedback = "Playing 440Hz diagnostic tone through AudioTrack speaker output.",
                    errorMessage = null,
                )
            }
        }.onFailure { err ->
            reportError("Speaker diagnostic failed: ${err.localizedMessage ?: "AudioTrack error"}")
        }
    }

    fun openWhatsApp() = executeDeviceAction(callId = "ui_whatsapp", toolName = "openWhatsApp") {
        deviceActions.openWhatsApp()
    }

    fun openApp(appName: String) = executeDeviceAction(callId = "ui_open_app", toolName = "openApp") {
        deviceActions.openApp(appName)
    }

    fun openWebsite(url: String) = executeDeviceAction(callId = "ui_open_url", toolName = "openUrl") {
        deviceActions.openUrl(url)
    }

    fun dialNumber(phoneNumber: String) = executeDeviceAction(callId = "ui_make_call", toolName = "makeCall") {
        deviceActions.makeCall(phoneNumber)
    }

    fun callContactByName(contactName: String) = executeDeviceAction(callId = "ui_call_contact", toolName = "callContact") {
        deviceActions.callContact(contactName)
    }

    fun onContactsPermissionResult(granted: Boolean) {
        val pendingQuery = _pendingContactsPermissionQuery.value
        _pendingContactsPermissionQuery.value = null
        if (granted && !pendingQuery.isNullOrBlank()) {
            PipelineLogger.info(TAG, "READ_CONTACTS granted; retrying callContact('$pendingQuery')")
            callContactByName(pendingQuery)
        } else if (!granted) {
            PipelineLogger.warn(TAG, "READ_CONTACTS permission denied")
            _uiState.update {
                it.copy(
                    lastActionFeedback = "Contacts permission denied — I can still dial a spoken phone number directly.",
                )
            }
        }
    }

    fun selectDisambiguatedContact(contact: ContactMatch) {
        _uiState.update { it.copy(disambiguationQuery = null, disambiguationMatches = emptyList()) }
        dialNumber(contact.phoneNumber)
    }

    fun dismissDisambiguation() {
        _uiState.update { it.copy(disambiguationQuery = null, disambiguationMatches = emptyList()) }
    }

    fun clearLogs() {
        PipelineLogger.clear()
    }

    fun dismissError() {
        _uiState.update {
            it.copy(
                errorMessage = null,
                assistantState = if (it.isSessionActive) AssistantState.LISTENING else AssistantState.IDLE,
                statusHeadline = if (it.isSessionActive) "Listening to you..." else "Tap the mic to wake Arushi",
            )
        }
    }

    private fun handleToolCall(
        callId: String,
        toolName: String,
        args: Map<String, String>,
    ) {
        executeDeviceAction(callId, toolName) {
            when (toolName) {
                "openWhatsApp" -> deviceActions.openWhatsApp()
                "openApp" -> deviceActions.openApp(args["appName"].orEmpty())
                "openUrl", "openWebsite" -> deviceActions.openUrl(args["url"].orEmpty())
                "makeCall" -> deviceActions.makeCall(args["phoneNumber"].orEmpty())
                "callContact" -> deviceActions.callContact(args["contactName"].orEmpty())
                else -> DeviceActionOutcome.Failure(
                    action = toolName,
                    error = "Unsupported device action '$toolName'.",
                    jsonPayload = """{"success":false,"error":"Unsupported action"}""",
                )
            }
        }
    }

    private fun executeDeviceAction(
        callId: String,
        toolName: String,
        block: () -> DeviceActionOutcome,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = block()
            when (outcome) {
                is DeviceActionOutcome.Success -> {
                    liveRepository.sendToolResponse(callId, toolName, outcome.jsonPayload)
                    _uiState.update {
                        it.copy(
                            lastActionFeedback = outcome.message,
                            disambiguationQuery = null,
                            disambiguationMatches = emptyList(),
                            errorMessage = null,
                        )
                    }
                }
                is DeviceActionOutcome.NeedsPermission -> {
                    liveRepository.sendToolResponse(callId, toolName, outcome.jsonPayload)
                    _pendingContactsPermissionQuery.value = outcome.pendingContactQuery
                    _uiState.update {
                        it.copy(
                            lastActionFeedback = "Contacts permission needed to search '${outcome.pendingContactQuery.orEmpty()}'.",
                        )
                    }
                }
                is DeviceActionOutcome.NeedsContactDisambiguation -> {
                    liveRepository.sendToolResponse(callId, toolName, outcome.jsonPayload)
                    _uiState.update {
                        it.copy(
                            disambiguationQuery = outcome.query,
                            disambiguationMatches = outcome.matches,
                            lastActionFeedback = "Found ${outcome.matches.size} contacts matching '${outcome.query}'. Pick one to call.",
                        )
                    }
                }
                is DeviceActionOutcome.Failure -> {
                    liveRepository.sendToolResponse(callId, toolName, outcome.jsonPayload)
                    _uiState.update {
                        it.copy(lastActionFeedback = outcome.error)
                    }
                }
            }
        }
    }

    private fun reportError(message: String) {
        _uiState.update {
            it.copy(
                assistantState = AssistantState.ERROR,
                statusHeadline = "Something went wrong",
                errorMessage = message,
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        viewModelScope.launch {
            audioCapture.stopCapture()
            liveRepository.disconnect()
            playbackQueue.release()
        }
    }
}
