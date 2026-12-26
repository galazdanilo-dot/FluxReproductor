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

private val eventTimeRx = Regex("\\d{1,2}[/.]\\d{1,2}(?:[/.]\\d{2,4})?\\s*[-|,·]?\\s*\\d{1,2}[:h]\\d{2}")

// «12:00 ◘ Everton vs. Sunderland ◘ Premier League ◘»: la hora ya sale en la ficha y el ◘ se veía como un cuadro vacío
private val startTimeRx = Regex("^\\s*\\d{1,2}:\\d{2}\\s*(?=[◘|-])")
private val boxRx = Regex("\\s*[◘|]*◘[◘|]*\\s*")

/** Nombre del canal sin la fecha/hora de los canales-evento ni marcas de calidad, para mostrar */
internal fun channelName(name: String): String =
    Variants.base(tidyChannel(name).replace(eventTimeRx, " ").replace(startTimeRx, "").replace(boxRx, " · ").trim(' ', '·')).split(' ').joinToString(" ") { w -> if (w.uppercase() in INITIALS) w.uppercase() else w.lowercase().replaceFirstChar { it.uppercase() } }.ifBlank { name }

/** Como [channelName], pero un canal-evento lleva el partido en el nombre y al lado del partido no dice nada nuevo */
internal fun matchChannelName(name: String): String = if (eventNameRx.containsMatchIn(name)) "Canal del evento" else channelName(name)
private val eventNameRx = Regex("(?i)\\s(vs?\\.?|@)\\s")

private val INITIALS = setOf("ESPN", "TNT", "TUDN", "TVN", "HBO", "DAZN", "TV", "CDF", "CDO", "CHV", "UCV", "CNN", "BBC", "NBA", "NFL", "MLB", "UFC", "WWE", "TYC", "FCL",
    "CL", "AR", "MX", "PE", "CO", "UY", "US", "UK", "USA", "F1", "T13", "TVU", "NBC", "CBS", "ABC", "RCN", "VTV", "RTVE", "TVE", "LFP")

/** Los botones de las versiones de un canal: la que no dice su calidad, «Normal» si hay más de una */
internal fun versionLabels(names: List<String>): List<String> =
    names.map { versionLabel(it) }.map { if (it == "Ver" && names.size > 1) "Normal" else it }

/** Lo que distingue a una versión del canal: "D.SPORTS 1 *HD | op2" -> "HD op2" */
internal fun versionLabel(name0: String): String {
    // la fecha y hora de los canales-evento no es una versión («06/12 18:00 TNT…» decía «06 12»)
    val name = tidyChannel(name0).replace(eventTimeRx, " ")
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
    // el que viene de la página de otro país es de ese país aunque el nombre no lo diga («ESPN FHD» en la categoría Brasil)
    val abroad = h.program.channelEpgId == com.danilo.fluxiptv.data.Agenda.WEB_EPG && h.program.desc?.contains("según la página de") == true &&
        // en el idioma que pediste vale como uno de aquí: la página lo confirma y la guía de una lista puede estar mal
        (MatchLang.current == null || MatchLang.of(h) != MatchLang.current)
    if (chileRx.containsMatchIn(b)) sc += 100 else if (!abroad && !otherCountryRx.containsMatchIn(b)) sc += 50
    if (h.program.channelEpgId == com.danilo.fluxiptv.data.Agenda.WEB_EPG) sc += 20
    // lo elegiste tú: primero siempre
    if (h.program.channelEpgId == com.danilo.fluxiptv.data.Agenda.PICK_EPG) sc += 1000
    sc += when (Variants.rank(h.sName)) { 3 -> 8; 4 -> 6; 2 -> 4; else -> 0 }
    if (opRx.containsMatchIn(h.sName)) sc -= 3
    return sc
}

/** De dónde sacó la app que el partido va por este canal */
internal fun sourceLabel(h: ProgramHit): String = when (h.program.channelEpgId) {
    com.danilo.fluxiptv.data.Agenda.EVENT_EPG -> "canal del evento"
    com.danilo.fluxiptv.data.Agenda.PICK_EPG -> "elegido por ti"
    com.danilo.fluxiptv.data.Agenda.TWIN_EPG -> "según la guía de otra lista"
    com.danilo.fluxiptv.data.Agenda.WEB_EPG -> h.program.desc?.split(" · ")?.lastOrNull { it.startsWith("según") || it.startsWith("canal probable") }
        ?.let { if (it.startsWith("canal probable")) "canal probable (TNT da los de NBC)" else it } ?: "según la página de partidos"
    else -> "según la guía"
}

/**
 * Los canales de la ficha del partido: por lista (la que está en uso primero, después en el orden de
 * [listOrder]); el mismo nombre en otro idioma va aparte ([lang]); en cada lista, un grupo por canal con sus versiones (FHD/HD/op2, la mejor primero) y los
 * grupos de la mejor señal a la peor.
 */
internal fun channelRows(hits: List<ProgramHit>, activeId: Long?, listOrder: Map<Long, Int>,
                         lang: (ProgramHit) -> com.danilo.fluxiptv.data.ChannelLang? = { null }): List<Pair<Long, List<List<ProgramHit>>>> =
    hits.groupBy { it.program.playlistId }.toList()
        .sortedWith(compareBy<Pair<Long, List<ProgramHit>>>({ if (it.first == activeId) 0 else 1 }, { listOrder[it.first] ?: Int.MAX_VALUE }))
        .map { (pid, chans) ->
            pid to chans.groupBy { Variants.base(it.sName) to lang(it) }.values
                .map { v -> v.sortedWith(compareByDescending<ProgramHit> { channelScore(it) }.thenByDescending { Variants.rank(it.sName) }) }
                .sortedByDescending { g -> g.maxOf { channelScore(it) } }
        }

/** La mejor señal del partido (la que abre OK) */
internal fun bestChannel(m: AgendaItem): ProgramHit = MatchLang.prefer(m.channels).maxBy { channelScore(it) }

/** Canal de un partido de tu equipo: el mejor de la lista en uso; si ahí no está, el mejor de las otras */
internal fun teamChannel(m: AgendaItem, activeId: Long?): ProgramHit =
    MatchLang.prefer(m.channels).filter { it.program.playlistId == activeId }.maxByOrNull { channelScore(it) } ?: bestChannel(m)
