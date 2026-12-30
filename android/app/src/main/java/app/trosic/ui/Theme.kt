package app.trosic.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.trosic.R
import app.trosic.core.deezer.SettingsTheme

/** The full design palette. UI code reads these tokens instead of Material defaults or literals. */
@Immutable
data class TrosicColors(
    val bg: Color,
    val s1: Color,
    val s2: Color,
    val s3: Color,
    val line: Color,
    val line2: Color,
    val t1: Color,
    val t2: Color,
    val t3: Color,
    val brand: Color,
    val brand2: Color,
    /**
     * The brand colour as a *fill behind ink*, never remapped by [OnColourSurface].
     *
     * `OnColourSurface` turns `brand` into ink (`t1`) because the purple is 1.27:1 on a bright
     * cover wash. A filled control drawn inside such a block still has to be the purple, so its
     * background reads this token instead — the same split the player's play disc uses.
     */
    val brandFill: Color,
    /**
     * The hollow button's 1 dp border.
     *
     * deezer.com's measured `#555257` is 2.52:1 on this app's dark background — under the 3:1 an
     * essential control boundary needs — so dark uses the next measured neutral up, `#6F6D71`
     * (3.78:1). Light keeps `#555257`, which measures 7.07:1 against `#F5F5F8`.
     */
    val controlBorder: Color,
    /** Fixed translucent source-prototype accent used by selected ghost controls. */
    val brandWash: Color,
    /** Fixed dark artwork glyph/text colour, identical in both themes. */
    val artInk: Color,
    val coral: Color,
    val glass: Color,
    val glass2: Color,
    /**
     * Translucent card fill for glass surfaces — the player's glass groups, generalised:
     * white at 8% over the ambient wash in dark, frosted white in light.
     */
    val glassFill: Color,
    /** Edge for [glassFill] surfaces; stronger than [line] so the card silhouette reads over the wash. */
    val glassHairline: Color,
    /** Ambient wash stops behind translucent settings pages; the gradient settles into [bg]. */
    val ambientTop: Color,
    val ambientMid: Color,
    val shadow: Color,
    val scrim: Color,
    val artRing: Color,
    val rangeThumb: Color,
    val systemPeach: Color,
    val systemAccent: Color,
    val danger: Color,
    /**
     * The Flow feature's own surface. Dark charcoal in *both* appearances.
     *
     * The reference keeps the feature dark even in light mode, and the handoff says so explicitly
     * (\u00a74, "Keep the Flow feature dark charcoal in light appearance"). It is therefore a fixed
     * pair rather than a theme role: its own ink is [onFeature] regardless of the page theme.
     */
    val feature: Color,
    val featureLine: Color,
    val onFeature: Color,
    val onFeatureMuted: Color,
    /** The selected mood filter: pale lilac in dark, and a deeper tint in light. */
    val selectedFilter: Color,
    val onSelectedFilter: Color,
    /** The inactive part of the mini player's progress hairline. */
    val progressTrack: Color,
    /** Ink over the selected accent fill; white by default, dark for bright accents. */
    val onBrand: Color = Color.White,
) {
    val onInverse: Color get() = bg
}

