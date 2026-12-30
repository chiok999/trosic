package app.trosic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import app.trosic.R

private data class LandingPalette(
    val top: Color,
    val bottom: Color,
    val text: Color,
    val subtitle: Color,
    val sheet: Color,
    val hairline: Color,
    val primary: Color,
    val primaryInk: Color,
    val caption: Color,
    val tonal: Color,
    val tonalBorder: Color,
    val tonalInk: Color,
    val offlineBorder: Color,
    val offlineInk: Color,
    val divider: Color,
)

/** The design handoff's single light/dark welcome surface and all three sign-in/offline routes. */
@Composable
internal fun TrosicLandingScreen(
    error: String?,
    dark: Boolean,
    connecting: Boolean = false,
    onSignIn: (String) -> Unit,
    onContinueOffline: () -> Unit,
) {
    val palette = if (dark) LandingPalette(
        top = Color(0xFF060D1A), bottom = Color(0xFF0A1424), text = Color.White,
        subtitle = Color(0xFF94A3B8), sheet = Color(0xFF111B2E), hairline = Color.White.copy(alpha = .10f),
        primary = Color(0xFF00C8FF), primaryInk = Color(0xFF041526), caption = Color(0xFF8A99B0),
        tonal = Color(0xFF1C2942), tonalBorder = Color(0xFF2D3F61), tonalInk = Color.White,
        offlineBorder = Color(0xFF31425E), offlineInk = Color(0xFFE2E8F0), divider = Color.White.copy(alpha = .12f),
    ) else LandingPalette(
        top = Color(0xFFF4F7FB), bottom = Color(0xFFE6EFFA), text = Color(0xFF0C1F3F),
        subtitle = Color(0xFF5B6B82), sheet = Color.White, hairline = Color(0xFF0C1F3F).copy(alpha = .08f),
        primary = Color(0xFF0C1F3F), primaryInk = Color.White, caption = Color(0xFF64748B),
        tonal = Color(0xFFEEF3FA), tonalBorder = Color(0xFFD7E2F0), tonalInk = Color(0xFF0C1F3F),
        offlineBorder = Color(0xFFCBD5E1), offlineInk = Color(0xFF0C1F3F), divider = Color(0xFF0C1F3F).copy(alpha = .10f),
    )
    var browser by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    if (browser) {
        DeezerBrowserSignIn(onArl = { browser = false; onSignIn(it) }, onCancel = { browser = false })
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(palette.top, palette.bottom)))) {
        val compact = maxHeight <= 640.dp
        val scrollable = compact || error != null || manual
        val heroArtSize = if (scrollable) 160.dp else 240.dp
        Column(
            Modifier.fillMaxSize().imePadding().then(
                if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier,
            ),
        ) {
            Column(
                Modifier.fillMaxWidth().then(
                    if (scrollable) Modifier.heightIn(min = 270.dp) else Modifier.weight(1f),
                ).statusBarsPadding().padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(heroArtSize).background(
                            Brush.radialGradient(listOf(Color(0xFF00C4FF).copy(alpha = if (dark) .18f else .14f), Color.Transparent)),
                            CircleShape,
                        ),
                    )
                    Image(
                        painter = painterResource(R.drawable.trosic_brand_icon),
                        contentDescription = "Trosic app icon",
                        modifier = Modifier.size(96.dp).clip(RoundedCornerShape(Radius.hero)),
                        contentScale = ContentScale.Crop,
                    )
                }
                Text("Trosic", Modifier.padding(top = 8.dp), style = TrosicType.pageTitleHero, color = palette.text)
                Text("Your music, in one place.", Modifier.padding(top = 20.dp), style = TrosicType.detailTitle, color = palette.text, textAlign = TextAlign.Center)
                Text("Stream from Deezer or play local music.", Modifier.padding(top = 6.dp), style = TrosicType.heroDescription, color = palette.subtitle, textAlign = TextAlign.Center)
            }

            Column(
                Modifier.fillMaxWidth()
                    .shadow(if (dark) 0.dp else 16.dp, RoundedCornerShape(topStart = Radius.hero, topEnd = Radius.hero))
                    .clip(RoundedCornerShape(topStart = Radius.hero, topEnd = Radius.hero))
                    .background(palette.sheet.copy(alpha = if (dark) 0.78f else 0.82f))
                    .border(1.dp, palette.hairline, RoundedCornerShape(topStart = Radius.hero, topEnd = Radius.hero))
                    .navigationBarsPadding()
                    .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LandingPill(
                    label = if (connecting) "Connecting…" else "Connect account",
                    icon = "user", background = palette.primary, foreground = palette.primaryInk,
                    height = 54.dp, enabled = !connecting,
                ) { browser = true }
                if (connecting) {
                    CircularProgressIndicator(Modifier.padding(top = 8.dp).size(18.dp), color = palette.primary, strokeWidth = 2.dp)
                }
                if (error == null) {
                    Text("Keeps only the session needed for playback", Modifier.padding(top = 10.dp), style = TrosicType.settingSub, color = palette.caption, textAlign = TextAlign.Center)
                }
                if (error != null) {
                    Text(error, Modifier.fillMaxWidth().padding(top = 10.dp), style = TrosicType.settingSub, color = T.c.danger, textAlign = TextAlign.Center)
                    Text("A connection failure does not necessarily mean your ARL is invalid.", Modifier.fillMaxWidth().padding(top = 4.dp), style = TrosicType.settingSub, color = palette.caption, textAlign = TextAlign.Center)
                }

                Spacer(Modifier.height(18.dp))
                if (manual) {
                    val arlState = rememberTextFieldState()
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(Radius.full))
                            .background(palette.tonal).border(1.dp, palette.tonalBorder, CircleShape)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicTextField(
                            state = arlState,
                            modifier = Modifier.weight(1f),
                            lineLimits = TextFieldLineLimits.SingleLine,
                            textStyle = TrosicType.searchBody.copy(color = palette.tonalInk),
                            decorator = { inner -> Box {
                                if (arlState.text.isEmpty()) Text("Paste your ARL or cookies", style = TrosicType.searchHint, color = palette.caption)
                                inner()
                            } },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    LandingPill("Use these cookies", "key", palette.tonal, palette.tonalInk, 50.dp) {
                        val cookies = arlState.text.toString()
                        manual = false
                        onSignIn(cookies)
                    }
                } else {
                    LandingPill("Paste cookies manually", "key", palette.tonal, palette.tonalInk, 50.dp, outlined = true) { manual = true }
                }

                Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f).height(Spacing.base).background(palette.divider))
                    Text("or", Modifier.padding(horizontal = 12.dp), style = TrosicType.settingSub, color = palette.caption)
                    Spacer(Modifier.weight(1f).height(Spacing.base).background(palette.divider))
                }
                LandingPill("Continue offline", "music", Color.Transparent, palette.offlineInk, 50.dp, borderColor = palette.offlineBorder, borderWidth = 1.2.dp, onClick = onContinueOffline)
            }
        }
    }
}

@Composable
private fun LandingPill(
    label: String,
    icon: String,
    background: Color,
    foreground: Color,
    height: androidx.compose.ui.unit.Dp,
    outlined: Boolean = false,
    borderColor: Color = Color.Transparent,
    borderWidth: androidx.compose.ui.unit.Dp = 0.dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = CircleShape
    Row(
        Modifier.fillMaxWidth().heightIn(min = height).clip(shape).background(background)
            .border(borderWidth, if (outlined) borderColor else borderColor, shape)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        TrosicIcon(icon, size = if (height >= 54.dp) 20.dp else 18.dp, tint = foreground)
        Spacer(Modifier.width(10.dp))
        Text(label, style = TrosicType.solidButton, color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
