package dev.rustmusic.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.rustmusic.android.R
import dev.rustmusic.android.ui.components.ApplySystemBars

/** Vert RustMusic (celui de l'application de bureau 0.5). */
val Emerald = Color(0xFF22C55E)

/** Or du Hi-Res sur fond sombre : celui du thème sombre, et des pilules dorées de l'accueil (même en clair). */
val Gold = Color(0xFFE8C46A)

/** Les couleurs d'accent proposées, comme dans RustMusic 0.5. */
val AccentPresets: List<Pair<Int, Color>> = listOf(
    R.string.theme_accent_green to Color(0xFF22C55E),
    R.string.theme_accent_teal to Color(0xFF14B8A6),
    R.string.theme_accent_cyan to Color(0xFF06B6D4),
    R.string.theme_accent_blue to Color(0xFF3B82F6),
    R.string.theme_accent_indigo to Color(0xFF6366F1),
    R.string.theme_accent_purple to Color(0xFFA855F7),
    R.string.theme_accent_pink to Color(0xFFEC4899),
    R.string.theme_accent_red to Color(0xFFEF4444),
    R.string.theme_accent_orange to Color(0xFFF97316),
    R.string.theme_accent_amber to Color(0xFFF59E0B),
)

/** Thème choisi dans les réglages. */
enum class ThemeMode(val label: String) { Dark("Sombre"), Light("Clair"), System("Système") }

// ─── Polices ───

/**
 * Les polices sont des fichiers variables : sans réglage explicite de l'axe « wght », Android
 * les affiche toutes à leur graisse par défaut (le gras ne s'appliquerait jamais).
 */
@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, weight: FontWeight) =
    Font(res, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

private val TextWeights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold)

/** Le logotype « RustMusic » reste en Inter, comme dans la 0.5. */
val BrandFamily = FontFamily(TextWeights.map { variable(R.font.inter, it) })

/** Police de l'interface (textes, titres, boutons) : Sora, retenue après essais le 2026-12-03. */
val TextFamily = FontFamily(TextWeights.map { variable(R.font.sora, it) })

/** Titres de section et d'écran : même police que les textes. */
val DisplayFamily = TextFamily

val MonoFamily = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { variable(R.font.jetbrains_mono, it) }
)

@Immutable
data class Palette(
    /** Remplissage d'accent (boutons principaux). */
    val accent: Color,
    /** Texte et icônes d'accent. */
    val accentText: Color,
    /** Fond doux d'accent (puces actives, onglet actif). */
    val accentSoft: Color,
    val accentBorder: Color,
    /** Texte posé sur [accent]. */
    val onAccent: Color,
    val background: Color,
    /** Cartes, champs. */
    val surface: Color,
    /** Niveau 2 : contrôles segmentés, boutons ronds. */
    val surfaceHigh: Color,
    val label: Color,
    /** Texte secondaire fort (puces, artistes). */
    val soft: Color,
    /** Méta-données (sous-titres, durées). */
    val secondary: Color,
    val tertiary: Color,
    /** Titres de section en capitales. */
    val heading: Color,
    /** Traits fins entre les lignes. */
    val separator: Color,
    val border: Color,
    val borderStrong: Color,
    val bar: Color,
    val gold: Color,
    val goldBg: Color,
    val goldBorder: Color,
    val lossless: Color,
    val losslessBg: Color,
    val danger: Color,
    val isDark: Boolean,
)

private fun onAccentFor(accent: Color) = if (accent.luminance() > 0.33f) Color(0xFF04140A) else Color.White

private fun darkPalette(accent: Color): Palette {
    val bg = NightInk
    return Palette(
        accent = accent,
        accentText = lerp(accent, Color.White, 0.3f),
        accentSoft = lerp(bg, accent, 0.18f),
        accentBorder = lerp(bg, accent, 0.34f),
        onAccent = onAccentFor(accent),
        background = bg,
        surface = Color(0xFF131715),
        surfaceHigh = Color(0xFF1B211E),
        label = SoftWhite,
        soft = Color(0xFFCFD6D2),
        secondary = Color(0xFF8B948F),
        tertiary = Color(0xFF6B746F),
        heading = Color(0xFF9AA39E),
        separator = Color(0xFF1A1F1C),
        border = Color(0xFF1F2522),
        borderStrong = Color(0xFF2A312D),
        bar = bg,
        gold = Gold,
        goldBg = Color(0xFF231D0E),
        goldBorder = Color(0xFF4A3D1C),
        lossless = Color(0xFF6EE7A0),
        losslessBg = Color(0xFF0F2016),
        danger = Color(0xFFF87171),
        isDark = true,
    )
}