private val DarkTokens = TrosicColors(
    bg = Color(0xFF0E0D12),
    s1 = Color(0xFF17161D),
    s2 = Color(0xFF1F1E27),
    s3 = Color(0xFF2A2934),
    line = Color.White.copy(alpha = 0.075f),
    line2 = Color.White.copy(alpha = 0.14f),
    t1 = Color.White,
    t2 = Color(0xFFA6A4B4),
    t3 = Color(0xFF8A8896),
    brand = Color(0xFFA238FF),
    brand2 = Color(0xFF7A1FD6),
    brandFill = Color(0xFFA238FF),
    controlBorder = Color(0xFF6F6D71),
    brandWash = Color(0x1AA238FF),
    artInk = Color(0xFF0E0D12),
    coral = Color(0xFFFF6338),
    glass = Color(0xE00E0D12),
    glass2 = Color(0xF00E0D12),
    glassFill = Color.White.copy(alpha = 0.08f),
    glassHairline = Color.White.copy(alpha = 0.22f),
    ambientTop = Color(0xFF2A1A45),
    ambientMid = Color(0xFF1B1230),
    shadow = Color.Black.copy(alpha = 0.30f),
    scrim = Color.Black.copy(alpha = 0.62f),
    artRing = Color.White.copy(alpha = 0.10f),
    rangeThumb = Color.White,
    systemPeach = Color(0xFFF9CABD),
    systemAccent = Color(0xFFFF6338),
    // The handoff's semantic colours. bg, s1/s2, t1/t2 and brand below are already this palette's
    // values; these are the roles the reference added and this app had no token for.
    feature = Color(0xFF17191D),
    featureLine = Color(0xFF35373E),
    onFeature = Color(0xFFF5F5F7),
    onFeatureMuted = Color(0xFFB8B9C2),
    selectedFilter = Color(0xFFDCC7FF),
    onSelectedFilter = Color(0xFF18131F),
    // #575A63 as specified measured 2.50:1 against the player surface, under the 3:1 the handoff
    // requires for an essential control boundary. Lightened by the minimum 12/255 to #63666F,
    // which measures 3.01:1 on the player and 3.29:1 on the page.
    progressTrack = Color(0xFF63666F),
    danger = Color(0xFFFF5A6E),
)

private val LightTokens = TrosicColors(
    bg = Color(0xFFF5F5F8),
    s1 = Color.White,
    s2 = Color(0xFFEEEFF4),
    s3 = Color(0xFFDFE1E9),
    line = Color(0x1314121E),
    line2 = Color(0x2414121E),
    t1 = Color(0xFF17151E),
    t2 = Color(0xFF5E5B69),
    t3 = Color(0xFF777482),
    brand = Color(0xFF7B2FE6),
    brand2 = Color(0xFF6320C1),
    brandFill = Color(0xFF7B2FE6),
    controlBorder = Color(0xFF555257),
    brandWash = Color(0x1AA238FF),
    artInk = Color(0xFF0E0D12),
    coral = Color(0xFFE94F2C),
    glass = Color(0xEBF9F9FC),
    glass2 = Color(0xF7F9F9FC),
    glassFill = Color.White.copy(alpha = 0.55f),
    glassHairline = Color(0x2414121E),
    ambientTop = Color(0xFFDCD2F7),
    ambientMid = Color(0xFFECE8FA),
    shadow = Color(0x241E192D),
    scrim = Color(0x6B15121C),
    artRing = Color(0x1F14121E),
    rangeThumb = Color(0xFF211D29),
    systemPeach = Color(0xFFFCE4DC),
    systemAccent = Color(0xFFC93D25),
    // The feature stays dark charcoal in light appearance, per the handoff - it is the one surface
    // that does not follow the page theme, so its ink is fixed too.
    feature = Color(0xFF17191D),
    featureLine = Color(0xFF35373E),
    onFeature = Color(0xFFF5F5F7),
    onFeatureMuted = Color(0xFFB8B9C2),
    selectedFilter = Color(0xFFE7D9FF),
    onSelectedFilter = Color(0xFF241335),
    // Light mode needs the inverse of the dark fix: the track must be darker than the surface,
    // not lighter. #888B92 measures 3.02:1 on the player and 3.27:1 on the page.
    progressTrack = Color(0xFF888B92),
    danger = Color(0xFFC23850),
)

val LocalTrosicColors = staticCompositionLocalOf { DarkTokens }
val LocalReduceMotion = staticCompositionLocalOf { false }

/** Short access to the colors that define the HTML design, available only inside [TrosicTheme]. */
object T {
    val c: TrosicColors
        @Composable get() = LocalTrosicColors.current
}

/** Exact static local font files from the prototype; no network font fallback is used. */
private val Manrope = FontFamily(
    Font(R.font.manrope_400, FontWeight.W400),
    Font(R.font.manrope_500, FontWeight.W500),
    Font(R.font.manrope_600, FontWeight.W600),
    Font(R.font.manrope_700, FontWeight.W700),
    Font(R.font.manrope_800, FontWeight.W800),
)
private val Outfit = FontFamily(
    Font(R.font.outfit_600, FontWeight.W600),
    Font(R.font.outfit_700, FontWeight.W700),
    Font(R.font.outfit_800, FontWeight.W800),
)

