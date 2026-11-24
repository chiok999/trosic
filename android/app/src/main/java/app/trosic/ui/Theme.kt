package app.trosic.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.trosic.core.deezer.SettingsTheme

/** Deezer's violet accent, carried through the native controls and selected navigation. */
val TrosicAccent = Color(0xFFA238FF)
private val TrosicViolet = Color(0xFFB38CFF)

private val DarkColors = darkColorScheme(
    primary = TrosicAccent,
    onPrimary = Color.White,
    secondary = TrosicViolet,
    onSecondary = Color(0xFF21163A),
    tertiary = Color(0xFFF0B65B),
    background = Color(0xFF0D0C10),
    surface = Color(0xFF15141A),
    surfaceVariant = Color(0xFF23212A),
    onBackground = Color(0xFFF7F4FA),
    onSurface = Color(0xFFF7F4FA),
    onSurfaceVariant = Color(0xFFC1BBC9),
    outline = Color(0xFF47424E),
)

private val LightColors = lightColorScheme(
    primary = TrosicAccent,
    onPrimary = Color.White,
    secondary = Color(0xFF7450B5),
    tertiary = Color(0xFF9C6518),
)

/** Clear hierarchy for section titles, cards and compact music metadata. */
private val TrosicTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 23.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 17.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
    ),
)

/** Light is the out-of-box appearance to match Deezer's browse surfaces; saved themes still win. */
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