private fun lightPalette(base: Color): Palette {
    val bg = Color(0xFFF6F4EF)
    val accent = lerp(base, Color.Black, 0.12f)
    return Palette(
        accent = accent,
        accentText = lerp(base, Color.Black, 0.45f),
        accentSoft = lerp(Color.White, base, 0.14f),
        accentBorder = lerp(Color.White, base, 0.32f),
        onAccent = onAccentFor(accent),
        background = bg,
        surface = Color(0xFFFFFFFF),
        surfaceHigh = Color(0xFFEFECE5),
        label = Color(0xFF1A1C1A),
        soft = Color(0xFF3D4440),
        secondary = Color(0xFF5F6762),
        tertiary = Color(0xFF8A918C),
        heading = Color(0xFF6B736E),
        separator = Color(0xFFE9E5DC),
        border = Color(0xFFE2DDD3),
        borderStrong = Color(0xFFD3CDC1),
        bar = bg,
        gold = Color(0xFF8A6412),
        goldBg = Color(0xFFF6ECD2),
        goldBorder = Color(0xFFE3CF9B),
        lossless = Color(0xFF166534),
        losslessBg = Color(0xFFDCFCE7),
        danger = Color(0xFFDC2626),
        isDark = false,
    )
}

val LocalPalette = staticCompositionLocalOf { darkPalette(Emerald) }

object Rm {
    val colors: Palette @Composable get() = LocalPalette.current
}

private val AppTypography = Typography(
    displaySmall = TextStyle(fontFamily = DisplayFamily, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontFamily = DisplayFamily, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em),
    headlineSmall = TextStyle(fontFamily = DisplayFamily, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.01).em),
    titleLarge = TextStyle(fontFamily = DisplayFamily, fontSize = 21.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.01).em),
    titleMedium = TextStyle(fontFamily = TextFamily, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontFamily = TextFamily, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = TextFamily, fontSize = 15.sp, fontWeight = FontWeight.Medium),
    bodyMedium = TextStyle(fontFamily = TextFamily, fontSize = 14.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontFamily = TextFamily, fontSize = 12.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontFamily = TextFamily, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold),
    labelMedium = TextStyle(fontFamily = TextFamily, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontFamily = TextFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.1.em),
)

/** Infos techniques (formats, durées) : chasse fixe. */
val MonoStyle = TextStyle(fontFamily = MonoFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp)

fun parseColor(hex: String?): Color? = runCatching {
    val clean = hex?.trim()?.removePrefix("#") ?: return null
    if (clean.length != 6) return null
    Color(0xFF000000 or clean.toLong(16))
}.getOrNull()

fun Color.toHex(): String = "#%06X".format(0xFFFFFF and (
    ((red * 255).toInt() shl 16) or ((green * 255).toInt() shl 8) or (blue * 255).toInt()
))

@Composable
fun RustMusicTheme(accent: Color = Emerald, mode: ThemeMode = ThemeMode.Dark, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> isSystemInDarkTheme()
    }
    val palette = remember(accent, dark) { if (dark) darkPalette(accent) else lightPalette(accent) }
    val scheme = if (dark) {
        darkColorScheme(
            primary = palette.accent, onPrimary = palette.onAccent, background = palette.background, onBackground = palette.label,
            surface = palette.background, onSurface = palette.label, surfaceVariant = palette.surface,
            onSurfaceVariant = palette.secondary, surfaceContainer = palette.surface, surfaceContainerHigh = palette.surfaceHigh,
            surfaceContainerLow = palette.surface, surfaceContainerHighest = palette.surfaceHigh,
            outline = palette.borderStrong, outlineVariant = palette.border,
            secondaryContainer = palette.accentSoft, onSecondaryContainer = palette.accentText, error = palette.danger,
        )
    } else {
        lightColorScheme(
            primary = palette.accent, onPrimary = palette.onAccent, background = palette.background, onBackground = palette.label,
            surface = palette.background, onSurface = palette.label, surfaceVariant = palette.surface,
            onSurfaceVariant = palette.secondary, surfaceContainer = palette.surface, surfaceContainerHigh = palette.surfaceHigh,
            surfaceContainerLow = palette.surface, surfaceContainerHighest = palette.surfaceHigh,
            outline = palette.borderStrong, outlineVariant = palette.border,
            secondaryContainer = palette.accentSoft, onSecondaryContainer = palette.accentText, error = palette.danger,
        )
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography) {
            ApplySystemBars(darkTheme = dark)
            // Couleur par défaut des textes et icônes hors Surface (sinon noir, même en sombre)
            CompositionLocalProvider(
                LocalContentColor provides palette.label,
                LocalTextStyle provides AppTypography.bodyMedium,
                content = content,
            )
        }
    }
}
