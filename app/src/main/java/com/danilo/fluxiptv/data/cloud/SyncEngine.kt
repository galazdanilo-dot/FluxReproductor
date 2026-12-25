package com.danilo.fluxiptv.data.cloud

import com.danilo.fluxiptv.data.Favorite
import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.PlaylistType
import com.danilo.fluxiptv.data.masterMembers
import com.danilo.fluxiptv.data.UserStore
import com.danilo.fluxiptv.data.UserStore.Profile
import com.danilo.fluxiptv.data.WatchProgress
import com.danilo.fluxiptv.data.cloud.SyncPlan.Mark
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import org.json.JSONArray
import org.json.JSONObject

/** Lo que este equipo tiene guardado. Las claves de avance van sin el prefijo del perfil */
interface LocalData {
    suspend fun playlists(): List<Playlist>
    fun profiles(): List<Profile>
    val activeProfile: Long
    /** Ids de todos los títulos y canales de una lista M3U (consulta directa: se llama fuera del hilo principal) */
    fun ids(pid: Long): List<String>
    suspend fun progress(prof: Long): List<WatchProgress>
    fun resume(prof: Long, pid: Long, key: String): UserStore.ResumeInfo?
    suspend fun favorites(prof: Long): List<Favorite>
    fun recents(prof: Long, pid: Long): List<String>
    fun nextEp(prof: Long, pid: Long): UserStore.NextEp?
    fun saveProfile(p: Profile): Profile
    fun removeProfile(id: Long)
    suspend fun saveProgress(prof: Long, wp: WatchProgress, info: UserStore.ResumeInfo?)
    suspend fun setFavorite(f: Favorite, on: Boolean)
    fun setRecents(prof: Long, pid: Long, ids: List<String>)
    fun setNextEp(prof: Long, pid: Long, n: UserStore.NextEp?)

    /** Guarda una lista que llegó (id 0 = nueva) y devuelve su número */
    suspend fun saveList(p: Playlist): Long
    suspend fun removeList(id: Long)
    /** Huellas de las listas que se eliminaron o cambiaron a mano en este equipo: las únicas que se borran de la cuenta */
    fun removedLists(): Set<String>
    fun forgetRemoved(prints: Set<String>)
    /** Categorías ocultas, ordenadas y bloqueadas de una lista, en un texto */
    fun listExtra(pid: Long): String
    fun setListExtra(pid: Long, extra: String)
    /** Ajustes que son de la persona y no del equipo (tema, tus equipos, filas del Inicio…) */
    fun settings(): Map<String, String>
    fun setSettings(m: Map<String, String>)
}

/** Lo que se recuerda entre una sincronización y otra. [list]: la lista de cada dato, para no borrarlo si se quita */
class SyncState(
    val profiles: MutableMap<Long, String> = LinkedHashMap(), val marks: MutableMap<String, Pair<Mark, String>> = HashMap(),
    val cursors: MutableMap<String, String> = HashMap(), var stamp: String = "", var pending: Boolean = false,
) {
    fun encode(): String = JSONObject().put("p", JSONObject().apply { profiles.forEach { (k, v) -> put(k.toString(), v) } })
        .put("m", JSONObject().apply { marks.forEach { (k, v) -> put(k, JSONArray().put(v.first.at).put(v.first.sig).put(v.first.gone).put(v.second)) } })
        .put("c", JSONObject().apply { cursors.forEach { (k, v) -> put(k, v) } }).put("s", stamp).put("w", pending).toString()

    companion object {
        fun decode(s: String?): SyncState = try {
            val o = JSONObject(s!!); val r = SyncState(stamp = o.optString("s"), pending = o.optBoolean("w"))
            o.getJSONObject("p").let { p -> p.keys().forEach { r.profiles[it.toLong()] = p.getString(it) } }
            o.getJSONObject("m").let { m -> m.keys().forEach { k -> m.getJSONArray(k).let { a -> r.marks[k] = Mark(a.getLong(0), a.getString(1), a.getBoolean(2)) to a.getString(3) } } }
            o.getJSONObject("c").let { c -> c.keys().forEach { r.cursors[it] = c.getString(it) } }
            r
        } catch (_: Exception) { SyncState() }
    }
}

