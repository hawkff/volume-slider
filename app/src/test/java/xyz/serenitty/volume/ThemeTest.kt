package xyz.serenitty.volume

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    private val wallpaper = darkColorScheme(
        primary = Color(0xFF9BE9CD),
        onPrimary = Color(0xFF14382D),
        secondary = Color(0xFFBCC9FF),
        secondaryContainer = Color(0xFF24213A),
        onSecondaryContainer = Color.White,
        tertiary = Color(0xFFFFD07C),
    )

    @Test
    fun materialYouKeepsTheWholeWallpaperSchemeAndFallsBackToSystemBrightness() {
        assertSame(wallpaper, volumeColorScheme(Palette.MATERIAL_YOU, dark = true, wallpaper = wallpaper))
        assertEquals(darkColorScheme().surface, volumeColorScheme(Palette.MATERIAL_YOU, true, null).surface)
        assertEquals(lightColorScheme().surface, volumeColorScheme(Palette.MATERIAL_YOU, false, null).surface)
    }

    @Test
    fun amoledPageStaysBlackWhileCardsLiftToNearBlack() {
        for (accents in listOf(null, wallpaper)) {
            val colors = volumeColorScheme(Palette.AMOLED, dark = false, wallpaper = accents)
            listOf(colors.background, colors.surface, colors.surfaceDim, colors.surfaceTint, colors.surfaceContainerLowest)
                .forEach { assertEquals(Color.Black, it) }
            // Cards and controls separate from the page by tone alone and still read as black.
            assertTrue(colors.surfaceContainer.luminance() > 0f)
            assertTrue(colors.surfaceContainerHighest.luminance() < 0.05f)
            assertContrast(colors.onSurface, colors.surface, 4.5f)
            assertContrast(colors.onSurfaceVariant, colors.surfaceContainerHighest, 4.5f)
            assertControlContrast(colors)
        }
    }

    @Test
    fun namedPalettesKeepDistinctSurfacesWithOrWithoutWallpaperAccents() {
        val backgrounds = mapOf(
            Palette.DRACULA to Color(0xFF282A36),
            Palette.NORD to Color(0xFF2E3440),
            Palette.AYU to Color(0xFF0B0E14),
        )
        for ((palette, background) in backgrounds) {
            val static = volumeColorScheme(palette, dark = true, wallpaper = null)
            val dynamic = volumeColorScheme(palette, dark = false, wallpaper = wallpaper)

            assertEquals(background, static.background)
            assertEquals(static.surfaceColors(), dynamic.surfaceColors())
            assertEquals(wallpaper.primary, dynamic.primary)
            assertEquals(wallpaper.onPrimary, dynamic.onPrimary)
            assertEquals(wallpaper.secondary, dynamic.secondary)
            assertEquals(wallpaper.tertiary, dynamic.tertiary)
            assertContrast(dynamic.onSurfaceVariant, dynamic.surfaceVariant, 4.5f)
            assertControlContrast(static)
            assertControlContrast(dynamic)
        }
    }

    private fun ColorScheme.surfaceColors() = listOf(
        background, surface, surfaceVariant, surfaceTint, surfaceBright, surfaceDim,
        surfaceContainerLowest, surfaceContainerLow, surfaceContainer,
        surfaceContainerHigh, surfaceContainerHighest,
    )

    private fun assertControlContrast(colors: ColorScheme) {
        assertContrast(colors.primary, colors.surfaceContainerHighest, 3f)
        assertContrast(colors.secondaryContainer, colors.surfaceContainerHighest, 3f)
        assertContrast(colors.onPrimary, colors.primary, 4.5f)
        assertContrast(colors.onSecondaryContainer, colors.secondaryContainer, 4.5f)
    }

    private fun assertContrast(first: Color, second: Color, minimum: Float) {
        val shades = listOf(first.luminance(), second.luminance()).sorted()
        val ratio = (shades[1] + 0.05f) / (shades[0] + 0.05f)
        assertTrue("Expected $first and $second to reach $minimum:1; got $ratio:1", ratio >= minimum)
    }
}
