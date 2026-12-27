package com.echomind.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.echomind.core.model.SerialPositionStats
import com.echomind.core.model.SessionDuration
import com.echomind.core.model.VoiceOrbState
import com.echomind.core.ui.theme.EchoColors
import kotlin.math.max

/**
 * Single focal animated orb for the distraction-free Live Voice Session screen.
 */
@Composable
fun VoiceOrb(
    state: VoiceOrbState,
    modifier: Modifier = Modifier,
    size: Dp = 210.dp
) {
    val transition = rememberInfiniteTransition(label = "voice_orb")
    val pulse by transition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    VoiceOrbState.LISTENING -> 950
                    VoiceOrbState.SPEAKING -> 1200
                    VoiceOrbState.BREATH_RESET -> 3200
                    else -> 2200
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_pulse"
    )
    val ripple by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_ripple"
    )

    val coreColor by animateColorAsState(
        targetValue = when (state) {
            VoiceOrbState.LISTENING -> MaterialTheme.colorScheme.primary
            VoiceOrbState.SPEAKING -> EchoColors.IndigoMuted
            VoiceOrbState.CORRECT -> EchoColors.Success
            VoiceOrbState.RETRY -> EchoColors.SoftCoral
            VoiceOrbState.BREATH_RESET -> Color(0xFF0EA5E9)
            VoiceOrbState.THINKING -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            VoiceOrbState.PAUSED -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            VoiceOrbState.IDLE -> MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        },
        animationSpec = tween(350),
        label = "orb_color"
    )

    val a11yLabel = when (state) {
        VoiceOrbState.LISTENING -> "Listening for your voice"
        VoiceOrbState.SPEAKING -> "Speaking prompt"
        VoiceOrbState.CORRECT -> "Correct answer"
        VoiceOrbState.RETRY -> "Retry cue"
        VoiceOrbState.BREATH_RESET -> "Calm breathing pause"
        VoiceOrbState.THINKING -> "Checking answer"
        VoiceOrbState.PAUSED -> "Session paused"
        VoiceOrbState.IDLE -> "Ready"
    }

    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = a11yLabel }
    ) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val baseRadius = this.size.minDimension * 0.27f

        // Soft outer halo ring during active speaking/listening/breath states
        if (state == VoiceOrbState.LISTENING || state == VoiceOrbState.SPEAKING || state == VoiceOrbState.BREATH_RESET) {
            drawCircle(
                color = coreColor.copy(alpha = (1f - ripple) * 0.28f),
                radius = baseRadius * (1.15f + ripple * 0.7f),
                center = center
            )
            drawCircle(
                color = coreColor.copy(alpha = 0.14f),
                radius = baseRadius * 1.28f * pulse,
                center = center
            )
        } else {
            drawCircle(
                color = coreColor.copy(alpha = 0.10f),
                radius = baseRadius * 1.32f,
                center = center
            )
        }

        // Core glowing sphere
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(coreColor.copy(alpha = 0.92f), coreColor.copy(alpha = 0.62f)),
                center = center - Offset(baseRadius * 0.22f, baseRadius * 0.22f),
                radius = baseRadius * 1.5f
            ),
            radius = baseRadius * (if (state == VoiceOrbState.PAUSED) 0.92f else pulse),
            center = center
        )
    }
}

/**
 * Clean minimal 10 / 15 / 20 minute segmented selector for the Home screen.
 */
@Composable
fun DurationSelector(
    selected: SessionDuration,
    onSelect: (SessionDuration) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SessionDuration.entries.forEach { option ->
                val active = option == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (active) MaterialTheme.colorScheme.surface else Color.Transparent
                        )
                        .clickable { onSelect(option) }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = option.shortLabel,
                        maxLines = 1,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Minimal horizontal bar showing a single skill domain's progress percentage (0–100%),
 * or "Not tried yet" with an empty track when unpracticed.
 */
@Composable
fun DomainProgressBar(
    label: String,
    progressFraction: Float?,
    deltaPct: Int? = null,
    attemptCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val practiced = progressFraction != null
    val clamped = (progressFraction ?: 0f).coerceIn(0f, 1f)
    val pct = (clamped * 100).toInt()
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (practiced && attemptCount in 1..4) {
                    Text(
                        text = "$attemptCount ${if (attemptCount == 1) "try" else "tries"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
            }
            if (!practiced) {
                Text(
                    text = "Not tried yet",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (deltaPct != null && deltaPct != 0) {
                        val sign = if (deltaPct > 0) "+" else ""
                        Text(
                            text = "$sign$deltaPct%",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (deltaPct > 0) EchoColors.Success else EchoColors.SoftCoral
                        )
                    }
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (practiced && clamped > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped.coerceAtLeast(0.03f))
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}

/**
 * Minimal single-series line chart with clear value labels and honest single-session rendering.
 */
@Composable
fun MinimalTrendChart(
    values: List<Float>,
    unitSuffix: String = "",
    modifier: Modifier = Modifier,
    lineColor: Color = MaterialTheme.colorScheme.primary
) {
    if (values.isEmpty()) return
    val fmt: (Float) -> String = { v ->
        if (v % 1f == 0f || v >= 10f) "${v.toInt()}$unitSuffix" else "${"%.1f".format(v)}$unitSuffix"
    }

    if (values.size == 1) {
        Column(
            modifier = modifier.fillMaxWidth().padding(vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(lineColor)
            )
            Text(
                text = fmt(values.first()),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Complete 1 more session to unlock your trend",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val minVal = values.minOrNull() ?: 0f
    val maxVal = values.maxOrNull() ?: 1f
    val range = max(0.01f, maxVal - minVal)
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "High ${fmt(maxVal)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Latest ${fmt(values.last())}",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = lineColor
            )
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(110.dp)) {
            drawLine(gridColor, Offset(0f, size.height * 0.15f), Offset(size.width, size.height * 0.15f), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, size.height * 0.85f), Offset(size.width, size.height * 0.85f), strokeWidth = 1f)

            val padX = 10.dp.toPx()
            val usableW = max(1f, size.width - padX * 2)
            val points = values.mapIndexed { idx, v ->
                val x = padX + (idx.toFloat() / (values.size - 1)) * usableW
                val normalized = (v - minVal) / range
                val y = size.height * 0.85f - normalized * (size.height * 0.70f)
                Offset(x, y)
            }

            val path = Path().apply {
                moveTo(points.first().x, points.first().y)
                for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
            }
            drawPath(path, color = lineColor, style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round))
            points.forEach { pt ->
                drawCircle(color = lineColor, radius = 4.5.dp.toPx(), center = pt)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Low ${fmt(minVal)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${values.size} sessions",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Subtle Begin / Middle / End retention bar trio visualizing primacy & recency effects.
 */
@Composable
fun SerialPositionMiniChart(
    stats: SerialPositionStats,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        PositionBar("Begin", stats.beginningAccuracy, Modifier.weight(1f))
        PositionBar("Middle", stats.middleAccuracy, Modifier.weight(1f))
        PositionBar("End", stats.endAccuracy, Modifier.weight(1f))
    }
}

@Composable
private fun PositionBar(label: String, accuracy: Float, modifier: Modifier) {
    val pct = (accuracy * 100).toInt().coerceIn(0, 100)
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "$pct%",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((48f * accuracy.coerceIn(0.08f, 1f)).dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (accuracy >= 0.72f) MaterialTheme.colorScheme.primary
                        else EchoColors.Warning
                    )
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
