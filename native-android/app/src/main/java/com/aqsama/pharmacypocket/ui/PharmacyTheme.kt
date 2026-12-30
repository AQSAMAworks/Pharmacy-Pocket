package com.aqsama.pharmacypocket.ui

import androidx.compose.material3.Typography
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import com.aqsama.pharmacypocket.data.ColorTheme
import com.aqsama.pharmacypocket.data.ThemePreference

private val LightPharmacyColors = lightColorScheme(
    primary = Color(0xFF103E3B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEFE1),
    onPrimaryContainer = Color(0xFF175D3F),
    secondary = Color(0xFF315B49),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5F0EA),
    onSecondaryContainer = Color(0xFF244A3C),
    tertiary = Color(0xFF103E3B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDCEFE1),
    onTertiaryContainer = Color(0xFF175D3F),
    background = Color(0xFFF4F7F6),
    onBackground = Color(0xFF173C30),
    surface = Color.White,
    onSurface = Color(0xFF173C30),
    surfaceVariant = Color(0xFFE7EFEA),
    onSurfaceVariant = Color(0xFF52675D),
    outline = Color(0xFF7F9389),
    outlineVariant = Color(0xFFE0E8E4),
    error = Color(0xFF9B3F2C),
    onError = Color.White,
    errorContainer = Color(0xFFF9E2DB),
    onErrorContainer = Color(0xFF6E2415),
    // Every container role is named: an unset one falls back to Material's lavender.
    surfaceTint = Color(0xFF103E3B),
    surfaceBright = Color.White,
    surfaceDim = Color(0xFFDDE5E1),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F7F6),
    surfaceContainer = Color(0xFFECF2EF),
    surfaceContainerHigh = Color(0xFFE5EDE9),
    surfaceContainerHighest = Color(0xFFDDE7E2),
    inverseSurface = Color(0xFF1C3A31),
    inverseOnSurface = Color(0xFFECF4F0),
    inversePrimary = Color(0xFF9FE0C2),
)

private val DarkPharmacyColors = darkColorScheme(
    primary = Color(0xFF8ED7B5),
    onPrimary = Color(0xFF003829),
    primaryContainer = Color(0xFF1D4C3A),
    onPrimaryContainer = Color(0xFFC8F2DD),
    secondary = Color(0xFFB5CCBF),
    onSecondary = Color(0xFF20352C),
    secondaryContainer = Color(0xFF2A4036),
    onSecondaryContainer = Color(0xFFD7E9DF),
    tertiary = Color(0xFF244B3B),
    onTertiary = Color(0xFFE6F4EC),
    tertiaryContainer = Color(0xFF213B31),
    onTertiaryContainer = Color(0xFFC9EAD9),
    background = Color(0xFF0E1512),
    onBackground = Color(0xFFE1EAE5),
    surface = Color(0xFF18211D),
    onSurface = Color(0xFFE1EAE5),
    surfaceVariant = Color(0xFF22302A),
    onSurfaceVariant = Color(0xFFB7C8BF),
    outline = Color(0xFF677A71),
    outlineVariant = Color(0xFF33443D),
    error = Color(0xFFFFB4A5),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF5A2418),
    onErrorContainer = Color(0xFFFFDAD2),
    surfaceTint = Color(0xFF8ED7B5),
    surfaceBright = Color(0xFF2F3C35),
    surfaceDim = Color(0xFF0E1512),
    surfaceContainerLowest = Color(0xFF0A100E),
    surfaceContainerLow = Color(0xFF111916),
    surfaceContainer = Color(0xFF1B2521),
    surfaceContainerHigh = Color(0xFF24302A),
    surfaceContainerHighest = Color(0xFF2E3B35),
    inverseSurface = Color(0xFFE1EAE5),
    inverseOnSurface = Color(0xFF1C2A24),
    inversePrimary = Color(0xFF175D3F),
)

/** Where a theme's colours sit on the colour wheel. Lightness is never touched, so every theme reads as well as the green one. */
private class Hues(val accent: Float, val accentStrength: Float, val ground: Float, val groundStrength: Float)

