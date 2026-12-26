package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.AgendaItem
import com.danilo.fluxiptv.data.Leagues
import com.danilo.fluxiptv.data.MatchArt
import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.WatchProgress
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.Logo
import com.danilo.fluxiptv.ui.ProgressLine
import com.danilo.fluxiptv.ui.channelParts
import com.danilo.fluxiptv.ui.hhmm

/** Lo que decide el panel de arriba del Inicio (sin pantalla: se prueba aparte) */
object HomePanel {
    fun greeting(hour: Int): String = when (hour) { in 5..11 -> "Buenos días"; in 12..19 -> "Buenas tardes"; else -> "Buenas noches" }

    // recién empezado: el marcador tarda unos minutos en decir que está en juego
    private const val LATE = 30 * 60_000L

    /** Hay un partido en juego, o alguno a punto de empezar o que debía haber empezado: se pregunta más seguido */
    fun watchClosely(games: List<Leagues.Game>, now: Long): Boolean =
        games.any { it.live || (!it.done && it.start - now in -LATE..10 * 60_000L) }

    /**
     * El partido destacado: tu equipo si juega ahora o en las próximas 12 h; si no, uno de hoy en vivo, el
     * próximo de hoy y, al final, el de tu equipo aunque falten días.
     */
    fun pick(team: List<AgendaItem>, today: List<AgendaItem>, now: Long, live: (AgendaItem) -> Boolean): AgendaItem? =
        team.firstOrNull(live)
            ?: team.filter { it.start > now - LATE && it.start - now < 12 * 3_600_000L }.minByOrNull { it.start }
            ?: today.firstOrNull(live)
            ?: today.filter { it.start > now - LATE }.minByOrNull { it.start }
            ?: team.minByOrNull { it.start }

    /**
     * ¿Se puede destacar como partido de hoy? Solo si lo confirma ESPN/365 (y no terminó), la agenda de la página o un canal-evento.
     * La guía sola no basta: pasa repeticiones como si fueran en vivo (25/12/2026, onn: «Morelia – Venados»).
     */
    fun confirmed(m: AgendaItem, game: Leagues.Game?): Boolean = com.danilo.fluxiptv.data.SportsBoard.confirmed(m, game) && game?.done != true

    /** «T1 E2» en vez de «Temporada 1 · Episodio 2»: en la tarjeta no cabía y se cortaba lo que queda */
    fun shortEpisode(detail: String): String = LONG_EPISODE.replace(detail) { "T${it.groupValues[1]} E${it.groupValues[2]}" }
    private val LONG_EPISODE = Regex("Temporada (\\d+) · Episodio (\\d+)")

    /** «quedan 18 min»; null si no se sabe la duración */
    fun left(positionMs: Long, durationMs: Long): String? {
        if (durationMs <= 0) return null
        val min = ((durationMs - positionMs + 59_999) / 60_000).coerceAtLeast(1)
        return when {
            min == 1L -> "queda 1 min"
            min < 60 -> "quedan $min min"
            else -> "quedan ${min / 60} h ${(min % 60).toString().padStart(2, '0')} min"
        }
    }
}

private val PanelShape = RoundedCornerShape(18.dp)

@Composable
private fun PanelBox(onClick: () -> Unit, modifier: Modifier, bright: Boolean = false, content: @Composable () -> Unit) {
    FocusBox(onClick = onClick, shape = PanelShape, modifier = modifier.fillMaxHeight()) { focused ->
        Box(Modifier.fillMaxSize().then(if (focused) Modifier else Modifier.background(Neon.Panel, PanelShape)
            .border(1.dp, if (bright) Neon.Cyan.copy(alpha = 0.6f) else Neon.Line, PanelShape)).padding(horizontal = 16.dp, vertical = 12.dp)) { content() }
    }
}

@Composable
private fun Tag(text: String, color: Color = Neon.Cyan) =
    Text(text, color = color, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** Partido destacado: en vivo con marcador y minuto, o la hora en que empieza */
@Composable
fun MatchPanel(m: AgendaItem, game: Leagues.Game?, live: Boolean, dateLabel: String?, channel: String, modifier: Modifier, onClick: () -> Unit) {
    val sides = com.danilo.fluxiptv.data.Agenda.matchSides(m.title)
    val home = game?.home?.let { shortName(it) } ?: sides?.getOrNull(0)?.trim() ?: m.title
    val away = game?.away?.let { shortName(it) } ?: sides?.getOrNull(1)?.trim().orEmpty()
    val (hc, ac) = rememberCrests(game, home, away)
    val now by produceState(System.currentTimeMillis(), live, game?.at) {
        value = System.currentTimeMillis()
        while (live) { kotlinx.coroutines.delay(20_000); value = System.currentTimeMillis() }
    }
    val score = if (game != null && (game.live || game.done) && game.scoreHome != null && game.scoreAway != null) "${game.scoreHome} – ${game.scoreAway}" else null
    val status = if (score != null && game != null) MatchArt.statusLine(game, now) else null
    PanelBox(onClick, modifier, bright = live) {
        Column(Modifier.fillMaxSize()) {
            Tag(when {
                live -> listOfNotNull("En vivo", status).joinToString(" · ")
                game?.done == true -> status ?: "Finalizado"
                m.start <= now -> "Por empezar"
                else -> "Próximo partido" + (dateLabel?.let { " · $it" } ?: " · hoy")
            })
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Crest(game?.homeLogo ?: hc?.logo, home)
                PanelName(home, TextAlign.Start, Modifier.weight(1f))
                Text(score ?: hhmm(m.start), color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                    fontSize = 26.sp, maxLines = 1, softWrap = false)
                PanelName(away, TextAlign.End, Modifier.weight(1f))
                Crest(game?.awayLogo ?: ac?.logo, away)
            }
            Spacer(Modifier.weight(1f))
            Text(channel, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (live) ProgressLine((now - m.start).toFloat() / (m.stop - m.start).coerceAtLeast(1), Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun PanelName(s: String, align: TextAlign, modifier: Modifier) =
    Text(s, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 2,
        overflow = TextOverflow.Ellipsis, textAlign = align, modifier = modifier.padding(horizontal = 10.dp))

/** Sin partido (o mientras llega): el último canal que viste, con lo que dan ahora */
@Composable
fun ChannelPanel(s: Stream, p: Program?, modifier: Modifier, onClick: () -> Unit) {
    val parts = channelParts(s.name)
    PanelBox(onClick, modifier) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Logo(s.logo, Modifier.size(width = 104.dp, height = 64.dp), fallback = s.name)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Tag("Tu último canal")
                Text(parts.title, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 20.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 4.dp))
                Text(p?.title ?: "Sin guía", color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p != null) ProgressLine((System.currentTimeMillis() - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1), Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** La película o serie que dejaste a medias */
@Composable
fun ResumePanel(w: WatchProgress, logo: String?, modifier: Modifier, onClick: () -> Unit) {
    val (name, detail) = com.danilo.fluxiptv.player.PlayerLook.vodTitle(w.title)
    PanelBox(onClick, modifier) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Logo(logo, Modifier.width(72.dp).height(104.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop, fallback = w.title)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Tag("Sigue viendo")
                Text(name, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                    lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 4.dp))
                listOfNotNull(HomePanel.left(w.positionMs, w.durationMs), detail?.let(HomePanel::shortEpisode)).takeIf { it.isNotEmpty() }?.let {
                    Text(it.joinToString(" · "), color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (w.durationMs > 0) ProgressLine(w.positionMs.toFloat() / w.durationMs, Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
    }
}
