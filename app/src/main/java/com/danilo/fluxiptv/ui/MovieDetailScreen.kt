package com.danilo.fluxiptv.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.Tmdb
import com.danilo.fluxiptv.player.PlayerActivity

/** Ficha de película: fondo, póster, sinopsis, reparto, tráiler y botones de ver / favorito */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MovieDetailScreen(vm: MainViewModel, s: Stream) {
    val ctx = LocalContext.current
    val meta by produceState(Tmdb.cached(s.name, false), s.name) { value = vm.meta(s.name, false) }
    val favIds by vm.movies.favIds.collectAsState()
    // avance guardado en la lista de ESTA película (puede venir de otra lista, elegida en "¿Dónde verla?")
    val progress by remember(s.playlistId) { vm.progressOf(s.playlistId) }.collectAsState(emptyMap())
    val progressKeys = remember(progress) { progress.filterValues { it < 1f }.keys }
    val key = "${s.kind}:${s.streamId}"
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
    val wide = isWide()

    Box(Modifier.fillMaxSize()) {
        // fondo
        Logo(meta?.backdrop ?: s.logo, Modifier.fillMaxWidth().height(if (wide) 420.dp else 260.dp), contentScale = ContentScale.Crop)
        Box(
            Modifier.fillMaxWidth().height(if (wide) 420.dp else 260.dp)
                .background(Brush.verticalGradient(listOf(Color(0x6605060A), Color(0xFF05060A))))
        )
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = if (wide) 120.dp else 110.dp, bottom = navInset()),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Box(Modifier.width(if (wide) 170.dp else 120.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp))) {
                    Logo(meta?.poster ?: s.logo, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, fallback = s.name)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(meta?.title ?: s.name, color = Color.White, fontSize = if (wide) 30.sp else 22.sp, fontWeight = FontWeight.Black)
                    val info = listOfNotNull(
                        meta?.year,
                        meta?.runtime?.let { "${it / 60} h ${it % 60} min" },
                        (meta?.rating ?: s.rating?.toDoubleOrNull())?.let { "★ %.1f".format(it) },
                    ).joinToString("  ·  ")
                    if (info.isNotEmpty()) Text(info, color = FluxColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    meta?.genres?.takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" · "), color = FluxColors.TextDim, fontSize = 13.sp) }
                }
            }
            Spacer(Modifier.height(16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TvButton(
                    onClick = { PlayerActivity.startStream(ctx, s, s.categoryId) },
                    modifier = Modifier.focusRequester(playFocus),
                ) { Text(if (key in progressKeys) "▶  Continuar" else "▶  Ver ahora", fontWeight = FontWeight.Bold) }
                meta?.trailerKey?.let { k ->
                    var showTrailer by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                    TvButton(onClick = { showTrailer = true }) { Text("🎞  Tráiler") }
                    if (showTrailer) TrailerDialog(k) { showTrailer = false }   // se ve dentro de la app
                }
                TvButton(onClick = { vm.toggleFavorite(s) { } }) {
                    Text(if (s.streamId in favIds) "★  En favoritos" else "☆  Agregar a favoritos")
                }
            }
            Spacer(Modifier.height(16.dp))
            val overview = meta?.overview ?: s.plot
            if (overview != null) Text(overview, color = FluxColors.Text, fontSize = 15.sp, lineHeight = 22.sp)
            else if (vm.settings.value.tmdbKey.isBlank()) Text(
                "Tip: agrega tu clave gratuita de TMDB en Ajustes para ver sinopsis, pósters y tráileres.",
                color = FluxColors.TextDim, fontSize = 13.sp,
            )
            meta?.cast?.takeIf { it.isNotEmpty() }?.let {
                Spacer(Modifier.height(14.dp))
                Text("Reparto", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(it.joinToString(", "), color = FluxColors.TextDim, fontSize = 13.sp)
            }
        }
    }
}