/** Una pasada: baja lo nuevo, lo junta con lo de este equipo y sube lo que cambió aquí */
class SyncEngine(private val api: CloudApi, private val local: LocalData, private val home: String, private val state: SyncState) {
    /** [offset]: cuánto hay que sumarle al reloj de este equipo para tener la hora del servidor */
    class Clock(val offset: Long, val now: () -> Long = System::currentTimeMillis) { val server get() = now() + offset }

    private class Item(val mark: Mark, val list: String, val data: () -> Map<String, Any?>)

    /** [pull] = false mientras hay video: solo se sube lo propio. [all]: todos los perfiles (al conectar), no solo el que está en uso */
    suspend fun run(token: String, clock: Clock, pull: Boolean, all: Boolean) {
        val first = state.profiles.isEmpty()
        val top = "homes/$home"
        // lo de la cuenta entera, a la vez (uno tras otro tardaba varios segundos)
        if (pull || first) prefetch(token, listOf("$top/lists" to "lists", "$top/config" to "config", "$top/profiles" to "profiles"))
        lists(token, clock, pull || first)
        settings(token, clock, pull || first)
        val lists = local.playlists()
        val m3u = lists.filter { it.type == PlaylistType.M3U }.map { it.id }.toSet()
        val port = Portable(home, lists) { if (it in m3u) local.ids(it) else emptyList() }
        // lista nueva, o títulos que faltaban porque la lista no había cargado: se vuelve a mirar todo lo de la nube
        val stamp = port.stamp + if (state.pending) lists.joinToString(",") { "${it.lastUpdated}" } else ""
        if (stamp != state.stamp) { state.cursors.keys.removeAll { it.contains('/') }; ready.clear(); state.stamp = stamp; state.pending = false }
        val prints = lists.mapNotNull { port.print(it.id) }.toSet()
        state.marks.entries.removeAll { it.value.second.isNotEmpty() && it.value.second != ACCOUNT && it.value.second !in prints }

        profiles(token, clock, pull || first)
        val active = local.activeProfile
        val due = state.profiles.filterKeys { pull && (all || it == active) || first }
        prefetch(token, due.values.flatMap { r -> KINDS.map { "$top/profiles/$r/$it" to "$r/$it" } })
        for ((prof, rid) in state.profiles.toMap()) items(token, clock, port, lists, prof, "$top/profiles/$rid", prof in due)
    }

