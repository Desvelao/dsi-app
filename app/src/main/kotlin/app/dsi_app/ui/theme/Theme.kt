package app.dsi_app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import app.dsi_app.settings.AppSettings
import app.dsi_app.settings.resolveDark
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Colours that Material 3 has no slot for: status chips, dividers, secondary text. Values come from the design mockups. */
data class DsiColors(
    val background: Color,
    val surface: Color,
    val text: Color,
    val textSecondary: Color,
    val border: Color,
    val divider: Color,
    val link: Color,
    val okBg: Color, val okFg: Color,
    val warnBg: Color, val warnFg: Color,
    val badBg: Color, val badFg: Color,
    val neutralBg: Color, val neutralFg: Color,
    val selectedPill: Color,
)

private val LightDsi = DsiColors(
    background = Color(0xFFF7F7F5), surface = Color.White,
    text = Color(0xFF16181D), textSecondary = Color(0xFF5C6370),
    border = Color(0xFFDADCE0), divider = Color(0xFFECEDEF), link = Color(0xFF1F5FCC),
    okBg = Color(0xFFE3F3EA), okFg = Color(0xFF17643D),
    warnBg = Color(0xFFFCEBD9), warnFg = Color(0xFF8A4006),
    badBg = Color(0xFFFBE4E4), badFg = Color(0xFF9B1C1C),
    neutralBg = Color(0xFFECEDEF), neutralFg = Color(0xFF3D424C),
    selectedPill = Color(0xFFE3EBFA),
)

// The mockups are light only; the dark set keeps the same roles with contrast of at least 4.5:1.
private val DarkDsi = DsiColors(
    background = Color(0xFF111317), surface = Color(0xFF1A1D23),
    text = Color(0xFFF1F2F4), textSecondary = Color(0xFFA9AFBA),
    border = Color(0xFF353A44), divider = Color(0xFF2A2E36), link = Color(0xFF8AB4FF),
    okBg = Color(0xFF143524), okFg = Color(0xFF8FDDB0),
    warnBg = Color(0xFF3F2810), warnFg = Color(0xFFF2B27A),
    badBg = Color(0xFF451A1A), badFg = Color(0xFFF5A3A3),
    neutralBg = Color(0xFF2A2E36), neutralFg = Color(0xFFD0D4DB),
    selectedPill = Color(0xFF26324A),
)

val LocalDsiColors = staticCompositionLocalOf { LightDsi }

/** Colour options for accounts (blue, orange, purple, green), as in the mockups. */
val AccountPalette = listOf(0xFF2563C9, 0xFFB4540A, 0xFF6D3FC0, 0xFF17643D)

private val Heading = FontFamily.SansSerif

private val DsiTypography = Typography(
    headlineLarge = TextStyle(fontFamily = Heading, fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontFamily = Heading, fontWeight = FontWeight.Bold, fontSize = 22.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 15.sp),
    bodySmall = TextStyle(fontSize = 13.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 12.sp),
)

/** App-wide theme: the user's choice (default: the system dark/light setting), optional Material You colours and text size. */
@Composable
fun AppTheme(settings: AppSettings = AppSettings(), content: @Composable () -> Unit) {
    val dark = resolveDark(settings.theme, isSystemInDarkTheme())
    val c = if (dark) DarkDsi else LightDsi
    val context = LocalContext.current
    val scheme = if (settings.dynamicColor && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) {
        darkColorScheme(
            primary = Color(0xFF8AB4FF), onPrimary = Color(0xFF0B1B36),
            background = c.background, onBackground = c.text, surface = c.surface, onSurface = c.text,
            surfaceVariant = c.neutralBg, onSurfaceVariant = c.textSecondary, outline = c.border,
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF2563C9), onPrimary = Color.White,
            background = c.background, onBackground = c.text, surface = c.surface, onSurface = c.text,
            surfaceVariant = c.neutralBg, onSurfaceVariant = c.textSecondary, outline = c.border,
        )
    }
    val density = LocalDensity.current
    val scaled = Density(density.density, density.fontScale * settings.textScale.factor)
    CompositionLocalProvider(LocalDsiColors provides c, LocalDensity provides scaled) {
        MaterialTheme(colorScheme = scheme, typography = DsiTypography, content = content)
    }
}

object Dsi {
    val colors: DsiColors @Composable get() = LocalDsiColors.current
}
