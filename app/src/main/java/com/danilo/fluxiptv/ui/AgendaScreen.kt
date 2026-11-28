package com.danilo.fluxiptv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.AgendaItem
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.ProgramHit
import com.danilo.fluxiptv.data.Reminder
import com.danilo.fluxiptv.data.Reminders
import com.danilo.fluxiptv.player.Variants
import com.danilo.fluxiptv.player.PlayerActivity
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.launch

/** Detalle de un partido: canales para verlo, recordatorio y grabar (también se abre desde el Inicio) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MatchDialog(vm: MainViewModel, m: AgendaItem, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val askNotif = rememberNotificationPermission()
    val t = System.currentTimeMillis()
    val live = m.start <= t && m.stop > t
    val first = bestChannel(m)
    val remTick by Reminders.changes.collectAsState()
    val hasRem = remember(remTick) { Reminders.has(ctx, first.program.playlistId, first.sStreamId, m.start) }

    fun play(h: ProgramHit) {
        scope.launch {
            val s = vm.repo.library.listByIds(h.program.playlistId, Kind.LIVE, listOf(h.sStreamId)).firstOrNull()
            if (s != null) PlayerActivity.startStream(ctx, s, s.categoryId)
        }
        onClose()
    }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = FluxColors.Surface,
        title = { Text(m.title, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text("${dayLabel(m.start)} ${hhmm(m.start)} - ${hhmm(m.stop)}", color = FluxColors.Accent, fontSize = 13.sp)
                if (hasRem) Text("🔔 Te avisaremos ${Reminders.LEAD_MIN} min antes", color = FluxColors.Good, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Text(if (live) "Ver ahora en:" else "Se transmite en:", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                // canales de varias listas (Tu equipo): agrupados por lista, la que está en uso primero
                val byList = m.channels.groupBy { it.program.playlistId }
                byList.forEach { (pid, chans) ->
                    if (byList.size > 1) Text(vm.playlistName(pid), color = FluxColors.Accent, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
                    // un renglón por canal; sus versiones (4K/FHD/HD/op2) como botones, la mejor primero
                    chans.sortedByDescending { channelScore(it) }.groupBy { Variants.base(it.sName) }.values
                        .take(if (byList.size > 1) 10 else 20).forEach { versions ->
                        val sorted = versions.sortedByDescending { Variants.rank(it.sName) }
                        val base = channelName(sorted.first().sName)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(bottom = 6.dp)) {
                            if (sorted.size == 1) TvButton(onClick = { play(sorted.first()) }) { Text("${sorted.first().sNum} · ${sorted.first().sName}", fontSize = 13.sp) }
                            else {
                                Text(base, color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(end = 4.dp))
                                sorted.forEach { h -> TvButton(onClick = { play(h) }) { Text(versionLabel(h.sName), fontSize = 13.sp) } }
                            }
                            // de dónde salió el canal (página, FotMob, canal-evento, guía o canal probable)
                            Text(sorted.map { sourceLabel(it) }.distinct().joinToString(" · "), color = FluxColors.TextDim, fontSize = 11.sp,
                                modifier = Modifier.align(androidx.compose.ui.Alignment.CenterVertically))
                        }
                    }
                }
                // la descripción de la guía (la de la página solo repite la fuente, que ya sale en cada canal)
                first.program.desc?.takeIf { first.program.channelEpgId != com.danilo.fluxiptv.data.Agenda.WEB_EPG }
                    ?.let { Spacer(Modifier.height(10.dp)); Text(it, color = FluxColors.TextDim, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            Row {
                RecordButton(first.program.playlistId, first.sStreamId, first.sName, m.title, m.start, m.stop)
                if (!live) TvButton(onClick = {
                    askNotif()
                    Reminders.toggle(ctx, Reminder(first.program.playlistId, first.sStreamId, first.sCategoryId, m.start, m.title, first.sName))
                }) { Text(if (hasRem) "Quitar aviso" else "🔔 Recordarme") }
            }
        },
        dismissButton = { TvButton(onClick = onClose) { Text("Cerrar") } },
    )
}

private val eventTimeRx = Regex("\\d{1,2}[/.]\\d{1,2}(?:[/.]\\d{2,4})?\\s*[-|,·]?\\s*\\d{1,2}[:h]\\d{2}")

/** Nombre del canal sin la fecha/hora de los canales-evento ni marcas de calidad, para mostrar */
private fun channelName(name: String): String =
    Variants.base(name.replace(eventTimeRx, " ")).split(' ').joinToString(" ") { w -> w.lowercase().replaceFirstChar { it.uppercase() } }.ifBlank { name }

/** Lo que distingue a una versión del canal: "D.SPORTS 1 *HD | op2" -> "HD op2" */
private fun versionLabel(name: String): String {
    val base = Variants.base(name).split(' ').toSet()
    return name.uppercase().split(com.danilo.fluxiptv.data.Rx.versionSplit).filter { it.isNotEmpty() && it !in base }
        .joinToString(" ") { if (it.startsWith("OP")) it.lowercase() else it }.ifEmpty { "Ver" }
}

// países que no son Chile, al principio o al final del nombre ("ESPN 4 CO", "AR: TNT SPORTS")
private val otherCountryRx = Regex("(^|\\s)(AR|ARG|MX|MEX|CO|COL|PE|PER|UY|URU|UR|EC|VE|BO|PY|BR|US|USA|ES|ESP|SP|UK|CA|PT|DE|IT|FR)(\\s|$)")
private val opRx = Regex("(?i)\\bop\\s*\\d")
private val chileRx = Regex("(^|\\s)(CL|CHI|CHILE)(\\s|$)")

/**
 * Qué tan buena es una señal para ver el partido: la de Chile primero (la de otro país puede tener
 * otro partido o publicidad bloqueada), luego las confirmadas por la página y por calidad: FHD
 * antes que 4K (pesa menos y se corta menos), op2/op3 al final.
 */
internal fun channelScore(h: ProgramHit): Int {
    val b = Variants.base(h.sName)
    var sc = 0
    if (chileRx.containsMatchIn(b)) sc += 100 else if (!otherCountryRx.containsMatchIn(b)) sc += 50
    if (h.program.channelEpgId == com.danilo.fluxiptv.data.Agenda.WEB_EPG) sc += 20
    sc += when (Variants.rank(h.sName)) { 3 -> 8; 4 -> 6; 2 -> 4; else -> 0 }
    if (opRx.containsMatchIn(h.sName)) sc -= 3
    return sc
}

/** De dónde sacó la app que el partido va por este canal */
internal fun sourceLabel(h: ProgramHit): String = when (h.program.channelEpgId) {
    com.danilo.fluxiptv.data.Agenda.EVENT_EPG -> "canal del evento"
    com.danilo.fluxiptv.data.Agenda.WEB_EPG -> h.program.desc?.split(" · ")?.lastOrNull { it.startsWith("según") || it.startsWith("canal probable") }
        ?.let { if (it.startsWith("canal probable")) "canal probable (TNT da los de NBC)" else it } ?: "según la página de partidos"
    else -> "según la guía"
}

/** La mejor señal del partido (la que abre OK) */
internal fun bestChannel(m: AgendaItem): ProgramHit = m.channels.maxBy { channelScore(it) }

/** Canal de un partido de tu equipo: el mejor de la lista en uso; si ahí no está, el mejor de las otras */
internal fun teamChannel(m: AgendaItem, activeId: Long?): ProgramHit =
    m.channels.filter { it.program.playlistId == activeId }.maxByOrNull { channelScore(it) } ?: bestChannel(m)