    /** Las listas, con su usuario y clave: al entrar en un equipo nuevo aparecen solas */
    private suspend fun lists(token: String, clock: Clock, pull: Boolean) {
        val col = "homes/$home/lists"
        val docs = if (pull) fetch(token, col, "lists") else Fetched(emptyMap(), "")
        var mine = local.playlists(); var port = Portable(home, mine) { emptyList() }
        val removed = local.removedLists() - mine.mapNotNull { port.print(it.id) }.toSet()
        // falta aquí sin que nadie la quitara (se borraron los datos de la app): se vuelve a traer
        val lost = state.marks.filter { (k, v) -> k.startsWith("lists/") && !v.first.gone && k.substringAfter('/').let { it !in removed && mine.none { p -> port.print(p.id) == it } } }.keys
        if (lost.isNotEmpty()) {
            // con la lista se fueron sus favoritos y avances: tampoco los quitó nadie, así que no se borran de la cuenta
            val prints = lost.map { it.substringAfter('/') }.toSet()
            state.marks.entries.removeAll { it.key in lost || it.value.second in prints }
            state.cursors.keys.removeAll { it == "lists" || it.contains('/') }
            if (pull && prints.any { it !in docs.map }) { ready.clear(); return lists(token, clock, true) }
        }
        fun fields(p: Playlist): Map<String, Any?> = mapOf("name" to p.name, "type" to p.type, "url" to if (p.type == PlaylistType.MASTER) "" else p.url,
            "members" to p.masterMembers().mapNotNull { port.print(it) }.sorted(), "user" to p.username, "pass" to p.password, "epg" to p.epgUrl, "ua" to p.userAgent,
            "extra" to if (p.type == PlaylistType.MASTER) "" else local.listExtra(p.id))
        fun sigOf(d: Map<String, Any?>) = sig(LIST_FIELDS.map { d[it].toString() })
        val items = mine.reversed().associate { p -> val f = fields(p); port.print(p.id)!! to item("lists/${port.print(p.id)}", sigOf(f), null, ACCOUNT, clock) { f } }
        val known = state.marks.keys.filter { it.startsWith("lists/") }.map { it.substringAfter('/') }
        val plan = SyncPlan.plan(items.mapValues { it.value.mark }, marksOf("lists", items.keys + docs.map.keys + known), docs.map.mapValues { (_, d) -> mark(d, sigOf(d)) }) { it in removed }
        // primero las listas y después las maestras, que se forman con ellas
        for (id in plan.pull.sortedBy { docs.map.getValue(it)["type"] == PlaylistType.MASTER }) {
            val d = docs.map.getValue(id); val old = mine.firstOrNull { port.print(it.id) == id }
            fun s(k: String) = d[k] as? String ?: ""
            if (d["del"] == true) old?.let { local.removeList(it.id) }
            else {
                val members = refs(d["members"]).mapNotNull { m -> port.playlist(m)?.id }
                if (s("type") == PlaylistType.MASTER && members.size < refs(d["members"]).size) continue
                val pid = local.saveList(Playlist(old?.id ?: 0, s("name").ifBlank { "Lista" }, s("type"), if (s("type") == PlaylistType.MASTER) old?.url ?: "master:${members.joinToString(",")}" else s("url"),
                    s("user"), s("pass"), s("epg"), s("ua"), old?.lastUpdated ?: 0, old?.lastEpgUpdated ?: 0))
                if (s("extra").isNotEmpty()) local.setListExtra(pid, s("extra"))
            }
            state.marks["lists/$id"] = mark(d, sigOf(d)) to ACCOUNT
            mine = local.playlists(); port = Portable(home, mine) { emptyList() }
        }
        settle("lists", docs, items, plan, ::sigOf)
        push(token, clock, col, "lists", items, plan)
        local.forgetRemoved(removed)
        docs.commit("lists")
    }

    private fun settings(token: String, clock: Clock, pull: Boolean) {
        val col = "homes/$home/config"
        val docs = if (pull) fetch(token, col, "config") else Fetched(emptyMap(), "")
        fun sigOf(m: Map<String, Any?>) = sig(m.filterKeys { it !in META }.toSortedMap().map { "${it.key}=${it.value}" })
        fun items() = local.settings().let { m -> mapOf(APP to item("config/$APP", sigOf(m), null, ACCOUNT, clock) { m }) }
        val now = items(); val firstTime = state.marks["config/$APP"] == null
        val plan = SyncPlan.plan(now.mapValues { it.value.mark }, marksOf("config", listOf(APP)), docs.map.mapValues { (_, d) -> mark(d, sigOf(d)) }) { false }
        for (id in plan.pull) {
            val d = docs.map.getValue(id); val mine = local.settings()
            // la primera vez, lo que allá está vacío se completa con lo de este equipo
            local.setSettings(mine.mapValues { (k, v) -> (d[k] as? String)?.takeUnless { it.isEmpty() && firstTime } ?: v })
            state.marks["config/$id"] = mark(d, sigOf(d)) to ACCOUNT
        }
        settle("config", docs, now, plan, ::sigOf)
        val after = items(); val changed = state.marks["config/$APP"]?.first?.sig != after.getValue(APP).mark.sig
        push(token, clock, col, "config", after, SyncPlan.Plan(if (changed) listOf(APP) else emptyList(), emptyList(), emptyList()))
        docs.commit("config")
    }