private fun specText(
    family: FontFamily,
    weight: FontWeight,
    size: TextUnit,
    lineHeight: TextUnit = TextUnit.Unspecified,
    spacing: TextUnit = TextUnit.Unspecified,
    color: Color = Color.Unspecified,
    features: String? = null,
): TextStyle = TextStyle(
    fontFamily = family,
    fontWeight = weight,
    fontSize = size,
    lineHeight = lineHeight,
    letterSpacing = spacing,
    color = color,
    fontFeatureSettings = features,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.Both,
    ),
)

/** Named type tokens from the mobile specification; screens should not invent one-off styles. */
object TrosicType {
    val brandName = specText(Outfit, FontWeight.W700, 18.sp, spacing = (-0.34).sp)
    val brandMark = specText(Outfit, FontWeight.W800, 16.sp)
    val heroKicker = specText(Manrope, FontWeight.W800, 11.sp, spacing = 0.sp)
    val heroTitle = specText(Outfit, FontWeight.W800, 46.sp, 46.sp, (-0.88).sp)
    val heroDescription = specText(Manrope, FontWeight.W400, 14.sp, 20.5.sp)
    val heroStats = specText(Manrope, FontWeight.W700, 12.sp)
    val pageTitle = specText(Outfit, FontWeight.W800, 24.sp, spacing = (-0.48).sp)
    // The hero's own title. The brief's Display size is 40 / 44 sp for a *full-width* hero;
    // this hero shares its card with a fanned cover on the right (~200 dp of copy left on a
    // 360 dp phone), and heroTitle broke a Flow title mid-word at that width.
    // DZ3 snapped this from its old 30 sp to the ladder's 36 step; it has no call site - the live
    // Flow title is flowTitle (40), and a screen that wants this size should check the 360 dp width
    // first.
    val pageTitleHero = specText(Outfit, FontWeight.W800, 36.sp, 41.sp, (-0.60).sp)
    val railTitle = specText(Outfit, FontWeight.W700, 18.sp, spacing = (-0.34).sp)
    val railSub = specText(Manrope, FontWeight.W500, 12.sp)
    val seeAll = specText(Manrope, FontWeight.W700, 12.sp)
    val chip = specText(Manrope, FontWeight.W700, 12.sp)
    val coverName = specText(Outfit, FontWeight.W800, 14.sp, 16.sp, (-0.135).sp)
    val coverNameLarge = specText(Outfit, FontWeight.W800, 16.sp, 18.5.sp, (-0.15).sp)
    val coverNameSmall = specText(Outfit, FontWeight.W800, 12.sp, 14.sp, (-0.12).sp)
    val cardTitle = specText(Manrope, FontWeight.W700, 12.sp, 15.5.sp)
    val cardSub = specText(Manrope, FontWeight.W400, 12.sp, 15.5.sp)
    val rowTitle = specText(Manrope, FontWeight.W600, 14.sp, 20.5.sp)
    // Replay card roles use the same ten-step ladder as the rest of Trosic, while keeping the
    // expressive hierarchy measured in the supplied story reference.
    val replaySetup = specText(Outfit, FontWeight.W800, 36.sp, 41.sp, (-0.60).sp)
    val replayDetail = specText(Manrope, FontWeight.W600, 20.sp, 24.sp)
    val replayRow = specText(Manrope, FontWeight.W700, 16.sp, 20.sp)
    val replayMeta = specText(Manrope, FontWeight.W500, 14.sp, 20.sp)
    // The Home replay wallet cards: the supplied card-face spec — wordmark 700 at 12sp with
    // +0.08em tracking, small tracked labels, the figure in the display face.
    val replayCardWordmark = specText(Outfit, FontWeight.W700, 12.sp, spacing = 1.sp)
    val replayCardLabel = specText(Manrope, FontWeight.W600, 11.sp, spacing = 1.1.sp)
    val replayCardValue = specText(Outfit, FontWeight.W800, 24.sp, 28.sp, (-0.24).sp)
    val replayCardDetail = specText(Manrope, FontWeight.W400, 12.sp, 16.sp)
    val replayCardSince = specText(Manrope, FontWeight.W600, 11.sp, spacing = 1.sp)
    val replayLabel = specText(Manrope, FontWeight.W800, 11.sp, spacing = 0.sp)
    val chartTitle = specText(Manrope, FontWeight.W700, 14.sp, 20.5.sp)
    val rowSub = specText(Manrope, FontWeight.W400, 12.sp, 17.5.sp)
    val duration = specText(Manrope, FontWeight.W400, 12.sp, features = "tnum")
    val chartNumber = specText(Outfit, FontWeight.W800, 16.sp)
    // The design brief sets an 11 sp floor and says "never below 11 sp" (trosic-2026-design-
    // direction.md:85). Five tokens in this file were under it. Raising the size alone would have
    // made each all-caps label wider, so the tracking comes down by the same proportion and the
    // optical width on screen stays where it was.
    //
    // 1.47 at 10.5 sp -> 1.40 at 11 sp (1.47 x 10.5 / 11)
    val detailKicker = specText(Manrope, FontWeight.W800, 11.sp, spacing = 0.sp)
    val detailTitle = specText(Outfit, FontWeight.W800, 20.sp, 22.5.sp, (-0.42).sp)
    val fullTitle = specText(Outfit, FontWeight.W800, 24.sp, 27.5.sp, (-0.44).sp)
    val fullArtist = specText(Manrope, FontWeight.W400, 14.sp)
    val fullLabel = specText(Manrope, FontWeight.W800, 11.sp, spacing = 0.sp)
    // DZ3: the two lower-player roles that used to be inline `fontSize =` overrides in
    // DesignPlayer.kt. Both sit on the ladder (12 and 11).
    val playerTime = specText(Manrope, FontWeight.W600, 12.sp, features = "tnum")
    val playerToolLabel = specText(Manrope, FontWeight.W400, 11.sp, 16.5.sp)
    val sheetTitle = specText(Outfit, FontWeight.W800, 16.sp, spacing = (-0.32).sp)
    val settingTitle = specText(Manrope, FontWeight.W600, 14.sp, 20.5.sp)
    val settingSub = specText(Manrope, FontWeight.W400, 12.sp, 17.5.sp)
    // 11 sp, not 10. A tab label is the only word naming a destination, and 10 sp light grey
    // on the dark background is below what Material considers readable at a glance.
    val tabLabel = specText(Manrope, FontWeight.W700, 11.sp)
    val miniTitle = specText(Manrope, FontWeight.W700, 12.sp, 15.5.sp)
    val miniSub = specText(Manrope, FontWeight.W400, 11.sp, 14.5.sp)
    val miniArt = specText(Outfit, FontWeight.W800, 14.sp)
    val toast = specText(Manrope, FontWeight.W700, 12.sp, 17.5.sp)
    // 9 sp, the worst violation in the file, and it labels explicit content. Raised to the floor
    // with the line height moved with it (13 x 11 / 9) so the row it sits in does not change shape.
    val explicit = specText(Manrope, FontWeight.W800, 11.sp, 15.sp)
    val avatar = specText(Manrope, FontWeight.W800, 11.sp, spacing = 0.22.sp)
    // The handoff's §5 artist name: 13 / 18 at weight 600, up from 11.5 sp at 700. It is the
    // only caption under a portrait now, and at 11.5 it read as metadata rather than as a name.
    val artistName = specText(Manrope, FontWeight.W600, 14.sp, 19.5.sp)
    val artistFans = specText(Manrope, FontWeight.W400, 11.sp)
    val artistInitials = specText(Outfit, FontWeight.W800, 16.sp)
    val rowArtInitial = specText(Outfit, FontWeight.W800, 14.sp)
    val chartArtInitial = specText(Outfit, FontWeight.W800, 16.sp)
    val tileTitle = specText(Manrope, FontWeight.W700, 12.sp)
    val genre = specText(Outfit, FontWeight.W800, 14.sp, 15.5.sp, (-0.14).sp)
    val genreSmall = specText(Outfit, FontWeight.W800, 12.sp, 13.sp, (-0.12).sp)
    val solidButton = specText(Manrope, FontWeight.W800, 14.sp)
    val ghostButton = specText(Manrope, FontWeight.W700, 14.sp)
    val segment = specText(Manrope, FontWeight.W700, 12.sp)
    val groupTitle = specText(Manrope, FontWeight.W800, 11.sp, spacing = 0.sp)
    val searchBody = specText(Manrope, FontWeight.W400, 14.sp)
    val searchHint = specText(Manrope, FontWeight.W400, 12.sp)
    val action = specText(Manrope, FontWeight.W600, 14.sp)
    val detailMeta = specText(Manrope, FontWeight.W400, 12.sp)
    val queueTitle = specText(Manrope, FontWeight.W800, 11.sp, spacing = 0.sp)
    val fullTime = specText(Manrope, FontWeight.W600, 11.sp, features = "tnum")
    val lyricsTrackTitle = specText(Manrope, FontWeight.W700, 18.sp)
    val lyricsTrackArtist = specText(Manrope, FontWeight.W500, 14.sp)
    val lyricsPlainLine = specText(Outfit, FontWeight.W700, 24.sp, 36.sp)
    val lyricsErrorTitle = specText(Manrope, FontWeight.W600, 24.sp)
    val lyricsModeLabel = specText(Manrope, FontWeight.W600, 14.sp)
    val libraryCount = specText(Manrope, FontWeight.W700, 14.sp)
    val libraryTitle = specText(Manrope, FontWeight.W700, 14.sp)
    val librarySub = specText(Manrope, FontWeight.W400, 11.sp)
    val libraryNote = specText(Manrope, FontWeight.W400, 11.sp)
    val sortButton = specText(Manrope, FontWeight.W700, 12.sp)
    val emptyText = specText(Manrope, FontWeight.W400, 14.sp)
    val emptyTitle = specText(Outfit, FontWeight.W700, 18.sp)
    val searchGroupTitle = specText(Manrope, FontWeight.W800, 16.sp)
    val searchSubhead = specText(Manrope, FontWeight.W800, 14.sp)
    val detailBar = specText(Manrope, FontWeight.W700, 12.sp)
    val playerCoverLabel = specText(Outfit, FontWeight.W800, 14.sp, 16.sp, (-0.13).sp)

