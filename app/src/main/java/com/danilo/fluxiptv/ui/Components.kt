package com.danilo.fluxiptv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest

/** ¿Estamos en Android TV? */
@Composable
fun isTv(): Boolean {
    val ctx = LocalContext.current
    return remember { ctx.packageManager.hasSystemFeature("android.software.leanback") }
}

/** Pantalla ancha (TV o tablet/celular horizontal) */
@Composable
fun isWide(): Boolean = LocalConfiguration.current.screenWidthDp >= 720

/**
 * Elemento enfocable para control remoto y táctil a la vez:
 * resalta con borde blanco y escala al recibir foco.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    shape: Shape = RoundedCornerShape(10.dp),
    scaleOnFocus: Float = 1.0f,
    onFocus: (() -> Unit)? = null,
    /** Filas de listas: el foco es una barra del color del tema a la izquierda + fondo más claro (sin borde) */
    bar: Boolean = false,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    if (focused && onFocus != null) androidx.compose.runtime.LaunchedEffect(Unit) { onFocus() }
    // escala animada en la capa gráfica (no vuelve a medir la pantalla): fluido incluso en la Mi Box
    val scaleMod = if (scaleOnFocus == 1f) Modifier else {
        val sc by androidx.compose.animation.core.animateFloatAsState(
            if (focused) scaleOnFocus else 1f,
            androidx.compose.animation.core.tween(if (Perf.lite) 90 else 150), label = "focusScale",
        )
        Modifier.graphicsLayer { scaleX = sc; scaleY = sc }
    }
    Box(
        modifier
            .then(scaleMod)
            .then(
                if (bar) {
                    // fila de lista: fondo más claro y barra del tema a la izquierda (se ve clara desde el sillón)
                    val barColor = if (focused) FluxColors.Accent else if (selected) FluxColors.Accent.copy(alpha = 0.55f) else Color.Transparent
                    Modifier
                        .background(if (focused) FluxColors.SurfaceHi else if (selected) FluxColors.Surface else Color.Transparent)
                        .drawBehind { if (barColor.alpha > 0f) drawRect(barColor, size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height)) }
                } else when {
                    // foco del control remoto: superficie clara del tema + borde blanco
                    focused -> Modifier.background(FluxColors.Accent.copy(alpha = 0.16f), shape).border(2.dp, FluxColors.Focus, shape)
                    selected -> Modifier.background(FluxColors.AccentSoft, shape).border(1.dp, FluxColors.Accent.copy(alpha = 0.55f), shape)
                    else -> Modifier
                }
            )
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) { content(focused) }
}

