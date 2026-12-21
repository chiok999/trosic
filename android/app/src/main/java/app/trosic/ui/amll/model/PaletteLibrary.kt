package app.trosic.ui.amll.model

/**
 * The full background gradient library.
 *
 * Every preset is a 4-corner palette (c0 = top-left, c1 = top-right, c2 = bottom-left,
 * c3 = bottom-right) that feeds all gradient styles through the same OkLab pipeline.
 *
 * Authoring rules that keep lyrics readable:
 * - Dark categories keep every corner at or below ~0.30 relative luminance so white
 *   lyrics hold at least 3:1 contrast everywhere on screen.
 * - PASTEL and LIGHT are intentionally bright; the "Auto contrast" lyric colour flips
 *   to dark ink on those.
 *
 * Ids are derived from the name (lower-case, underscores) unless given explicitly, so the
 * original preset ids ("velvet_violet", "ember_dusk", "ocean_drift", "rose_midnight",
 * "amll_isolation_default", "amll_titanium_default", "album") still resolve for saved settings.
 */
object PaletteLibrary {

    const val ALBUM_ID = "album"
    const val CUSTOM_ID_PREFIX = "custom_"

    /** The single unsaved slot used by "Surprise me" and "Customize" until the user saves it. */
    const val DRAFT_ID = "custom_draft"

    /** Upper bound for saved gradients; the oldest saved one is dropped past this. */
    const val MAX_CUSTOM_PALETTES = 48

    private class Builder(private val category: PaletteCategory) {
        val items = mutableListOf<PalettePreset>()

        fun p(name: String, c0: Int, c1: Int, c2: Int, c3: Int, id: String = slug(name)) {
            items += PalettePreset(
                id = id,
                name = name,
                colors = PaletteColors(opaque(c0), opaque(c1), opaque(c2), opaque(c3)),
                category = category,
            )
        }
    }

    private fun opaque(rgb: Int): Int = rgb or 0xFF000000.toInt()

    private fun slug(name: String): String =
        name.lowercase()
            .replace("&", "and")
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')

    private fun category(category: PaletteCategory, block: Builder.() -> Unit): List<PalettePreset> =
        Builder(category).apply(block).items

    private val essentials = category(PaletteCategory.ESSENTIALS) {
        // "album" colours are only a placeholder: the live cover-extracted palette replaces them
        p("Album Art (Auto)", 0x17171C, 0x212129, 0x121217, 0x1C1C21, id = ALBUM_ID)
        // Exact AMLL default neutral dark palettes from the repository
        p("Isolation Default", 0x17171C, 0x212129, 0x121217, 0x1C1C21, id = "amll_isolation_default")
        p("Titanium Default", 0x212126, 0x1A1A1F, 0x2B2B30, 0x1C1C21, id = "amll_titanium_default")
        p("Coral Stage", 0x5A1A22, 0x2A1220, 0x8A2A2E, 0x160C14)
    }

    // Built from the ten Trosic launcher themes (background hex + accent hex)
    private val trosic = category(PaletteCategory.TROSIC) {
        p("Trosic Midnight", 0x193057, 0x0C80A6, 0x02102F, 0x114D71)
        p("Trosic Electric", 0x29252F, 0x9436E8, 0x0B080F, 0x522B7B)
        p("Trosic Ocean", 0x1B3848, 0x078490, 0x011824, 0x115360)
        p("Trosic Emerald", 0x1F3429, 0x038B4B, 0x04140C, 0x165431)
        p("Trosic Gold", 0x2D2E32, 0x936E06, 0x0F0F12, 0x544423)
        p("Trosic Crimson", 0x382025, 0xD2262F, 0x150508, 0x762124)
        p("Trosic Sunset", 0x26313F, 0xC73F16, 0x0A121C, 0x6C352D)
        p("Trosic Neon Pink", 0x342130, 0xD10D6F, 0x130610, 0x741D45)
        p("Trosic Acid Lime", 0x2A3139, 0x698004, 0x0D1218, 0x3F4E27)
        p("Trosic Pearl", 0xEEF0F4, 0xD9DDE5, 0xF7F8FA, 0xC9CED9)
    }

