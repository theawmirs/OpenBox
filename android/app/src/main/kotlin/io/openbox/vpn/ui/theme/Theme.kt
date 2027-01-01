package io.openbox.vpn.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import io.openbox.vpn.core.AppThemeMode

/**
 * OpenBox calm minimalist palette supporting dynamic Dark / Light / System themes.
 * Backing state is Compose-observable so every screen updates immediately on toggle.
 */
object OpenBoxColors {
    var isDark by mutableStateOf(true)
        internal set

    val Canvas: Color get() = if (isDark) Color(0xFF0B0E11) else Color(0xFFF8FAFC)
    val Surface: Color get() = if (isDark) Color(0xFF141A21) else Color(0xFFFFFFFF)
    val SurfaceElevated: Color get() = if (isDark) Color(0xFF1A222B) else Color(0xFFF1F5F9)
    val Hairline: Color get() = if (isDark) Color(0xFF222B35) else Color(0xFFE2E8F0)

    val TextPrimary: Color get() = if (isDark) Color(0xFFF1F5F9) else Color(0xFF0F172A)
    val TextSecondary: Color get() = if (isDark) Color(0xFF94A3B8) else Color(0xFF475569)
    val TextMuted: Color get() = if (isDark) Color(0xFF64748B) else Color(0xFF64748B)

    val PrimaryPill: Color get() = if (isDark) Color(0xFFEEF3F7) else Color(0xFF0F172A)
    val PrimaryPillContent: Color get() = if (isDark) Color(0xFF0B0E11) else Color(0xFFF8FAFC)

    val Connected: Color get() = if (isDark) Color(0xFF2DD4BF) else Color(0xFF0D9488)
    val ConnectedTint: Color get() = if (isDark) Color(0xFF102A2B) else Color(0xFFCCFBF1)
    val Connecting: Color get() = if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
    val ConnectingTint: Color get() = if (isDark) Color(0xFF2B2412) else Color(0xFFFEF3C7)
    val DisconnectedTint: Color get() = if (isDark) Color(0xFF161D24) else Color(0xFFE2E8F0)
    val Error: Color get() = if (isDark) Color(0xFFFB7185) else Color(0xFFE11D48)
    val ErrorTint: Color get() = if (isDark) Color(0xFF2D161C) else Color(0xFFFFE4E6)
    val SoftAction: Color get() = if (isDark) Color(0xFF1F2A33) else Color(0xFFE2E8F0)

    val PingGood: Color get() = if (isDark) Color(0xFF22C55E) else Color(0xFF16A34A)
    val PingMedium: Color get() = if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
    val PingBad: Color get() = if (isDark) Color(0xFFEF4444) else Color(0xFFDC2626)

    fun latencyColor(ms: Int): Color = when {
        ms < 0 || ms >= 500 -> PingBad
        ms >= 200 -> PingMedium
        else -> PingGood
    }
}

private val OpenBoxDarkScheme = darkColorScheme(
    primary = Color(0xFFEEF3F7),
    onPrimary = Color(0xFF0B0E11),
    primaryContainer = Color(0xFF1F2A33),
    onPrimaryContainer = Color(0xFFF1F5F9),
    secondary = Color(0xFF2DD4BF),
    onSecondary = Color(0xFF042F2E),
    background = Color(0xFF0B0E11),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF0B0E11),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1A222B),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF222B35),
    outlineVariant = Color(0xFF222B35),
    error = Color(0xFFFB7185)
)

private val OpenBoxLightScheme = lightColorScheme(
    primary = Color(0xFF0F172A),
    onPrimary = Color(0xFFF8FAFC),
    primaryContainer = Color(0xFFE2E8F0),
    onPrimaryContainer = Color(0xFF0F172A),
    secondary = Color(0xFF0D9488),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFF8FAFC),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFE2E8F0),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFE11D48)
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
fun OpenBoxTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    OpenBoxColors.isDark = useDark

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !useDark
                isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    MaterialTheme(
        colorScheme = if (useDark) OpenBoxDarkScheme else OpenBoxLightScheme,
        typography = OpenBoxTypography,
        content = content
    )
}
