package io.openbox.vpn.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * OpenBox calm minimalist palette:
 * Deep midnight obsidian canvas, hairline dividers, crisp glacial off-white primary CTA,
 * and restrained cyan-emerald status accent only when actively connected.
 */
object OpenBoxColors {
    val Canvas = Color(0xFF0B0E11)
    val Surface = Color(0xFF141A21)
    val SurfaceElevated = Color(0xFF1A222B)
    val Hairline = Color(0xFF222B35)

    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)

    val PrimaryPill = Color(0xFFEEF3F7)
    val PrimaryPillContent = Color(0xFF0B0E11)

    val Connected = Color(0xFF2DD4BF)
    val ConnectedTint = Color(0xFF102A2B)
    val Connecting = Color(0xFFFBBF24)
    val ConnectingTint = Color(0xFF2B2412)
    val DisconnectedTint = Color(0xFF161D24)
    val Error = Color(0xFFFB7185)
    val ErrorTint = Color(0xFF2D161C)
    val SoftAction = Color(0xFF1F2A33)

    // Traffic-light ping indicator colors (green / yellow / red)
    val PingGood = Color(0xFF22C55E)
    val PingMedium = Color(0xFFF59E0B)
    val PingBad = Color(0xFFEF4444)

    fun latencyColor(ms: Int): Color = when {
        ms < 0 || ms >= 500 -> PingBad
        ms >= 200 -> PingMedium
        else -> PingGood
    }
}

private val OpenBoxDarkScheme = darkColorScheme(
    primary = OpenBoxColors.PrimaryPill,
    onPrimary = OpenBoxColors.PrimaryPillContent,
    primaryContainer = OpenBoxColors.SoftAction,
    onPrimaryContainer = OpenBoxColors.TextPrimary,
    secondary = OpenBoxColors.Connected,
    onSecondary = Color(0xFF042F2E),
    background = OpenBoxColors.Canvas,
    onBackground = OpenBoxColors.TextPrimary,
    surface = OpenBoxColors.Canvas,
    onSurface = OpenBoxColors.TextPrimary,
    surfaceVariant = OpenBoxColors.SurfaceElevated,
    onSurfaceVariant = OpenBoxColors.TextSecondary,
    outline = OpenBoxColors.Hairline,
    outlineVariant = OpenBoxColors.Hairline,
    error = OpenBoxColors.Error
)

private val OpenBoxTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 34.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.5).sp
    ),
    titleLarge = TextStyle(
        fontSize = 21.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Medium
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Medium
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal
    ),
    labelLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.4.sp
    )
)

@Composable
fun OpenBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OpenBoxDarkScheme,
        typography = OpenBoxTypography,
        content = content
    )
}
