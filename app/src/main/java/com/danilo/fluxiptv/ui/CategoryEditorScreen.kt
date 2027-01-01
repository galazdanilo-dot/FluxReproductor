package com.danilo.fluxiptv.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Kind

/** Ocultar / mostrar y reordenar categorías de la lista activa */
@Composable
fun CategoryEditorScreen(vm: MainViewModel, onClose: () -> Unit) {
    val tick by vm.store.changes.collectAsState()
    var kind by remember { mutableStateOf(Kind.LIVE) }
    val browse = when (kind) { Kind.LIVE -> vm.live; Kind.MOVIE -> vm.movies; else -> vm.series }
    val raw by browse.rawCategories.collectAsState()
    // en películas y series, la lista de donde salen
    val source by browse.source.collectAsState()
    val p = source

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            TvIconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text("Organizar categorías", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("👁 ocultar · ▲▼ ordenar · 🔒 bloquear con PIN", color = FluxColors.TextDim, fontSize = 12.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("TV en vivo", kind == Kind.LIVE) { kind = Kind.LIVE }
            Chip("Películas", kind == Kind.MOVIE) { kind = Kind.MOVIE }
            Chip("Series", kind == Kind.SERIES) { kind = Kind.SERIES }
        }
        Spacer(Modifier.height(10.dp))
        if (p == null) return@Column

        // se recalcula al cambiar algo en el almacén (tick)
        val list = remember(raw, tick, kind, p.id) { vm.store.arrange(p.id, kind, raw, includeHidden = true) }
        val hidden = remember(tick, kind, p.id) { vm.store.hidden(p.id, kind) }
        val lockedSet = remember(tick, kind, p.id) { vm.store.locked(p.id, kind) }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Ocultar todas", false) { list.forEach { vm.store.setHidden(p.id, kind, it.categoryId, true) } }
            Chip("Mostrar todas / restablecer", false) { vm.store.resetCategories(p.id, kind) }
        }
        Text("${list.size - hidden.count { id -> list.any { it.categoryId == id } }} de ${list.size} visibles",
            color = FluxColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, start = 4.dp))

        LazyColumn(
            contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(list, key = { _, c -> c.categoryId }) { i, c ->
                val isHidden = c.categoryId in hidden
                val shape = RoundedCornerShape(14.dp)
                Row(
                    Modifier.fillMaxWidth().glass(shape).padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        c.name, color = if (isHidden) FluxColors.TextDim.copy(alpha = 0.5f) else Color.White,
                        fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    TvIconButton(onClick = { move(vm, p.id, kind, list.map { it.categoryId }, i, -1) }, enabled = i > 0) {
                        Icon(Icons.Default.KeyboardArrowUp, "Subir", tint = if (i > 0) Color.White else FluxColors.TextDim)
                    }
                    TvIconButton(onClick = { move(vm, p.id, kind, list.map { it.categoryId }, i, +1) }, enabled = i < list.size - 1) {
                        Icon(Icons.Default.KeyboardArrowDown, "Bajar", tint = if (i < list.size - 1) Color.White else FluxColors.TextDim)
                    }
                    val isLocked = c.categoryId in lockedSet
                    TvIconButton(onClick = {
                        // cambiar candados exige el PIN (o crearlo la primera vez)
                        if (vm.store.unlocked && vm.store.hasPin()) vm.store.setLocked(p.id, kind, c.categoryId, !isLocked)
                        else vm.requirePin { vm.store.setLocked(p.id, kind, c.categoryId, !isLocked) }
                    }) {
                        Icon(
                            if (isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                            if (isLocked) "Desbloquear" else "Bloquear con PIN",
                            tint = if (isLocked) FluxColors.Live else FluxColors.TextDim,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    TvIconButton(onClick = { vm.store.setHidden(p.id, kind, c.categoryId, !isHidden) }) {
                        Icon(
                            if (isHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            if (isHidden) "Mostrar" else "Ocultar",
                            tint = if (isHidden) FluxColors.TextDim else FluxColors.Accent,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.width(2.dp))
                }
            }
        }
    }
}

private fun move(vm: MainViewModel, pid: Long, kind: String, ids: List<String>, i: Int, delta: Int) {
    val j = i + delta
    if (j !in ids.indices) return
    val m = ids.toMutableList()
    val t = m[i]; m[i] = m[j]; m[j] = t
    vm.store.setOrder(pid, kind, m)
}
