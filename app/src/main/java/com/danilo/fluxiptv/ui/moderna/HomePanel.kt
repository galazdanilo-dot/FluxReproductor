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

    /** El partido de tu equipo que va debajo del destacado: el que sigue, si no es el mismo ([next]: el del calendario, sin canal aún) */
    fun side(team: List<AgendaItem>, next: AgendaItem?, match: AgendaItem?): AgendaItem? =
        team.ifEmpty { listOfNotNull(next) }.filter { it != match }.minByOrNull { it.start }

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
private fun PanelBox(onClick: () -> Unit, modifier: Modifier, bright: Boolean = false, pad: androidx.compose.ui.unit.Dp = 10.dp, content: @Composable () -> Unit) {
    FocusBox(onClick = onClick, shape = PanelShape, modifier = modifier.fillMaxHeight()) { focused ->
        Box(Modifier.fillMaxSize().then(if (focused) Modifier.background(Neon.Soft, PanelShape) else Modifier.background(Neon.Panel, PanelShape)
            .border(1.dp, if (bright) Neon.Cyan.copy(alpha = 0.6f) else Neon.Line, PanelShape)).padding(horizontal = 16.dp, vertical = pad)) { content() }
    }
}

@Composable
private fun Tag(text: String, color: Color = Neon.Cyan) =
    Text(text, color = color, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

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
            // en el costado del Inicio (310 dp): los nombres van debajo de los escudos, donde caben enteros
            Row(verticalAlignment = Alignment.CenterVertically) {
                Crest(game?.homeLogo ?: hc?.logo, home)
                Text(score ?: hhmm(m.start), color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                    fontSize = 28.sp, lineHeight = 32.sp, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Crest(game?.awayLogo ?: ac?.logo, away)
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                PanelName(home, TextAlign.Start, Modifier.weight(1f))
                PanelName(away, TextAlign.End, Modifier.weight(1f).padding(start = 10.dp))
            }
            Text(channel, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (live) ProgressLine((now - m.start).toFloat() / (m.stop - m.start).coerceAtLeast(1), Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun PanelName(s: String, align: TextAlign, modifier: Modifier) =
    Text(s, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1,
        overflow = TextOverflow.Ellipsis, textAlign = align, modifier = modifier)

@Composable
private fun PanelLine(s: String) =
    Text(s, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 1,
        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))

/** El próximo partido de tu equipo, en una tarjeta baja */
@Composable
fun TeamPanel(m: AgendaItem, game: Leagues.Game?, live: Boolean, dateLabel: String, modifier: Modifier, onClick: () -> Unit) {
    val sides = com.danilo.fluxiptv.data.Agenda.matchSides(m.title)
    val home = game?.home?.let { shortName(it) } ?: sides?.getOrNull(0)?.trim() ?: m.title
    val away = game?.away?.let { shortName(it) } ?: sides?.getOrNull(1)?.trim()
    PanelBox(onClick, modifier, bright = live, pad = 6.dp) {
        Column(Modifier.fillMaxSize(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
            Tag("Tu equipo · " + if (live) "en vivo" else "$dateLabel ${hhmm(m.start)}")
            PanelLine(listOfNotNull(home, away).joinToString(" – "))
        }
    }
}

/** El último canal que viste, con lo que dan ahora, en una tarjeta baja */
@Composable
fun ChannelPanel(s: Stream, p: Program?, modifier: Modifier, onClick: () -> Unit) {
    PanelBox(onClick, modifier, pad = 6.dp) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Logo(s.logo, Modifier.size(width = 60.dp, height = 38.dp), fallback = s.name)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Tag(p?.title ?: "Tu último canal")
                PanelLine(channelParts(s.name).title)
            }
        }
    }
}
