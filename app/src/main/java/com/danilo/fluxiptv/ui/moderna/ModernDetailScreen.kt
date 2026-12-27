package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.ForYou
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.Tmdb
import com.danilo.fluxiptv.data.XtreamApi
import com.danilo.fluxiptv.player.PlayerActivity
import com.danilo.fluxiptv.ui.CrossCatalog
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.knownQuality
import com.danilo.fluxiptv.ui.probeQuality
import com.danilo.fluxiptv.ui.Logo
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.PosterCard
import com.danilo.fluxiptv.ui.SeriesUi
import com.danilo.fluxiptv.ui.TrailerDialog
import com.danilo.fluxiptv.ui.VodLang
import com.danilo.fluxiptv.ui.WatchBar
import com.danilo.fluxiptv.ui.isWide
import com.danilo.fluxiptv.ui.navInset
import com.danilo.fluxiptv.ui.posterW

/** Lógica sin pantalla de la ficha y del buscador (se prueba aparte) */
object DetailModel {
    /** El episodio que toca: el que vas viendo, o el siguiente al último visto (el primero si no viste nada) */
    fun nextEpisode(seasons: Map<Int, List<XtreamApi.Episode>>, progress: Map<String, Float>): XtreamApi.Episode? {
        val all = seasons.toSortedMap().values.flatten()
        val last = all.indexOfLast { progress["ep:${it.id}"] != null }
        return when {
            all.isEmpty() -> null
            last < 0 -> all.first()
            progress["ep:${all[last].id}"] == 1f -> all.getOrNull(last + 1) ?: all[last]
            else -> all[last]
        }
    }

    private val epMark = Regex("(?i)^.*?(?:S\\d{1,2}\\s*E\\d{1,4}|\\b\\d{1,2}x\\d{2,3}\\b)")
    private val epPlain = Regex("(?i)^(episodio|episode|cap[ií]tulo|cap\\.?|ep\\.?)\\s*\\d+$")
    private val epEdges = charArrayOf(' ', '-', '–', ':', '·', '.', '|')

    /** «Episodio 3»: no es un nombre propio */
    fun plainEpisode(title: String) = epPlain.matches(title.trim())

    /**
     * Nombre del episodio sin repetir la serie ni la marca: «Harry Potter - S01E01 - Episodio 1» → «Episodio 1».
     * Si la lista no trae nombre propio, vale el de TMDB ([real]).
     */
    fun episodeTitle(show: String, raw: String, number: Int, real: String?): String {
        var s = raw.trim()
        if (epMark.containsMatchIn(s)) s = s.replaceFirst(epMark, "")
        else {
            s = s.replaceFirst(Regex("^0*$number\\s*[.\\-)]\\s+"), "")
            if (s.length > show.length && s.startsWith(show, ignoreCase = true) && s[show.length] in " -–:·|") s = s.substring(show.length)
        }
        s = s.trim(*epEdges)
        val plain = s.isEmpty() || plainEpisode(s)
        return when {
            !plain -> s
            real != null && real.isNotBlank() && !plainEpisode(real) -> real.trim()
            else -> "Episodio $number"
        }
    }

    fun movieLabel(progress: Float?): String = when {
        progress == null -> "▶  Ver ahora"
        progress >= 1f -> "▶  Ver de nuevo"
        else -> "▶  Continuar ${(progress * 100).toInt().coerceAtLeast(1)} %"
    }

    fun seriesLabel(ep: XtreamApi.Episode?, progress: Float?): String = when {
        ep == null -> "▶  Ver episodios"
        progress != null && progress < 1f -> "▶  Continuar T${ep.season} E${ep.number}"
        else -> "▶  T${ep.season} E${ep.number}"
    }