@Composable
fun Logo(
    url: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Fit, fallback: String = "",
    onBroken: (() -> Unit)? = null,
    /**
     * Carátulas 2:3: las esquinas redondeadas vienen ya en la imagen (se hace una vez al cargarla) en vez de
     * recortarla en cada cuadro. Medido en la Mi Box 27/11: el recorte de cada póster era ~20 % del
     * dibujo, y al bajar entre filas la GPU va al límite (16-20 ms por cuadro).
     */
    corner: androidx.compose.ui.unit.Dp? = null,
    /** Fondo a pantalla completa: se pide a 1280×720 (a 300 px, estirado en la tele, se veía borroso) */
    wide: Boolean = false,
) {
    // logos de canales (Fit): todos en la misma tarjeta, con aire alrededor; los oscuros con fondo
    // transparente (se perdían sobre el fondo de la app) van sobre una tarjeta clara
    val tile = contentScale == ContentScale.Fit
    val ctx0 = LocalContext.current
    var dark by remember(url) { androidx.compose.runtime.mutableStateOf(url?.let { DarkLogos.get(ctx0, it) } == true) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // logo que no carga (enlace roto): las iniciales en vez de una tarjeta vacía
    var broken by remember(url) { androidx.compose.runtime.mutableStateOf(false) }
    // carátulas: el fondo gris solo mientras carga; ya cargada la tapa entera y dibujarlo debajo en cada
    // cuadro era trabajo perdido (la GPU de la Mi Box va justa: ~16 ms por cuadro con las filas)
    var loaded by remember(url) { androidx.compose.runtime.mutableStateOf(false) }
    val shape = RoundedCornerShape(corner ?: if (wide) 0.dp else 12.dp)
    Box(
        modifier.then(if (corner == null) Modifier.clip(shape) else Modifier)
            .then(if (!tile && loaded) Modifier else Modifier.background(if (dark) LogoLightBg else FluxColors.SurfaceHi, shape)),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNullOrBlank() || broken) {
            Monogram(fallback, if (corner != null) Modifier.fillMaxSize().clip(shape) else Modifier.fillMaxSize())
        } else {
            // el pedido se arma una sola vez por logo (antes se recreaba en cada redibujo de la lista)
            val ctx = LocalContext.current
            val lite = Perf.lite
            val radius = corner?.let { with(androidx.compose.ui.platform.LocalDensity.current) { it.toPx() } }
            val request = remember(url, lite, tile, radius, wide) {
                ImageRequest.Builder(ctx).data(url)
                    .apply {
                        if (wide) { if (lite) size(854, 480) else size(1280, 720) }
                        else if (radius == null) size(if (lite) 200 else 300)
                        else {
                            // tamaño 2:3 exacto (si no, el redondeo recorta la imagen a un cuadrado); el radio va
                            // en píxeles de la imagen, que se ve a ~280x420 en la tele
                            val w = if (lite) 200 else 300
                            size(w, w * 3 / 2)
                            transformations(coil.transform.RoundedCornersTransformation(radius * w / 280f))
                        }
                    }
                    // para poder mirar sus colores (solo logos chicos)
                    .apply { if (tile) allowHardware(false) }
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = contentScale,
                modifier = if (tile) Modifier.fillMaxSize(0.82f) else Modifier.fillMaxSize(),
                onError = { if (fallback.isNotBlank()) broken = true; onBroken?.invoke() },
                onSuccess = if (!tile) ({ loaded = true }) else { st ->
                    // se mira fuera del hilo de la pantalla (antes, al recorrer listas largas, cada logo nuevo
                    // se analizaba en medio del dibujo) y queda guardado para las próximas veces
                    if (DarkLogos.get(ctx, url) == null) scope.launch(kotlinx.coroutines.Dispatchers.Default) {
                        val d = runCatching { isDarkLogo(st.result.drawable) }.getOrDefault(false)
                        DarkLogos.put(ctx, url, d)
                        if (d) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { dark = true }
                    }
                },
            )
        }
    }
}

/**
 * Carátula de película/serie. Si la lista no trae imagen (o la trae rota: vacía, 403…), se usa la
 * de TMDB. Se pide recién si la tarjeta sigue en pantalla 350 ms (al pasar rápido no se consulta nada).
 */
@Composable
fun VodPoster(s: com.danilo.fluxiptv.data.Stream, modifier: Modifier = Modifier, corner: androidx.compose.ui.unit.Dp = 12.dp) {
    val series = s.kind == com.danilo.fluxiptv.data.Kind.SERIES
    // series de listas M3U: su imagen suele ser una escena de un episodio; primero la portada de TMDB
    val m3u = series && s.streamId.contains("m3us:")
    var own by remember(s.logo) { androidx.compose.runtime.mutableStateOf(!m3u && !s.logo.isNullOrBlank()) }
    val ctx = LocalContext.current
    val tmdb by androidx.compose.runtime.produceState(
        if (own) null else com.danilo.fluxiptv.data.Tmdb.posterCached(s.name, series), own, s.name,
    ) {
        if (!own && value == null) {
            kotlinx.coroutines.delay(350)
            value = com.danilo.fluxiptv.data.Tmdb.poster(ctx, s.name, series)
                ?: s.logo?.takeIf { m3u && it.isNotBlank() }   // TMDB no la tiene: la de la lista
        }
    }
    Logo(if (own) s.logo else tmdb, modifier, contentScale = ContentScale.Crop, fallback = s.name,
        onBroken = if (own) ({ own = false }) else null, corner = corner)
}

/** Barra de "Continuar viendo": lo que llevas (color) sobre lo que falta (gris), bien visible */
@Composable
fun WatchBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(5.dp).background(Color(0x66FFFFFF))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0.04f, 1f)).background(FluxColors.Accent))
    }
}

internal fun newEpText(n: Int) = if (n == 1) "1 nuevo" else "$n nuevos"