private fun hues(theme: ColorTheme): Hues? = when (theme) {
    ColorTheme.GREEN, ColorTheme.WALLPAPER -> null
    ColorTheme.BLUE -> Hues(252f, 1.45f, 252f, 1f)
    ColorTheme.PURPLE -> Hues(302f, 1.5f, 302f, 0.9f)
    ColorTheme.ROSE -> Hues(358f, 1.35f, 358f, 0.8f)
    // Warm paper, green ink. Its accents stay away from amber, which means "soon".
    ColorTheme.SAND -> Hues(165f, 0.9f, 85f, 2.6f)
    ColorTheme.GRAPHITE -> Hues(250f, 0f, 250f, 0.35f)
}

/** The same colour turned to another hue. What a screen can't show loses strength, never lightness. */
private fun Color.turned(hue: Float, strength: Float): Color {
    val lab = convert(ColorSpaces.Oklab)
    val angle = Math.toRadians(hue.toDouble())
    var chroma = hypot(lab.green, lab.blue) * strength
    repeat(24) {
        val made = Color(lab.red, (cos(angle) * chroma).toFloat(), (sin(angle) * chroma).toFloat(), 1f, ColorSpaces.Oklab)
        val back = made.convert(ColorSpaces.ExtendedSrgb)
        if (listOf(back.red, back.green, back.blue).all { it in -0.002f..1.002f }) return made.convert(ColorSpaces.Srgb)
        chroma *= 0.9f
    }
    return Color(lab.red, 0f, 0f, 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
}

private fun ColorScheme.turned(hues: Hues): ColorScheme {
    fun a(color: Color) = color.turned(hues.accent, hues.accentStrength)
    fun g(color: Color) = color.turned(hues.ground, hues.groundStrength)
    return copy(primary = a(primary), onPrimary = a(onPrimary), primaryContainer = a(primaryContainer), onPrimaryContainer = a(onPrimaryContainer), inversePrimary = a(inversePrimary), surfaceTint = a(surfaceTint),
        secondary = a(secondary), onSecondary = a(onSecondary), secondaryContainer = a(secondaryContainer), onSecondaryContainer = a(onSecondaryContainer),
        tertiary = a(tertiary), onTertiary = a(onTertiary), tertiaryContainer = a(tertiaryContainer), onTertiaryContainer = a(onTertiaryContainer),
        background = g(background), onBackground = g(onBackground), surface = g(surface), onSurface = g(onSurface), surfaceVariant = g(surfaceVariant), onSurfaceVariant = g(onSurfaceVariant),
        outline = g(outline), outlineVariant = g(outlineVariant), inverseSurface = g(inverseSurface), inverseOnSurface = g(inverseOnSurface),
        surfaceBright = g(surfaceBright), surfaceDim = g(surfaceDim), surfaceContainerLowest = g(surfaceContainerLowest), surfaceContainerLow = g(surfaceContainerLow), surfaceContainer = g(surfaceContainer),
        surfaceContainerHigh = g(surfaceContainerHigh), surfaceContainerHighest = g(surfaceContainerHighest))
}

/** An unlit ground for OLED screens and night shifts. Cards stay just visible on it. */
private fun ColorScheme.onBlack(): ColorScheme {
    fun Color.darker(by: Float) = lerp(this, Color.Black, by)
    return copy(background = Color.Black, surfaceDim = Color.Black, surfaceContainerLowest = Color.Black, surface = surface.darker(0.12f), surfaceContainerLow = surfaceContainerLow.darker(0.4f),
        surfaceContainer = surfaceContainer.darker(0.1f), surfaceContainerHigh = surfaceContainerHigh.darker(0.08f), surfaceContainerHighest = surfaceContainerHighest.darker(0.05f))
}

/** The colour of a price on a light card. The deep tone of the panels is as good as black there, and a price has to be found first. */
private fun lightAccent(theme: ColorTheme): Color? = when (theme) {
    ColorTheme.GREEN -> Color(0xFF0B6B57)
    ColorTheme.BLUE -> Color(0xFF1B5AA0)
    ColorTheme.PURPLE -> Color(0xFF6B3FA6)
    ColorTheme.ROSE -> Color(0xFF96285F)
    ColorTheme.SAND -> Color(0xFF2C6A45)
    ColorTheme.GRAPHITE, ColorTheme.WALLPAPER -> null
}

private val schemes = java.util.concurrent.ConcurrentHashMap<Triple<ColorTheme, Boolean, Boolean>, ColorScheme>()

internal val wallpaperColorsAvailable: Boolean get() = android.os.Build.VERSION.SDK_INT >= 31

/** Every colour a theme needs. Red and amber keep their meaning in all of them. */
internal fun pharmacyColors(theme: ColorTheme, dark: Boolean, pureBlack: Boolean = false, context: Context? = null): ColorScheme {
    if (theme == ColorTheme.WALLPAPER && wallpaperColorsAvailable && context != null) {
        val base = if (dark) DarkPharmacyColors else LightPharmacyColors
        val made = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        return made.copy(error = base.error, onError = base.onError, errorContainer = base.errorContainer, onErrorContainer = base.onErrorContainer,
            // The price panel is a deep colour in both modes.
            tertiary = if (dark) made.primaryContainer else made.primary, onTertiary = if (dark) made.onPrimaryContainer else made.onPrimary,
            tertiaryContainer = made.primaryContainer, onTertiaryContainer = made.onPrimaryContainer, inversePrimary = if (dark) made.inversePrimary else made.primaryContainer).let { if (dark && pureBlack) it.onBlack() else it }
    }
    return schemes.getOrPut(Triple(theme, dark, pureBlack)) {
        val base = if (dark) DarkPharmacyColors else LightPharmacyColors
        val made = (hues(theme)?.let { base.turned(it) } ?: base).let { turned -> lightAccent(theme)?.takeIf { !dark }?.let { turned.copy(primary = it, surfaceTint = it) } ?: turned }
        if (dark && pureBlack) made.onBlack() else made
    }
}

/** The price on the deep panel of a medicine's page. */
internal val priceInk: Color
    @Composable get() = if (LocalPharmacyDarkTheme.current) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.inversePrimary

/** Amber: something to look at soon. What can't wait is the error colour, and nothing else is amber. */
internal val cautionColor: Color
    @Composable get() = if (LocalPharmacyDarkTheme.current) Color(0xFFE9BE72) else Color(0xFF8F5A0B)
internal val cautionContainer: Color
    @Composable get() = if (LocalPharmacyDarkTheme.current) Color(0xFF3B2E17) else Color(0xFFFBF0DA)

internal val LocalPharmacyDarkTheme = staticCompositionLocalOf { false }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun PharmacyPocketTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    colorTheme: ColorTheme = ColorTheme.GREEN,
    pureBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themePreference) {
        ThemePreference.SYSTEM -> systemDark
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }
    val context = LocalContext.current
    val view = LocalView.current
    val activity = LocalContext.current.findActivity()

    if (!view.isInEditMode) {
        SideEffect {
            val window = activity?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalPharmacyDarkTheme provides darkTheme) {
        val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
        MaterialTheme(
            colorScheme = remember(colorTheme, darkTheme, pureBlack, context) { pharmacyColors(colorTheme, darkTheme, pureBlack, context) },
            typography = remember(rightToLeft) { if (rightToLeft) Typography().mirrored() else Typography() },
            content = content,
        )
    }
}

/**
 * The app's own words are English on every phone. On one set to Arabic the layout mirrors, and without this
 * "23 medicines" would read "medicines 23": each text keeps its own direction and lines up with the right edge.
 */
private fun Typography.mirrored(): Typography {
    fun TextStyle.own() = copy(textDirection = TextDirection.Content, textAlign = TextAlign.Right)
    return Typography(displayLarge.own(), displayMedium.own(), displaySmall.own(), headlineLarge.own(), headlineMedium.own(), headlineSmall.own(), titleLarge.own(), titleMedium.own(), titleSmall.own(),
        bodyLarge.own(), bodyMedium.own(), bodySmall.own(), labelLarge.own(), labelMedium.own(), labelSmall.own())
}