    // ---------------------------------------------------------------------------------------
    // The home screen's type, from the approved handoff (§5).
    //
    // Manrope for all of it: the handoff asks for Manrope and this app already ships it for body
    // text, so no font substitution is needed. Sizes are the document's logical pixels at the
    // 390-wide reference, which is what Compose dp/sp already are - no DPR scaling anywhere.
    //
    // These sit alongside the tokens above rather than replacing them: every other screen keeps
    // its current type until its own phase, so this cannot regress a screen nobody is looking at.
    // ---------------------------------------------------------------------------------------
    val hdrWordmark = specText(Manrope, FontWeight.W700, 24.sp, 29.sp)
    val hdrLogo = specText(Outfit, FontWeight.W700, 20.sp, 24.sp)
    val hdrProfile = specText(Manrope, FontWeight.W600, 18.sp, 21.sp)
    val flowTitle = specText(Manrope, FontWeight.W700, 40.sp, 46.sp)
    val flowCopy = specText(Manrope, FontWeight.W400, 16.sp, 22.sp)
    val flowEyebrow = specText(Manrope, FontWeight.W600, 11.sp, 14.sp)
    val moodLabel = specText(Manrope, FontWeight.W600, 14.sp, 19.5.sp)
    val sectionTitle = specText(Manrope, FontWeight.W700, 18.sp, 24.sp)
    val seeAllLink = specText(Manrope, FontWeight.W600, 12.sp, 18.sp)
    val playlistTitle = specText(Manrope, FontWeight.W700, 18.sp, 22.sp)
    val playerTitle = specText(Manrope, FontWeight.W600, 14.sp, 19.5.sp)
    val playerArtist = specText(Manrope, FontWeight.W400, 12.sp, 17.sp)
    val navLabel = specText(Manrope, FontWeight.W500, 11.sp, 14.sp)
}

