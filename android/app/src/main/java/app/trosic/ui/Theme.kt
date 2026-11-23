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

/**
 * The native app's colours.
 *
 * The accent is the one the Flutter app already uses on the player (`kLyricsAccent`), so the
 * two UIs do not disagree about what the app looks like while both are shipping. Everything
 * else is Material's dark scheme: a music app is used in the dark, and inventing a palette
 * now would be a second thing to keep in step with the Dart theme.
 */
val TrosicAccent = Color(0xFFF9683A)

private val DarkColors = darkColorScheme(
    primary = TrosicAccent,
    secondary = TrosicAccent,
    background = Color(0xFF0E0E10),
    surface = Color(0xFF17171A),
    surfaceVariant = Color(0xFF232327),
    onBackground = Color(0xFFF2F2F2),
    onSurface = Color(0xFFF2F2F2),
)

private val LightColors = lightColorScheme(
    primary = TrosicAccent,
    secondary = TrosicAccent,
)

/**
 * Type scale.
 *
 * Deliberately close to the Flutter app's sizes for the same reason the accent is: a tile that
 * is 15sp here and 13sp there is a difference a user notices without being able to name it.
 * The Dart UI uses Mabry Pro; loading a bundled font into Compose is a later step, so the
 * system sans stands in and only the metrics are kept.
 */
private val TrosicTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.W700,
        fontSize = 22.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.W600,
        fontSize = 16.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.W400,
        fontSize = 14.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.W400,
        fontSize = 12.sp,
        color = Color(0x99FFFFFF),
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.W600,
        fontSize = 13.sp,
    ),
)

@Composable
fun TrosicTheme(
    theme: SettingsTheme = SettingsTheme.SYSTEM,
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
