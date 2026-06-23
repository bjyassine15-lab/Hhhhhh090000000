package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@Composable
fun GlowOrb(
    modifier: Modifier = Modifier,
    isConnected: Boolean,
    isRecording: Boolean,
    isSpeaking: Boolean
) {
    // Dynamic color transition based on conversation state
    val orbColor by animateColorAsState(
        targetValue = when {
            !isConnected -> Color(0xFF64748B) // Slate Gray when idle/disconnected
            isSpeaking -> Color(0xFF14B8A6)   // Neon Cyan/Teal when assistant is speaking
            isRecording -> Color(0xFF3B82F6)  // Bright Cobalt Blue when mic is actively capturing
            else -> Color(0xFF8B5CF6)         // Cosmic Purple when connected but awaiting interaction
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "OrbColor"
    )

    // Infinite transition for breathing effect
    val infiniteTransition = rememberInfiniteTransition(label = "OrbPulse")

    // Slow breathing baseline scale
    val baseScale by infiniteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "BaseScale"
    )

    // Fast ripple scale for outer concentric rings when active
    val rippleScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 2.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isSpeaking || isRecording) 1200 else 3000,
                easing = EaseOutQuad
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "RippleScale"
    )

    // Ripple alpha fading out
    val rippleAlpha by infiniteTransition.animateFloat(
        initialValue = 0.6f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isSpeaking || isRecording) 1200 else 3000,
                easing = EaseOutQuad
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "RippleAlpha"
    )

    // Secondary offset ripple to add texture depth
    val outerScale by infiniteTransition.animateFloat(
        initialValue = 0.8f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isSpeaking || isRecording) 1800 else 4000,
                easing = EaseInOutSine
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "OuterScale"
    )

    Box(
        modifier = modifier
            .size(240.dp)
            .testTag("glow_orb_container"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = size.center
            val maxRadius = size.width / 2f
            val baseRadius = maxRadius * 0.42f

            // 1. Draw outer fading radio ripple
            drawCircle(
                color = orbColor.copy(alpha = rippleAlpha * 0.3f),
                radius = baseRadius * rippleScale,
                center = center,
                style = Stroke(width = 3.dp.toPx())
            )

            // 2. Draw nested ambient textured ripple
            drawCircle(
                color = orbColor.copy(alpha = 0.15f),
                radius = baseRadius * outerScale,
                center = center
            )

            // 3. Draw secondary breathing border outline
            drawCircle(
                color = orbColor.copy(alpha = 0.4f),
                radius = baseRadius * baseScale * 1.15f,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            // 4. Draw central solid glowing sound orb (with nice radial gradient)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        orbColor,
                        orbColor.copy(alpha = 0.8f),
                        orbColor.copy(alpha = 0.0f)
                    ),
                    center = center,
                    radius = baseRadius * baseScale * 1.05f
                ),
                radius = baseRadius * baseScale * 1.05f,
                center = center
            )

            // 5. Hard solid solid center core
            drawCircle(
                color = orbColor,
                radius = baseRadius * baseScale * 0.82f,
                center = center
            )
        }
    }
}

// Extension to find bounds helper center
private val androidx.compose.ui.geometry.Size.center: androidx.compose.ui.geometry.Offset
    get() = androidx.compose.ui.geometry.Offset(width / 2f, height / 2f)