/** «2 nuevos»: la serie sumó episodios */
@Composable
internal fun NewEpBadge(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Color(0xFF04121A), fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold,
        modifier = modifier.background(com.danilo.fluxiptv.ui.moderna.Neon.Cyan, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
}

/** Marca de ya visto */
@Composable
fun WatchedBadge(modifier: Modifier = Modifier) {
    Text("✓ Visto", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = modifier.background(Color(0xE6239B56), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
}

/** Fondo claro para logos oscuros */
val LogoLightBg = Color(0xFFE9EDF3)

/** Logos ya revisados (url -> es oscuro con fondo transparente) */
/** Qué logos son oscuros (van sobre tarjeta clara), guardado entre aperturas de la app */
private object DarkLogos {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    @Volatile private var loaded = false
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val saveTask = Runnable { save() }
    private var appCtx: android.content.Context? = null

    private fun sp(ctx: android.content.Context) = ctx.getSharedPreferences("darklogos", android.content.Context.MODE_PRIVATE)

    private fun load(ctx: android.content.Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            appCtx = ctx.applicationContext
            val p = sp(ctx)
            p.getStringSet("dark", emptySet())?.forEach { map[it] = true }
            p.getStringSet("light", emptySet())?.forEach { map.putIfAbsent(it, false) }
            loaded = true
        }
    }

    fun get(ctx: android.content.Context, url: String): Boolean? { load(ctx); return map[url] }

    fun put(ctx: android.content.Context, url: String, dark: Boolean) {
        load(ctx); map[url] = dark
        main.removeCallbacks(saveTask); main.postDelayed(saveTask, 5_000)   // se juntan varios en una sola escritura
    }

    private fun save() {
        val ctx = appCtx ?: return
        // tope: con listas de miles de canales no crece sin fin
        val entries = map.entries.toList().takeLast(4_000)
        sp(ctx).edit()
            .putStringSet("dark", entries.filter { it.value }.map { it.key }.toHashSet())
            .putStringSet("light", entries.filter { !it.value }.map { it.key }.toHashSet())
            .apply()
    }
}

/**
 * ¿Logo oscuro sobre fondo transparente? Se mira una versión de 24×24: si tiene partes transparentes
 * y lo que se ve es oscuro, sobre el fondo oscuro de la app casi no se ve.
 */
private fun isDarkLogo(d: android.graphics.drawable.Drawable): Boolean {
    val src = (d as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return false
    if (src.config == android.graphics.Bitmap.Config.HARDWARE) return false
    val bmp = android.graphics.Bitmap.createScaledBitmap(src, 24, 24, true)
    var clear = 0; var seen = 0; var lum = 0.0
    for (y in 0 until 24) for (x in 0 until 24) {
        val c = bmp.getPixel(x, y)
        val a = c ushr 24
        if (a < 40) { clear++; continue }
        if (a < 160) continue
        seen++
        lum += (0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)) / 255.0
    }
    if (bmp !== src) bmp.recycle()
    // sin transparencia el logo trae su propio fondo: se deja como está
    if (clear < 24 * 24 * 0.08 || seen == 0) return false
    return lum / seen < 0.33
}

@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(FluxColors.GlassHi)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(3.dp).clip(RoundedCornerShape(2.dp)).background(FluxColors.Accent))
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, hint: String? = null) {
    androidx.compose.foundation.layout.Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(text, color = FluxColors.Text, fontSize = 24.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (hint != null) {
            androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
            Text(hint, color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 2.dp))
        }
    }
}

/** Texto chico en mayúsculas espaciadas (encabezados tipo "EN VIVO · SEGUIR VIENDO") */
@Composable
fun Eyebrow(text: String, color: Color = FluxColors.Accent, modifier: Modifier = Modifier) {
    // texto corto de contexto (sin mayúsculas forzadas ni letras espaciadas)
    Text(text, modifier = modifier, color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
}

fun hhmm(ms: Long): String = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))

/**
 * Botón de texto pensado para control remoto: cuando tiene el foco se rellena con el color
 * del tema y lleva borde blanco (los botones normales casi no muestran el foco en TV).
 */
