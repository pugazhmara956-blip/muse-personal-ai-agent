package com.muse.agent.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muse.agent.data.models.OrbState
import com.muse.agent.ui.theme.MuseAmber
import com.muse.agent.ui.theme.MuseBlue
import com.muse.agent.ui.theme.MuseCyan
import com.muse.agent.ui.theme.MuseMuted
import com.muse.agent.ui.theme.MusePurple
import com.muse.agent.ui.theme.MuseRed

fun orbAccentLabel(state: OrbState): String = when (state) {
    OrbState.IDLE -> "Ready — tap orb or say \"Hey MUSE\""
    OrbState.LISTENING -> "Listening..."
    OrbState.THINKING -> "Thinking with Gemini..."
    OrbState.SPEAKING -> "Speaking (tap to interrupt)"
    OrbState.MUTED -> "Microphone Muted"
}

@Composable
fun MuseOrb(
    state: OrbState,
    size: Dp = 180.dp,
    onClick: () -> Unit = {}
) {
    val transition = rememberInfiniteTransition(label = "museOrb")
    val pulse by transition.animateFloat(
        initialValue = 0.90f,
        targetValue = when (state) {
            OrbState.LISTENING -> 1.12f
            OrbState.SPEAKING -> 1.10f
            OrbState.THINKING -> 1.04f
            OrbState.MUTED -> 0.94f
            OrbState.IDLE -> 1.00f
        },
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (state == OrbState.THINKING) 650 else 1500,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    OrbState.THINKING -> 2200
                    OrbState.LISTENING -> 3500
                    else -> 9000
                },
                easing = LinearEasing
            )
        ),
        label = "spin"
    )

    val (c1, c2, c3) = when (state) {
        OrbState.IDLE -> Triple(MuseCyan, MuseBlue, MusePurple)
        OrbState.LISTENING -> Triple(MuseCyan, MuseCyan, MuseBlue)
        OrbState.THINKING -> Triple(MusePurple, MuseAmber, MuseBlue)
        OrbState.SPEAKING -> Triple(MuseBlue, MuseCyan, MusePurple)
        OrbState.MUTED -> Triple(MuseMuted, MuseRed.copy(alpha = 0.6f), Color(0xFF1F2937))
    }

    Canvas(
        modifier = Modifier
            .size(size)
            .clickable(onClick = onClick)
    ) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val baseRadius = (this.size.minDimension / 2f) * 0.72f * pulse

        // Outer soft glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(c2.copy(alpha = 0.42f), c3.copy(alpha = 0.16f), Color.Transparent),
                center = center,
                radius = baseRadius * 1.42f
            ),
            radius = baseRadius * 1.42f,
            center = center
        )

        // Rotating energy ring
        rotate(degrees = spin, pivot = center) {
            drawCircle(
                brush = Brush.sweepGradient(listOf(c1, c2, c3, c1), center = center),
                radius = baseRadius * 1.06f,
                center = center,
                style = Stroke(width = 5f)
            )
        }

        // Core glowing sphere
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.85f), c1, c2, c3),
                center = Offset(center.x - baseRadius * 0.22f, center.y - baseRadius * 0.22f),
                radius = baseRadius * 1.15f
            ),
            radius = baseRadius * 0.86f,
            center = center
        )
    }
}
