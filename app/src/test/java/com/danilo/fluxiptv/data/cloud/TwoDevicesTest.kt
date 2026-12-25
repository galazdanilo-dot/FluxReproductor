package com.danilo.fluxiptv.data.cloud

import com.danilo.fluxiptv.data.Favorite
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.PlaylistType
import com.danilo.fluxiptv.data.UserStore
import com.danilo.fluxiptv.data.UserStore.Profile
import com.danilo.fluxiptv.data.WatchProgress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Dos TVs completas contra el emulador de Firestore, con las reglas reales (firebase/probar.sh). Sin emulador se salta */
class TwoDevicesTest {
    private val emulator = System.getenv("FIRESTORE_EMULATOR_HOST")
    private val sent = StringBuilder()
    private val api = CloudApi("k", "demo-flux", "", "") { m, url, body, token ->
        if (body?.contains("/lists/") != true) sent.append(url).append(body.orEmpty())
        val c = java.net.URI(url.replace("https://firestore.googleapis.com", "http://$emulator")).toURL().openConnection() as java.net.HttpURLConnection
        c.requestMethod = m; c.setRequestProperty("Content-Type", "application/json"); token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
        val code = c.responseCode
        CloudApi.Reply(code, (if (code < 400) c.inputStream else c.errorStream)?.readBytes()?.toString(Charsets.UTF_8).orEmpty(), 0)
    }
    private fun token(u: String): String {
        val b = { s: String -> java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray()) }
        return b("""{"alg":"none"}""") + "." + b("""{"email":"$u@x.cl","email_verified":true,"sub":"$u","user_id":"$u","aud":"demo-flux","iss":"https://securetoken.google.com/demo-flux","iat":0,"exp":9999999999}""") + "."
    }

    private class Tv(vararg val lists: Playlist, val m3u: List<String> = emptyList()) : LocalData {
        var shown = lists.toList()
        val profs = arrayListOf(Profile(0, "Principal", false, 0)); override var activeProfile = 0L
        val prog = HashMap<Pair<Long, String>, WatchProgress>(); val res = HashMap<String, UserStore.ResumeInfo>()
        val favs = LinkedHashMap<String, Favorite>(); val rec = HashMap<String, List<String>>(); val next = HashMap<String, UserStore.NextEp>()
        private fun fk(f: Favorite) = "${f.profileId}|${f.playlistId}|${f.kind}|${f.streamId}"
        override suspend fun playlists() = shown
        override fun profiles() = profs.toList()
        override fun ids(pid: Long) = m3u
        override suspend fun progress(prof: Long) = prog.filterKeys { it.first == prof }.values.toList()
        override fun resume(prof: Long, pid: Long, key: String) = res["$prof|$pid|$key"]
        override suspend fun favorites(prof: Long) = favs.values.filter { it.profileId == prof }
        override fun recents(prof: Long, pid: Long) = rec["$prof|$pid"].orEmpty()
        override fun nextEp(prof: Long, pid: Long) = next["$prof|$pid"]
        override fun saveProfile(p: Profile): Profile { val q = if (p.id < 0) p.copy(id = profs.maxOf { it.id } + 1) else p; profs.removeAll { it.id == q.id }; profs += q; return q }
        override fun removeProfile(id: Long) { profs.removeAll { it.id == id }; if (activeProfile == id) activeProfile = 0 }
        override suspend fun saveProgress(prof: Long, wp: WatchProgress, info: UserStore.ResumeInfo?) { prog[prof to "${wp.playlistId}|${wp.key}"] = wp; info?.let { res["$prof|${wp.playlistId}|${wp.key}"] = it } }
        override suspend fun setFavorite(f: Favorite, on: Boolean) { if (on) favs[fk(f)] = f else favs.remove(fk(f)) }
        override fun setRecents(prof: Long, pid: Long, ids: List<String>) { rec["$prof|$pid"] = ids }
        override fun setNextEp(prof: Long, pid: Long, n: UserStore.NextEp?) { if (n == null) next.remove("$prof|$pid") else next["$prof|$pid"] = n }
        val removed = HashSet<String>(); val extra = HashMap<Long, String>(); var prefs = mapOf("theme" to "neon", "tmdbKey" to "")
        override suspend fun saveList(p: Playlist): Long { val q = if (p.id == 0L) p.copy(id = (shown.maxOfOrNull { it.id } ?: 0) + 50) else p; shown = shown.filter { it.id != q.id } + q; return q.id }
        override suspend fun removeList(id: Long) { shown = shown.filter { it.id != id }; favs.values.removeAll { it.playlistId == id }; prog.keys.removeAll { it.second.startsWith("$id|") } }
        override fun removedLists() = removed.toSet()
        override fun forgetRemoved(prints: Set<String>) { removed.removeAll(prints) }
        override fun listExtra(pid: Long) = extra[pid] ?: "{}"
        override fun setListExtra(pid: Long, extra: String) { this.extra[pid] = extra }
        override fun settings() = prefs
        override fun setSettings(m: Map<String, String>) { prefs = m }
        /** Como en la app: se anota la huella antes de tocar la lista */
        fun byHand(home: String, id: Long, to: Playlist?) { removed += Portable(home, shown) { emptyList() }.print(id)!!; runBlocking { if (to == null) removeList(id) else saveList(to) } }
        fun watch(prof: Long, pid: Long, key: String, pos: Long, at: Long, url: String) = runBlocking { saveProgress(prof, WatchProgress(pid, key, "Título", pos, 100_000, at), UserStore.ResumeInfo(url, "https://image.tmdb.org/a.jpg", null)) }
        fun pos(prof: Long, pid: Long, key: String) = prog[prof to "$pid|$key"]?.positionMs
    }

    private val host = "http://panel.ejemplo"
    private fun x(id: Long, pass: String = "clavesecreta") = Playlist(id, "X", PlaylistType.XTREAM, host, "juanito", pass)
    private val film = "http://otro.ejemplo/movie/pepe/supersecreta/77.mkv"
    private fun m(id: Long) = Playlist(id, "M", PlaylistType.M3U, "http://otro.ejemplo/get.php?username=pepe&password=supersecreta")
    private val home = CloudApi.newId()
    private var t = 1_000_000_000_000L
    private val sala = Tv(x(1), m(2), m3u = listOf(film)); private val pieza = Tv(m(4), x(7), m3u = listOf(film))
    private val states = HashMap<Tv, SyncState>()
    private fun sync(tv: Tv, offset: Long = 0, pull: Boolean = true, all: Boolean = false) = runBlocking {
        t += 60_000
        // el estado se guarda y se lee como en la app
        val s = SyncState.decode(states[tv]?.encode()); states[tv] = s
        SyncEngine(api, tv, home, s).run(token(if (tv === sala) "ana" else "beto"), SyncEngine.Clock(offset) { t - offset }, pull, all)
    }

    @Before fun house() {
        assumeTrue("sin emulador", emulator != null)
        val code = CloudApi.newCode()
        api.commit("owner", listOf(CloudApi.Write("invited/ana@x.cl", mapOf("at" to 1))))   // «owner»: el emulador salta las reglas
        api.commit(token("ana"), listOf(CloudApi.Write("homes/$home", mapOf("owner" to "ana", "mail" to "ana@x.cl")), CloudApi.Write("homes/$home/members/ana", mapOf("name" to "Sala"))))
        api.commit(token("ana"), listOf(CloudApi.Write("pairs/$code", mapOf("home" to home, "expires" to java.util.Date(System.currentTimeMillis() + 500_000)))))
        api.commit(token("beto"), listOf(CloudApi.Write("homes/$home/members/beto", mapOf("name" to "Pieza", "code" to code))))
    }

    @Test fun keepsWatchingInTheOtherRoom() {
        sala.watch(0, 1, "movie:345", 40_000, t, "$host/movie/juanito/clavesecreta/345.mkv")
        sala.watch(0, 2, "movie:$film", 50_000, t, film)
        sync(sala); sync(pieza)
        assertEquals(40_000L, pieza.pos(0, 7, "movie:345"))
        assertEquals("$host/movie/juanito/clavesecreta/345.mkv", pieza.res["0|7|movie:345"]?.url)
        assertEquals("M3U: con su propio enlace", film, pieza.res["0|4|movie:$film"]?.url)
        // sigue en la pieza y vuelve a la sala
        pieza.watch(0, 7, "movie:345", 70_000, t, "x"); sync(pieza); sync(sala)
        assertEquals(70_000L, sala.pos(0, 1, "movie:345"))
        for (s in listOf("juanito", "clavesecreta", "pepe", "supersecreta", "ejemplo")) assertFalse("subió $s", sent.contains(s))
    }

    @Test fun nothingNewWritesNothing() {
        sala.watch(0, 1, "movie:1", 40_000, t, "$host/movie/juanito/clavesecreta/1.mkv"); sala.setRecents(0, 1, listOf("5"))
        runBlocking { sala.setFavorite(Favorite(1, Kind.LIVE, "5", t), true); pieza.setFavorite(Favorite(7, Kind.LIVE, "5", t + 5), true) }
        sync(sala); sync(pieza); sync(sala); sync(pieza)
        sent.clear(); sync(sala); sync(pieza); sync(sala)
        assertFalse(sent.contains(":commit"))
    }

    @Test fun favoritesAddAndRemove() {
        val f = Favorite(1, Kind.MOVIE, "9", t)
        runBlocking { sala.setFavorite(f, true) }; sync(sala); sync(pieza)
        assertEquals(listOf("7|9"), pieza.favs.values.map { "${it.playlistId}|${it.streamId}" })
        runBlocking { sala.setFavorite(f, false) }; sync(sala); sync(pieza)
        assertTrue(pieza.favs.isEmpty())
        sync(pieza); sync(sala); assertTrue("no revive", sala.favs.isEmpty())
        runBlocking { pieza.setFavorite(Favorite(7, Kind.MOVIE, "9", t), true) }; sync(pieza); sync(sala)
        assertEquals("se puede volver a poner", 1, sala.favs.size)
    }

    @Test fun aNewTvGetsEverythingLikeNetflix() {
        sala.extra[1] = """{"hlive":["9"]}"""; sala.prefs = mapOf("theme" to "dorado", "tmdbKey" to "abc")
        sala.shown = sala.shown + Playlist(3, "Todo junto", PlaylistType.MASTER, "master:1,2"); sala.saveProfile(Profile(1, "Ana", false, 1))
        runBlocking { sala.setFavorite(Favorite(1, Kind.LIVE, "5", t), true); sala.setFavorite(Favorite(3, Kind.LIVE, "1~5", t), true) }
        sala.watch(1, 1, "movie:345", 40_000, t, "$host/movie/juanito/clavesecreta/345.mkv"); sync(sala)
        val nueva = Tv(); sync(nueva)
        assertEquals(setOf("X|juanito|clavesecreta", "M||", "Todo junto||"), nueva.shown.map { "${it.name}|${it.username}|${it.password}" }.toSet())
        val xid = nueva.shown.first { it.name == "X" }.id; val junta = nueva.shown.first { it.type == PlaylistType.MASTER }
        assertEquals("la maestra usa los números de esta TV", setOf(xid, nueva.shown.first { it.name == "M" }.id), junta.url.removePrefix("master:").split(',').map { it.toLong() }.toSet())
        assertEquals(setOf("$xid|5", "${junta.id}|$xid~5"), nueva.favs.values.map { "${it.playlistId}|${it.streamId}" }.toSet())
        assertEquals(40_000L, nueva.pos(1, xid, "movie:345")); assertEquals("""{"hlive":["9"]}""", nueva.extra[xid]); assertEquals("dorado", nueva.prefs["theme"])
        sent.clear(); sync(nueva); sync(sala); assertFalse("nada que repetir", sent.contains(":commit"))
    }

    @Test fun removingAListByHandRemovesItEverywhere() {
        sync(sala); sync(pieza); sala.byHand(home, 1, null); sync(sala); sync(pieza)
        assertEquals(listOf("M"), pieza.shown.map { it.name }); sync(pieza); sync(sala); assertEquals(1, sala.shown.size)
        sala.shown = sala.shown + x(30); sync(sala); sync(pieza); assertEquals("se puede volver a agregar", 2, pieza.shown.size)
    }

    @Test fun losingTheDataBringsTheListsBack() {
        runBlocking { sala.setFavorite(Favorite(1, Kind.LIVE, "5", t), true) }; sync(sala); sync(pieza)
        sala.shown = emptyList(); sala.favs.clear(); sync(sala); sync(pieza)
        assertEquals(2, pieza.shown.size); assertEquals(1, pieza.favs.size); assertEquals(2, sala.shown.size); assertEquals(1, sala.favs.size)
    }

    @Test fun aNewPasswordReachesTheOthers() {
        runBlocking { sala.setFavorite(Favorite(1, Kind.LIVE, "5", t), true) }; sync(sala); sync(pieza)
        sala.byHand(home, 1, x(1, "nueva-clave")); sync(sala); sync(pieza)
        assertEquals("nueva-clave", pieza.shown.first { it.id == 7L }.password); assertEquals(2, pieza.shown.size); assertEquals(1, pieza.favs.size)
        // cambia de servidor: la anterior se reemplaza y los favoritos siguen
        sala.byHand(home, 1, x(1).copy(url = "http://nuevo.panel")); sync(sala); sync(pieza)
        assertEquals(setOf("http://nuevo.panel", m(4).url), pieza.shown.map { it.url }.toSet()); assertEquals(1, pieza.favs.size)
    }

    @Test fun settingsFollowThePerson() {
        sala.prefs = mapOf("theme" to "dorado", "tmdbKey" to ""); pieza.prefs = mapOf("theme" to "neon", "tmdbKey" to "clave-tmdb")
        sync(sala); sync(pieza); sync(sala)
        assertEquals("lo vacío se completa con lo del otro", mapOf("theme" to "dorado", "tmdbKey" to "clave-tmdb"), sala.prefs); assertEquals(sala.prefs, pieza.prefs)
        pieza.prefs = pieza.prefs + ("theme" to "azul"); sync(pieza); sync(sala); assertEquals("azul", sala.prefs["theme"])
    }

    @Test fun profilesAreTheSameEverywhere() {
        sala.saveProfile(Profile(0, "Danilo", false, 3)); sala.saveProfile(Profile(1, "Ana", false, 1)); sala.saveProfile(Profile(2, "Niños", true, 2))
        pieza.saveProfile(Profile(1, "ana", false, 5)); sala.watch(1, 1, "ep:8", 33_000, t, "$host/series/juanito/clavesecreta/8.mkv")
        sync(sala); sync(pieza)
        assertEquals(setOf("Danilo|false", "Ana|false", "Niños|true"), pieza.profs.map { "${it.name}|${it.kids}" }.toSet())
        assertEquals("el avance queda en el perfil de Ana", 33_000L, pieza.pos(1, 7, "ep:8")); assertNull(pieza.pos(0, 7, "ep:8"))
        // borrarlo en un equipo mientras el otro lo usa
        pieza.activeProfile = pieza.profs.first { it.kids }.id
        sala.removeProfile(2); sync(sala); sync(pieza)
        assertEquals(0L, pieza.activeProfile); assertEquals(2, pieza.profs.size)
        sync(sala); assertEquals(2, sala.profs.size)
    }

    @Test fun recentsAndNextEpisode() {
        sala.setRecents(0, 1, listOf("a", "b")); pieza.setRecents(0, 7, listOf("c", "b"))
        sala.setNextEp(0, 1, UserStore.NextEp("Serie", null, listOf("T1E2"), listOf("$host/series/juanito/clavesecreta/12.mkv"), listOf("ep:12")))
        sync(sala); sync(pieza); sync(sala)
        assertEquals(setOf("a", "b", "c"), sala.recents(0, 1).toSet()); assertEquals(sala.recents(0, 1), pieza.recents(0, 7))
        assertEquals(listOf("ep:12"), pieza.nextEp(0, 7)?.keys); assertEquals("$host/series/juanito/clavesecreta/12.mkv", pieza.nextEp(0, 7)?.urls?.single())
        pieza.setNextEp(0, 7, null); pieza.setRecents(0, 7, listOf("z") + pieza.recents(0, 7)); sync(pieza); sync(sala)
        assertNull(sala.nextEp(0, 1)); assertEquals("z", sala.recents(0, 1).first())
    }

    @Test fun aWrongClockDoesNotWin() {
        val year = 365L * 86_400_000
        // la pieza cree que es un año después
        pieza.watch(0, 7, "movie:3", 10_000, t + year, "x"); sync(pieza, offset = -year)
        sala.watch(0, 1, "movie:3", 90_000, t + 1000, "x"); sync(sala); sync(pieza, offset = -year)
        assertEquals(90_000L, pieza.pos(0, 7, "movie:3"))
    }

    @Test fun whileWatchingItOnlyUploads() {
        sync(sala); sync(pieza)
        pieza.watch(0, 7, "movie:4", 10_000, t, "x"); sync(pieza)
        sala.watch(0, 1, "movie:5", 10_000, t, "x"); sent.clear(); sync(sala, pull = false)
        assertTrue(sent.contains(":commit")); assertFalse(sent.contains(":runQuery"))
        sync(sala); assertEquals("lo del otro llega al terminar", 10_000L, sala.pos(0, 1, "movie:4"))
    }

    @Test fun titlesThatWereMissingArriveWhenTheListLoads() {
        val nueva = Tv(m(4).copy(lastUpdated = 1)); sala.watch(0, 2, "movie:$film", 50_000, t, film); sync(sala)
        sync(nueva); assertNull(nueva.pos(0, 4, "movie:$film"))
        val lista = Tv(m(4).copy(lastUpdated = 2), m3u = listOf(film)); states[lista] = states.getValue(nueva)
        sync(lista); assertEquals(50_000L, lista.pos(0, 4, "movie:$film"))
    }

    @Test fun manyTitlesTravelInParts() {
        repeat(450) { sala.watch(0, 1, "movie:$it", 40_000L + it, t + it, "x") }
        sync(sala); sync(pieza); assertEquals(450, pieza.prog.size)
    }
}
