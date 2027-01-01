package com.danilo.fluxiptv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Películas y series de un portal MAC. El portal las da de a 14 y son decenas de miles: se guardan las categorías y lo
 * último agregado, y el resto de cada categoría llega a medida que se recorre o se busca.
 */
class PortalVod(private val db: AppDatabase) {
    companion object {
        /** Cuántos títulos dijo tener cada portal (lo asigna FluxApp al iniciar) */
        @Volatile var saved: android.content.SharedPreferences? = null
        fun load(ctx: Context) { saved = ctx.getSharedPreferences("portal_vod", Context.MODE_PRIVATE) }
    }

    private class Row { var next = 1; var total = -1; var perPage = 14; val lock = Mutex() }

    private val rows = ConcurrentHashMap<String, Row>()
    private val gate = Semaphore(4)
    private val searched = ConcurrentHashMap<String, Long>()
    private fun key(pid: Long, kind: String, cat: String) = "$pid:$kind:$cat"
    /** ¿Nunca se le han pedido películas a este portal? (listas agregadas antes de la 0.45) */
    fun neverAsked(pid: Long): Boolean = saved?.contains("asked:$pid") == false

    /** Sube cuando a una categoría le llegaron títulos («lista:tipo:categoría» → vez) */
    val version = MutableStateFlow<Map<String, Int>>(emptyMap())
    fun versionOf(m: Map<String, Int>, pid: Long, kind: String, cat: String) = m[key(pid, kind, cat)] ?: 0

    /** Cuántos títulos dice el portal que tiene; 0 = no se sabe */
    fun total(pid: Long, kind: String): Int = saved?.getInt("$pid:$kind", 0) ?: 0
    /** Cuántos tiene esa categoría; null = no se ha preguntado */
    fun totalOf(pid: Long, kind: String, cat: String): Int? = rows[key(pid, kind, cat)]?.total?.takeIf { it >= 0 }

    private suspend fun page(p: Playlist, kind: String, cat: String, n: Int, search: String = ""): StalkerApi.VodPage = withContext(Dispatchers.IO) {
        gate.withPermit {
            StalkerApi.readVodPage(StalkerSessions.get(p).call(StalkerApi.vodQuery(kind, cat, n, search)), p.id, kind, cat.takeIf { it != "*" },
                StalkerApi.rootOf(p.url), System.currentTimeMillis(), (n - 1) * 14)
        }
    }

    /** Categorías y lo último agregado. Se llama al actualizar la lista: si falla, los canales quedan igual. */
    suspend fun refresh(p: Playlist, gen: Long) {
        for (kind in listOf(Kind.MOVIE, Kind.SERIES)) {
            val cats = withContext(Dispatchers.IO) { StalkerApi.readGenres(StalkerSessions.get(p).call("type=${StalkerApi.vodType(kind)}&action=get_categories")) }
            if (cats.isEmpty()) continue
            db.library().insertCategories(cats.mapIndexed { i, (id, t) -> Category(p.id, kind, id, t, i, gen) })
            db.library().deleteStaleCategories(p.id, kind, gen)
            val known = cats.mapTo(HashSet()) { it.first }
            for (n in 1..3) {
                val r = page(p, kind, "*", n)
                if (n == 1) saved?.edit()?.putInt("${p.id}:$kind", r.total)?.apply()
                db.library().insertStreams(r.items.filter { it.categoryId in known })
                if (n >= r.pages) break
            }
            android.util.Log.i("FluxSync", "portal: ${cats.size} categorías de $kind, ${total(p.id, kind)} títulos")
        }
        saved?.edit()?.putBoolean("asked:${p.id}", true)?.apply()
    }

    /** La primera parte de una categoría, una vez por sesión. Sin conexión se ve lo que ya estaba guardado. */
    suspend fun ensure(p: Playlist, kind: String, cat: String) {
        if ((rows[key(p.id, kind, cat)]?.next ?: 1) == 1) more(p, kind, cat)
    }

    /** Trae lo que sigue de la categoría; false = no queda nada o no se pudo */
    suspend fun more(p: Playlist, kind: String, cat: String): Boolean {
        val k = key(p.id, kind, cat)
        val r = rows.getOrPut(k) { Row() }
        if (r.lock.isLocked) { r.lock.withLock { }; return true }   // ya lo está trayendo otro
        return r.lock.withLock {
            try {
                val had = db.library().countIn(p.id, kind, cat)
                var got = false
                // dos páginas por vez; las que ya estaban guardadas se pasan de largo
                for (i in 0 until 8) {
                    if (r.total >= 0 && (r.next - 1) * r.perPage >= r.total) break
                    val pg = page(p, kind, cat, r.next)
                    r.total = pg.total; if (pg.perPage > 0) r.perPage = pg.perPage
                    if (pg.raw == 0) { r.total = minOf(r.total, (r.next - 1) * r.perPage); break }
                    db.library().insertStreams(pg.items)
                    r.next++
                    got = true
                    if (i >= 1 && (r.next == 3 || db.library().countIn(p.id, kind, cat) > had)) break
                }
                if (got) version.update { it + (k to (it[k] ?: 0) + 1) }
                got
            } catch (e: StalkerException) {
                android.util.Log.i("FluxSync", "portal: una categoría de $kind no llegó (${e.message})")
                false
            }
        }
    }

    /** Busca en el portal y guarda lo que encuentre; true = llegaron títulos */
    suspend fun search(p: Playlist, q: String): Boolean {
        val k = "${p.id}:${q.lowercase()}"
        if (System.currentTimeMillis() - (searched[k] ?: 0L) < 30 * 60_000L) return false
        var any = false
        for (kind in listOf(Kind.MOVIE, Kind.SERIES)) try {
            val known = db.library().categoryIds(p.id, kind).toHashSet()
            if (known.isEmpty()) continue
            for (n in 1..2) {
                val r = page(p, kind, "*", n, q)
                val l = r.items.filter { it.categoryId in known }
                db.library().insertStreams(l)
                any = any || l.isNotEmpty()
                if (n >= r.pages) break
            }
        } catch (e: StalkerException) { return any }
        searched[k] = System.currentTimeMillis()
        return any
    }
}