    private val night = category(PaletteCategory.NIGHT) {
        p("Velvet Violet", 0x3E1E68, 0x1B2B6E, 0x6B215A, 0x0E3B5C)
        p("Rose Midnight", 0x611C35, 0x2E1437, 0x8C2F4C, 0x1A0F24)
        p("Midnight Indigo", 0x1B1F5E, 0x0D1233, 0x3A2A8C, 0x090B1F)
        p("Blue Hour", 0x1F3A6E, 0x3B2A6B, 0x0F1B3D, 0x4A5FA8)
        p("Deep Space", 0x0B0F2B, 0x1E1650, 0x05060F, 0x2B1B5C)
        p("Twilight Plum", 0x4A2259, 0x1F1A4D, 0x7A2F6B, 0x120E2B)
        p("Nocturne", 0x14213D, 0x22306B, 0x0A0F1F, 0x3D2B6E)
        p("Starless", 0x0E0E1A, 0x1A1A33, 0x08080F, 0x24243F)
        p("Lunar Tide", 0x2A3F6B, 0x16233F, 0x4B5E8C, 0x0C1424)
        p("Purple Rain", 0x3B1B6B, 0x5A2A9C, 0x1A0E33, 0x2B3A8C)
        p("Ink Wash", 0x1C2333, 0x2E3A52, 0x0E121C, 0x3F4E6B)
        p("Witching Hour", 0x2B0F3D, 0x0F0A24, 0x5C1F5C, 0x1A1440)
        p("Sapphire Night", 0x0F2C6B, 0x1A4AA3, 0x081433, 0x122066)
        p("Dusk Lavender", 0x5A4A8C, 0x2E2A5C, 0x7A5C99, 0x1A1838)
        p("Electric Dusk", 0x2A1B8C, 0x6B1FA3, 0x0F0A40, 0x1F4AA8)
        p("After Hours", 0x26143D, 0x4A1A4F, 0x0F0A1F, 0x6B2240)
    }

    private val sunset = category(PaletteCategory.SUNSET) {
        p("Ember Dusk", 0x7D2E1B, 0x3D1328, 0xB05626, 0x1F0C18)
        p("Golden Hour", 0xB0651F, 0x7A2E2A, 0xB8802A, 0x3D1A2B)
        p("Desert Rose", 0x9C4A4A, 0x5C2A40, 0xC27A5C, 0x2E1626)
        p("Tequila Sunrise", 0xB03A2E, 0xC2701F, 0x6B1F3D, 0x8C2A5C)
        p("Sahara", 0x9C6B2E, 0x6B3A1F, 0xB88A4A, 0x3D2414)
        p("Magma", 0x8C1F0F, 0x3D0A0A, 0xC2470F, 0x1A0505)
        p("Peach Sunset", 0xB8604A, 0x8C3A5C, 0xC2805C, 0x4A1F4A)
        p("Canyon", 0x8C3F2A, 0x5C2A2A, 0xA85C3A, 0x2E1A1F)
        p("Flamingo Dusk", 0xA83A6B, 0x5C1F5C, 0xC25C7A, 0x2A1040)
        p("Burnt Sienna", 0x8A3B1E, 0x4F2416, 0xA8552A, 0x26120F)
        p("Amber Glow", 0xA86B0F, 0x6B3A0F, 0xC28A1F, 0x331A0A)
        p("Crimson Tide", 0x7A0F1F, 0x3D0A1A, 0xA81F2E, 0x1A050F)
        p("Papaya", 0xB04A1F, 0x8C2A3D, 0xC26B2A, 0x4A1433)
        p("Last Light", 0x5C2A6B, 0xA8502E, 0x2A1A4F, 0xC27A3A)
        p("Mars", 0x6B2414, 0xA83F1F, 0x2E0F0A, 0x8C4A2A)
        p("Campfire", 0x3D1A0F, 0x8C3A0F, 0x1A0A05, 0xC2601F)
    }