    fun facts(year: String?, rating: Double?, runtime: Int?, genres: List<String>): String = listOfNotNull(
        year?.takeIf { it.isNotBlank() },
        rating?.takeIf { it > 0 }?.let { String.format(java.util.Locale.US, "★ %.1f", it) },
        runtime?.takeIf { it > 0 }?.let { if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" },
        genres.take(2).joinToString(" · ").ifBlank { null },
    ).joinToString(" · ")

    /** Búsquedas recientes: la nueva primero, sin repetir, máximo [max]; se ignoran las de menos de 2 letras */
    fun pushRecent(list: List<String>, q: String, max: Int = 8): List<String> {
        val t = q.trim().lowercase()
        if (t.length < 2) return list
        return (listOf(t) + list.filter { it.lowercase() != t }).take(max)
    }
}

/** Ficha de película o serie: fondo a pantalla completa, datos, botones y (series) temporadas y episodios */
@Composable
fun ModernDetailScreen(vm: MainViewModel, s: Stream) {
    val series = s.kind == Kind.SERIES
    val ctx = LocalContext.current
    val wide = isWide()
    val meta by produceState(Tmdb.cached(s.name, series), s.name) { value = vm.meta(s.name, series) }
    val favIds by (if (series) vm.series else vm.movies).favIds.collectAsState()
    val own by remember(s.playlistId) { vm.progressOf(s.playlistId) }.collectAsState(emptyMap())
    val shared by vm.shared.collectAsState()
    val seriesUi by vm.seriesUi.collectAsState()
    val ready = (seriesUi as? SeriesUi.Ready)?.takeIf { series }
    val seasons = ready?.info?.seasons.orEmpty()
    val show = remember(s.name, meta) { yearName(s.name, meta?.year) }
    // los otros nombres del título («Dexter: Resurrection»): con ellos se juntan el avance y las versiones
    var linked by remember { mutableStateOf(0) }
    LaunchedEffect(s.name, meta?.tmdbId) {
        val id = meta?.tmdbId ?: return@LaunchedEffect
        if (com.danilo.fluxiptv.ui.SharedProgress.Alias.link(series, s.name, Tmdb.names(ctx, id, series))) linked++
    }
    // los episodios, por dónde vas en cualquier lista
    val progress = remember(own, shared, seasons, show, linked) {
        if (!series || shared === com.danilo.fluxiptv.ui.SharedProgress.EMPTY) own
        else {
            val m = HashMap(own)
            for (e in seasons.values.flatten()) {
                val k = "ep:${e.id}"
                val f = shared.last(s.playlistId, k, com.danilo.fluxiptv.ui.SharedProgress.episode(show, e.season, e.number), com.danilo.fluxiptv.ui.SharedProgress.durationMs(e.duration))?.frac
                if (f == null) m.remove(k) else m[k] = f
            }
            m
        }
    }
    val next = remember(seasons, progress) { DetailModel.nextEpisode(seasons, progress) }
    val playFocus = remember { FocusRequester() }
    // el mismo título en otras listas. Película: «Reproducir» usa la elegida (al llegar, la que se abrió).
    // Serie: elegir otra versión la abre desde esa lista (temporadas y episodios son de cada lista)
    var chosen by remember(s) { mutableStateOf(s) }
    // por nombre limpio: al cambiar de versión de una serie la fila no se vacía ni parpadea
    val versions by produceState(listOf(s), com.danilo.fluxiptv.ui.matchKey(s.name), s.kind, CrossCatalog.yearOf(s.name), linked) {
        // si el nombre no dice el año vale el de la ficha: «Moana» de 2026 no es la de 2016
        val year = if (CrossCatalog.yearOf(s.name) != null) null
            else kotlinx.coroutines.withTimeoutOrNull(4_000) { vm.meta(s.name, series) }?.year?.toIntOrNull()
        value = runCatching { CrossCatalog.versionsOf(vm, s, year) }.getOrDefault(listOf(s))
    }
    // tu idioma: las versiones que lo tienen; si este título no lo tiene (o eliges «Todos»), todas
    val want = VodLang.current
    val byLang = remember(versions) { VodLang.entries.associateWith { l -> versions.count { VodLang.rank(CrossCatalog.tagsOf(it), l) <= 1 } }.filterValues { it > 0 } }
    val lang = want?.takeIf { it in byLang }
    val shown = remember(versions, lang, chosen) {
        if (lang == null) versions
        else versions.filter { VodLang.rank(CrossCatalog.tagsOf(it), lang) <= 1 || it == chosen }.sortedBy { VodLang.rank(CrossCatalog.tagsOf(it), lang) }
    }
    var picked by remember(s) { mutableStateOf(false) }
    val chosenFrac = remember(shared, chosen, meta, linked) {
        shared.last(chosen.playlistId, "${chosen.kind}:${chosen.streamId}", com.danilo.fluxiptv.ui.SharedProgress.movie(yearName(chosen.name, meta?.year)),
            (meta?.runtime ?: 0) * 60_000L)?.frac
    }
    // película: parte en la versión de tu idioma, salvo que ya la vayas viendo o la hayas elegido tú
    LaunchedEffect(versions, lang) {
        if (series || picked || lang == null || vm.pickReturn != null || VodLang.rank(CrossCatalog.tagsOf(chosen), lang) == 0) return@LaunchedEffect
        if (vm.repo.progress.get(s.playlistId, vm.store.keyFor(vm.store.activeProfile, "${s.kind}:${s.streamId}")) != null) return@LaunchedEffect
        shown.firstOrNull { VodLang.rank(CrossCatalog.tagsOf(it), lang) <= 1 }?.let { chosen = it }
    }
    var person by remember(s) { mutableStateOf<Tmdb.Person?>(null) }
    person?.let { p -> PersonScreen(vm, p, onOpen = { person = null; vm.openFromDetail(it) }) { person = null } }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { playFocus.requestFocus() } }
    // la pantalla se desliza (reparto, "Más como esta"): en los botones se vuelve arriba para que se vea el
    // título (si no, al llegar o al volver de abajo el nombre quedaba fuera de la pantalla)
    val scroll = rememberScrollState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var season by remember(s.streamId) { mutableIntStateOf(-1) }
    val current = if (season in seasons.keys) season else next?.season ?: seasons.keys.minOrNull() ?: -1
    // las listas que solo traen «S01E02» o «Episodio 2»: nombre e imagen de cada episodio desde TMDB
    val needNames = remember(seasons, current) {
        seasons[current].orEmpty().any { it.image == null || DetailModel.plainEpisode(DetailModel.episodeTitle(s.name, it.title, it.number, null)) }
    }
    val epMeta by produceState<Map<Int, Tmdb.EpMeta>?>(null, current, s.name, needNames) {
        value = if (series && needNames && current >= 0) Tmdb.season(ctx, s.name, current) else null
    }
    val showName = remember(s.name) { Tmdb.cleanName(s.name).first }
    fun epTitle(e: XtreamApi.Episode) = DetailModel.episodeTitle(showName, e.title, e.number, epMeta?.get(e.number)?.name)
    // reparto con fotos; mientras llega (o sin fotos), los nombres que ya trae la ficha
    val cast by produceState(meta?.cast.orEmpty().map { Tmdb.Person(it, null, null) }, meta) {
        value = meta?.cast.orEmpty().map { Tmdb.Person(it, null, null) }
        meta?.tmdbId?.let { id -> Tmdb.cast(id, series).takeIf { it.isNotEmpty() }?.let { value = it } }
    }
    fun playEpisode(e: XtreamApi.Episode) {
        val eps = seasons[e.season].orEmpty()
        val p = vm.playlistOf(s) ?: return
        PlayerActivity.startQueue(
            ctx, p.id,
            titles = eps.map { "${s.name} · T${it.season}E${it.number} ${epTitle(it)}".trim() },
            urls = eps.map { XtreamApi.episodeUrl(vm.repo.resolvePlaylist(p, s.streamId), it.id, it.ext) },
            keys = eps.map { "ep:${it.id}" }, index = eps.indexOf(e).coerceAtLeast(0), logo = s.logo,
        )
    }
    fun markEpisodes(l: List<XtreamApi.Episode>, watched: Boolean) {
        vm.setWatched(l.map { MainViewModel.ToMark(s.playlistId, "ep:${it.id}", "${s.name} · T${it.season}E${it.number} ${epTitle(it)}".trim(),
            com.danilo.fluxiptv.ui.SharedProgress.durationMs(it.duration)) }, watched)
        android.widget.Toast.makeText(ctx, when {
            l.size > 1 -> if (watched) "Temporada marcada como vista" else "Temporada marcada como no vista"
            watched -> "Marcado como visto"
            else -> "Marcado como no visto"
        }, android.widget.Toast.LENGTH_SHORT).show()
    }
    // la saga de esta película, con las que tienes en alguna lista
    val saga by produceState<Pair<String, List<Pair<Tmdb.SagaPart, com.danilo.fluxiptv.ui.TitleGroup?>>>?>(null, meta?.tmdbId) {
        val id = meta?.tmdbId?.takeIf { !series } ?: return@produceState
        value = Tmdb.saga(id)?.let { g -> runCatching { g.name to CrossCatalog.sagaIn(vm, g) }.getOrNull() }
    }
    // más como esta, en todas las listas: lo que TMDB recomienda a quien vio esta
    val alike by produceState<List<com.danilo.fluxiptv.ui.TitleGroup>?>(null, meta?.tmdbId) {
        val id = meta?.tmdbId ?: return@produceState
        val mine = com.danilo.fluxiptv.ui.matchKey(s.name)
        value = runCatching { CrossCatalog.having(vm, s.kind, Tmdb.alike(id, series).filter { t -> t.names.none { com.danilo.fluxiptv.ui.matchKey(it) == mine } }, 20) }.getOrDefault(emptyList())
    }
    // sin TMDB (o si no trae nada): del mismo género, con la lógica de «Para ti» (sin pedir nada a internet)
    val similar by produceState(emptyList<Stream>(), s.streamId) {
        value = runCatching {
            val all = vm.repo.library.liteOfKind(s.playlistId, s.kind)
            val seed = all.filter { it.streamId == s.streamId }
            val ids = ForYou.pick(seed, all, setOf(s.streamId), 15)
            val found = vm.repo.library.listByIds(s.playlistId, s.kind, ids).associateBy { it.streamId }
            ids.mapNotNull { found[it] }
        }.getOrDefault(emptyList())
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF05070C)).softEnter()) {
        val heroH = if (wide) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(300.dp)
        Logo(meta?.backdrop ?: meta?.poster ?: s.logo, heroH, contentScale = ContentScale.Crop, wide = true)
        Box(heroH.background(Brush.horizontalGradient(listOf(Color(0xF205070C), Color(0x9905070C), Color(0x3305070C)))))
        Box(heroH.background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x8005070C), Color(0xFF05070C)))))
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(scroll)
                .padding(start = if (wide) 56.dp else 18.dp, end = if (wide) 40.dp else 18.dp, top = if (wide) 60.dp else 170.dp),
        ) {
            Text(meta?.title ?: com.danilo.fluxiptv.ui.VodName.of(s.name).title, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold,
                fontSize = if (wide) 34.sp else 26.sp, lineHeight = if (wide) 38.sp else 30.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 760.dp))
            val facts = DetailModel.facts(meta?.year, meta?.rating ?: s.rating?.toDoubleOrNull(), meta?.runtime.takeIf { !series },
                meta?.genres.orEmpty())
            if (facts.isNotEmpty()) Text(facts, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 15.sp,
                modifier = Modifier.padding(top = 6.dp))
            val overview = meta?.overview ?: ready?.info?.plot ?: s.plot
            Text(
                overview ?: if (vm.settings.value.tmdbKey.isBlank()) "Agrega tu clave gratuita de TMDB en Ajustes → Reproductor para ver sinopsis, pósters y tráileres." else "",
                color = if (overview != null) Color(0xDDFFFFFF) else ModernColors.TextDim, fontFamily = ModernFonts.Inter,
                fontSize = 15.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 12.dp).widthIn(max = 640.dp),
            )
            Spacer(Modifier.height(18.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.onFocusChanged {
                    // con una pausa: el desplazamiento propio del foco llega después y volvía a cortar el título
                    if (it.hasFocus) scope.launch { kotlinx.coroutines.delay(180); scroll.animateScrollTo(0) }
                },
            ) {
                val label = if (series) DetailModel.seriesLabel(next, next?.let { progress["ep:${it.id}"] })
                else DetailModel.movieLabel(chosenFrac)
                DetailButton(label, primary = true, modifier = Modifier.focusRequester(playFocus)) {
                    if (!series) PlayerActivity.startStream(ctx, chosen, chosen.categoryId) else next?.let { playEpisode(it) }
                }
                meta?.trailerKey?.let { k ->
                    var show by remember { mutableStateOf(false) }
                    DetailButton("Tráiler") { show = true }
                    if (show) TrailerDialog(k) { show = false }
                }
                val fav = s.streamId in favIds
                DetailButton(if (fav) "★  Favorito" else "☆  Favorito") { vm.toggleFavorite(s) { } }
                if (!series) DetailButton(if (chosenFrac == null) "Marcar vista" else if (chosenFrac == 1f) "✓  Vista" else "Marcar vista") {
                    vm.setWatched(listOf(MainViewModel.ToMark(chosen.playlistId, "${chosen.kind}:${chosen.streamId}", yearName(chosen.name, meta?.year), (meta?.runtime ?: 0) * 60_000L)), chosenFrac != 1f)
                }
            }
            if (versions.size > 1) {
                Header("Versiones")
                val names = remember(versions) { vm.playlists.value.orEmpty().associate { it.id to it.name } }
                if (byLang.any { it.value < versions.size }) Row(Modifier.padding(top = 2.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    fun choose(l: VodLang?) {
                        VodLang.choose(ctx, l)
                        if (l == null) return
                        val v = versions.minByOrNull { VodLang.rank(CrossCatalog.tagsOf(it), l) } ?: return
                        if (VodLang.rank(CrossCatalog.tagsOf(if (series) s else chosen), l) == 0) return
                        if (series) vm.openSeries(v) else { picked = true; chosen = v }
                    }
                    Pill("Todos (${versions.size})", lang == null) { choose(null) }
                    byLang.forEach { (l, n) -> Pill("${l.label} ($n)", lang == l) { choose(l) } }
                }
                LazyRow(Modifier.bleed(Bleed), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = Bleed, vertical = 4.dp)) {
                    items(shown, key = { "${it.playlistId}:${it.streamId}" }) { v ->
                        VersionCard(vm, v, names[v.playlistId] ?: "Lista",
                            selected = v.playlistId == chosen.playlistId && v.streamId == chosen.streamId) {
                            if (series) { if (v != s) vm.openSeries(v) } else { picked = true; chosen = v }
                            runCatching { playFocus.requestFocus() }
                        }
                    }
                }
            }
            saga?.let { (name, parts) ->
                Header("Saga · $name")
                LazyRow(Modifier.bleed(Bleed), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = Bleed, vertical = 6.dp)) {
                    items(parts.size, key = { it }) { i ->
                        val (p, g) = parts[i]
                        val here = g != null && g.sources.any { v -> versions.any { it.playlistId == v.playlistId && it.streamId == v.streamId } } &&
                            CrossCatalog.sameYear(p.title.year, meta?.year?.toIntOrNull())
                        SagaPoster(vm, p, g, here) { vm.openFromDetail(it) }
                    }
                }
            }
            if (series) {
                Spacer(Modifier.height(26.dp))
                when (val u = seriesUi) {
                    SeriesUi.Loading -> SkeletonRow(if (wide) 260.dp else 210.dp, if (wide) 146.dp else 118.dp, count = 4, shape = RoundedCornerShape(14.dp))
                    is SeriesUi.Error -> Text(u.msg, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter)
                    is SeriesUi.Ready -> if (seasons.isEmpty()) Text("Esta serie no tiene episodios", color = ModernColors.TextDim, fontFamily = ModernFonts.Inter)
                    else {
                        LazyRow(Modifier.bleed(Bleed), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = Bleed, vertical = 4.dp)) {
                            items(seasons.keys.sorted()) { n -> Pill("Temporada $n", n == current) { season = n } }
                            item(key = "mark") {
                                val all = seasons[current].orEmpty()
                                val done = all.isNotEmpty() && all.all { progress["ep:${it.id}"] == 1f }
                                Pill(if (done) "✓ Vista" else "Marcar vista", false) { season = current; markEpisodes(all, !done) }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        val eps = seasons[current].orEmpty()
                        val epState = remember(current) {
                            androidx.compose.foundation.lazy.LazyListState(eps.indexOfFirst { it.id == next?.id }.coerceAtLeast(0))
                        }
                        LazyRow(Modifier.bleed(Bleed), state = epState, horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = Bleed, vertical = 8.dp)) {
                            items(eps, key = { it.id }) { e ->
                                EpisodeCard(e, epTitle(e), e.image ?: epMeta?.get(e.number)?.still ?: meta?.backdrop ?: s.logo,
                                    progress["ep:${e.id}"], wide,
                                    fresh = com.danilo.fluxiptv.data.NewEpisodes.code(e.season, e.number) > vm.freshAfter,
                                    onLong = { markEpisodes(listOf(e), progress["ep:${e.id}"] != 1f) }) { playEpisode(e) }
                            }
                        }
                        Text("Mantén OK en un episodio para marcarlo como visto o no visto", color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                }
            }
            if (cast.isNotEmpty()) {
                Header("Reparto")
                // OK en una foto: lo que tienes de esa persona. Sin ficha de TMDB no se elige nada y el control pasa de
                // largo; si es lo último de la pantalla, toma el foco para poder verlo
                val last = similar.isEmpty() && alike.isNullOrEmpty() && cast.none { it.id != null }
                var on by remember { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth().then(if (last) Modifier.onFocusChanged { on = it.isFocused }.focusable() else Modifier)
                        .then(if (wide) Modifier else Modifier.horizontalScroll(rememberScrollState())),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) { cast.take(8).forEach { p -> CastFace(p, bright = on, onClick = p.id?.let { { person = p } }) } }
            }
            alike?.takeIf { it.isNotEmpty() }?.let { l ->
                Header("Más como esta")
                LazyRow(Modifier.bleed(Bleed), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = Bleed, vertical = 8.dp)) {
                    items(l.size, key = { it }) { i -> com.danilo.fluxiptv.ui.TitlePoster(vm, l[i]) { vm.openFromDetail(l[i]) } }
                }
            }
            if (alike.isNullOrEmpty() && similar.isNotEmpty() && (alike != null || meta?.tmdbId == null)) {
                Header("Más como esta")
                LazyRow(Modifier.bleed(Bleed), horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = Bleed, vertical = 8.dp)) {
                    items(similar, key = { it.streamId }) { m ->
                        PosterCard(m, m.streamId in favIds, own["${m.kind}:${m.streamId}"],
                            onOpen = { if (series) vm.openSeries(it) else vm.openMovie(it) }, onFav = { vm.toggleFavorite(it) { } },
                            modifier = Modifier.width(posterW()))
                    }
                }
            }
            Spacer(Modifier.height(navInset() + 24.dp))
        }
    }
}

