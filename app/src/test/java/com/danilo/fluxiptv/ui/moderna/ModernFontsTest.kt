package com.danilo.fluxiptv.ui.moderna

import androidx.compose.ui.text.font.FontFamily
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ModernFontsTest {
    // la vista moderna usa Inter, no la letra del sistema
    @Test fun usesInter() = assertNotEquals(FontFamily.SansSerif, ModernFonts.Inter)
}
