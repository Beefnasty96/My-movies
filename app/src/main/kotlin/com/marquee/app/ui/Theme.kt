package com.marquee.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val colors = darkColorScheme(
    primary = Color(0xFFFF8A7A),
    onPrimary = Color(0xFF4A0A10),
    primaryContainer = Color(0xFF8E1F2F),
    onPrimaryContainer = Color(0xFFFFE9E4),
    secondary = Color(0xFFE3C9A0),
    onSecondary = Color(0xFF3A2A0C),
    secondaryContainer = Color(0xFF3A2529),
    onSecondaryContainer = Color(0xFFFFDAD4),
    background = Color(0xFF101114),
    onBackground = Color(0xFFECEAE6),
    surface = Color(0xFF101114),
    onSurface = Color(0xFFECEAE6),
    surfaceVariant = Color(0xFF24262B),
    onSurfaceVariant = Color(0xFFB9B7B2),
    surfaceContainerLow = Color(0xFF17181C),
    surfaceContainer = Color(0xFF1B1C21),
    surfaceContainerHigh = Color(0xFF222329),
    surfaceContainerHighest = Color(0xFF2B2D33),
    outline = Color(0xFF76747A),
    outlineVariant = Color(0xFF34363C),
)

private val base = Typography()
private val type = base.copy(
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
)

/** Buttons light up clearly while a gamepad is on them. The usual tint is hard to see from a couch. */
@OptIn(ExperimentalMaterial3Api::class)
private val ripple = RippleConfiguration(
    rippleAlpha = RippleAlpha(pressedAlpha = 0.12f, focusedAlpha = 0.38f, draggedAlpha = 0.16f, hoveredAlpha = 0.08f),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarqueeTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = colors,
    typography = type,
    shapes = Shapes(small = RoundedCornerShape(6.dp), medium = RoundedCornerShape(10.dp)),
) {
    CompositionLocalProvider(LocalRippleConfiguration provides ripple, content = content)
}