/** El nombre con su año si la lista no lo dice: así «Moana» de 2026 no hereda lo visto de la de 2016 */
internal fun yearName(name: String, year: String?): String =
    if (CrossCatalog.yearOf(name) != null || year?.toIntOrNull() == null) name else "$name ($year)"

/** Lo que las filas se salen por los lados para que la tarjeta con foco no se corte */
private val Bleed = 16.dp

/** Foto redonda; sin foto, las iniciales */
@Composable
internal fun PersonPhoto(p: Tmdb.Person, size: androidx.compose.ui.unit.Dp) {
    val ctx = LocalContext.current
    Box(Modifier.size(size).background(Neon.Soft, CircleShape), contentAlignment = Alignment.Center) {
        if (p.photo == null) Text(com.danilo.fluxiptv.data.MatchArt.initials(p.name), color = Neon.Cyan, fontFamily = ModernFonts.Inter,
            fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
        else {
            // redonda desde la carga: recortarla en cada cuadro le cuesta a la Mi Box
            val req = remember(p.photo) {
                coil.request.ImageRequest.Builder(ctx).data(p.photo).size(160).transformations(coil.transform.CircleCropTransformation()).build()
            }
            coil.compose.AsyncImage(req, p.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** Foto redonda, nombre y personaje; sin foto, las iniciales */
@Composable
private fun CastFace(p: Tmdb.Person, bright: Boolean, onClick: (() -> Unit)?) {
    if (onClick == null) CastBody(p, bright)
    else FocusBox(onClick = onClick, shape = RoundedCornerShape(14.dp), scaleOnFocus = 1.06f) { f -> CastBody(p, bright || f) }
}

@Composable
private fun CastBody(p: Tmdb.Person, bright: Boolean) {
    Column(Modifier.width(94.dp).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PersonPhoto(p, 72.dp)
        Text(p.name, color = if (bright) Color.White else Color(0xDDFFFFFF), fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Medium,
            fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        p.role?.let {
            Text(it, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Header(t: String) = Text(t.uppercase(), color = ModernColors.TextDim, fontFamily = ModernFonts.Inter,
    fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 1.sp, modifier = Modifier.padding(top = 26.dp, bottom = 6.dp))

/** Botón en píldora: con el foco se pinta blanco con texto oscuro */
@Composable
internal fun DetailButton(text: String, primary: Boolean = false, modifier: Modifier = Modifier, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    // en el celular no hay foco: el botón principal va siempre blanco
    val solid = primary && !isWide()
    FocusBox(onClick = onClick, onLongClick = onLong, shape = shape, modifier = modifier) { focused ->
        val f = focused || solid
        Text(
            text, color = if (f) ModernColors.OnFocused else Color.White, fontFamily = ModernFonts.Inter,
            fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1,
            modifier = Modifier.clip(shape)
                .background(if (f) ModernColors.SurfaceFocused else if (primary) Color(0x40FFFFFF) else Color(0x24FFFFFF))
                .padding(horizontal = 22.dp, vertical = 12.dp),
        )
    }
}

/** Una versión de la película: lista, calidad (se lee del archivo si el nombre no la dice) e idioma */
@Composable
private fun VersionCard(vm: MainViewModel, v: Stream, list: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    // de una serie no hay un archivo que leer: solo la calidad que diga el nombre
    val q by produceState(knownQuality(v), v.playlistId, v.streamId) {
        if (v.kind == Kind.MOVIE) probeQuality(vm, v)?.let { value = it }
    }
    val tags = remember(v) { CrossCatalog.tagsOf(v) }
    FocusBox(onClick = onClick, shape = shape) { focused ->
        val fg = if (focused) ModernColors.OnFocused else Color.White
        Column(
            Modifier.widthIn(min = 150.dp, max = 240.dp).clip(shape)
                .background(if (focused) ModernColors.SurfaceFocused else if (selected) Color(0x40FFFFFF) else Color(0x1AFFFFFF))
                .then(if (selected && !focused) Modifier.border(2.dp, ModernColors.Accent, shape) else Modifier)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selected) Text("✓ ", color = if (focused) fg else ModernColors.Accent, fontFamily = ModernFonts.Inter,
                    fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(list, color = fg, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                q?.let {
                    Text(it, color = fg, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp,
                        modifier = Modifier.padding(start = 8.dp).border(1.5.dp, fg.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp))
                }
            }
            Text(tags.joinToString(" · ").ifEmpty { v.name }, color = if (focused) fg.copy(alpha = 0.75f) else ModernColors.TextDim,
                fontFamily = ModernFonts.Inter, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp))
        }
    }
}

@Composable
private fun EpisodeCard(e: XtreamApi.Episode, title: String, image: String?, progress: Float?, wide: Boolean, fresh: Boolean, onLong: () -> Unit, onClick: () -> Unit) {
    val w = if (wide) 260.dp else 210.dp
    val shape = RoundedCornerShape(14.dp)
    FocusBox(onClick = onClick, onLongClick = onLong, shape = shape, scaleOnFocus = 1.05f, modifier = Modifier.width(w)) { f ->
        Column {
            Box(Modifier.fillMaxWidth().height(w * 9 / 16).clip(shape).background(ModernColors.Surface)) {
                Logo(image, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (fresh && progress == null) com.danilo.fluxiptv.ui.NewEpBadge("Nuevo", Modifier.align(Alignment.TopStart).padding(8.dp))
                if (progress == 1f) {
                    Box(Modifier.fillMaxSize().background(Color(0x88000000)))
                    Text("✓ Visto", color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color(0xAA000000), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp))
                } else if (progress != null) WatchBar(progress, Modifier.align(Alignment.BottomStart))
            }
            Text(if (DetailModel.plainEpisode(title)) title else "${e.number}. $title", color = if (f) Color.White else Color(0xDDFFFFFF), fontFamily = ModernFonts.Inter,
                fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp, start = 2.dp))
            e.duration?.takeIf { d -> d.any { it in '1'..'9' } }?.let {
                Text(it, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 12.sp, modifier = Modifier.padding(start = 2.dp))
            }
        }
    }
}