    private val ocean = category(PaletteCategory.OCEAN) {
        p("Ocean Drift", 0x0B4F6C, 0x173753, 0x1D7874, 0x0A1D2E)
        p("Pacific", 0x0A3D6B, 0x0F6B8C, 0x06203D, 0x148C8C)
        p("Lagoon", 0x0F7A7A, 0x0A4A6B, 0x1F9C8C, 0x062E40)
        p("Abyss", 0x041C2E, 0x0A3352, 0x020D17, 0x0F4A6B)
        p("Tidepool", 0x1A6B6B, 0x2A4A7A, 0x0F8C7A, 0x0F2A4A)
        p("Arctic", 0x2A5C7A, 0x4A7A99, 0x16384F, 0x6B99B0)
        p("Coral Reef", 0x0F6B7A, 0xB04A5C, 0x0A3D52, 0x8C3A6B)
        p("Deep Teal", 0x0A4A4A, 0x0F6B5C, 0x052626, 0x147A6B)
        p("Blue Lagoon", 0x1F5CA8, 0x0F8CA8, 0x0F2E5C, 0x1F7A8C)
        p("Kelp Forest", 0x0F4A3D, 0x1F6B4A, 0x0A2A2E, 0x2A7A5C)
        p("Storm Surge", 0x2A3D4F, 0x3D566B, 0x141F2A, 0x1F4A66)
        p("Maldives", 0x0F8C99, 0x1F6BB0, 0x0A5C6B, 0x2A9C8C)
        p("Midnight Harbor", 0x0A1F33, 0x14334F, 0x05101C, 0x1F4A5C)
        p("Glacier", 0x3D6B8C, 0x2A4A6B, 0x5C8CA8, 0x1A2E47)
        p("Sea Glass", 0x2E7A6B, 0x3D8C8C, 0x1F5C5C, 0x4A998C)
        p("Riptide", 0x0F3D8C, 0x0F7A8C, 0x0A1F52, 0x1F998C)
    }

    private val forest = category(PaletteCategory.FOREST) {
        p("Evergreen", 0x0F3D2A, 0x1A5C3A, 0x0A241A, 0x2A6B3D)
        p("Moss", 0x3D5C1F, 0x2A4A2A, 0x5C7A2A, 0x1A2E1A)
        p("Rainforest", 0x0F4A2E, 0x0A6B4A, 0x06261A, 0x1F7A3D)
        p("Fern", 0x2A6B3A, 0x1F4A33, 0x4A8C4A, 0x0F2E24)
        p("Pine Shadow", 0x142E24, 0x1F4A3A, 0x0A1A14, 0x2A5C4A)
        p("Jade", 0x0F6B52, 0x1F8C6B, 0x0A3D33, 0x2A7A5C)
        p("Olive Grove", 0x5C5C1F, 0x3D4A1F, 0x7A7A2A, 0x262E14)
        p("Spring Meadow", 0x3D7A2A, 0x1F6B4A, 0x6B8C2A, 0x0F4A3D)
        p("Bamboo", 0x4A6B2A, 0x2A5C3D, 0x6B7A3D, 0x1A3D2A)
        p("Emerald City", 0x0A5C3D, 0x0F8C5C, 0x063324, 0x1F6B6B)
        p("Autumn Trail", 0x6B4A1F, 0x8C3A1F, 0x3D3D1F, 0xA85C1F)
        p("Mint Leaf", 0x1F7A5C, 0x2A8C7A, 0x0F4A3D, 0x3D997A)
        p("Northern Woods", 0x1A3D3D, 0x2A5C4A, 0x0F2424, 0x1F4A5C)
        p("Lichen", 0x4A5C4A, 0x6B7A5C, 0x2A3D2E, 0x5C6B3D)
        p("Swamp", 0x2A3D1A, 0x3D4A14, 0x141F0F, 0x4A5C2A)
        p("Tropical", 0x0F7A5C, 0x1F8C3A, 0x0A4A52, 0x8C8A1F)
    }

