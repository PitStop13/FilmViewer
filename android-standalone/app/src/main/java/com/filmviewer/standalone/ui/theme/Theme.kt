package com.filmviewer.standalone.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme

data class FilmThemePalette(
    val id: String,
    val name: String,
    val tag: String,
    val description: String,
    val isLight: Boolean,
    val bgBase: Color,
    val bgSurface: Color,
    val bgRaised: Color,
    val bgHover: Color,
    val bgInput: Color,
    val border: Color,
    val borderBright: Color,
    val accent: Color,
    val accentHover: Color,
    val accentMuted: Color,
    val text: Color,
    val text2: Color,
    val textMuted: Color,
    val danger: Color,
    val green: Color,
    val yellow: Color
)

val ALL_THEMES: List<FilmThemePalette> = listOf(
    FilmThemePalette(
        id = "default",
        name = "Blu Notte",
        tag = "Classico",
        description = "L'iconica palette dark navy con accenti blu cobalto e bagliori al neon.",
        isLight = false,
        bgBase = Color(0xFF070A12),
        bgSurface = Color(0xFF10151F),
        bgRaised = Color(0xFF171E2C),
        bgHover = Color(0xFF212B3D),
        bgInput = Color(0xFF0C1018),
        border = Color(0x14FFFFFF),
        borderBright = Color(0x28FFFFFF),
        accent = Color(0xFF3D6BF5),
        accentHover = Color(0xFF5A81F7),
        accentMuted = Color(0x383D6BF5),
        text = Color(0xFFE8ECF5),
        text2 = Color(0xFFA0AEC6),
        textMuted = Color(0xFF64748B),
        danger = Color(0xFFEF4444),
        green = Color(0xFF10B981),
        yellow = Color(0xFFF59E0B)
    ),
    FilmThemePalette(
        id = "rose",
        name = "Rosa Neon",
        tag = "Cyberpunk",
        description = "Atmosfera dark velvet con intensi riflessi rosa acceso e sfumature prugna.",
        isLight = false,
        bgBase = Color(0xFF0E0713),
        bgSurface = Color(0xFF170D20),
        bgRaised = Color(0xFF21132E),
        bgHover = Color(0xFF2D1B3D),
        bgInput = Color(0xFF120A19),
        border = Color(0x18F43F85),
        borderBright = Color(0x38F43F85),
        accent = Color(0xFFF43F85),
        accentHover = Color(0xFFFB6AA2),
        accentMuted = Color(0x38F43F85),
        text = Color(0xFFF8ECF5),
        text2 = Color(0xFFCBB1CF),
        textMuted = Color(0xFF83688A),
        danger = Color(0xFFFB7185),
        green = Color(0xFF34D399),
        yellow = Color(0xFFFBBF24)
    ),
    FilmThemePalette(
        id = "emerald",
        name = "Verde Smeraldo",
        tag = "Matrix",
        description = "Fondo ossidiana e riflessi verde smeraldo / menta ad alta visibilità.",
        isLight = false,
        bgBase = Color(0xFF05120B),
        bgSurface = Color(0xFF0A1E14),
        bgRaised = Color(0xFF102A1D),
        bgHover = Color(0xFF173A28),
        bgInput = Color(0xFF07170F),
        border = Color(0x1810B981),
        borderBright = Color(0x3610B981),
        accent = Color(0xFF10B981),
        accentHover = Color(0xFF34D399),
        accentMuted = Color(0x3610B981),
        text = Color(0xFFECFDF5),
        text2 = Color(0xFFA7F3D0),
        textMuted = Color(0xFF5D947C),
        danger = Color(0xFFF87171),
        green = Color(0xFF34D399),
        yellow = Color(0xFFFBBF24)
    ),
    FilmThemePalette(
        id = "amber",
        name = "Arancione Fuoco",
        tag = "Solare",
        description = "Tonalità calde carbone con contrasti solari ambra e arancione tramonto.",
        isLight = false,
        bgBase = Color(0xFF120904),
        bgSurface = Color(0xFF1C1108),
        bgRaised = Color(0xFF28190D),
        bgHover = Color(0xFF362212),
        bgInput = Color(0xFF160D06),
        border = Color(0x1CF97316),
        borderBright = Color(0x3BF97316),
        accent = Color(0xFFF97316),
        accentHover = Color(0xFFFB923C),
        accentMuted = Color(0x38F97316),
        text = Color(0xFFFFF7ED),
        text2 = Color(0xFFFED7AA),
        textMuted = Color(0xFFA1785B),
        danger = Color(0xFFEF4444),
        green = Color(0xFF22C55E),
        yellow = Color(0xFFFACC15)
    ),
    FilmThemePalette(
        id = "light",
        name = "Bianco Perla",
        tag = "Luminoso",
        description = "Stile chiaro, pulito e moderno con superfici bianco porcellana e blu zaffiro.",
        isLight = true,
        bgBase = Color(0xFFEDF1F7),
        bgSurface = Color(0xFFFFFFFF),
        bgRaised = Color(0xFFF8FAFC),
        bgHover = Color(0xFFE2E8F0),
        bgInput = Color(0xFFFFFFFF),
        border = Color(0x180F172A),
        borderBright = Color(0x300F172A),
        accent = Color(0xFF2563EB),
        accentHover = Color(0xFF1D4ED8),
        accentMuted = Color(0x282563EB),
        text = Color(0xFF0F172A),
        text2 = Color(0xFF475569),
        textMuted = Color(0xFF64748B),
        danger = Color(0xFFDC2626),
        green = Color(0xFF059669),
        yellow = Color(0xFFD97706)
    ),
    FilmThemePalette(
        id = "purple",
        name = "Viola Galassia",
        tag = "Cosmico",
        description = "Nero galattico con riflessi ultravioletti e ametista misteriosi ed eleganti.",
        isLight = false,
        bgBase = Color(0xFF0B0716),
        bgSurface = Color(0xFF130D26),
        bgRaised = Color(0xFF1C1438),
        bgHover = Color(0xFF271D4C),
        bgInput = Color(0xFF0F091E),
        border = Color(0x1E9333EA),
        borderBright = Color(0x3C9333EA),
        accent = Color(0xFF9333EA),
        accentHover = Color(0xFFA855F7),
        accentMuted = Color(0x3C9333EA),
        text = Color(0xFFF5F3FF),
        text2 = Color(0xFFDDD6FE),
        textMuted = Color(0xFF7D6B9E),
        danger = Color(0xFFF43F5E),
        green = Color(0xFF10B981),
        yellow = Color(0xFFF59E0B)
    ),
    FilmThemePalette(
        id = "cyan",
        name = "Ciano Abissale",
        tag = "Vaporwave",
        description = "Nero abisso profondo con accenti ciano elettrico e bagliori oceanici.",
        isLight = false,
        bgBase = Color(0xFF040E14),
        bgSurface = Color(0xFF091822),
        bgRaised = Color(0xFF0F2433),
        bgHover = Color(0xFF163246),
        bgInput = Color(0xFF06131B),
        border = Color(0x1C06B6D4),
        borderBright = Color(0x3C06B6D4),
        accent = Color(0xFF06B6D4),
        accentHover = Color(0xFF22D3EE),
        accentMuted = Color(0x3806B6D4),
        text = Color(0xFFECFEFF),
        text2 = Color(0xFFA5F3FC),
        textMuted = Color(0xFF5A8D9E),
        danger = Color(0xFFFB7185),
        green = Color(0xFF34D399),
        yellow = Color(0xFFFBBF24)
    ),
    FilmThemePalette(
        id = "oled",
        name = "Nero OLED",
        tag = "AMOLED",
        description = "Nero assoluto 100% per il massimo risparmio energetico e contrasto crimson.",
        isLight = false,
        bgBase = Color(0xFF000000),
        bgSurface = Color(0xFF09090B),
        bgRaised = Color(0xFF141418),
        bgHover = Color(0xFF1E1E24),
        bgInput = Color(0xFF050507),
        border = Color(0x18FFFFFF),
        borderBright = Color(0x34FFFFFF),
        accent = Color(0xFFE11D48),
        accentHover = Color(0xFFF43F5E),
        accentMuted = Color(0x38E11D48),
        text = Color(0xFFFAFAFA),
        text2 = Color(0xFFA1A1AA),
        textMuted = Color(0xFF71717A),
        danger = Color(0xFFEF4444),
        green = Color(0xFF10B981),
        yellow = Color(0xFFF59E0B)
    ),
    FilmThemePalette(
        id = "crimson",
        name = "Rosso Rubino",
        tag = "Passione",
        description = "Tonalità dark crimson sofisticata con accenti rosso fuoco decisi.",
        isLight = false,
        bgBase = Color(0xFF110608),
        bgSurface = Color(0xFF1D0B0F),
        bgRaised = Color(0xFF2A1016),
        bgHover = Color(0xFF39171F),
        bgInput = Color(0xFF16080B),
        border = Color(0x1EDC2626),
        borderBright = Color(0x3CDC2626),
        accent = Color(0xFFDC2626),
        accentHover = Color(0xFFEF4444),
        accentMuted = Color(0x38DC2626),
        text = Color(0xFFFEF2F2),
        text2 = Color(0xFFFECACA),
        textMuted = Color(0xFF9F6767),
        danger = Color(0xFFEF4444),
        green = Color(0xFF10B981),
        yellow = Color(0xFFF59E0B)
    )
)

fun themeById(id: String): FilmThemePalette =
    ALL_THEMES.firstOrNull { it.id == id } ?: ALL_THEMES.first()

val LocalFilmPalette = staticCompositionLocalOf { ALL_THEMES.first() }

@Composable
fun FilmViewerTheme(
    themeId: String,
    content: @Composable () -> Unit
) {
    val palette = themeById(themeId)
    val colorScheme = if (palette.isLight) {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            background = palette.bgBase,
            onBackground = palette.text,
            surface = palette.bgSurface,
            onSurface = palette.text,
            surfaceVariant = palette.bgRaised,
            onSurfaceVariant = palette.text2,
            error = palette.danger,
            outline = palette.borderBright
        )
    } else {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            background = palette.bgBase,
            onBackground = palette.text,
            surface = palette.bgSurface,
            onSurface = palette.text,
            surfaceVariant = palette.bgRaised,
            onSurfaceVariant = palette.text2,
            error = palette.danger,
            outline = palette.borderBright
        )
    }

    CompositionLocalProvider(LocalFilmPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