    private suspend fun profiles(token: String, clock: Clock, pull: Boolean) {
        val col = "homes/$home/profiles"
        val docs = if (pull) fetch(token, col, "profiles") else Fetched(emptyMap(), "")
        val fresh = docs.map.filter { (id, d) -> d["del"] != true && id !in state.profiles.values }
        val before = state.profiles.toMap()
        val joined = SyncPlan.joinProfiles(local.profiles(), before, fresh.mapValues { it.value["name"] as? String ?: "" }, CloudApi::newId)
        val gone = before.filterKeys { k -> k !in joined }      // borrados en este equipo
        state.profiles.clear(); state.profiles.putAll(joined)
        val mine = local.profiles().associateBy { joined.getValue(it.id) }
        val items = mine.mapValues { (rid, p) -> item(rid, "${p.name}|${p.kids}|${p.color}", null, "", clock) { mapOf("name" to p.name, "kids" to p.kids, "color" to p.color) } }
        val base = marksOf("", (mine.keys + gone.values + docs.map.keys))
        val plan = SyncPlan.plan(items.mapValues { it.value.mark }, base, docs.map.mapValues { (_, d) -> mark(d, "${d["name"]}|${d["kids"]}|${d["color"]}") }) { it in gone.values && it != SyncPlan.MAIN }
        for (rid in plan.pull) {
            val d = docs.map.getValue(rid); val p = mine[rid]
            if (d["del"] == true) {
                if (p != null && p.id != 0L) { local.removeProfile(p.id); state.profiles.remove(p.id) }
            } else {
                val saved = local.saveProfile(Profile(p?.id ?: if (rid == SyncPlan.MAIN) 0 else -1, (d["name"] as? String).orEmpty().ifBlank { "Perfil" }, d["kids"] == true, (d["color"] as? Long ?: 0).toInt()))
                state.profiles[saved.id] = rid
            }
            state.marks["/$rid"] = mark(d, "${d["name"]}|${d["kids"]}|${d["color"]}") to ""
        }
        settle("", docs, items, plan) { d -> "${d["name"]}|${d["kids"]}|${d["color"]}" }
        push(token, clock, col, "", items, plan)
        // lo de un perfil borrado ya no hace falta recordarlo
        for (rid in gone.values) state.marks.keys.removeAll { it.startsWith("$rid/") }
        docs.commit("profiles")
    }