@Composable
fun TvButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val shape = RoundedCornerShape(8.dp)
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides
            if (!enabled) FluxColors.TextDim else if (focused) FluxColors.Bg else Color.White
    ) {
        androidx.compose.foundation.layout.Row(
            modifier
                .padding(3.dp)
                // con foco: botón lleno del color del tema; sin foco: sólo un borde fino
                .background(if (focused) FluxColors.Accent else Color.Transparent, shape)
                .border(1.dp, if (focused) FluxColors.Accent else Color(0xFF2C3442), shape)
                .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            content = content,
        )
    }
}

/** Botón de ícono con foco visible para control remoto */
@Composable
fun TvIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .size(44.dp)
            .then(if (focused) Modifier.background(FluxColors.Accent.copy(alpha = 0.30f), shape).border(2.5.dp, FluxColors.Focus, shape) else Modifier)
            .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Espacio inferior para que la barra flotante del celular no tape el último elemento */
@Composable
fun navInset() = if (isWide()) 8.dp else 100.dp

/** Tarjeta tipo vidrio: relleno translúcido + borde fino */
fun Modifier.glass(shape: Shape = RoundedCornerShape(16.dp)): Modifier =
    this.background(FluxColors.Surface, shape)   // superficie sólida, sin transparencia ni borde

/** Símbolo del logo (triángulo-F con órbita) */
@Composable
fun LogoMark(height: Int = 28, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(com.danilo.fluxiptv.R.drawable.ic_logo_mark),
        contentDescription = null,
        modifier = modifier.height(height.dp).width((height * 70f / 54f).dp),
    )
}

/** Logo completo: símbolo + FLUX */
@Composable
fun BrandLogo(size: Int = 24, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        LogoMark((size * 1.35f).toInt())
        androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
        Wordmark(size)
        if (com.danilo.fluxiptv.AppIdentity.FAMILY) Text("FAMILIA", color = Color(0xFFFF3B8A), fontSize = (size * 0.5f).sp, fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp, modifier = Modifier.padding(start = 4.dp))
    }
}

/** Texto "FLUX" con degradado */
@Composable
fun Wordmark(size: Int = 26, modifier: Modifier = Modifier) {
    Text(
        "FLUX", modifier = modifier,
        style = androidx.compose.ui.text.TextStyle(
            brush = FluxBrush.accentH, fontSize = size.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp,
        ),
    )
}

