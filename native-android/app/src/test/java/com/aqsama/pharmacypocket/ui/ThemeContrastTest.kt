package com.aqsama.pharmacypocket.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.aqsama.pharmacypocket.data.ColorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Every theme is as readable as the first one: 4.5 to 1 for anything that is read. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class ThemeContrastTest {
    private fun contrast(a: Color, b: Color): Float { val x = a.luminance() + 0.05f; val y = b.luminance() + 0.05f; return maxOf(x, y) / minOf(x, y) }

    @Test fun everyThemeCanBeRead() {
        val seen = hashSetOf<Triple<Color, Color, Color>>()
        ColorTheme.entries.filter { it != ColorTheme.WALLPAPER }.forEach { theme ->
            listOf(false to false, true to false, true to true).forEach { (dark, black) ->
                val c = pharmacyColors(theme, dark, black)
                val pairs = mapOf(
                    "text" to (c.onBackground to c.background), "card text" to (c.onSurface to c.surface), "quiet text" to (c.onSurfaceVariant to c.surface), "quiet text on the ground" to (c.onSurfaceVariant to c.background),
                    "price" to (c.primary to c.surface), "button" to (c.onPrimary to c.primary), "chosen" to (c.onPrimaryContainer to c.primaryContainer), "tonal button" to (c.onSecondaryContainer to c.secondaryContainer),
                    "price panel" to (c.onTertiary to c.tertiary), "big price" to ((if (dark) c.onPrimaryContainer else c.inversePrimary) to c.tertiary), "error" to (c.error to c.surface), "search" to (c.onSurface to c.surfaceContainer),
                    "snackbar" to (c.inverseOnSurface to c.inverseSurface))
                pairs.forEach { (what, pair) -> contrast(pair.first, pair.second).let { assertTrue("$theme dark=$dark black=$black $what is $it", it >= 4.5f) } }
                if (!black) assertTrue("$theme looks like another one", seen.add(Triple(c.primary, c.background, c.surfaceContainer)))
                if (black) assertEquals(Color.Black, c.background)
            }
        }
    }
}
