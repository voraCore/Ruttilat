package com.ruttilat.studio.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.InterfaceText

/** Interface text. The variable face covers every weight used by the type scale. */
val ArabicFont = FontFamily(Font(R.font.arabic))

/** Display face for screen titles, large numerals and section names. Never used for Quranic text. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val DisplayFont = FontFamily(
    Font(R.font.reem_kufi, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.reem_kufi, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.reem_kufi, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.reem_kufi, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

/** Roles that Material's scheme has no name for. Both appearances provide every value. */
@Immutable
data class RuttilatPalette(
    val dark: Boolean,
    val heroTop: Color,
    val heroBottom: Color,
    val onHero: Color,
    val onHeroMuted: Color,
    val heroOrnament: Color,
    val gold: Color,
    val goldContainer: Color,
    val dock: Color,
    val dockSelected: Color,
    val paper: Color,
    val paperInk: Color,
    val paperEdge: Color,
    val hairline: Color,
) {
    val hero: Brush get() = Brush.linearGradient(listOf(heroTop, heroBottom))
    /** Gold on the green surfaces, which stay dark in both themes. [gold] is for text and marks on the page itself. */
    val heroGold: Color get() = Color(0xFFE6C27D)
}

private val LightPalette = RuttilatPalette(
    dark = false,
    heroTop = Color(0xFF1C5B4B), heroBottom = Color(0xFF0C3730),
    onHero = Color(0xFFFBF7EC), onHeroMuted = Color(0xFFBFD6CB), heroOrnament = Color(0x26F2D9A2),
    gold = Color(0xFF8A5D1A), goldContainer = Color(0xFFF3E4C6),
    dock = Color(0xFFFFFDF7), dockSelected = Color(0xFFDDEBE2),
    paper = Color(0xFFFFFBF0), paperInk = Color(0xFF1B1A17), paperEdge = Color(0xFFE6DCC3),
    hairline = Color(0xFFE3DDCD),
)

private val DarkPalette = RuttilatPalette(
    dark = true,
    heroTop = Color(0xFF17483C), heroBottom = Color(0xFF0A231E),
    onHero = Color(0xFFF5F0E1), onHeroMuted = Color(0xFFA5C2B5), heroOrnament = Color(0x1FF2D9A2),
    gold = Color(0xFFE6C27D), goldContainer = Color(0xFF3A2E16),
    dock = Color(0xFF111A17), dockSelected = Color(0xFF1F3B31),
    paper = Color(0xFF0E1412), paperInk = Color(0xFFECE5D3), paperEdge = Color(0xFF26332D),
    hairline = Color(0xFF223029),
)

val LocalRuttilatPalette = staticCompositionLocalOf { LightPalette }

val RuttilatLightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF1C5B4B), onPrimary = Color(0xFFFFFDF7),
    primaryContainer = Color(0xFFDDEBE2), onPrimaryContainer = Color(0xFF0D332A),
    secondary = Color(0xFF8A5D1A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3E8DC), onSecondaryContainer = Color(0xFF26342B),
    tertiary = Color(0xFF39616F), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD9E8EC), onTertiaryContainer = Color(0xFF10333F),
    inverseSurface = Color(0xFF1F2D27), inverseOnSurface = Color(0xFFF3F1E7), inversePrimary = Color(0xFF93DDBB),
    surfaceBright = Color(0xFFFFFDF7), surfaceDim = Color(0xFFE4DECD),
    background = Color(0xFFF7F3E9), onBackground = Color(0xFF17231F),
    surface = Color(0xFFF7F3E9), onSurface = Color(0xFF17231F),
    surfaceVariant = Color(0xFFECE7D9), onSurfaceVariant = Color(0xFF55615A),
    surfaceTint = Color(0xFF1C5B4B),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFFFDF7),
    surfaceContainer = Color(0xFFFBF8EF), surfaceContainerHigh = Color(0xFFF1ECDF), surfaceContainerHighest = Color(0xFFE9E3D3),
    outline = Color(0xFF7A857D), outlineVariant = Color(0xFFDFD9C8),
    error = Color(0xFFB3261E), onError = Color.White, errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
)

val RuttilatDarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFF93DDBB), onPrimary = Color(0xFF06281D),
    primaryContainer = Color(0xFF1F3B31), onPrimaryContainer = Color(0xFFC6F0DB),
    secondary = Color(0xFFE6C27D), onSecondary = Color(0xFF332405),
    secondaryContainer = Color(0xFF24362E), onSecondaryContainer = Color(0xFFD5E6DB),
    tertiary = Color(0xFFA5CDDC), onTertiary = Color(0xFF0B3441),
    tertiaryContainer = Color(0xFF1D3A44), onTertiaryContainer = Color(0xFFCBE6F0),
    inverseSurface = Color(0xFFE4EBE3), inverseOnSurface = Color(0xFF17231F), inversePrimary = Color(0xFF1C5B4B),
    surfaceBright = Color(0xFF2B3D35), surfaceDim = Color(0xFF0B1210),
    background = Color(0xFF0B1210), onBackground = Color(0xFFEDF1EA),
    surface = Color(0xFF0B1210), onSurface = Color(0xFFEDF1EA),
    surfaceVariant = Color(0xFF223029), onSurfaceVariant = Color(0xFFA9B8AF),
    surfaceTint = Color(0xFF93DDBB),
    surfaceContainerLowest = Color(0xFF070C0B), surfaceContainerLow = Color(0xFF111A17),
    surfaceContainer = Color(0xFF14201C), surfaceContainerHigh = Color(0xFF1A2823), surfaceContainerHighest = Color(0xFF22332C),
    outline = Color(0xFF7F9087), outlineVariant = Color(0xFF26352E),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
)

/**
 * The display face is drawn for Arabic; its Latin words stand too close together for a title. The bundled faces have no Cyrillic at
 * all, and the system's own is better than a line in two faces.
 */
private fun faces(language: AppLanguage): Pair<FontFamily, FontFamily> = when (language) {
    AppLanguage.ARABIC -> ArabicFont to DisplayFont
    AppLanguage.RUSSIAN -> FontFamily.Default to FontFamily.Default
    else -> ArabicFont to ArabicFont
}

private fun typography(body: TextStyle, display: TextStyle) = Typography(
    displayLarge = display.copy(fontSize = 52.sp, lineHeight = 70.sp),
    displayMedium = display.copy(fontSize = 46.sp, lineHeight = 62.sp),
    displaySmall = display.copy(fontSize = 40.sp, lineHeight = 56.sp),
    headlineLarge = display.copy(fontSize = 30.sp, lineHeight = 44.sp),
    headlineMedium = display.copy(fontSize = 25.sp, lineHeight = 38.sp),
    headlineSmall = display.copy(fontSize = 21.sp, lineHeight = 32.sp),
    titleLarge = display.copy(fontSize = 19.sp, lineHeight = 30.sp),
    titleMedium = body.copy(fontSize = 16.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = body.copy(fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = body.copy(fontSize = 16.sp, lineHeight = 28.sp),
    bodyMedium = body,
    bodySmall = body.copy(fontSize = 12.sp, lineHeight = 20.sp),
    labelLarge = body.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = body.copy(fontSize = 12.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelSmall = body.copy(fontSize = 10.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium),
)

private val typographies = AppLanguage.entries.associateWith { language ->
    val (text, titles) = faces(language)
    typography(TextStyle(fontFamily = text, fontSize = 14.sp, lineHeight = 24.sp), TextStyle(fontFamily = titles, fontWeight = FontWeight.SemiBold))
}
private val RuttilatTypography: Typography get() = typographies.getValue(InterfaceText.language)

private val RuttilatShapes = Shapes(
    extraSmall = RoundedCornerShape(7.dp), small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(20.dp),
)

@Composable
fun RuttilatTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (darkTheme) RuttilatDarkColors else RuttilatLightColors
    MaterialTheme(colorScheme = scheme, typography = RuttilatTypography, shapes = RuttilatShapes) {
        CompositionLocalProvider(
            LocalLayoutDirection provides interfaceDirection,
            LocalContentColor provides scheme.onBackground,
            LocalRuttilatPalette provides if (darkTheme) DarkPalette else LightPalette,
            LocalReducedMotion provides systemReducesMotion(),
            content = content,
        )
    }
}

private val interfaceDirection: LayoutDirection get() = if (InterfaceText.language.rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr

/** The Mushaf opens from the right and its pages turn as in the printed book, whatever the language around it. */
@Composable
fun FromTheRight(content: @Composable () -> Unit) = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)

@Composable
fun InInterfaceDirection(content: @Composable () -> Unit) = CompositionLocalProvider(LocalLayoutDirection provides interfaceDirection, content = content)

/** Editing keeps one dark workspace so user colors are judged against a neutral surround. */
@Composable
fun RuttilatEditorTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = RuttilatDarkColors, typography = RuttilatTypography, shapes = RuttilatShapes) {
        CompositionLocalProvider(
            LocalContentColor provides RuttilatDarkColors.onBackground,
            LocalRuttilatPalette provides DarkPalette,
            content = content,
        )
    }
}

val palette: RuttilatPalette @Composable get() = LocalRuttilatPalette.current
val Ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface
val Muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val Accent: Color @Composable get() = MaterialTheme.colorScheme.primary
val Gold: Color @Composable get() = LocalRuttilatPalette.current.gold
val Line: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant

object Space {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
}