/** Punto + "EN VIVO" */
@Composable
fun LiveBadge(modifier: Modifier = Modifier, compact: Boolean = false) {
    androidx.compose.foundation.layout.Row(
        modifier.clip(RoundedCornerShape(6.dp)).background(FluxColors.Live.copy(alpha = 0.18f))
            .padding(horizontal = if (compact) 4.dp else 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(FluxColors.Live))
        androidx.compose.foundation.layout.Spacer(Modifier.width(if (compact) 3.dp else 4.dp))
        // compacta: para columnas angostas (la hora de la Agenda), donde "En vivo" se partía en tres líneas
        Text(if (compact) "VIVO" else "En vivo", color = FluxColors.Live, fontSize = if (compact) 10.sp else 11.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

/** "Hoy", "Mañana" o la fecha */
fun dayLabel(t: Long): String {
    val cal = java.util.Calendar.getInstance()
    val today = cal.get(java.util.Calendar.DAY_OF_YEAR) to cal.get(java.util.Calendar.YEAR)
    cal.timeInMillis = t
    val d = cal.get(java.util.Calendar.DAY_OF_YEAR) to cal.get(java.util.Calendar.YEAR)
    cal.timeInMillis = System.currentTimeMillis(); cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
    val tomorrow = cal.get(java.util.Calendar.DAY_OF_YEAR) to cal.get(java.util.Calendar.YEAR)
    cal.timeInMillis = System.currentTimeMillis(); cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
    val yesterday = cal.get(java.util.Calendar.DAY_OF_YEAR) to cal.get(java.util.Calendar.YEAR)
    return when (d) {
        today -> "Hoy"
        tomorrow -> "Mañana"
        yesterday -> "Ayer"
        else -> java.text.SimpleDateFormat("EEE dd/MM", java.util.Locale("es")).format(java.util.Date(t))
    }
}

/** Pide permiso de notificaciones (Android 13+) la primera vez que se crea un recordatorio */
@Composable
fun rememberNotificationPermission(): () -> Unit {
    val ctx = LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }
    return {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
}

/** Redondea hacia abajo a la media hora */
fun floor30(t: Long): Long = t - (t % 1_800_000L)

fun minutesLeft(stop: Long): String {
    val m = ((stop - System.currentTimeMillis()) / 60_000).coerceAtLeast(0)
    return if (m >= 60) "quedan ${m / 60} h ${m % 60} min" else "quedan $m min"
}

/** Iniciales de un canal sin logo: "CL: CHV DEPORTES" -> "CHV", "Golden Edge FHD" -> "GE", "TVN" -> "TVN" */
fun monogramText(name: String): String {
    val clean = name.replace(com.danilo.fluxiptv.data.Rx.countryPrefix, "")   // prefijo de país (CL:, AR·…)
        .replace(com.danilo.fluxiptv.data.Rx.notLetterNumSpace, " ").trim()
    val words = clean.split(com.danilo.fluxiptv.data.Rx.spaces).filter { it.isNotBlank() && it.uppercase() !in setOf("HD", "FHD", "SD", "UHD", "4K", "TV") }
    if (words.isEmpty()) return name.take(2).uppercase()
    val first = words[0]
    return if (first.length <= 4) first.uppercase()
    else (first.take(1) + (words.getOrNull(1)?.take(1) ?: first.drop(1).take(1))).uppercase()
}

private val monogramColors = listOf(
    Color(0xFFC2342E), Color(0xFF3D5BD9), Color(0xFF2B8A57), Color(0xFFD9822B),
    Color(0xFF7A4FD1), Color(0xFF1F8FA6), Color(0xFFB8417A), Color(0xFF6B7A2E),
)

/** Placa de color con las iniciales del canal (en vez de una caja gris) */
@Composable
fun Monogram(name: String, modifier: Modifier = Modifier) {
    val text = remember(name) { monogramText(name) }
    val color = remember(name) { monogramColors[(name.hashCode() and 0x7fffffff) % monogramColors.size] }
    Box(modifier.background(color), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, fontFamily = FluxFonts.Display, fontWeight = FontWeight.Bold,
            fontSize = if (text.length > 3) 15.sp else 18.sp, maxLines = 1)
    }
}

/** Nombre de categoría sin adornos del proveedor: "→ FUTBÓL CHILE ←" -> "FUTBÓL CHILE" */
fun cleanCategoryName(name: String): String =
    name.replace(com.danilo.fluxiptv.data.Rx.categoryAdorn, "").ifBlank { name }

private val catSpreadRx = Regex("(?<!\\S)\\p{L}(?: [\\p{L}\\p{N}]){2,}(?!\\S)")
private val catGapRx = Regex("\\s{2,}")
private val catEdgeRx = Regex("^[^\\p{L}\\p{N}#(]+|[^\\p{L}\\p{N})+!?]+$")
private val catPipeRx = Regex("\\s*\\|\\s*")
private val catWordRx = Regex("[\\p{L}\\p{N}]+")
private val catSmall = setOf("DE", "DEL", "LA", "LAS", "LOS", "EL", "Y", "E", "EN", "CON", "PARA", "POR", "AL", "A", "OF", "THE", "AND")
private val catAcronyms = setOf(
    "TV", "HD", "FHD", "UHD", "SD", "PPV", "VIP", "USA", "UK", "UFC", "WWE", "AEW", "NBA", "MLB", "NHL", "ATP", "WTA", "HBO", "ESPN",
    "UEFA", "FIFA", "IPTV", "EEUU", "CDMX", "VOD", "ABC", "FM", "AM", "LATV", "UCL", "II", "III",
)
private val catMemo = java.util.concurrent.ConcurrentHashMap<String, String>()

/**
 * Categoría como se lee en pantalla: «✨ E V E N T O S   D E P O R T I V O S ✨» → «Eventos Deportivos»,
 * «NOTICIAS DE CHILE» → «Noticias de Chile». Las siglas y los nombres ya bien escritos quedan igual.
 * Solo para mostrar: para comparar categorías se sigue usando [cleanCategoryName].
 */
fun displayCategoryName(name: String): String = catMemo.getOrPut(name) {
    if (name.startsWith("🔓 ")) return@getOrPut "🔓 " + displayCategoryName(name.removePrefix("🔓 "))
    // letras «de fantasía» (𝐂𝐈𝐍𝐄, ᴴᴰ) y espacios raros → normales
    var n = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFKC)
    n = n.trim().replace(catEdgeRx, "")
    n = catSpreadRx.replace(n) { it.value.replace(" ", "") }
    n = n.replace(catGapRx, " ").replace(catPipeRx, " | ").trim()
    if (n.isEmpty()) return@getOrPut name
    if (n.any { it.isLowerCase() }) n else catWordRx.replace(n) { m ->
        val w = m.value
        when {
            w in catSmall && m.range.first > 0 -> w.lowercase()
            w in catAcronyms || w in countryFlags && w.length < 4 || w.any { it.isDigit() } || w.none { it in "AEIOUÁÉÍÓÚÜY" } -> w
            else -> w.take(1) + w.drop(1).lowercase()
        }
    }
}

/** Nombre de canal para mostrar en grande: sin emojis ni adornos al principio/final ("⚽ ▶️ TNT…" -> "TNT…") */
/** Nombre de canal separado: título limpio, país (código) y calidad que traía escrita */
data class ChannelParts(val title: String, val country: String?, val quality: String?) {
    val flag: String? get() = country?.let { countryFlags[it] }
}

private val countryFlags = mapOf(
    "CL" to "🇨🇱", "CHI" to "🇨🇱", "CHILE" to "🇨🇱", "AR" to "🇦🇷", "ARG" to "🇦🇷", "MX" to "🇲🇽", "MEX" to "🇲🇽",
    "US" to "🇺🇸", "USA" to "🇺🇸", "ES" to "🇪🇸", "ESP" to "🇪🇸", "SP" to "🇪🇸", "CO" to "🇨🇴", "COL" to "🇨🇴",
    "PE" to "🇵🇪", "PER" to "🇵🇪", "UY" to "🇺🇾", "URU" to "🇺🇾", "EC" to "🇪🇨", "VE" to "🇻🇪", "BR" to "🇧🇷",
    "UK" to "🇬🇧", "PT" to "🇵🇹", "PY" to "🇵🇾", "BO" to "🇧🇴", "CA" to "🇨🇦", "IT" to "🇮🇹", "FR" to "🇫🇷", "DE" to "🇩🇪",
)
private val chanPrefixRx = Regex("^\\s*([A-Za-z]{2,5})\\s*[|:]\\s*")
private val chanQualityRx = Regex("(?i)[\\s*(\\[]*\\b(4K|UHD|FHD|HD|HQ|SD|LQ|H265|HEVC|1080P?|720P?)\\b[\\s*)\\]]*$")
private val chanOptionRx = Regex("(?i)[\\s|*-]*\\bop\\s*(\\d+)\\s*$")
private val chanSuffixCountryRx = Regex("[\\s|]+([A-Z]{2,3}|CHILE)$")
// «12:00 ◘ Spurs vs. Knicks ◘ NBA»: separadores que la letra de la TV no tiene (salía un cuadrito)
private val chanBlockRx = Regex("\\s*[◘◙▪▫◼◻]+\\s*")
// etiqueta de la lista delante («FCL•», «CL•») y número de señal al final («»2«»)
private val chanTagRx = Regex("^\\s*([A-Za-z]{1,5})\\s*•\\s*")
private val chanMarkRx = Regex("\\s*»\\s*(\\d+)\\s*«\\s*$")

/** Nombre del canal sin los adornos de la lista: «FCL• ESPN (HD) »2«» → «ESPN (HD) op2», «CANAL 13Cᴴᴰ» → «CANAL 13C HD» */
fun tidyChannel(name: String): String =
    com.danilo.fluxiptv.data.ChannelText.plainMarks(name).replace(chanTagRx, "").replace(chanMarkRx, " op$1")

private val chanEdgeJunk = charArrayOf('·', ' ', '*', '|', '-', ':', '.', '_')
private val chanPartsMemo = object : LinkedHashMap<String, ChannelParts>(256, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChannelParts>?) = size > 3_000
}