    private val neon = category(PaletteCategory.NEON) {
        p("Cyberpunk", 0xB01F8C, 0x1F2AB0, 0x6B0FB0, 0x0F6BB0)
        p("Vaporwave", 0xB03A99, 0x3A4AC2, 0x8C2AB0, 0x1F8CB0)
        p("Synthwave", 0x6B0F8C, 0xC21F6B, 0x2A0A5C, 0xC2501F)
        p("Tokyo Neon", 0xC21F5C, 0x3D1FB0, 0x8C0F4A, 0x0F4AC2)
        p("Laser Lemon", 0x8C8A0F, 0x0F8C4A, 0x6B990F, 0x0F6B6B)
        p("Hot Pink", 0xC21F7A, 0x8C0F5C, 0xE03A8C, 0x4A0A3D)
        p("Electric Blue", 0x0F3DE0, 0x1F6BE0, 0x0A1F99, 0x0F8CC2)
        p("Acid", 0x6B990F, 0x1F8C2A, 0x8C8C0F, 0x0F6B3D)
        p("Ultraviolet", 0x5C0FC2, 0x8C1FE0, 0x2A0A7A, 0x3D1FE0)
        p("Miami Vice", 0xC22A7A, 0x0F8CA8, 0x8C1F99, 0x1F6BC2)
        p("Glitch", 0xC21F3D, 0x0F9C82, 0x6B0FC2, 0x1F3DC2)
        p("Arcade", 0x3D0FB0, 0xB00F6B, 0x0F2A8C, 0xB0500F)
        p("Plasma Pink", 0xA80FB0, 0xE02A6B, 0x5C0A8C, 0xC24A1F)
        p("Blacklight", 0x2A0A6B, 0x6B0FE0, 0x0F052E, 0x0F3DB0)
        p("Radioactive", 0x3D8C0F, 0x0F6B0F, 0x6B8C0F, 0x0A3D1F)
        p("Neon Coral", 0xE0453A, 0xC21F6B, 0x8C1F2A, 0x6B0F6B)
    }

    private val aurora = category(PaletteCategory.AURORA) {
        p("Borealis", 0x0F6B5C, 0x2A3D99, 0x1F8C4A, 0x4A1F8C)
        p("Polar Lights", 0x0A4A6B, 0x1F8C6B, 0x2A1F6B, 0x0F6B8C)
        p("Solar Wind", 0x6B1F8C, 0x0F6B8C, 0x8C2A5C, 0x0F8C5C)
        p("Iridescent", 0x3D5CA8, 0x8C3D99, 0x1F8C8C, 0xA84A6B)
        p("Opal", 0x2A7A8C, 0x6B5CA8, 0x1F8C6B, 0x8C5C8C)
        p("Prism Shift", 0x8C1F4A, 0x8C6B0F, 0x0F6B8C, 0x3D1F8C)
        p("Oil Slick", 0x0F3D4A, 0x4A0F5C, 0x0F4A2E, 0x5C2A0F)
        p("Hologram", 0x4A6BC2, 0x8C4AC2, 0x2A8CA8, 0xC24A8C)
        p("Northern Crown", 0x0A2E4A, 0x0F6B5C, 0x1A1440, 0x2A8C5C)
        p("Spectrum", 0xA81F3D, 0xA87A0F, 0x0F7A4A, 0x1F3DA8)
        p("Nebula Drift", 0x3D1A6B, 0x0F4A7A, 0x7A1F5C, 0x0F6B6B)
        p("Peacock", 0x0F5C7A, 0x1F7A4A, 0x2A2A8C, 0x0F8C7A)
        p("Unicorn", 0x7A4AC2, 0xC24A99, 0x3D7AC2, 0x3D9C8C)
        p("Chroma", 0x0F8C8C, 0x6B0F8C, 0x8C5C0F, 0x0F3D8C)
    }

    private val jewel = category(PaletteCategory.JEWEL) {
        p("Ruby", 0x8C0F2E, 0x4A0A1F, 0xB01F3D, 0x1F050F)
        p("Sapphire", 0x0F2E8C, 0x0A1A52, 0x1F4AB0, 0x050F2E)
        p("Emerald", 0x0A6B3D, 0x063D24, 0x0F8C52, 0x031F14)
        p("Amethyst", 0x5C2A8C, 0x331A52, 0x7A3DB0, 0x1A0F2E)
        p("Topaz", 0x8C6B0F, 0x5C3D0A, 0xB08A1F, 0x2E1F0A)
        p("Garnet", 0x6B0F1F, 0x8C1F3D, 0x330A14, 0x5C1F4A)
        p("Tanzanite", 0x2A2A8C, 0x4A2A99, 0x14144A, 0x1F4A99)
        p("Citrine & Onyx", 0xA87A0F, 0x1A1A1F, 0x6B4A0A, 0x0A0A0F)
        p("Rose Quartz", 0xA85C7A, 0x7A4A6B, 0xC27A8C, 0x4A2A47)
        p("Turquoise", 0x0F8C8C, 0x0A5C6B, 0x1A9A8E, 0x063D4A)
        p("Onyx & Gold", 0x14140F, 0x6B5214, 0x0A0A08, 0x8C6B1F)
        p("Tourmaline", 0x0F6B4A, 0x8C1F5C, 0x0A3D33, 0x5C1F6B)
        p("Lapis", 0x14338C, 0x0F1F5C, 0x8C6B1F, 0x1F4AA8)
        p("Malachite", 0x0A5C3D, 0x0F7A4A, 0x05332A, 0x1A4A1F)
    }

