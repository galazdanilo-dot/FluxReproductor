package com.danilo.fluxiptv.ui.moderna

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Size
import coil.transform.Transformation
import com.danilo.fluxiptv.ui.Perf

/** Ícono de línea y texto, para los botones (antes: emojis, que cada TV dibuja a su manera) */
@Composable
fun IconText(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = LocalContentColor.current, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(8.dp))
        Text(text)
    }
}

/** Aparición suave de una pantalla. En equipos lentos, al tiro: el fundido les cuesta cuadros. */
fun Modifier.softEnter(): Modifier = composed {
    if (Perf.lite) return@composed Modifier
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(180)) }
    graphicsLayer { alpha = a.value; compositingStrategy = CompositingStrategy.ModulateAlpha }
}

/** Una fila que se sale [by] a cada lado: la primera tarjeta puede crecer con el foco sin cortarse en el borde */
fun Modifier.bleed(by: Dp): Modifier = layout { m, c ->
    val b = by.roundToPx()
    val p = m.measure(c.copy(minWidth = 0, maxWidth = c.maxWidth + 2 * b))
    layout((p.width - 2 * b).coerceAtLeast(0), p.height) { p.place(-b, 0) }
}

/** Silueta mientras carga: respira despacio; quieta en equipos lentos */
@Composable
fun Skeleton(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(12.dp)) {
    if (Perf.lite) { Box(modifier.background(SkeletonDim, shape)); return }
    val c = rememberInfiniteTransition(label = "silueta")
        .animateColor(SkeletonDim, SkeletonLit, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "silueta")
    Box(modifier.drawBehind { drawOutline(shape.createOutline(size, layoutDirection, this), c.value) })
}
private val SkeletonDim = Color(0xFF111B29)
private val SkeletonLit = Color(0xFF1B2A3D)

/** Fila de siluetas del tamaño de las tarjetas que vienen */
@Composable
fun SkeletonRow(w: Dp, h: Dp, gap: Dp = 14.dp, count: Int = 7, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(12.dp)) {
    // más ancha que la pantalla: las que sobran se salen por la derecha
    Row(modifier.fillMaxWidth().wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(gap)) {
        repeat(count) { Skeleton(Modifier.size(w, h), shape) }
    }
}

/** Filas de canales mientras llegan */
@Composable
fun SkeletonList(modifier: Modifier = Modifier, rows: Int = 7) {
    Column(modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(rows) { Skeleton(Modifier.fillMaxWidth().height(48.dp)) }
    }
}

/**
 * Fondo de cine: la imagen a la derecha, que se pierde hacia la izquierda y hacia abajo. El difuminado se hace UNA vez,
 * al cargarla, y queda en la imagen: así la TV dibuja una sola capa (dos degradés grandes encima ahogaban a la Mi Box).
 * La anterior se queda hasta que la nueva está lista. [bothSides]: también se pierde hacia la derecha (Inicio, con el partido ahí).
 */
@Composable
fun CineImage(url: String?, modifier: Modifier, bothSides: Boolean = false) {
    val ctx = LocalContext.current
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url, bothSides) {
        if (url == null) { img = null; return@LaunchedEffect }
        val r = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).size(Size.ORIGINAL).transformations(if (bothSides) CineFade.Both else CineFade.Left).build())
        img = ((r as? SuccessResult)?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap?.asImageBitmap()
    }
    if (Perf.lite) img?.let { Image(it, null, modifier, contentScale = ContentScale.FillBounds) }
    else Crossfade(img, modifier, tween(260), label = "fondo") { i ->
        if (i != null) Image(i, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
    }
}

private class CineFade(private val both: Boolean) : Transformation {
    companion object { val Left = CineFade(false); val Both = CineFade(true) }
    override val cacheKey = if (both) "cine3b" else "cine3"
    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = 640; val h = 360
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        // se llena el 16:9; de una vertical (póster) se toma la parte de arriba, donde están las caras
        val srcH = (input.width * h / w).coerceAtMost(input.height)
        val srcW = (srcH * w / h).coerceAtMost(input.width)
        val top = (input.height - srcH) / 5; val left = (input.width - srcW) / 2
        c.drawBitmap(input, Rect(left, top, left + srcW, top + srcH), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        fun fade(mode: PorterDuff.Mode, x1: Float, y1: Float, colors: IntArray, stops: FloatArray) = c.drawRect(0f, 0f, w.toFloat(), h.toFloat(),
            Paint().apply { shader = LinearGradient(0f, 0f, x1, y1, colors, stops, Shader.TileMode.CLAMP); xfermode = PorterDuffXfermode(mode) })
        val full = 0xFF000000.toInt(); val soft = 0x44000000
        // arriba un poco más oscuro: ahí van la hora y el nombre de la lista
        fade(PorterDuff.Mode.SRC_ATOP, 0f, h.toFloat(), intArrayOf(0x99000000.toInt(), 0x22000000, 0x22000000), floatArrayOf(0f, 0.35f, 1f))
        if (both) fade(PorterDuff.Mode.DST_IN, w.toFloat(), 0f, intArrayOf(0, soft, full, full, 0), floatArrayOf(0f, 0.22f, 0.48f, 0.8f, 1f))
        else fade(PorterDuff.Mode.DST_IN, w.toFloat(), 0f, intArrayOf(0, soft, full, full), floatArrayOf(0f, 0.34f, 0.68f, 1f))
        fade(PorterDuff.Mode.DST_IN, 0f, h.toFloat(), intArrayOf(full, full, 0), floatArrayOf(0f, 0.5f, 0.97f))
        return out
    }
}
