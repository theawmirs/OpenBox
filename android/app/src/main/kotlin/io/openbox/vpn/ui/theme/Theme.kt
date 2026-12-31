package io.openbox.vpn.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val TealPrimary = Color(0xFF14B8A6)
val TealDark = Color(0xFF0D9488)
val SlateBgDark = Color(0xFF0F1419)
val SlateSurfaceDark = Color(0xFF182028)
val SlateVariantDark = Color(0xFF222D38)
val EmeraldOk = Color(0xFF22C55E)
val AmberWarn = Color(0xFFF59E0B)
val RoseErr = Color(0xFFF43F5E)

private val DarkColors = darkColorScheme(
    primary = TealPrimary,
    onPrimary = Color(0xFF042F2E),
    primaryContainer = Color(0xFF115E59),
    onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = Color(0xFF38BDF8),
    background = SlateBgDark,
    onBackground = Color(0xFFE6EDF3),
    surface = SlateSurfaceDark,
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = SlateVariantDark,
    onSurfaceVariant = Color(0xFF9FB0C0),
    error = RoseErr
)

private val LightColors = lightColorScheme(
    primary = TealDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF134E4A),
    secondary = Color(0xFF0284C7),
    background = Color(0xFFF4F7F9),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE6EEF3),
    onSurfaceVariant = Color(0xFF475569),
    error = RoseErr
)

@Composable
fun OpenBoxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
