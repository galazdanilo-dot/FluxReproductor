package com.danilo.fluxiptv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Leagues
import com.danilo.fluxiptv.data.MatchArt
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.channelName
import com.danilo.fluxiptv.ui.hhmm
import com.danilo.fluxiptv.ui.isWide
import com.danilo.fluxiptv.ui.moderna.Crest
import com.danilo.fluxiptv.ui.moderna.ModernColors
import com.danilo.fluxiptv.ui.moderna.Neon
import com.danilo.fluxiptv.ui.moderna.shortName
import kotlinx.coroutines.delay

/** Los otros partidos en juego, abajo, sobre el video. ← → para recorrer, OK va a su canal, Atrás cierra. */
@Composable
internal fun ScoresStrip(a: PlayerActivity, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    val games = a.scores
    // el foco, una vez que hay tarjetas (después no se mueve con cada actualización)
    val has = !games.isNullOrEmpty()
    LaunchedEffect(has) { delay(60); runCatching { focus.requestFocus() } }
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(20_000); value = System.currentTimeMillis() } }
    val side = if (isWide()) 40.dp else 14.dp
    Column(modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000), Color(0xF2000000))))
        .padding(top = 44.dp, bottom = if (isWide()) 26.dp else 14.dp)) {
        Row(Modifier.padding(horizontal = side), verticalAlignment = Alignment.CenterVertically) {
            Text("Marcadores", color = Color.White, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(12.dp))
            Text(when {
                games == null -> "Buscando partidos"
                games.isEmpty() -> "No hay partidos en juego ni por empezar"
                games.none { it.live } -> "Ninguno en juego ahora. Los que vienen:"
                else -> "OK para ir al partido"
            }, color = ModernColors.TextDim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1)
        }
        Spacer(Modifier.height(10.dp))
        if (!has) Box(Modifier.padding(horizontal = side).height(98.dp), contentAlignment = Alignment.CenterStart) {
            if (games == null) CircularProgressIndicator(Modifier.size(26.dp), color = Neon.Cyan, strokeWidth = 2.dp)
            else PPill("Cerrar", Modifier.focusRequester(focus)) { a.closeScores() }
        } else LazyRow(contentPadding = PaddingValues(horizontal = side, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(games.orEmpty(), key = { _, g -> g.id }) { i, g ->
                ScoreCard(a, g, now, if (i == 0) Modifier.focusRequester(focus) else Modifier)
            }
        }
    }
}

@Composable
private fun ScoreCard(a: PlayerActivity, g: Leagues.Game, now: Long, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    val ch = a.scoreChannels[g.id]
    val watching = ch != null && a.isWatching(ch)
    FocusBox(onClick = { a.watchScore(g) }, shape = shape, modifier = modifier.width(206.dp)) { focused ->
        Column(Modifier.fillMaxWidth().clip(shape).background(if (focused) Color(0xFF17303A) else Color(0xE6101722))
            .border(1.dp, if (watching) Neon.Cyan else Neon.Line, shape).padding(horizontal = 12.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (g.live) MatchArt.statusLine(g, now) ?: "En juego" else hhmm(g.start), color = if (g.live) ModernColors.Live else Neon.Cyan,
                    fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                Spacer(Modifier.weight(1f))
                Leagues.leagueLogo(g.league)?.let { Crest(it, "", 16.dp) }
            }
            Spacer(Modifier.height(5.dp))
            Side(shortName(g.home), g.homeLogo, g.scoreHome.takeIf { g.live })
            Side(shortName(g.away), g.awayLogo, g.scoreAway.takeIf { g.live })
            Text(when { watching -> "Lo estás viendo"; ch != null -> com.danilo.fluxiptv.ui.matchChannelName(ch.name); else -> "Sin canal en tus listas" },
                color = if (ch != null) Neon.Cyan else ModernColors.TextDim, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
        }
    }
}

@Composable
private fun Side(name: String, logo: String?, score: String?) = Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
    Crest(logo, name, 20.dp)
    Spacer(Modifier.width(8.dp))
    Text(name, color = Color.White, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f))
    if (score != null) Text(score, color = Color.White, fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
}
