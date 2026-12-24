package com.nuvio.app.features.profile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.nuvio

/**
 * A lightweight full-screen celebration shown once when the user levels up or unlocks a badge. Taps
 * anywhere to dismiss; a gentle animated glow stands in for confetti so it stays cheap.
 */
@Composable
fun ProfileCelebrationOverlay(
    celebration: ProfileCelebration,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val transition = rememberInfiniteTransition(label = "celebrate")
    val glow by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse),
        label = "glow",
    )

    AnimatedVisibility(visible = true, enter = fadeIn() + scaleIn(initialScale = 0.9f), exit = fadeOut()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .clickable(onClickLabel = null) { onDismiss() },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    tokens.colors.accent.copy(alpha = glow),
                                    tokens.colors.accent.copy(alpha = 0f),
                                ),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    val (icon, _) = when (celebration) {
                        is ProfileCelebration.LevelUp ->
                            com.nuvio.app.features.profile.components.achievementIcon("trophy") to Unit
                        is ProfileCelebration.AchievementUnlocked ->
                            com.nuvio.app.features.profile.components.achievementIcon(celebration.achievement.iconKey) to Unit
                    }
                    Icon(icon, null, tint = Color.White, modifier = Modifier.size(52.dp))
                }
                val (title, subtitle) = when (celebration) {
                    is ProfileCelebration.LevelUp ->
                        "Level ${celebration.newLevel}!" to celebration.title
                    is ProfileCelebration.AchievementUnlocked ->
                        "Achievement unlocked!" to celebration.achievement.title
                }
                Text(title, color = Color.White, fontWeight = FontWeight.Black, fontSize = 26.sp)
                Text(subtitle, color = tokens.colors.accent, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                Text("Tap to continue", color = tokens.colors.textMuted, fontSize = 12.sp)
            }
        }
    }
}
