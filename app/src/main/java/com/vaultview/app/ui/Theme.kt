package com.vaultview.app.ui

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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The look: vimm.net's maroon, navy, silver and title yellow on plain warm black. Flat colour only:
 * no gradients, glows, blur or drop shadows. Box art is the decoration.
 */
val Bg = Color(0xFF131211)
val Panel = Color(0xFF1D1B19)
val PanelHi = Color(0xFF2B2826)
val Line = Color(0xFF3D3935)
val Ink = Color(0xFFF1ECE4)
val Muted = Color(0xFFA9A197)
/** Links, selected things and the controller highlight. */
val Accent = Color(0xFFF5E27A)
val Good = Color(0xFF8CC97A)
val Bad = Color(0xFFFF8C78)

// vimm.net's own palette (from its stylesheet)
val VimmMaroon = Color(0xFF800000)
val VimmNavy = Color(0xFF14145A)
/** Main buttons. A little brighter than the maroon so it reads as pressable on black. */
val VimmRed = Color(0xFFB4161B)
val VimmSilver = Color(0xFFD0C9C0)
val VimmTitle = Accent

/** One corner size everywhere; covers stay almost square like the boxes they are. */
val Corner = RoundedCornerShape(4.dp)
val CoverCorner = RoundedCornerShape(2.dp)

/** Android's own condensed face: tall, tight headings like a game case spine. */
val Condensed = FontFamily(
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Normal),
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Bold),
)

private fun head(size: Int, line: Int) = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = line.sp)
private fun body(size: Int, line: Int, w: FontWeight = FontWeight.Normal) = TextStyle(fontWeight = w, fontSize = size.sp, lineHeight = line.sp)

private val type = Typography(
    displaySmall = head(38, 42), headlineLarge = head(30, 34), headlineMedium = head(26, 30), headlineSmall = head(23, 27),
    titleLarge = head(21, 25), titleMedium = head(18, 22), titleSmall = head(16, 20),
    bodyLarge = body(16, 23), bodyMedium = body(14, 20), bodySmall = body(13, 18),
    labelLarge = body(14, 18, FontWeight.Medium), labelMedium = body(13, 17, FontWeight.Medium), labelSmall = body(12, 16),
)

private val scheme = darkColorScheme(
    primary = Accent, onPrimary = Color(0xFF1B1804),
    secondaryContainer = PanelHi, onSecondaryContainer = Ink,
    background = Bg, onBackground = Ink, surface = Bg, onSurface = Ink,
    surfaceVariant = PanelHi, onSurfaceVariant = Muted,
    surfaceContainer = Panel, surfaceContainerLow = Panel, surfaceContainerHigh = PanelHi, surfaceContainerHighest = PanelHi,
    outline = Line, outlineVariant = Line, error = Bad,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = scheme, typography = type,
    shapes = Shapes(Corner, Corner, Corner, Corner, Corner),
) {
    CompositionLocalProvider(
        // The focus outline shows where the controller is; the ripple only needs to answer presses.
        LocalRippleConfiguration provides RippleConfiguration(
            color = Color.White, rippleAlpha = RippleAlpha(pressedAlpha = 0.16f, focusedAlpha = 0f, draggedAlpha = 0.1f, hoveredAlpha = 0.05f),
        ),
        content = content,
    )
}
