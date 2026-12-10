package com.example.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ai.AssistantState
import com.example.ui.components.ArushiOrb
import com.example.ui.components.DiagnosticsAndToolsSheet
import com.example.ui.theme.ArushiAmber
import com.example.ui.theme.ArushiCoral
import com.example.ui.theme.ArushiMagenta
import com.example.ui.theme.ArushiMint
import com.example.ui.theme.ArushiViolet
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.ObsidianVoid

@Composable
fun ArushiScreen(
    viewModel: ArushiViewModel,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val logs by viewModel.pipelineLogs.collectAsStateWithLifecycle()
    val pendingMicRequest by viewModel.pendingMicPermissionRequest.collectAsStateWithLifecycle()
    val pendingContactsQuery by viewModel.pendingContactsPermissionQuery.collectAsStateWithLifecycle()

    var showDiagnosticsSheet by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.onMicPermissionResult(granted)
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.onContactsPermissionResult(granted)
    }

    LaunchedEffect(pendingMicRequest) {
        if (pendingMicRequest) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(pendingContactsQuery) {
        if (!pendingContactsQuery.isNullOrBlank()) {
            contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = ObsidianVoid,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF101326),
                            ObsidianVoid,
                            Color(0xFF160E24),
                        ),
                    ),
                )
                .padding(innerPadding),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Top Bar + Firebase Notice
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = stringResource(R.string.arushi_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Surface(
                            onClick = { showDiagnosticsSheet = true },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.testTag("diagnostics_button"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.GraphicEq,
                                    contentDescription = stringResource(R.string.diagnostics_button_desc),
                                    tint = ArushiMagenta,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Diagnostics",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    if (uiState.isFirebaseNoticeVisible) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ArushiAmber.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, ArushiAmber.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("firebase_notice_banner"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = ArushiAmber,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(18.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = stringResource(R.string.firebase_notice_title),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = ArushiAmber,
                                    )
                                    Text(
                                        text = stringResource(R.string.firebase_notice_body),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                // Center Voice Orb + Live State Readout
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    StateChip(state = uiState.assistantState)

                    ArushiOrb(
                        state = uiState.assistantState,
                        inputLevel = uiState.inputLevel,
                        outputLevel = uiState.outputLevel,
                        waveformBars = uiState.waveformBars,
                        modifier = Modifier.testTag("arushi_voice_orb"),
                    )

                    Text(
                        text = uiState.statusHeadline,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("assistant_status_headline"),
                    )

                    Text(
                        text = uiState.statusDetail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )

                    // Sample preview or action/error feedback
                    AnimatedVisibility(
                        visible = uiState.samplePreviewDetail != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        uiState.samplePreviewDetail?.let { detail ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = uiState.samplePreviewHeadline.orEmpty(),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = ArushiCoral,
                                    )
                                    Text(
                                        text = detail,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = uiState.lastActionFeedback != null) {
                        uiState.lastActionFeedback?.let { feedback ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ArushiMint.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, ArushiMint.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("action_feedback_card"),
                            ) {
                                Text(
                                    text = feedback,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ArushiMint,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = uiState.errorMessage != null) {
                        uiState.errorMessage?.let { err ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                border = BorderStroke(1.dp, ErrorCrimson.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("error_banner"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(onClick = viewModel::dismissError) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Dismiss error",
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = uiState.disambiguationMatches.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, ArushiViolet.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("contact_disambiguation_card"),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Which '${uiState.disambiguationQuery.orEmpty()}' should I call?",
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    TextButton(onClick = viewModel::dismissDisambiguation) {
                                        Text("Cancel")
                                    }
                                }
                                uiState.disambiguationMatches.forEach { contact ->
                                    OutlinedButton(
                                        onClick = { viewModel.selectDisambiguatedContact(contact) },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("${contact.displayName} • ${contact.phoneNumber}")
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Voice Controls
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = viewModel::runSpeakerDiagnosticTest,
                        modifier = Modifier.testTag("test_speaker_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.VolumeUp,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.test_speaker_label))
                    }

                    // Primary Mic / Power Button
                    val isActive = uiState.isSessionActive || uiState.assistantState == AssistantState.CONNECTING
                    val buttonColor = when (uiState.assistantState) {
                        AssistantState.LISTENING -> ArushiMint
                        AssistantState.SPEAKING -> ArushiCoral
                        AssistantState.CONNECTING -> ArushiAmber
                        AssistantState.ERROR -> ErrorCrimson
                        AssistantState.IDLE -> ArushiMagenta
                    }
                    Button(
                        onClick = viewModel::onMicPowerButtonClicked,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = buttonColor,
                            contentColor = if (uiState.assistantState == AssistantState.LISTENING ||
                                uiState.assistantState == AssistantState.CONNECTING
                            ) Color(0xFF091018) else Color.White,
                        ),
                        modifier = Modifier
                            .size(78.dp)
                            .testTag("mic_power_button"),
                    ) {
                        Icon(
                            imageVector = when {
                                uiState.assistantState == AssistantState.SPEAKING -> Icons.Default.Stop
                                isActive -> Icons.Default.PowerSettingsNew
                                else -> Icons.Default.Mic
                            },
                            contentDescription = if (isActive) {
                                stringResource(R.string.mic_button_stop_desc)
                            } else {
                                stringResource(R.string.mic_button_start_desc)
                            },
                            modifier = Modifier.size(32.dp),
                        )
                    }

                    FilledTonalButton(
                        onClick = { showDiagnosticsSheet = true },
                        modifier = Modifier.testTag("device_tools_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.device_tools_label))
                    }
                }
            }
        }
    }

    if (showDiagnosticsSheet) {
        DiagnosticsAndToolsSheet(
            audioOutputState = uiState.audioOutputState,
            logs = logs,
            onDismiss = { showDiagnosticsSheet = false },
            onTestSpeaker = viewModel::runSpeakerDiagnosticTest,
            onOpenWhatsApp = viewModel::openWhatsApp,
            onOpenApp = viewModel::openApp,
            onOpenUrl = viewModel::openWebsite,
            onDialNumber = viewModel::dialNumber,
            onCallContact = viewModel::callContactByName,
            onClearLogs = viewModel::clearLogs,
        )
    }
}

@Composable
private fun StateChip(state: AssistantState) {
    val (label, accent) = when (state) {
        AssistantState.IDLE -> "IDLE" to ArushiViolet
        AssistantState.CONNECTING -> "CONNECTING" to ArushiAmber
        AssistantState.LISTENING -> "LISTENING" to ArushiMint
        AssistantState.SPEAKING -> "SPEAKING" to ArushiCoral
        AssistantState.ERROR -> "ERROR" to ErrorCrimson
    }

    Surface(
        shape = RoundedCornerShape(50),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = Modifier.testTag("assistant_state_chip"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(accent, CircleShape),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = accent,
            )
        }
    }
}