/** Nombre limpio con su calidad y país, para las listas donde salen varias versiones del mismo canal */
fun channelLabel(name: String): String = channelParts(name).let { p -> p.title + (p.quality?.let { " · $it" } ?: "") + (p.flag?.let { "  $it" } ?: "") }

/**
 * "SP | #VAMOS *FHD" → #VAMOS · 🇪🇸 · FHD; "D.SPORTS 1 CL *HD" → D.SPORTS 1 · 🇨🇱 · HD. Lo que no se reconoce
 * queda en el título tal cual (p. ej. "24 HORAS | 31 MINUTOS").
 */
fun channelParts(name: String): ChannelParts = synchronized(chanPartsMemo) { chanPartsMemo[name] } ?: run {
    var n = tidyChannel(name).replace(chanBlockRx, " · ").trim()
    var country: String? = chanTagRx.find(name)?.groupValues?.get(1)?.uppercase()?.let { t -> if (t.endsWith("CL")) "CL" else t.takeIf { it in countryFlags } }
    chanPrefixRx.find(n)?.let { m ->
        val c = m.groupValues[1].uppercase()
        if (c in countryFlags) { country = c; n = n.substring(m.range.last + 1) }
    }
    // "| op4" al final (otra señal del mismo canal): se saca para leer la calidad y se deja al final del título
    var option = ""
    chanOptionRx.find(n)?.let { m -> if (m.range.first > 0) { option = " op" + m.groupValues[1]; n = n.substring(0, m.range.first) } }
    var quality: String? = null
    chanQualityRx.find(n)?.let { m ->
        if (m.range.first > 0) {
            quality = when (val q = m.groupValues[1].uppercase()) {
                "UHD" -> "4K"; "1080", "1080P" -> "FHD"; "720", "720P" -> "HD"; "H265" -> "HEVC"; "LQ" -> "SD"; else -> q
            }
            n = n.substring(0, m.range.first)
        }
    }
    n = n.trim(*chanEdgeJunk)
    if (country == null) chanSuffixCountryRx.find(n)?.let { m ->
        if (m.groupValues[1] in countryFlags && m.range.first >= 2) { country = m.groupValues[1]; n = n.substring(0, m.range.first).trim(*chanEdgeJunk) }
    }
    ChannelParts(n.ifBlank { cleanChannelName(name) } + option, country, quality)
        .also { synchronized(chanPartsMemo) { chanPartsMemo[name] = it } }
}

