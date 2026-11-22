package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.Perf
import com.danilo.fluxiptv.ui.isWide
import kotlinx.coroutines.launch

/** Lógica sin pantalla de Ajustes (se prueba aparte) */
object SettingsModel {
    val sections: List<Pair<String, String>> = listOf(
        "perfiles" to "Perfiles", "listas" to "Listas", "guia" to "Guía de TV", "inicio" to "Inicio",
        "vivo" to "TV en directo", "deportes" to "Deportes", "reproductor" to "Reproductor", "grabaciones" to "Grabaciones",
        "rendimiento" to "Rendimiento y almacenamiento", "info" to "Información",
    )

    fun <T> label(options: List<Pair<T, String>>, value: T): String = options.firstOrNull { it.first == value }?.second ?: ""

    fun size(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024) String.format(java.util.Locale("es", "CL"), "%.1f GB", mb / 1024) else "${mb.toLong()} MB"
    }

    fun onOff(on: Boolean) = if (on) "Activado" else "Desactivado"

    fun shift(h: Int) = when { h == 0 -> "Sin cambio"; h > 0 -> "+$h h"; else -> "$h h" }
}

private val GroupShape = RoundedCornerShape(16.dp)
private fun groupColor() = if (Perf.lite) Color(0xFF1A2130) else ModernColors.Surface

/** Grupo: título en mayúsculas chicas, filas sobre una superficie redondeada y nota gris al pie */
@Composable
fun SGroup(title: String? = null, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        if (title != null) Text(title.uppercase(), color = ModernColors.TextDim, fontFamily = ModernFonts.Inter,
            fontWeight = FontWeight.SemiBold, fontSize = 12.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 14.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().clip(GroupShape).background(groupColor()).padding(4.dp), content = content)
        if (note != null) Text(note, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 12.sp, lineHeight = 16.sp,
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp))
    }
}

/**
 * Fila de ajuste: nombre a la izquierda, valor gris a la derecha y › si abre algo.
 * Con el foco se pinta blanca con texto oscuro.
 */
@Composable
fun SRow(
    label: String, value: String? = null, sub: String? = null, chevron: Boolean = false, check: Boolean = false,
    danger: Boolean = false, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    FocusBox(onClick = onClick, onLongClick = onLongClick, shape = shape, modifier = modifier.fillMaxWidth()) { focused ->
        val fg = if (focused) ModernColors.OnFocused else if (danger) ModernColors.Live else Color.White
        val dim = if (focused) ModernColors.OnFocused.copy(alpha = 0.6f) else ModernColors.TextDim
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(if (focused) ModernColors.SurfaceFocused else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, color = fg, fontFamily = ModernFonts.Inter, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                if (sub != null) Text(sub, color = dim, fontFamily = ModernFonts.Inter, fontSize = 12.sp, lineHeight = 15.sp)
            }
            if (value != null) Text(value, color = dim, fontFamily = ModernFonts.Inter, fontSize = 15.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).widthIn(max = 280.dp))
            if (check) Text("✓", color = if (focused) ModernColors.OnFocused else ModernColors.Accent, fontSize = 18.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp))
            if (chevron) Text("›", color = dim, fontSize = 22.sp, modifier = Modifier.padding(start = 10.dp))
        }
    }
}

/** Sí/No: OK cambia entre Activado y Desactivado */
@Composable
fun SToggle(label: String, on: Boolean, sub: String? = null, onChange: (Boolean) -> Unit) =
    SRow(label, value = SettingsModel.onOff(on), sub = sub) { onChange(!on) }

/** Varias opciones: la fila muestra la elegida; OK abre la lista con ✓ */
@Composable
fun <T> SChoice(label: String, options: List<Pair<T, String>>, value: T, sub: String? = null, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SRow(label, value = SettingsModel.label(options, value), sub = sub, chevron = true) { open = true }
    if (open) ChoiceDialog(label, options, value, onDismiss = { open = false }) { onPick(it); open = false }
}

/** Cuadro con una lista de opciones; el foco parte en la elegida. En el celular sale abajo. */
@Composable
fun <T> ChoiceDialog(title: String, options: List<Pair<T, String>>, value: T, onDismiss: () -> Unit, onPick: (T) -> Unit) {
    SDialog(title, onDismiss) {
        val fr = remember { FocusRequester() }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { fr.requestFocus() } }
        options.forEachIndexed { i, (k, l) ->
            val sel = k == value || (i == 0 && options.none { it.first == value })
            SRow(l, check = k == value, modifier = if (sel) Modifier.focusRequester(fr) else Modifier) { onPick(k) }
        }
    }
}

/** Fila que abre un cuadro con un campo de texto (así en la tele el teclado no se abre solo) */
@Composable
fun SText(
    label: String, value: String, shown: String, note: String? = null, fieldLabel: String = label,
    onSave: suspend (String) -> String?,
) {
    var open by remember { mutableStateOf(false) }
    SRow(label, value = shown, chevron = true) { open = true }
    if (open) TextDialog(label, value, fieldLabel, note, onDismiss = { open = false }, onSave = onSave)
}

/** @param onSave devuelve un error para mostrar, o null si se guardó */
@Composable
fun TextDialog(title: String, initial: String, fieldLabel: String, note: String?, onDismiss: () -> Unit, onSave: suspend (String) -> String?) {
    var text by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    SDialog(title, onDismiss) {
        if (note != null) Text(note, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 13.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
        OutlinedTextField(
            value = text, onValueChange = { text = it; error = null }, singleLine = true, label = { Text(fieldLabel) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ModernColors.Accent, cursorColor = ModernColors.Accent,
                focusedTextColor = Color.White, unfocusedTextColor = Color.White),
        )
        error?.let { Text(it, color = ModernColors.Live, fontFamily = ModernFonts.Inter, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 10.dp)) }
        SRow(if (busy) "Guardando…" else "Guardar") {
            if (busy) return@SRow
            busy = true
            scope.launch {
                val err = onSave(text.trim())
                busy = false
                if (err == null) {
                    android.widget.Toast.makeText(ctx, "Guardado ✓", android.widget.Toast.LENGTH_SHORT).show()
                    onDismiss()
                } else error = err
            }
        }
        SRow("Cancelar", onClick = onDismiss)
    }
}

/** Cuadro del estilo de Ajustes (centrado en la tele, abajo en el celular) */
@Composable
fun SDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val wide = isWide()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = if (wide) Alignment.Center else Alignment.BottomCenter) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth(if (wide) 0.6f else 1f)
                    .then(if (wide) Modifier else Modifier.padding(bottom = 48.dp))
                    .padding(if (wide) 0.dp else 10.dp)
                    .clip(RoundedCornerShape(22.dp)).background(Color(0xFF1C2230))
                    .verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(title, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 19.sp,
                    modifier = Modifier.padding(start = 10.dp, top = 6.dp, bottom = 8.dp))
                content()
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

/** Texto de ayuda suelto dentro de un grupo */
@Composable
fun SNote(text: String) = Text(text, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 13.sp, lineHeight = 17.sp,
    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))

@Composable
internal fun SpacerW(w: Int) = Spacer(Modifier.width(w.dp))
