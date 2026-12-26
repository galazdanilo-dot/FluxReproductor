package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import com.danilo.fluxiptv.ui.CrossCatalog
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.TitleGroup
import com.danilo.fluxiptv.ui.TitlePoster
import com.danilo.fluxiptv.ui.isWide

/** Alguien del reparto: todo lo suyo que está en tus listas, lo más conocido primero */
@Composable
fun PersonScreen(vm: MainViewModel, p: Tmdb.Person, onOpen: (TitleGroup) -> Unit, onClose: () -> Unit) {
    // null = buscando
    val found by produceState<List<TitleGroup>?>(null, p.id) {
        value = try { CrossCatalog.ofPerson(vm, Tmdb.titlesOf(p.id ?: 0L)) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val wide = isWide()
        val first = remember { FocusRequester() }
        Column(Modifier.fillMaxSize().background(Backdrop.BLUE.bottom).padding(horizontal = if (wide) 44.dp else 16.dp).padding(top = 22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PersonPhoto(p, 72.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    PageTitle(p.name)
                    PageNote(when (val n = found?.size) { null -> "Buscando en tus listas…"; 0 -> ""; 1 -> "1 título en tus listas"; else -> "$n títulos en tus listas" })
                }
            }
            val all = found
            if (all != null && all.isEmpty()) Text("No encontré nada más suyo en tus listas. Atrás para volver.", color = ModernColors.TextDim,
                fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 20.dp))
            if (!all.isNullOrEmpty()) {
                LaunchedEffect(Unit) { kotlinx.coroutines.delay(150); runCatching { first.requestFocus() } }
                LazyVerticalGrid(GridCells.Adaptive(124.dp), Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(Kind.MOVIE to "Películas", Kind.SERIES to "Series").forEach { (kind, title) ->
                        val l = all.filter { it.kind == kind }
                        if (l.isEmpty()) return@forEach
                        item(key = "h_$kind", span = { GridItemSpan(maxLineSpan) }) {
                            Text("$title (${l.size})".uppercase(), color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 13.sp, letterSpacing = 1.sp)
                        }
                        items(l.size, key = { "${kind}_$it" }) { i ->
                            val g = l[i]
                            Box { TitlePoster(vm, g, if (g === all[0]) Modifier.focusRequester(first) else Modifier) { onOpen(g) } }
                        }
                    }
                }
            }
        }
    }
}
