package com.danilo.fluxiptv.ui.moderna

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.danilo.fluxiptv.data.Leagues
import com.danilo.fluxiptv.data.MatchArt
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.Perf
import com.danilo.fluxiptv.ui.hhmm

private val Neutral = Color(0xFF26303A)

/** Nombre corto del equipo ("U Católica"), salvo siglas de 3 letras ("ROS"): ahí el nombre completo */
internal fun shortName(names: List<String>): String = names.getOrNull(1)?.takeIf { it.length > 3 } ?: names.first()

/**
 * Tarjeta de partido: fondo con los colores de los dos equipos, escudos a los lados y al centro el
 * marcador (o la hora si no empieza), logo de la liga arriba a la izquierda y "EN DIRECTO" en rojo.
 * Con foco: borde blanco y crece. Sin datos de ESPN se ve igual, con iniciales en vez de escudos.
 */
@Composable
fun MatchCard(
    title: String,
    start: Long,
    live: Boolean,
    game: Leagues.Game?,
    channel: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    /** sin canal en tus listas: la tarjeta se ve más apagada */
    dim: Boolean = false,
    /** marca arriba a la derecha en vez de "EN DIRECTO" (mosaico: ✓ / +) */
    mark: String? = null,
    /** día del partido sobre la hora ("sáb 28/11") cuando no es hoy */
    dateLabel: String? = null,
    /** la guía da un partido ya jugado: «REPETICIÓN» en vez de «EN DIRECTO» */
    replay: Boolean = false,
) {
    val shape = RoundedCornerShape(18.dp)
    val sides = remember(title) { com.danilo.fluxiptv.data.Agenda.matchSides(title) }
    val homeName = game?.home?.let { shortName(it) } ?: sides?.getOrNull(0)?.trim() ?: title
    val awayName = game?.away?.let { shortName(it) } ?: sides?.getOrNull(1)?.trim().orEmpty()
    val bg = remember(game?.id) {
        val h = MatchArt.cardColor(game?.homeColor, game?.homeAlt)?.let { Color(it) } ?: Neutral
        val a = MatchArt.cardColor(game?.awayColor, game?.awayAlt)?.let { Color(it) } ?: Neutral
        Brush.horizontalGradient(listOf(h, a))
    }
    val center = when {
        game != null && (game.live || game.done) && game.scoreHome != null && game.scoreAway != null -> "${game.scoreHome} – ${game.scoreAway}"
        else -> hhmm(start)
    }
    val bigCenter = center.contains('–')
    FocusBox(onClick = onClick, onLongClick = onLongClick, shape = shape, scaleOnFocus = 1.08f, modifier = modifier.width(280.dp).height(140.dp)) { focused ->
        Box(
            // el borde blanco del foco lo pone FocusBox (por fuera de la tarjeta)
            Modifier.fillMaxSize().clip(shape).background(bg).then(if (dim && !focused) Modifier.alpha(0.55f) else Modifier)
        ) {
            // velo oscuro abajo para que el texto se lea sobre cualquier color
            if (!Perf.lite) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x00000000), Color(0x66000000)))))
            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp)) {
                // arriba: logo de la liga y "EN DIRECTO" (en su propia franja, sin tapar los escudos)
                Row(Modifier.fillMaxWidth().height(22.dp), verticalAlignment = Alignment.CenterVertically) {
                    Leagues.leagueLogo(game?.league)?.let { Logo(it, Modifier.size(22.dp)) }
                    Spacer(Modifier.weight(1f))
                    if (mark != null) Text(mark, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    else if (replay) ReplayPill()
                    else if (live) LivePill()
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Crest(game?.homeLogo, homeName)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (dateLabel != null && !bigCenter) Text(dateLabel, color = Color(0xCCFFFFFF), fontFamily = ModernFonts.Inter,
                            fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1)
                        Text(center, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold,
                            fontSize = if (bigCenter) 28.sp else 22.sp, textAlign = TextAlign.Center, maxLines = 1)
                        // bajo el marcador: «Finalizado», el minuto o «Entretiempo»
                        // en vivo, el minuto avanza solo entre consultas: se vuelve a calcular cada 20 s
                        val now = androidx.compose.runtime.produceState(System.currentTimeMillis(), game?.live, game?.at) {
                            while (game?.live == true) { kotlinx.coroutines.delay(20_000); value = System.currentTimeMillis() }
                        }
                        val status = if (bigCenter && game != null) MatchArt.statusLine(game, now.value) else null
                        if (status != null) Text(status, color = if (game?.live == true) Color.White else Color(0xCCFFFFFF),
                            fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 11.sp,
                            lineHeight = 13.sp, textAlign = TextAlign.Center, maxLines = 1)
                    }
                    Crest(game?.awayLogo, awayName)
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth()) {
                    Name(homeName, TextAlign.Start, Modifier.weight(1f))
                    Name(awayName, TextAlign.End, Modifier.weight(1f))
                }
                if (!channel.isNullOrBlank()) Text(channel, color = Color(0xB3FFFFFF), fontFamily = ModernFonts.Inter, fontSize = 10.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Name(s: String, align: TextAlign, modifier: Modifier) =
    Text(s, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align, modifier = modifier)

@Composable
internal fun Crest(url: String?, name: String) {
    val m = Modifier.size(48.dp)
    if (url != null) Logo(url, m)
    else Box(m.clip(CircleShape).background(Color(0x33FFFFFF)), contentAlignment = Alignment.Center) {
        Text(MatchArt.initials(name), color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 18.sp)
    }
}

@Composable
private fun Logo(url: String, modifier: Modifier) {
    val ctx = LocalContext.current
    // los escudos de ESPN vienen de 500 px: se piden chicos para no gastar memoria en la Mi Box
    val req = remember(url) { ImageRequest.Builder(ctx).data(url).size(if (Perf.lite) 96 else 160).crossfade(!Perf.lite).build() }
    AsyncImage(model = req, contentDescription = null, contentScale = ContentScale.Fit, modifier = modifier)
}

@Composable
fun ReplayPill(modifier: Modifier = Modifier) {
    Text("REPETICIÓN", modifier.clip(RoundedCornerShape(50)).background(Color(0xFF5A6270)).padding(horizontal = 8.dp, vertical = 3.dp),
        color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1, softWrap = false)
}

@Composable
fun LivePill(modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(50)).background(ModernColors.Live).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White))
        Spacer(Modifier.width(5.dp))
        Text("EN DIRECTO", color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 10.sp,
            maxLines = 1, softWrap = false)
    }
}
