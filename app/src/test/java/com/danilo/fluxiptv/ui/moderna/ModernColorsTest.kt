package com.danilo.fluxiptv.ui.moderna

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModernColorsTest {
    @Test fun liteSurfaceIsOpaque() {
        assertEquals(1f, ModernColors.surface(lite = true, backdrop = Backdrop.BLUE).alpha)
        assertEquals(1f, ModernColors.surface(lite = true, backdrop = Backdrop.SLATE).alpha)
    }
    @Test fun fullSurfaceIsTranslucent() {
        assertTrue(ModernColors.surface(lite = false, backdrop = Backdrop.BLUE).alpha < 0.2f)
    }
    @Test fun accentIsSystemBlue() { assertEquals(Color(0xFF0A84FF), ModernColors.Accent) }
}
