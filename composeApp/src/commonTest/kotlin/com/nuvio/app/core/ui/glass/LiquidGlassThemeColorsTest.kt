package com.nuvio.app.core.ui.glass

import androidx.compose.ui.graphics.Color
import com.nuvio.app.core.ui.ThemeColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class LiquidGlassThemeColorsTest {
    @Test
    fun defaultWhiteThemeKeepsTheNeutralGlassRecipe() {
        val palette = ThemeColors.White
        val opacity = LiquidGlassEffectDefaults.floatingBar.tintOpacity
        assertEquals(palette.backgroundElevated.copy(alpha = opacity),
            navigationGlassTint(palette.backgroundElevated, palette.secondary, opacity))
        assertEquals(Color.White, navigationGlassRim(palette.secondary))
    }

    @Test
    fun themeSwitchTintsEvenThemesWithTheSameNeutralSurface() {
        val red = ThemeColors.Crimson
        val blue = ThemeColors.Ocean
        val surface = red.backgroundElevated
        val opacity = LiquidGlassEffectDefaults.floatingBar.tintOpacity
        val redGlass = navigationGlassTint(surface, red.secondary, opacity)
        val blueGlass = navigationGlassTint(surface, blue.secondary, opacity)
        assertNotEquals(redGlass, blueGlass)
        assertTrue(redGlass.red > redGlass.blue)
        assertTrue(blueGlass.blue > blueGlass.red)
        assertNotEquals(navigationGlassRim(red.secondary), navigationGlassRim(blue.secondary))
        assertEquals(opacity, redGlass.alpha, 0.002f)
        assertEquals(opacity, blueGlass.alpha, 0.002f)
    }

    @Test
    fun customTintOpacityAndTransparentSelectionLensArePreserved() {
        val surface = Color(0xFF1A1A1A)
        val accent = Color(0xFF00CC80)
        val custom = navigationGlassTint(surface, accent, 0.75f)
        assertEquals(0.75f, custom.alpha, 0.002f)
        assertEquals(0f, navigationGlassTint(surface, accent,
            LiquidGlassEffectDefaults.selectionLens.tintOpacity).alpha)
        assertTrue(custom.green > custom.red)
    }
}