    private suspend fun items(token: String, clock: Clock, port: Portable, lists: List<Playlist>, prof: Long, path: String, pull: Boolean) {
        val rid = path.substringAfterLast('/')
        // ---- avance de películas y episodios
        run {
            val col = "$path/progress"
            val docs = if (pull) fetch(token, col, "$rid/progress") else Fetched(emptyMap(), "")
            val byId = HashMap<String, WatchProgress>()
            val items = HashMap<String, Item>()
            for (wp in local.progress(prof).sortedByDescending { it.updatedAt }.take(MAX_PROGRESS)) {
                val list = port.print(wp.playlistId) ?: continue
                val kind = wp.key.substringBefore(':'); val ref = port.refOf(wp.playlistId, wp.key.substringAfter(':')) ?: continue
                val id = port.docId(list, kind, ref)
                byId[id] = wp
                items[id] = item("$rid/$id", "${wp.positionMs}|${wp.durationMs}", wp.updatedAt, list, clock) {
                    val info = local.resume(prof, wp.playlistId, wp.key)
                    mapOf("list" to list, "kind" to kind, "ref" to ref, "title" to wp.title.take(200), "pos" to wp.positionMs, "dur" to wp.durationMs,
                        "link" to info?.let { port.linkOf(wp.playlistId, it.url) }, "logo" to port.safeLogo(info?.logo))
                }
            }
            val plan = SyncPlan.plan(items.mapValues { it.value.mark }, marksOf(rid, items.keys + docs.map.keys), docs.map.mapValues { (_, d) -> mark(d, "${d["pos"]}|${d["dur"]}") }) { false }
            for (id in plan.pull) {
                val d = docs.map.getValue(id)
                val p = port.playlist(d["list"] as? String ?: continue) ?: continue
                val own = port.idOf(p.id, d["ref"] as? String ?: continue) ?: run { state.pending = true; null } ?: continue
                val m = mark(d, "${d["pos"]}|${d["dur"]}")
                val url = (d["link"] as? String)?.let { port.urlOf(it) }
                local.saveProgress(prof, WatchProgress(p.id, "${d["kind"]}:$own", d["title"] as? String ?: "", d["pos"] as? Long ?: 0, d["dur"] as? Long ?: 0, m.at - clock.offset),
                    url?.let { UserStore.ResumeInfo(it, d["logo"] as? String ?: local.resume(prof, p.id, "${d["kind"]}:$own")?.logo, null) })
                state.marks["$rid/$id"] = m to (d["list"] as String)
            }
            settle(rid, docs, items, plan) { d -> "${d["pos"]}|${d["dur"]}" }
            push(token, clock, col, rid, items, plan)
            docs.commit("$rid/progress")
        }
        // ---- favoritos
        run {
            val col = "$path/favorites"
            val docs = if (pull) fetch(token, col, "$rid/favorites") else Fetched(emptyMap(), "")
            val items = HashMap<String, Item>(); val favs = HashMap<String, Favorite>()
            for (f in local.favorites(prof)) {
                val list = port.print(f.playlistId) ?: continue
                val ref = port.refOf(f.playlistId, f.streamId) ?: continue
                val id = "f" + port.docId("fav", list, f.kind, ref)
                favs[id] = f
                items[id] = item("$rid/$id", "1", f.addedAt, list, clock) { mapOf("list" to list, "kind" to f.kind, "ref" to ref) }
            }
            val known = state.marks.filter { it.key.startsWith("$rid/f") }.keys.map { it.substringAfter('/') }
            val plan = SyncPlan.plan(items.mapValues { it.value.mark }, marksOf(rid, items.keys + docs.map.keys + known), docs.map.mapValues { (_, d) -> mark(d, "1") }) { true }
            for (id in plan.pull) {
                val d = docs.map.getValue(id)
                val p = port.playlist(d["list"] as? String ?: continue) ?: continue
                val m = mark(d, "1")
                val mine = favs[id]
                if (m.gone) mine?.let { local.setFavorite(it, false) }
                else if (mine == null) {
                    val own = port.idOf(p.id, d["ref"] as? String ?: continue) ?: run { state.pending = true; null } ?: continue
                    local.setFavorite(Favorite(p.id, d["kind"] as? String ?: continue, own, m.at - clock.offset, prof), true)
                }
                state.marks["$rid/$id"] = m to (d["list"] as String)
            }
            settle(rid, docs, items, plan) { "1" }
            push(token, clock, col, rid, items, plan)
            docs.commit("$rid/favorites")
        }
        // ---- canales recientes y próximo episodio (uno por lista)
        run {
            val col = "$path/recents"
            val docs = if (pull) fetch(token, col, "$rid/recents") else Fetched(emptyMap(), "")
            val items = HashMap<String, Item>()
            for (pl in lists) {
                val list = port.print(pl.id) ?: continue
                var rec = local.recents(prof, pl.id)
                val id = "r$list"
                var mixed = false
                docs.map[id]?.takeIf { it["del"] != true && rec.isNotEmpty() }?.let { d ->
                    // los dos equipos vieron canales: se juntan, primero los del que cambió al último
                    val there = refs(d["refs"]).mapNotNull { port.idOf(pl.id, it) }
                    val changed = state.marks["$rid/$id"]?.first?.sig != sig(rec.mapNotNull { port.refOf(pl.id, it) })
                    val mix = if (changed) SyncPlan.mixRecents(rec, there, UserStore.MAX_RECENTS) else there
                    if (mix != rec && mix.isNotEmpty()) { local.setRecents(prof, pl.id, mix); rec = mix }
                    mixed = sig(rec.mapNotNull { port.refOf(pl.id, it) }) != sig(refs(d["refs"]))   // la mezcla es nueva: se sube
                }
                val refs = rec.mapNotNull { port.refOf(pl.id, it) }
                if (refs.isNotEmpty()) items[id] = item("$rid/$id", sig(refs), if (mixed) clock.now() else null, list, clock) { mapOf("list" to list, "refs" to refs) }
                local.nextEp(prof, pl.id)?.let { n ->
                    val eps = n.urls.indices.take(MAX_NEXT).mapNotNull { i ->
                        val link = port.linkOf(pl.id, n.urls[i]) ?: return@mapNotNull null
                        val key = n.keys.getOrNull(i).orEmpty().replace(PREFIX, "")
                        val ref = if (key.contains(':')) port.refOf(pl.id, key.substringAfter(':')) ?: "" else ""
                        Triple(n.titles.getOrElse(i) { "" }.take(200), link, if (ref.isEmpty()) "" else key.substringBefore(':') + ":" + ref)
                    }
                    if (eps.isNotEmpty()) items["n$list"] = item("$rid/n$list", sig(eps.map { it.second }), null, list, clock) {
                        mapOf("list" to list, "title" to n.title.take(200), "logo" to port.safeLogo(n.logo), "titles" to eps.map { it.first }, "links" to eps.map { it.second }, "keys" to eps.map { it.third })
                    }
                }
            }
            val known = state.marks.keys.filter { it.startsWith("$rid/r") || it.startsWith("$rid/n") }.map { it.substringAfter('/') }
            val plan = SyncPlan.plan(items.mapValues { it.value.mark }, marksOf(rid, items.keys + docs.map.keys + known), docs.map.mapValues { (id, d) -> mark(d, sig(refs(d[if (id[0] == 'r') "refs" else "links"]))) }) { true }
            for (id in plan.pull) {
                val d = docs.map.getValue(id)
                val p = port.playlist(d["list"] as? String ?: continue) ?: continue
                val m = mark(d, sig(refs(d[if (id[0] == 'r') "refs" else "links"])))
                if (id[0] == 'r') local.setRecents(prof, p.id, if (m.gone) emptyList() else refs(d["refs"]).mapNotNull { port.idOf(p.id, it) })
                else {
                    val titles = refs(d["titles"]); val keys = refs(d["keys"])
                    val eps = if (m.gone) emptyList() else refs(d["links"]).mapIndexedNotNull { i, l ->
                        val url = port.urlOf(l) ?: return@mapIndexedNotNull null
                        val k = keys.getOrElse(i) { "" }
                        Triple(titles.getOrElse(i) { "" }, url, if (k.isEmpty()) "" else port.idOf(p.id, k.substringAfter(':'))?.let { k.substringBefore(':') + ":" + it } ?: "")
                    }
                    local.setNextEp(prof, p.id, if (eps.isEmpty()) null else UserStore.NextEp(d["title"] as? String ?: "", d["logo"] as? String, eps.map { it.first }, eps.map { it.second },
                        eps.map { if (prof == 0L || it.third.isEmpty()) it.third else "p$prof|${it.third}" }))
                }
                state.marks["$rid/$id"] = m to (d["list"] as String)
            }
            settle(rid, docs, items, plan) { d -> sig(refs(d["refs"] ?: d["links"])) }
            push(token, clock, col, rid, items, plan)
            docs.commit("$rid/recents")
        }
    }

