package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.ai.AssistantState
import com.example.ui.theme.ArushiAmber
import com.example.ui.theme.ArushiCoral
import com.example.ui.theme.ArushiCyan
import com.example.ui.theme.ArushiMagenta
import com.example.ui.theme.ArushiMint
import com.example.ui.theme.ArushiViolet
import com.example.ui.theme.ErrorCrimson
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun ArushiOrb(
    state: AssistantState,
    inputLevel: Float,
    outputLevel: Float,
    waveformBars: List<Float>,
    modifier: Modifier = Modifier,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "orb_transition")

    val breathe by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breathe",
    )

    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "phase",
    )

    val activeEnergy = when (state) {
        AssistantState.LISTENING -> inputLevel
        AssistantState.SPEAKING -> outputLevel.coerceAtLeast(0.35f)
        AssistantState.CONNECTING -> 0.3f
        else -> 0.05f
    }

    val animatedEnergy by animateFloatAsState(
        targetValue = activeEnergy,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "energy",
    )

    val primaryColor = when (state) {
        AssistantState.IDLE -> ArushiMagenta
        AssistantState.CONNECTING -> ArushiAmber
        AssistantState.LISTENING -> ArushiMint
        AssistantState.SPEAKING -> ArushiCoral
        AssistantState.ERROR -> ErrorCrimson
    }

    val secondaryColor = when (state) {
        AssistantState.IDLE -> ArushiViolet
        AssistantState.CONNECTING -> ArushiCoral
        AssistantState.LISTENING -> ArushiCyan
        AssistantState.SPEAKING -> ArushiViolet
        AssistantState.ERROR -> ArushiMagenta
    }

    Box(
        modifier = modifier.size(256.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.30f
            val pulseRadius = baseRadius * breathe * (1f + animatedEnergy * 0.24f)

            // Outer ambient glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.34f + animatedEnergy * 0.2f),
                        secondaryColor.copy(alpha = 0.14f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = size.minDimension * 0.50f,
                ),
                radius = size.minDimension * 0.50f,
                center = center,
            )

            // Harmonic outer ring
            val ringRadius = pulseRadius * 1.24f
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.55f),
                        secondaryColor.copy(alpha = 0.35f),
                    ),
                ),
                radius = ringRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx() + animatedEnergy * 2.dp.toPx()),
            )

            // Core luminous orb
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(primaryColor, secondaryColor),
                    start = Offset(center.x - pulseRadius, center.y - pulseRadius),
                    end = Offset(center.x + pulseRadius, center.y + pulseRadius),
                ),
                radius = pulseRadius,
                center = center,
            )

            // Subtle inner specular highlight
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(center.x - pulseRadius * 0.28f, center.y - pulseRadius * 0.28f),
                    radius = pulseRadius * 0.72f,
                ),
                radius = pulseRadius,
                center = center,
            )

            // Inner reactive voice waveform bars
            val barCount = waveformBars.size
            val barWidth = 5.dp.toPx()
            val barGap = 4.dp.toPx()
            val totalWidth = barCount * barWidth + (barCount - 1) * barGap
            val startX = center.x - totalWidth / 2f
            val maxBarHeight = pulseRadius * 0.85f

            for (i in 0 until barCount) {
                val barEnergy = when (state) {
                    AssistantState.LISTENING -> waveformBars[i]
                    AssistantState.SPEAKING -> {
                        val wave = (sin(phase + i * 0.75f) + 1f) * 0.5f
                        (0.24f + wave * 0.65f * animatedEnergy).coerceIn(0.18f, 1f)
                    }
                    AssistantState.CONNECTING -> {
                        val wave = (sin(phase * 1.4f + i * 0.6f) + 1f) * 0.5f
                        0.16f + wave * 0.32f
                    }
                    else -> 0.14f + (if (i == barCount / 2) 0.14f else if (i == 3 || i == 5) 0.08f else 0f)
                }
                val h = (maxBarHeight * barEnergy).coerceAtLeast(10.dp.toPx())
                val x = startX + i * (barWidth + barGap)
                val y = center.y - h / 2f
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.92f),
                    topLeft = Offset(x, y),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                )
            }
        }
    }
}
