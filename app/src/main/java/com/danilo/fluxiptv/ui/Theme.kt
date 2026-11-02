package com.danilo.fluxiptv.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** Paleta "transmisión deportiva": fondo noche liso, superficies sólidas, el acento lo pone el tema */
object FluxColors {
    val Bg = Color(0xFF0B0E14)
    val Surface = Color(0xFF151A23)
    val SurfaceHi = Color(0xFF1A2030)      // fila o tarjeta con foco
    val Line = Color(0xFF1C222D)           // separadores finos
    val Glass = Surface                    // (antes vidrio translúcido; ahora superficie sólida)
    val GlassHi = Color(0xFF232A36)
    val GlassBorder = Color(0x00000000)
    // colores de acento: cambian con el tema elegido (son "estado" para que la UI se redibuje)
    var Accent by mutableStateOf(Color(0xFF00D4FF))
    var Accent2 by mutableStateOf(Color(0xFF8B5CF6))
    val AccentSoft: Color get() = Accent.copy(alpha = 0.13f)
    val Live = Color(0xFFFF3B5C)
    val Text = Color(0xFFF3F6FC)
    val TextDim = Color(0xFF8A93A3)
    val TextSoft = Color(0xFFA7AFBD)
    val Focus = Color(0xFFFFFFFF)
    val Good = Color(0xFF3DDC97)
}

object FluxBrush {
    // color sólido del tema (el diseño nuevo no usa degradés)
    val accent: Brush get() = androidx.compose.ui.graphics.SolidColor(FluxColors.Accent)
    val accentH: Brush get() = androidx.compose.ui.graphics.SolidColor(FluxColors.Accent)
    val focusBorder: Brush get() = Brush.linearGradient(listOf(FluxColors.Accent, FluxColors.Accent2, FluxColors.Live))
}

/** Modo liviano para equipos modestos (Mi Box 3, TV box de 2 GB…) */
object Perf {
    var lite by mutableStateOf(false)

    fun isLowEnd(ctx: android.content.Context): Boolean {
        val am = ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        // Equipos realmente débiles: "low RAM", menos de ~1,6 GB, o antiguos (Android 8 o menos) con 2 GB
        // como la Mi Box 3. Un equipo moderno con 2 GB (Xiaomi TV Box S 3ª gen, Google TV) va en modo completo.
        val mb = mi.totalMem / (1024 * 1024)
        val cores = Runtime.getRuntime().availableProcessors()
        return am.isLowRamDevice || mb < 1_600 ||
            (android.os.Build.VERSION.SDK_INT < 29 && mb < 2_600) || cores < 4
    }

    fun apply(ctx: android.content.Context, mode: String) {
        lite = when (mode) { "lite" -> true; "full" -> false; else -> isLowEnd(ctx) }
    }
}

/** Temas de color disponibles */
object Themes {
    data class Theme(val id: String, val name: String, val a: Color, val b: Color)

    val all = listOf(
        Theme("dorado", "Dorado", Color(0xFFF2BE50), Color(0xFFD9A441)),
        Theme("neon", "Neón", Color(0xFF00D4FF), Color(0xFF8B5CF6)),
        Theme("rojo", "Rojo", Color(0xFFFF4D5A), Color(0xFFFF8A3D)),
        Theme("esmeralda", "Esmeralda", Color(0xFF00E68A), Color(0xFF00B3FF)),
        Theme("oro", "Oro", Color(0xFFFFC233), Color(0xFFFF5E62)),
        Theme("rosa", "Rosa", Color(0xFFFF4FD8), Color(0xFF7B61FF)),
        Theme("hielo", "Hielo", Color(0xFFBDEBFF), Color(0xFF5AA9FF)),
    )

    fun apply(id: String) {
        val t = all.firstOrNull { it.id == id } ?: all.first()
        FluxColors.Accent = t.a
        FluxColors.Accent2 = t.b
    }
}

/** Tipografía: Barlow para textos y Barlow Condensed (estilo zócalo de TV) para títulos, números y canales */
object FluxFonts {
    val Body = androidx.compose.ui.text.font.FontFamily(
        androidx.compose.ui.text.font.Font(com.danilo.fluxiptv.R.font.barlow_regular, androidx.compose.ui.text.font.FontWeight.Normal),
        androidx.compose.ui.text.font.Font(com.danilo.fluxiptv.R.font.barlow_medium, androidx.compose.ui.text.font.FontWeight.Medium),
        androidx.compose.ui.text.font.Font(com.danilo.fluxiptv.R.font.barlow_semibold, androidx.compose.ui.text.font.FontWeight.SemiBold),
        androidx.compose.ui.text.font.Font(com.danilo.fluxiptv.R.font.barlow_semibold, androidx.compose.ui.text.font.FontWeight.Bold),
    )
    val Display = androidx.compose.ui.text.font.FontFamily(
        androidx.compose.ui.text.font.Font(com.danilo.fluxiptv.R.font.barlow_condensed_medium, androidx.compose.ui.text.font.FontWeight.Medium),
        androidx.compose.ui.text.font.Font(com.danilo.fluxiptv.R.font.barlow_condensed_semibold, androidx.compose.ui.text.font.FontWeight.SemiBold),
        androidx.compose.ui.text.font.Font(com.danilo.fluxiptv.R.font.barlow_condensed_bold, androidx.compose.ui.text.font.FontWeight.Bold),
        androidx.compose.ui.text.font.Font(com.danilo.fluxiptv.R.font.barlow_condensed_bold, androidx.compose.ui.text.font.FontWeight.ExtraBold),
        androidx.compose.ui.text.font.Font(com.danilo.fluxiptv.R.font.barlow_condensed_bold, androidx.compose.ui.text.font.FontWeight.Black),
    )

    /** Todos los estilos de Material con Barlow (lo que no diga otra cosa usa esta letra) */
    fun typography(): Typography {
        val b = Typography()
        fun androidx.compose.ui.text.TextStyle.f() = copy(fontFamily = Body)
        return Typography(
            displayLarge = b.displayLarge.f(), displayMedium = b.displayMedium.f(), displaySmall = b.displaySmall.f(),
            headlineLarge = b.headlineLarge.f(), headlineMedium = b.headlineMedium.f(), headlineSmall = b.headlineSmall.f(),
            titleLarge = b.titleLarge.f(), titleMedium = b.titleMedium.f(), titleSmall = b.titleSmall.f(),
            bodyLarge = b.bodyLarge.f(), bodyMedium = b.bodyMedium.f(), bodySmall = b.bodySmall.f(),
            labelLarge = b.labelLarge.f(), labelMedium = b.labelMedium.f(), labelSmall = b.labelSmall.f(),
        )
    }
}

@Composable
fun FluxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = FluxColors.Accent,
            onPrimary = Color.Black,
            secondary = FluxColors.Accent2,
            background = FluxColors.Bg,
            onBackground = FluxColors.Text,
            surface = FluxColors.Surface,
            onSurface = FluxColors.Text,
            surfaceVariant = FluxColors.SurfaceHi,
            onSurfaceVariant = FluxColors.TextDim,
            outline = FluxColors.TextDim,
        ),
        typography = FluxFonts.typography(),
        content = content,
    )
}
