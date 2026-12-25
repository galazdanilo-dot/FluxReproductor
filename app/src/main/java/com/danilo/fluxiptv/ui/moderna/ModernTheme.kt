package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.danilo.fluxiptv.R
import com.danilo.fluxiptv.ui.FluxColors
import com.danilo.fluxiptv.ui.Perf

/** Fondos de la vista moderna: casi negro azulado (ajustes, TV en directo), pizarra (catálogo), negro (celular). */
enum class Backdrop(val top: Color, val bottom: Color, val liteSurface: Color) {
    BLUE(Color(0xFF070C16), Color(0xFF05080F), Color(0xFF111B29)),
    SLATE(Color(0xFF2B3A3F), Color(0xFF121A1D), Color(0xFF26302F)),
    BLACK(Color(0xFF000000), Color(0xFF000000), Color(0xFF1C1C1E)),
}

/** En modo liviano el degradé pasa a un color sólido (los equipos lentos sufren con degradés grandes). */
fun Backdrop.brush(lite: Boolean): Brush =
    if (lite) SolidColor(top) else Brush.verticalGradient(listOf(top, bottom))

/** Panel neón (25/12/2026): celeste para lo elegido y el foco, sobre paneles casi negros con borde fino */
object Neon {
    val Cyan = Color(0xFF22D3FF)
    val OnCyan = Color(0xFF05080F)
    val Panel = Color(0xFF0D1522)
    val Line = Color(0xFF1C3346)
    val Soft = Color(0xFF103142)       // celeste al 20 % sobre el panel, sólido (los equipos lentos sufren con transparencias)
    val IconDim = Color(0xFF8FA6BA)
}

/** Colores de la vista moderna: casi todo blanco y grises; el celeste neón para el foco y los detalles. */
object ModernColors {
    val Text = Color(0xFFFFFFFF)
    val TextDim = Color(0x99FFFFFF)
    val Surface = Color(0x1A7FBCE6)          // vidrio sobre el fondo
    val SurfaceFocused = Neon.Cyan         // fila / pestaña con foco
    val OnFocused = Color(0xFF0B0B0C)
    val Accent = Neon.Cyan
    val Live = Color(0xFFFF3B30)

    /** Superficie translúcida, o sólida equivalente en modo liviano (sin transparencias). */
    fun surface(lite: Boolean, backdrop: Backdrop): Color = if (lite) backdrop.liteSurface else Surface
}

object ModernFonts {
    // Inter 4.1 (rsms/inter, licencia OFL: licenses/Inter-OFL.txt)
    val Inter: FontFamily = FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
        Font(R.font.inter_bold, FontWeight.Bold),
    )
}

private fun modernTypography(): Typography {
    val b = Typography()
    fun TextStyle.f() = copy(fontFamily = ModernFonts.Inter)
    return Typography(
        displayLarge = b.displayLarge.f(), displayMedium = b.displayMedium.f(), displaySmall = b.displaySmall.f(),
        headlineLarge = b.headlineLarge.f(), headlineMedium = b.headlineMedium.f(), headlineSmall = b.headlineSmall.f(),
        titleLarge = b.titleLarge.f(), titleMedium = b.titleMedium.f(), titleSmall = b.titleSmall.f(),
        bodyLarge = b.bodyLarge.f(), bodyMedium = b.bodyMedium.f(), bodySmall = b.bodySmall.f(),
        labelLarge = b.labelLarge.f(), labelMedium = b.labelMedium.f(), labelSmall = b.labelSmall.f(),
    )
}

@Composable
fun ModernTheme(content: @Composable () -> Unit) {
    // las pantallas que aún son de la vista clásica toman el azul en vez del color de tema de Flux
    SideEffect {
        FluxColors.Accent = ModernColors.Accent
        FluxColors.Accent2 = ModernColors.Accent
    }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = ModernColors.Accent,
            onPrimary = Neon.OnCyan,
            secondary = ModernColors.Accent,
            background = Backdrop.BLUE.bottom,
            onBackground = ModernColors.Text,
            surface = Backdrop.BLUE.liteSurface,
            onSurface = ModernColors.Text,
            surfaceVariant = Backdrop.BLUE.liteSurface,
            onSurfaceVariant = ModernColors.TextDim,
            outline = ModernColors.TextDim,
        ),
        typography = modernTypography(),
        content = content,
    )
}

@Composable
fun ModernBackground(backdrop: Backdrop, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(backdrop.brush(Perf.lite)), content = content)
}