    private val earth = category(PaletteCategory.EARTH) {
        p("Espresso", 0x3D2A1F, 0x5C3D2A, 0x1F1410, 0x4A3324)
        p("Terracotta", 0x9C4A2E, 0x6B3A2A, 0xB8603A, 0x3D241F)
        p("Clay", 0x8C5C4A, 0x6B4A3D, 0xA87A5C, 0x3D2E2A)
        p("Mocha", 0x5C4033, 0x3D2A24, 0x7A5C4A, 0x241A17)
        p("Sandstone", 0x8C7A5C, 0x6B5C4A, 0xA08C66, 0x4A3D33)
        p("Rust", 0x8C3A14, 0x5C2A14, 0xA8521F, 0x2E170F)
        p("Walnut", 0x4A3320, 0x2E2014, 0x6B4A2E, 0x1A120C)
        p("Slate & Clay", 0x3D4A52, 0x8C5C4A, 0x242E33, 0x6B4A47)
        p("Cocoa", 0x4A2A24, 0x6B3D2E, 0x2A1714, 0x5C3324)
        p("Driftwood", 0x6B6152, 0x4A453D, 0x8C7F6B, 0x2E2B26)
        p("Red Rock", 0x7A2E1F, 0xA84A2A, 0x4A1F1A, 0x8C5C3D)
        p("Tundra", 0x4A5247, 0x6B6B52, 0x2E332E, 0x5C5C47)
    }

    private val sky = category(PaletteCategory.SKY) {
        p("Dawn", 0x3D2A5C, 0xA85C6B, 0x1F1F47, 0xC27A5C)
        p("Sunrise", 0xC2603A, 0xA83A5C, 0xB8802A, 0x5C2A6B)
        p("High Noon", 0x1F6BC2, 0x3D8CD6, 0x0F4A99, 0x4A94D4)
        p("Overcast", 0x5C6670, 0x47525C, 0x6B7780, 0x333D47)
        p("Thunderstorm", 0x1F242E, 0x33334A, 0x0F1217, 0x3D4A5C)
        p("Rainy Day", 0x2E3D4A, 0x3D4F5C, 0x1F2933, 0x475C6B)
        p("Dusk", 0x4A2A5C, 0x8C3D52, 0x1F1A3D, 0xB0604A)
        p("Blue Moon", 0x14244A, 0x2A3D6B, 0x0A1229, 0x4A5C8C)
        p("Winter Morning", 0x4A6B8C, 0x6B8CA8, 0x2E4A6B, 0x7A94AB)
        p("Autumn", 0x8C3D0F, 0x6B5214, 0xA85C14, 0x3D1F0A)
        p("Spring", 0x3D8C5C, 0xA85C7A, 0x2A6B6B, 0x8C7A2A)
        p("Summer Night", 0x0F1F4A, 0x2A1A5C, 0x0A2E4A, 0x4A1F5C)
        p("Monsoon", 0x14333D, 0x1F4A47, 0x0A1F29, 0x2A5C5C)
        p("First Snow", 0x3D4A5C, 0x5C6B7A, 0x2A333D, 0x6B7A8C)
    }