private val MaterialDark = darkColorScheme(
    primary = DarkTokens.brand,
    onPrimary = DarkTokens.onBrand,
    primaryContainer = DarkTokens.brand2,
    onPrimaryContainer = DarkTokens.t1,
    secondary = DarkTokens.brand2,
    onSecondary = DarkTokens.t1,
    tertiary = DarkTokens.coral,
    onTertiary = DarkTokens.bg,
    background = DarkTokens.bg,
    onBackground = DarkTokens.t1,
    surface = DarkTokens.s1,
    onSurface = DarkTokens.t1,
    surfaceVariant = DarkTokens.s2,
    onSurfaceVariant = DarkTokens.t2,
    outline = DarkTokens.t3,
    error = DarkTokens.danger,
    onError = DarkTokens.bg,
)
private val MaterialLight = lightColorScheme(
    primary = LightTokens.brand,
    onPrimary = Color.White,
    primaryContainer = LightTokens.s3,
    onPrimaryContainer = LightTokens.t1,
    secondary = LightTokens.brand2,
    onSecondary = Color.White,
    tertiary = LightTokens.coral,
    onTertiary = Color.White,
    background = LightTokens.bg,
    onBackground = LightTokens.t1,
    surface = LightTokens.s1,
    onSurface = LightTokens.t1,
    surfaceVariant = LightTokens.s2,
    onSurfaceVariant = LightTokens.t2,
    outline = LightTokens.t3,
    error = LightTokens.danger,
    onError = Color.White,
)

