package com.agon.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = androidx.compose.ui.graphics.Color(0xFFB9F568),
    onPrimary = androidx.compose.ui.graphics.Color(0xFF142009),
    background = androidx.compose.ui.graphics.Color(0xFF101311),
    surface = androidx.compose.ui.graphics.Color(0xFF101311),
    surfaceVariant = androidx.compose.ui.graphics.Color(0xFF202620),
    onSurface = androidx.compose.ui.graphics.Color(0xFFF3F4EE),
    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF9EA69D),
    secondary = androidx.compose.ui.graphics.Color(0xFFB9F568),
    outline = androidx.compose.ui.graphics.Color(0xFF343B33),
)

private val LightColorScheme = lightColorScheme(
    primary = androidx.compose.ui.graphics.Color(0xFF42651D),
    onPrimary = androidx.compose.ui.graphics.Color.White,
    background = androidx.compose.ui.graphics.Color(0xFFF5F6F0),
    surface = androidx.compose.ui.graphics.Color(0xFFF5F6F0),
    surfaceVariant = androidx.compose.ui.graphics.Color(0xFFE6EADF),
    onSurface = androidx.compose.ui.graphics.Color(0xFF161C15),
    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF67705F),
    secondary = androidx.compose.ui.graphics.Color(0xFF42651D),
    outline = androidx.compose.ui.graphics.Color(0xFFCAD3C1),
)

@Composable
fun AgonAppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
