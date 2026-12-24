package app.trosic.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Shared neutral glass palette for every surface over album artwork. */
internal object PlayerGlassTokens {
    val opaqueBase = Color(0xFF0C0C0C)
    val cardFill = Color.White.copy(alpha = .08f)
    val pillFill = Color.White.copy(alpha = .10f)
    val divider = Color.White.copy(alpha = .12f)
    val artworkBorder = Color.White.copy(alpha = .25f)
    val primaryText = Color.White.copy(alpha = .95f)
    val secondaryText = Color.White.copy(alpha = .65f)
    val sectionText = Color.White.copy(alpha = .60f)
    val dragHandle = Color.White.copy(alpha = .52f)
    val offTrack = Color.Black.copy(alpha = .18f)
    val offThumb = Color.White.copy(alpha = .62f)
    val onThumb = Color.Black.copy(alpha = .82f)

    fun hairline(highContrast: Boolean): Color = Color.White.copy(alpha = if (highContrast) .38f else .22f)
    fun sheetFill(highContrast: Boolean): Color = opaqueBase.copy(alpha = if (highContrast) .96f else .94f)
    fun scrim(highContrast: Boolean): Color = Color.Black.copy(alpha = if (highContrast) .72f else .60f)

    val sheetShape = RoundedCornerShape(topStart = Radius.playerSheet, topEnd = Radius.playerSheet)
    val groupShape = RoundedCornerShape(Radius.hero)
    val pillShape = RoundedCornerShape(Radius.full)
    val miniArtworkShape = RoundedCornerShape(Radius.control)
}
