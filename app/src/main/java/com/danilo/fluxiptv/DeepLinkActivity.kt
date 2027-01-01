package com.danilo.fluxiptv

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.player.PlayerActivity

/** Recibe los enlaces flux:// (tarjetas de la pantalla de inicio de Android TV) */
class DeepLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        val pid = uri?.getQueryParameter("pid")?.toLongOrNull()
        val sid = uri?.getQueryParameter("sid")
        val cat = uri?.getQueryParameter("cat")
        // flux2://last: el último canal visto (al reinstalar la app vuelve al canal que se estaba viendo)
        val app = application as FluxApp
        val lastPid = app.prefs.current.activePlaylistId
        val lastSid = if (uri?.authority == "last") app.userStore.recents(lastPid).firstOrNull() else null
        // pruebas desde el computador (comparar listas): flux2://lists anota las listas en el registro;
        // flux2://find?pid=3&q=espn&n=0 abre el canal en vivo n.º n cuyo nombre contiene q en esa lista
        if (uri?.authority == "lists") {
            kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { app.db.playlists().all() }
                .forEach { android.util.Log.i("FluxBench", "lista ${it.id} · ${it.name.trim()} · ${it.type}") }
            finish(); return
        }
        // flux2://neweps: como si una serie seguida hubiera sumado sus 2 últimos episodios (para ver la fila)
        if (uri?.authority == "neweps") {
            com.danilo.fluxiptv.data.NewEpisodes.simulate(this, app.userStore.activeProfile)
            finish(); return
        }
        val q = uri?.getQueryParameter("q")
        if (uri?.authority == "find" && pid != null && !q.isNullOrBlank()) {
            val n = uri.getQueryParameter("n")?.toIntOrNull() ?: 0
            val found = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { app.repo.library.search(pid, q) }
                .filter { it.kind == Kind.LIVE }
            android.util.Log.i("FluxBench", "buscar «$q» en lista $pid: ${found.size} canales · " +
                found.take(12).mapIndexed { i, s -> "$i=${s.name}" }.joinToString(" | "))
            found.getOrNull(n)?.let { s ->
                android.util.Log.i("FluxBench", "abrir lista $pid: ${s.name}")
                startActivity(PlayerActivity.intentFor(this, pid, Kind.LIVE, s.categoryId, s.streamId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            }
            finish(); return
        }
        // prueba: cómo da un portal MAC sus series y enlaces (solo formas y cantidades)
        if (uri?.authority == "portal" && pid != null) {
            Thread {
                runCatching {
                    kotlinx.coroutines.runBlocking {
                        val p = app.db.playlists().get(pid)?.takeIf { it.type == com.danilo.fluxiptv.data.PlaylistType.STALKER } ?: return@runBlocking
                        val l = app.repo.library
                        com.danilo.fluxiptv.data.StalkerSessions.get(p).vodReport(l.listNewest(pid, Kind.SERIES, 1).first().streamId, l.listNewest(pid, Kind.MOVIE, 1).firstOrNull()?.url)
                            .forEach { android.util.Log.i("FluxBench", "portal · ${it.take(1500)}") }
                    }
                }.onFailure { android.util.Log.i("FluxBench", "portal · ${it.javaClass.simpleName}") }
            }.start()
            finish(); return
        }
        // tarjeta de «Continuar viendo» de Google TV: sigue la película o el episodio donde quedó
        val key = uri?.getQueryParameter("key")
        if (uri?.authority == "resume" && pid != null && !key.isNullOrBlank()) {
            val info = app.userStore.resume(pid, key)
            val title = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { runCatching { app.repo.progress.get(pid, key)?.title }.getOrNull() }
            if (info != null) {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                PlayerActivity.startQueue(this, pid, listOf(title ?: ""), listOf(info.url), listOf(key), 0, info.logo,
                    info.altUrl?.let { listOf(it) })
            } else startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish(); return
        }
        if (uri?.authority == "play" && pid != null && sid != null && cat != null) {
            startActivity(PlayerActivity.intentFor(this, pid, Kind.LIVE, cat, sid).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else if (lastSid != null) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            startActivity(PlayerActivity.intentFor(this, lastPid, Kind.LIVE, com.danilo.fluxiptv.data.VirtualCat.RECENT, lastSid)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            // si la app ya está abierta, vuelve a su pantalla principal (sin apilar otra)
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }
}
