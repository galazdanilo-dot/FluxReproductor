package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Tmdb
import com.danilo.fluxiptv.data.VodFilter
import com.danilo.fluxiptv.ui.CrossCatalog
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.TitleGroup
import com.danilo.fluxiptv.ui.TitlePoster
import com.danilo.fluxiptv.ui.isWide
import androidx.compose.foundation.lazy.items as rowItems

/** Lo elegido en Filtrar y lo encontrado: al volver de una ficha todo sigue igual */
class FilterState(series: Boolean) {
    var filter by mutableStateOf(VodFilter(series))
    var open by mutableStateOf(false)
    /** null = buscando */
    var found by mutableStateOf<List<TitleGroup>?>(null)
    var foundFor: VodFilter? = null
    var failed by mutableStateOf(false)
    /** el póster que se abrió */
    var at = -1

    companion object {
        private val movies = FilterState(false)
        private val shows = FilterState(true)
        fun of(series: Boolean) = if (series) shows else movies
    }
}

/** Películas o series de todas tus listas por género, año y nota */
@Composable
fun FilterScreen(vm: MainViewModel, st: FilterState) {
    val f = st.filter
    LaunchedEffect(f) {
        if (st.foundFor == f && st.found != null) return@LaunchedEffect
        st.found = null; st.failed = false; st.at = -1
        kotlinx.coroutines.delay(350)   // pasando de una opción a otra no se consulta cada una
        val titles = Tmdb.discover(f)
        st.failed = titles == null
        st.found = try { CrossCatalog.having(vm, if (f.series) Kind.SERIES else Kind.MOVIE, titles.orEmpty(), 150) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        // si no se pudo consultar, la próxima vez se intenta de nuevo
        st.foundFor = f.takeIf { titles != null }
    }
    Dialog(onDismissRequest = { st.open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val wide = isWide()
        val pad = if (wide) 44.dp else 16.dp
        val first = remember { FocusRequester() }
        val back = remember { FocusRequester() }
        val grid = rememberLazyGridState(if (st.at >= 0) st.at + HEAD else 0)
        LaunchedEffect(Unit) {
            val to = if (st.at >= 0 && !st.found.isNullOrEmpty()) back else first
            repeat(10) { kotlinx.coroutines.delay(100); if (runCatching { to.requestFocus() }.isSuccess) return@LaunchedEffect }
        }
        val years = remember { VodFilter.years(java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)) }
        Column(Modifier.fillMaxSize().background(Backdrop.BLUE.bottom)) {
            LazyVerticalGrid(GridCells.Adaptive(124.dp), Modifier.fillMaxSize(), state = grid,
                contentPadding = PaddingValues(start = pad, end = pad, top = 22.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "t", span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        PageTitle(if (f.series) "Filtrar series" else "Filtrar películas")
                        PageNote(when (val n = st.found?.size) {
                            null -> "Buscando en todas tus listas…"
                            0 -> if (st.failed) "No se pudo consultar. Revisa la conexión y la clave de TMDB en Ajustes." else "Ninguna de tus listas tiene algo así. Prueba con menos filtros."
                            1 -> "1 título en tus listas"
                            else -> if (n >= 150) "Los 150 más conocidos en tus listas" else "$n títulos en tus listas, lo más conocido primero"
                        })
                    }
                }
                fun <T> options(key: String, label: String, all: List<Pair<T, String>>, chosen: T?, focusFirst: Boolean = false, pick: (T?) -> Unit) {
                    item(key = key, span = { GridItemSpan(maxLineSpan) }) {
                        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 14.sp, modifier = Modifier.width(66.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 3.dp)) {
                                item { Box(if (focusFirst) Modifier.focusRequester(first) else Modifier) { Pill("Todos", chosen == null) { pick(null) } } }
                                rowItems(all) { (v, t) -> Pill(t, v == chosen) { pick(if (v == chosen) null else v) } }
                            }
                        }
                    }
                }
                options("g", "Género", if (f.series) VodFilter.SERIES_GENRES else VodFilter.MOVIE_GENRES, f.genre, focusFirst = true) { st.filter = f.copy(genre = it) }
                options("y", "Año", years.map { it.second to it.first }, f.years) { st.filter = f.copy(years = it) }
                options("v", "Nota", VodFilter.VOTES.map { it to "$it o más" }, f.minVote) { st.filter = f.copy(minVote = it) }
                val l = st.found.orEmpty()
                items(l.size, key = { "p$it" }) { i ->
                    TitlePoster(vm, l[i], if (i == st.at) Modifier.focusRequester(back) else Modifier) { st.at = i; CrossCatalog.openTitle(vm, l[i]) }
                }
            }
        }
    }
}

/** Lo que va antes de los pósters: el título y las tres filas de opciones */
private const val HEAD = 4