/** País y calidad del nombre del canal, como etiquetas chicas */
@Composable
fun ChannelTags(p: ChannelParts, big: Boolean = false, showQuality: Boolean = true) {
    val fs = if (big) 15.sp else 11.sp
    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
        p.flag?.let { Text(it, fontSize = if (big) 18.sp else 13.sp) }
        if (showQuality) p.quality?.let { q ->
            if (p.flag != null) androidx.compose.foundation.layout.Spacer(Modifier.width(if (big) 8.dp else 5.dp))
            val strong = q == "4K" || q == "FHD"
            Text(
                q, color = if (strong) FluxColors.Bg else Color.White, fontSize = fs, lineHeight = fs * 1.35f, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.background(if (strong) Color.White else Color(0x33FFFFFF), RoundedCornerShape(5.dp))
                    .padding(horizontal = if (big) 8.dp else 5.dp, vertical = 1.dp),
            )
        }
    }
}

fun cleanChannelName(name: String): String =
    name.replace(com.danilo.fluxiptv.data.Rx.channelAdorn, "").ifBlank { name }

/** Botón grande "Agregar lista" (en Inicio y en Ajustes → Listas): antes estaba escondido en un chip */
@Composable
fun AddPlaylistCard(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    FocusBox(
        onClick = onClick, shape = shape, scaleOnFocus = 1.03f,
        modifier = modifier.widthIn(max = 560.dp).fillMaxWidth().height(86.dp)
            .background(FluxColors.Surface, shape).border(2.dp, FluxColors.Accent.copy(alpha = 0.7f), shape),
    ) { focused ->
        Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("＋", color = FluxColors.Accent, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Agregar lista", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(
                    (if (count > 0) "Tienes $count lista${if (count > 1) "s" else ""} · " else "") + "Xtream, M3U o desde el celular con QR",
                    color = if (focused) Color.White else FluxColors.TextDim, fontSize = 13.sp, maxLines = 1,
                )
            }
        }
    }
}
