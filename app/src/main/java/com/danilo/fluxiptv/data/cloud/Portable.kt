package com.danilo.fluxiptv.data.cloud

import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.PlaylistType
import com.danilo.fluxiptv.data.XtreamApi
import com.danilo.fluxiptv.data.masterMembers
import com.danilo.fluxiptv.data.splitMasterId

/**
 * Traduce lo de este equipo a algo que otro reconoce, sin claves. Los números de lista cambian en cada equipo y en
 * las listas M3U el id de un título ES su enlace, con usuario y clave: de eso viaja solo una huella mezclada con el
 * identificador del hogar, y el otro equipo busca en su propia lista cuál la tiene.
 * [idsOf]: los ids de títulos y canales de una lista (solo se piden si llega una huella).
 */
class Portable(private val home: String, private val playlists: List<Playlist>, private val idsOf: (Long) -> List<String>) {
    private val byId = playlists.associateBy { it.id }
    private val prints: Map<Long, String> = buildMap {
        for (p in playlists) if (p.type != PlaylistType.MASTER) put(p.id, sha("lista|${p.type}|${where(p)}|${p.username}").take(24))
        for (p in playlists) if (p.type == PlaylistType.MASTER)
            put(p.id, sha("junta|" + p.masterMembers().mapNotNull { get(it) }.sorted().joinToString(",")).take(24))
    }
    private val byPrint = playlists.reversed().associateBy { prints.getValue(it.id) }
    private val hashes = HashMap<Long, Map<String, String>>()

    fun print(pid: Long): String? = prints[pid]
    fun playlist(print: String): Playlist? = byPrint[print]
    /** Cambia si se agrega, quita o edita una lista */
    val stamp: String get() = prints.values.sorted().joinToString("").let { sha(it).take(16) }

    fun docId(vararg parts: String): String = sha("doc|" + parts.joinToString("|")).take(32)

    fun refOf(pid: Long, id: String): String? {
        val p = byId[pid] ?: return null
        val m = if (p.type == PlaylistType.MASTER) splitMasterId(id) else null
        return if (m != null) (prints[m.first] ?: return null) + "~" + mask(m.second) else mask(id)
    }

    fun idOf(pid: Long, ref: String): String? {
        val p = byId[pid] ?: return null
        if (p.type != PlaylistType.MASTER) return unmask(listOf(pid), ref)
        val i = ref.indexOf('~')
        if (i < 0) return unmask(p.masterMembers(), ref)
        val src = byPrint[ref.substring(0, i)] ?: return null
        return unmask(listOf(src.id), ref.substring(i + 1))?.let { "${src.id}~$it" }
    }

    /** Enlace de una película o episodio, sin servidor ni clave; null si no se reconoce de qué lista es */
    fun linkOf(pid: Long, url: String): String? {
        for (p in playlists) if (p.type == PlaylistType.XTREAM) for (k in KINDS) {
            val pre = prefix(p, k)
            if (url.startsWith(pre, ignoreCase = true)) url.substring(pre.length).takeIf { SAFE.matches(it) }?.let { return "${prints[p.id]}|$k|$it" }
        }
        val from = byId[pid] ?: return null
        val src = if (from.type == PlaylistType.MASTER) from.masterMembers().mapNotNull { byId[it] } else listOf(from)
        // de una sola lista M3U no hace falta comprobar que lo tenga (leerla entera cuesta); de varias, sí
        val p = src.filter { it.type == PlaylistType.M3U && url.startsWith("http") }.let { m -> if (src.size == 1) m.firstOrNull() else m.firstOrNull { url in hashOf(it.id).values } } ?: return null
        return "${prints[p.id]}|id|${mask(url)}"
    }

    fun urlOf(link: String): String? {
        val x = link.split('|')
        if (x.size != 3) return null
        val p = byPrint[x[0]] ?: return null
        return if (x[1] == "id") unmask(listOf(p.id), x[2]) else if (x[1] in KINDS && p.type == PlaylistType.XTREAM && SAFE.matches(x[2])) prefix(p, x[1]) + x[2] else null
    }

    /** La carátula, salvo que venga del servidor de una lista o lleve su usuario o clave */
    fun safeLogo(logo: String?): String? = logo?.takeIf { l ->
        l.startsWith("http") && l.length < 500 && playlists.none { p ->
            val host = where(p).substringAfter("://").substringBefore('/').substringBefore(':')
            (host.isNotBlank() && l.contains(host, true)) || listOf(p.username, p.password).any { it.length >= 3 && l.contains(it, true) } ||
                QUERY.findAll(p.url).any { it.groupValues[1].length >= 3 && l.contains(it.groupValues[1], true) }
        }
    }

    private fun mask(id: String) = if (SAFE.matches(id)) id else "#" + sha("id|$id").take(32)
    private fun unmask(pids: List<Long>, ref: String): String? =
        if (!ref.startsWith("#")) ref.takeIf { SAFE.matches(it) } else pids.firstNotNullOfOrNull { hashOf(it)[ref] }
    private fun hashOf(pid: Long) = hashes.getOrPut(pid) { idsOf(pid).filterNot { SAFE.matches(it) }.associateBy { mask(it) } }

    private fun prefix(p: Playlist, kind: String) = "${XtreamApi.base(p)}/$kind/${p.username}/${p.password}/"
    private fun where(p: Playlist): String {
        val u = if (p.type == PlaylistType.M3U) p.url.trim() else XtreamApi.base(p)
        // el servidor da igual en mayúsculas; el resto de la dirección no
        val h = u.indexOf("://").let { if (it < 0) 0 else it + 3 }
        val e = u.indexOf('/', h).let { if (it < 0) u.length else it }
        return u.substring(0, e).lowercase() + u.substring(e)
    }

    private fun sha(s: String) = java.security.MessageDigest.getInstance("SHA-256").digest("$home|$s".toByteArray())
        .joinToString("") { "%02x".format(it) }

    private companion object {
        val KINDS = listOf("movie", "series")
        val SAFE = Regex("[A-Za-z0-9_.-]{1,48}")
        val QUERY = Regex("(?i)[?&](?:username|password)=([^&]+)")
    }
}