    private val genres = category(PaletteCategory.GENRE) {
        p("Lo-fi Beats", 0x4A3D5C, 0x6B4A4A, 0x2E2A3D, 0x5C5C47)
        p("Jazz Club", 0x3D1A14, 0x6B4A14, 0x1A0F0F, 0x4A1F33)
        p("R&B Velvet", 0x5C1447, 0x3D0F4A, 0x7A1F33, 0x1F0A2E, id = "rnb_velvet")
        p("Synth Pop", 0xA82A8C, 0x2A5CC2, 0x6B1FA8, 0x1F8CA8)
        p("Indie Film", 0x6B5C3D, 0x3D5C5C, 0x8C6B4A, 0x2A3D47)
        p("Classical", 0x2E2414, 0x4A3D24, 0x1A140A, 0x5C4A2E)
        p("Hip-Hop Gold", 0x14140F, 0x8C6B0F, 0x0A0A0A, 0x4A3D14)
        p("Festival", 0x8C0FA8, 0xE03A5C, 0x1F3DC2, 0xC26B0F)
        p("Acoustic", 0x6B4A2E, 0x4A5C3D, 0x8C6B47, 0x2E3324)
        p("K-Pop", 0xC24A8C, 0x6B5CE0, 0xE05C7A, 0x3D8CC2)
        p("City Pop", 0x1F5CA8, 0xC24A7A, 0x0F3D7A, 0xA86B2A)
        p("Shoegaze", 0x5C4A7A, 0x7A5C8C, 0x3D3D6B, 0x8C6B8C)
        p("Soul", 0x7A2A14, 0x4A1433, 0xA84A1F, 0x2E0F24)
        p("Ambient", 0x1F3D4A, 0x2A4A5C, 0x142A33, 0x3D5C5C)
        p("Heavy Metal", 0x1A1A1A, 0x4A0A0A, 0x0A0A0A, 0x2E2E33)
        p("Reggae", 0x0F6B2A, 0x8C7A0F, 0x8C1F14, 0x14140F)
        p("Country Dusk", 0x8C5C2A, 0x5C3D2A, 0xA8703D, 0x33241A)
        p("Disco", 0x8C0F6B, 0x8C6B0F, 0x3D0F8C, 0x0F6B8C)
    }

    // Tributes to well-loved editor colour schemes, darkened to sit behind white lyrics
    private val devThemes = category(PaletteCategory.DEV) {
        p("Nord", 0x2E3440, 0x5E81AC, 0x3B4252, 0x4A7C8A)
        p("Dracula", 0x282A36, 0x6B4FA8, 0x44475A, 0xA8437F)
        p("Solarized Dark", 0x002B36, 0x1F6FA8, 0x073642, 0x1F8078)
        p("Gruvbox", 0x282828, 0xB0520F, 0x3C3836, 0x8C6B14)
        p("Tokyo Night", 0x1A1B26, 0x3D59A1, 0x24283B, 0x6B4FA8)
        p("Catppuccin", 0x1E1E2E, 0x7A5CB0, 0x181825, 0x4A6BB0)
        p("Rose Pine", 0x191724, 0x31748F, 0x26233A, 0x9C4A6B)
        p("One Dark", 0x282C34, 0x3A6BA8, 0x21252B, 0x7A4A99)
        p("Monokai", 0x272822, 0xA81F52, 0x3E3D32, 0x5C7A14)
        p("Synthwave 84", 0x262335, 0xB04A99, 0x241B2F, 0x1F8C99)
        p("Night Owl", 0x011627, 0x1F4A8C, 0x0B2942, 0x5C3D99)
        p("Ayu Mirage", 0x1F2430, 0xA87A2A, 0x242936, 0x3D7A99)
        p("Everforest", 0x2D353B, 0x5C7A47, 0x343F44, 0x3D7A6B)
        p("Kanagawa", 0x1F1F28, 0x4A5C8C, 0x2A2A37, 0x7A5C8C)
    }

    private val pastel = category(PaletteCategory.PASTEL) {
        p("Cotton Candy", 0xF5B8D9, 0xB8D4F5, 0xF5D0E6, 0xC9BDF5)
        p("Peach Sorbet", 0xFFD1B8, 0xFFB8C4, 0xFFE3C4, 0xFFC9A8)
        p("Mint Cream", 0xBDF0DC, 0xD0F5E6, 0xA8E6D6, 0xC4EBF0)
        p("Lavender Haze", 0xD4C4F5, 0xE6D0F5, 0xC4C9F5, 0xF0D0EB)
        p("Baby Blue", 0xB8DCF5, 0xD0E6FA, 0xA8CCF0, 0xC4D4FA)
        p("Lemon Chiffon", 0xFAF0B8, 0xFAE0B8, 0xF5F5C4, 0xF0E6A8)
        p("Sakura", 0xFAD0DC, 0xFAE0E6, 0xF5B8CC, 0xF5D6E0)
        p("Sherbet", 0xFFC4B8, 0xFFE0B8, 0xFFB8D4, 0xD4C4FF)
        p("Sea Foam", 0xC4F0E6, 0xB8E6F0, 0xD6F5E0, 0xA8DCE0)
        p("Lilac Mist", 0xDCCDF0, 0xCDD6F5, 0xEBD6F0, 0xC4C4EB)
        p("Morning Sky", 0xFAD6C4, 0xC4DCF5, 0xF5C4D6, 0xD6E6FA)
        p("Pistachio", 0xD6EBC4, 0xE6F0D0, 0xC4E0B8, 0xE0EBC9)
    }

