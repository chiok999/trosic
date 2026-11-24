package app.trosic.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.trosic.R
import app.trosic.core.deezer.SettingsTheme

/** The exact accent values used by the HTML reference in its two appearance modes. */
val TrosicAccent = Color(0xFFA238FF)
private val TrosicAccentLight = Color(0xFF7B2FE6)

/** The fonts are extracted from the supplied HTML and bundled locally; there is no CDN request. */
private val Manrope = FontFamily(
    Font(R.font.manrope_400, FontWeight.Normal),
    Font(R.font.manrope_500, FontWeight.Medium),
    Font(R.font.manrope_600, FontWeight.SemiBold),
    Font(R.font.manrope_700, FontWeight.Bold),
)
private val Outfit = FontFamily(
    Font(R.font.outfit_600, FontWeight.SemiBold),
    Font(R.font.outfit_700, FontWeight.Bold),
    Font(R.font.outfit_800, FontWeight.ExtraBold),
)

/**
 * CSS token palette from `trosic.html` lines 17–37. The Material slots are mapped to the
 * corresponding surface/text/accent tokens; component borders use the token alpha in-place.
 */
private val DarkColors = darkColorScheme(
    primary = TrosicAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF7A1FD6),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF7A1FD6),
    onSecondary = Color.White,
    tertiary = Color(0xFFFF6338),
    onTertiary = Color(0xFF0E0D12),
    background = Color(0xFF0E0D12),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF17161D),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF1F1E27),
    onSurfaceVariant = Color(0xFFA6A4B4),
    outline = Color(0xFF8A8896),
    error = Color(0xFFFF5A6E),
    onError = Color(0xFF0E0D12),
)

private val LightColors = lightColorScheme(
    primary = TrosicAccentLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE9D7FF),
    onPrimaryContainer = Color(0xFF35105E),
    secondary = Color(0xFF6320C1),
    onSecondary = Color.White,
    tertiary = Color(0xFFE94F2C),
    onTertiary = Color.White,
    background = Color(0xFFF5F5F8),
    onBackground = Color(0xFF17151E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF17151E),
    surfaceVariant = Color(0xFFEEEFF4),
    onSurfaceVariant = Color(0xFF5E5B69),
    outline = Color(0xFF777482),
    error = Color(0xFFC23850),
    onError = Color.White,
)

/** Manrope is the body face; Outfit is reserved for the compact display headings. */
private val TrosicTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = Outfit,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 44.sp,
        lineHeight = 46.sp,
        letterSpacing = (-0.02).sp,
    ),
    displayMedium = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.Bold, fontSize = 34.sp),
    displaySmall = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.Bold, fontSize = 28.sp),
    headlineLarge = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.Bold, fontSize = 28.sp),
    headlineMedium = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.Bold, fontSize = 24.sp),
    headlineSmall = TextStyle(
        fontFamily = Outfit,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        letterSpacing = (-0.02).sp,
    ),
    titleLarge = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.Bold, fontSize = 21.sp),
    titleMedium = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.Bold, fontSize = 17.sp),
    titleSmall = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 14.sp),
    bodyLarge = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodyMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Medium, fontSize = 13.5.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Medium, fontSize = 11.5.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 12.5.sp),
    labelMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 12.sp),
    labelSmall = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 10.sp),
)

/** Light is the existing default; saved System/Dark/Light choices continue to win. */
@Composable
fun TrosicTheme(
    theme: SettingsTheme = SettingsTheme.LIGHT,
    content: @Composable () -> Unit,
) {
    val dark = when (theme) {
        SettingsTheme.SYSTEM -> isSystemInDarkTheme()
        SettingsTheme.DARK -> true
        SettingsTheme.LIGHT -> false
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = TrosicTypography,
        content = content,
    )
}
