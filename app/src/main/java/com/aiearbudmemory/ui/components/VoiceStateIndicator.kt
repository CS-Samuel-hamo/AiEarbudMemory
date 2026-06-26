package com.aiearbudmemory.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Voice session state: idle / recording / processing / replying.
 */
enum class VoicePhase {
    Idle, Recording, Processing, Replying
}

@Composable
fun VoiceStateIndicator(
    phase: VoicePhase,
    modifier: Modifier = Modifier
) {
    val color by animateColorAsState(
        targetValue = when (phase) {
            VoicePhase.Idle -> Color.Gray
            VoicePhase.Recording -> Color(0xFFE53935)
            VoicePhase.Processing -> Color(0xFFFB8C00)
            VoicePhase.Replying -> Color(0xFF43A047)
        },
        label = "voiceColor"
    )

    val label = when (phase) {
        VoicePhase.Idle -> "语音"
        VoicePhase.Recording -> "● 录音中"
        VoicePhase.Processing -> "◌ 处理中"
        VoicePhase.Replying -> "▶ 回复中"
    }

    val pulseAlpha by rememberInfiniteTransition().animateFloat(
        initialValue = if (phase == VoicePhase.Recording || phase == VoicePhase.Processing) 0.4f else 1.0f,
        targetValue = 1.0f,
        animationSpec = if (phase == VoicePhase.Recording || phase == VoicePhase.Processing) {
            infiniteRepeatable(tween(800), RepeatMode.Reverse)
        } else {
            infiniteRepeatable(tween(0), RepeatMode.Restart)
        },
        label = "pulse"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(10.dp).alpha(pulseAlpha).clip(CircleShape).background(color))
        Spacer(Modifier.width(10.dp))
        Text(label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}