    private val light = category(PaletteCategory.LIGHT) {
        p("Paper", 0xF5F0E6, 0xEBE3D4, 0xFAF7F0, 0xE0D6C4)
        p("Porcelain", 0xF0F2F5, 0xE3E8F0, 0xFAFAFC, 0xD6DEE8)
        p("Linen", 0xEDE6DA, 0xE0D6C7, 0xF5F0E8, 0xD6C9B8)
        p("Silver Mist", 0xD6DAE0, 0xC4C9D1, 0xE6E9ED, 0xB8BEC7)
        p("Cloud", 0xE6EDF5, 0xD6E0EB, 0xF5F7FA, 0xC9D6E3)
        p("Ivory", 0xF7F2E1, 0xF0E8D0, 0xFAF7EB, 0xEBE0C4)
        p("Frost", 0xE0F0F5, 0xD0E6F0, 0xEBF5FA, 0xC4DCE8)
    }

    private val mono = category(PaletteCategory.MONO) {
        p("Graphite", 0x1F1F24, 0x2B2B33, 0x141417, 0x26262E)
        p("Obsidian", 0x0A0A0D, 0x141419, 0x050507, 0x0F0F14)
        p("Charcoal", 0x2A2A2A, 0x3D3D3D, 0x1A1A1A, 0x333333)
        p("Gunmetal", 0x2A3138, 0x3D4750, 0x1A1F24, 0x333D47)
        p("Smoke", 0x4A4A52, 0x33333A, 0x5C5C66, 0x242429)
        p("True Black", 0x000000, 0x0A0A0A, 0x000000, 0x050505)
        p("Carbon", 0x16181C, 0x1F2228, 0x0E0F12, 0x1A1C21)
        p("Steel", 0x3D4A5C, 0x52617A, 0x2A3340, 0x475466)
        p("Ash", 0x5C5C5C, 0x474747, 0x6B6B6B, 0x333333)
        p("Mono Blue", 0x0F2A52, 0x1A3D7A, 0x0A1A33, 0x14336B)
        p("Mono Red", 0x520F14, 0x7A1A1F, 0x330A0D, 0x6B1419)
        p("Mono Green", 0x0F4A24, 0x1A6B33, 0x0A2E17, 0x14592B)
        p("Mono Purple", 0x3A0F5C, 0x521A7A, 0x240A3D, 0x47146B)
        p("Mono Teal", 0x0F4A4A, 0x1A6B6B, 0x0A2E2E, 0x145959)
        p("Mono Amber", 0x5C3D0A, 0x7A5214, 0x3D2905, 0x6B470F)
        p("Mono Rose", 0x5C1433, 0x7A1F47, 0x3D0D22, 0x6B1A3D)
    }

    /** Every built-in preset, in display order. "album" is always first. */
    val presets: List<PalettePreset> =
        essentials + trosic + night + sunset + ocean + forest + neon + aurora + jewel +
            earth + sky + genres + devThemes + pastel + light + mono

    private val byId: Map<String, PalettePreset> = presets.associateBy { it.id }

    /** Built-in categories that actually contain presets, in display order. */
    val categories: List<PaletteCategory> =
        PaletteCategory.entries.filter { cat -> presets.any { it.category == cat } }

    fun find(id: String): PalettePreset? = byId[id]

    fun inCategory(category: PaletteCategory): List<PalettePreset> =
        presets.filter { it.category == category }

    fun isCustomId(id: String): Boolean = id.startsWith(CUSTOM_ID_PREFIX)

    /** Resolves a built-in or user-made preset. "album" resolves to its placeholder entry. */
    fun resolve(id: String, customPalettes: List<PalettePreset>): PalettePreset? =
        if (isCustomId(id)) customPalettes.firstOrNull { it.id == id } else byId[id]
}