    // ---------------- piezas comunes
    /** [at] null: no se sabe cuándo cambió. Si nunca se había sincronizado manda la nube; si no, es de recién */
    private fun item(key: String, sig: String, at: Long?, list: String, clock: Clock, data: () -> Map<String, Any?>): Item {
        val b = state.marks[if (key.contains('/')) key else "/$key"]?.first
        val t = if (b != null && !b.gone && b.sig == sig) b.at else if (at != null) SyncPlan.serverTime(at, clock.offset, clock.server) else if (b == null) 0L else clock.server
        return Item(Mark(t, sig), list, data)
    }

    private fun mark(d: Map<String, Any?>, sig: String) = Mark(d["at"] as? Long ?: 0, if (d["del"] == true) "" else sig, d["del"] == true)
    private fun marksOf(rid: String, ids: Collection<String>) = ids.mapNotNull { id -> state.marks["$rid/$id"]?.let { id to it.first } }.toMap()
    private fun refs(v: Any?) = (v as? List<*>)?.filterIsInstance<String>().orEmpty()
    private fun sig(l: List<String>) = l.joinToString("\n").hashCode().toString() + "." + l.size

    private fun push(token: String, clock: Clock, col: String, rid: String, items: Map<String, Item>, plan: SyncPlan.Plan) {
        val w = ArrayList<CloudApi.Write>(); val done = ArrayList<Pair<String, Pair<Mark, String>>>()
        for (id in plan.push) {
            val i = items.getValue(id); val at = i.mark.at.takeIf { it > 0 } ?: clock.server
            w += CloudApi.Write("$col/$id", i.data() + mapOf("at" to at, "del" to false), stamp = true)
            done += "$rid/$id" to (i.mark.copy(at = at) to i.list)
        }
        for (id in plan.erase) {
            val list = state.marks["$rid/$id"]?.second.orEmpty()
            w += CloudApi.Write("$col/$id", mapOf("at" to clock.server, "del" to true, "list" to list.ifEmpty { null }), stamp = true)
            done += "$rid/$id" to (Mark(clock.server, "", true) to list)
        }
        if (w.isNotEmpty()) api.commit(token, w)
        state.marks.putAll(done)
    }
    /** Lo que ya está igual en los dos lados (o borrado en los dos) se anota, para no volver a subirlo */
    private fun settle(rid: String, docs: Fetched, items: Map<String, Item>, plan: SyncPlan.Plan, sigOf: (Map<String, Any?>) -> String) {
        for ((id, d) in docs.map) {
            if (id in plan.pull || id in plan.push) continue
            val m = mark(d, sigOf(d)); val mine = items[id]
            if (if (m.gone) mine == null else mine?.mark?.sig == m.sig) state.marks["$rid/$id"] = m to (mine?.list ?: d["list"] as? String ?: "")
        }
    }

