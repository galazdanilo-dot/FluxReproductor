package com.danilo.fluxiptv.player

import com.danilo.fluxiptv.FluxApp
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.Tmdb
import com.danilo.fluxiptv.data.VideoProbe
import com.danilo.fluxiptv.data.XtreamApi
import com.danilo.fluxiptv.ui.CrossCatalog
import com.danilo.fluxiptv.ui.SharedProgress
import com.danilo.fluxiptv.ui.VodLang
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Una película o un episodio que no carga: el mismo en otra lista. Antes de cambiar se comprueba que esa lista sí
 * entrega el video; así, con el internet caído no se pasea por todas.
 */
object VodBackup {
    /** Lo que se abre: la película ([episodes] vacío) o la temporada, desde [at] */
    class Found(val playlist: Playlist, val stream: Stream, val episodes: List<XtreamApi.Episode>, val at: Int, val lang: String?)

    /** Sin haber partido, al primer intento fallido (~15 s); si ya se veía, al tercero: puede ser un corte corto */
    fun shouldLook(attempts: Int, played: Boolean, tryingFormat: Boolean): Boolean =
        if (tryingFormat) attempts >= 4 else attempts >= if (played) 3 else 1

    /**
     * En qué orden se prueban. Las de otro idioma no entran: cambiar de voz a mitad de la película molesta más que
     * avisar. Primero las del mismo idioma y al final las del servidor que está fallando.
     */
    fun order(all: List<Stream>, mine: List<String>, want: VodLang?, tags: (Stream) -> List<String>, sameServer: (Stream) -> Boolean): List<Stream> {
        fun rank(s: Stream): Int {
            val t = tags(s)
            return when {
                mine.isEmpty() -> VodLang.rank(t, want)
                t.any { it in mine } -> 0
                t.isEmpty() || "Dual" in t || "Dual" in mine -> 1
                else -> 3
            }
        }
        return all.map { it to rank(it) }.filter { it.second < 3 }
            .sortedWith(compareBy({ if (sameServer(it.first)) 1 else 0 }, { it.second })).map { it.first }
    }

    /** El mismo episodio en otra lista; null si no está o si dura muy distinto (dos episodios en uno) */
    fun episode(info: XtreamApi.SeriesInfo, season: Int, number: Int, durMs: Long): Pair<List<XtreamApi.Episode>, Int>? {
        val eps = info.seasons[season].orEmpty()
        val i = eps.indexOfFirst { it.number == number }
        if (i < 0 || !SharedProgress.same(null, durMs, null, SharedProgress.durationMs(eps[i].duration))) return null
        return eps to i
    }

    fun host(url: String?): String? = runCatching { java.net.URI(url!!.trim()).host?.lowercase() }.getOrNull()

    /** [title]: el de lo que se ve; [tried]: listas que ya fallaron con esto */
    suspend fun find(app: FluxApp, from: Playlist, title: String, durMs: Long, url: String?, tried: Set<Long>): Found? = withContext(Dispatchers.Default) {
        val ep = PlayerLook.episodeOf(title)
        val name = ep?.first ?: title
        val kind = if (ep != null) Kind.SERIES else Kind.MOVIE
        val year = CrossCatalog.yearOf(name)
            ?: withTimeoutOrNull(4_000) { Tmdb.lookup(app, app.prefs.current.tmdbKey, name, ep != null) }?.year?.toIntOrNull()
        val all = CrossCatalog.versionsNamed(app.repo, app.userStore, name, kind, year)
        val mine = all.firstOrNull { it.playlistId == from.id && it.name == name }?.let { CrossCatalog.tagsOf(it) } ?: CrossCatalog.versionTags(name)
        val lists = app.db.playlists().all().associateBy { it.id }
        val bad = host(url)
        val cands = order(all.filter { it.playlistId !in tried }, mine, VodLang.current, { CrossCatalog.tagsOf(it) }) { s ->
            bad != null && host(s.url ?: lists[s.playlistId]?.url) == bad
        }
        android.util.Log.i("FluxBuf", "otra lista para lo que no carga: ${all.size} versiones, ${cands.size} por probar")
        for (s in cands.distinctBy { it.playlistId to CrossCatalog.tagsOf(it) }.take(6)) {
            val p = lists[s.playlistId] ?: continue
            try {
                val (eps, at) = if (ep == null) emptyList<XtreamApi.Episode>() to 0
                    else withTimeoutOrNull(10_000) { app.repo.seriesInfo(p, s.streamId) }?.let { episode(it, ep.second, ep.third, durMs) } ?: continue
                val u = withContext(Dispatchers.IO) {
                    app.repo.realUrl(if (ep == null) app.repo.playUrl(p, s) else XtreamApi.episodeUrl(app.repo.resolvePlaylist(p, s.streamId), eps[at].id, eps[at].ext))
                }
                val r = VideoProbe.open(u, app.repo.userAgentFor(p, if (ep == null) s else null))
                android.util.Log.i("FluxBuf", "  ${p.name.trim()}: ${if (r == null) "tampoco lo entrega" else "responde en ${r.startMs} ms"}")
                if (r != null) return@withContext Found(p, s, eps, at, CrossCatalog.tagsOf(s).firstOrNull())
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
        null
    }
}