/** Compatibility typography for the unchanged login and update flows; rebuilt screens use [TrosicType]. */
private val LegacyTypography = Typography(
    displayLarge = TrosicType.heroTitle,
    displayMedium = TrosicType.detailTitle,
    displaySmall = TrosicType.pageTitle,
    headlineLarge = TrosicType.pageTitle,
    headlineMedium = TrosicType.pageTitle,
    headlineSmall = TrosicType.pageTitle,
    titleLarge = TrosicType.railTitle,
    titleMedium = TrosicType.railTitle,
    titleSmall = TrosicType.settingTitle,
    bodyLarge = TrosicType.heroDescription,
    bodyMedium = TrosicType.rowTitle,
    bodySmall = TrosicType.rowSub,
    labelLarge = TrosicType.miniTitle,
    labelMedium = TrosicType.chip,
    labelSmall = TrosicType.tabLabel,
)

/**
 * Applies the exact dark/light token set and disables Compose's silent 48dp control inflation.
 * The root UI also caps font scale at the spec's 1.15 to protect the dense mobile geometry.
 */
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
    val view = LocalView.current
    val density = LocalDensity.current
    SideEffect {
        val activity = view.context as? Activity
        activity?.window?.let { window ->
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(
        LocalTrosicColors provides if (dark) DarkTokens else LightTokens,
        // Left at 0 dp on purpose. The design is compact and every control that needs a bigger
        // target now grows its own press area with a real 48 dp box.
        // Raising this global floor would instead inflate the painted size of every Material
        // component at once - a visual redesign, not a fix, and it would fight the explicit
        // sizing the rest of this file does.
        LocalMinimumInteractiveComponentSize provides 0.dp,
        // The user's font scale is passed through untouched.
        //
        // It used to be coerced to 1.15f. Anyone who had set 1.3x or 2.0x in Android settings -
        // which is the whole point of that setting, and often the only way someone with low
        // vision can read the app at all - silently got 1.15x and had no way to tell why their
        // phone setting was being ignored.
        //
        // This is safe to lift now only because the fixed .height(N.dp) rows that held text
        // became .heightIn(min = N.dp) in the same change. A hard height clips at large scales;
        // a minimum grows. Bounded rows that contain no text (bare Spacers, 1-2 dp dividers) are
        // deliberately left fixed.
        LocalDensity provides Density(density.density, density.fontScale),
    ) {
        MaterialTheme(
            colorScheme = if (dark) MaterialDark else MaterialLight,
            typography = LegacyTypography,
            content = content,
        )
    }
}