    private inner class Fetched(val map: Map<String, Map<String, Any?>>, private val last: String) {
        /** Solo cuando todo quedó guardado: si algo falla a medias, la próxima vez se vuelve a leer */
        fun commit(cursor: String) { if (last.isNotEmpty()) state.cursors[cursor] = last }
    }

    private val ready = java.util.concurrent.ConcurrentHashMap<String, Fetched>()
    private suspend fun prefetch(token: String, what: List<Pair<String, String>>) = kotlinx.coroutines.coroutineScope {
        what.map { (col, cur) -> async(kotlinx.coroutines.Dispatchers.IO) { ready[cur] = load(token, col, cur) } }.awaitAll()
        Unit
    }
    private fun fetch(token: String, col: String, cursor: String): Fetched = ready.remove(cursor) ?: load(token, col, cursor)

    private fun load(token: String, col: String, cursor: String): Fetched {
        val out = LinkedHashMap<String, Map<String, Any?>>()
        var since = state.cursors[cursor].orEmpty()
        for (page in 0 until 40) {
            val d = api.changes(token, col, since, PAGE)
            d.forEach { out[it.id] = it.data }
            since = d.lastOrNull()?.cursor ?: break
            if (d.size < PAGE) break
        }
        return Fetched(out, since)
    }

    private companion object {
        const val PAGE = 300; const val MAX_PROGRESS = 500; const val MAX_NEXT = 10
        /** Datos de la cuenta y no de una lista: no se olvidan al quitar listas */
        const val ACCOUNT = "*"
        const val APP = "app"
        val KINDS = listOf("progress", "favorites", "recents")
        val META = setOf("at", "del", "u")
        val LIST_FIELDS = listOf("name", "type", "url", "members", "user", "pass", "epg", "ua", "extra")
        val PREFIX = Regex("^p\\d+\\|")
    }
}
