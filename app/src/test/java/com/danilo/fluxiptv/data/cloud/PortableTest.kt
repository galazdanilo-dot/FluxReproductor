package com.danilo.fluxiptv.data.cloud

import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.PlaylistType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Lo que viaja entre equipos: se reconoce al otro lado y nunca lleva claves */
class PortableTest {
    private val home = "hogar-secreto-1234567890"
    private fun x(id: Long, user: String = "juanito", url: String = "http://panel.ejemplo:8080") =
        Playlist(id, "Lista $id", PlaylistType.XTREAM, url, user, "clavesecreta")
    private val m3uUrl = "http://otro.ejemplo/movie/pepe/supersecreta/77.mkv"
    private fun m3u(id: Long) = Playlist(id, "M3U", PlaylistType.M3U, "http://otro.ejemplo/get.php?username=pepe&password=supersecreta")
    private val a = Portable(home, listOf(x(1), m3u(2), Playlist(3, "Todo", PlaylistType.MASTER, "master:1,2"))) { if (it == 2L) listOf(m3uUrl) else emptyList() }
    // el otro equipo: las mismas listas con otros números
    private val b = Portable(home, listOf(m3u(5), x(9, url = "http://PANEL.ejemplo:8080/"), Playlist(12, "Junta", PlaylistType.MASTER, "master:9,5"))) { if (it == 5L) listOf(m3uUrl) else emptyList() }
    private fun clean(s: String?) = listOf("juanito", "clavesecreta", "pepe", "supersecreta", "ejemplo", "http").forEach { assertFalse("$s lleva $it", s.orEmpty().contains(it, true)) }

    @Test fun sameListIsRecognizedInTheOtherDevice() {
        assertEquals(9L, b.playlist(a.print(1)!!)?.id)
        assertEquals(5L, b.playlist(a.print(2)!!)?.id)
        assertEquals(12L, b.playlist(a.print(3)!!)?.id)
        assertNull(Portable(home, listOf(x(4, user = "otra"))) { emptyList() }.playlist(a.print(1)!!))
        // la huella depende del hogar: no sirve para reconocer listas en otra casa
        assertNotEquals(a.print(1), Portable("otro-hogar-1234567890", listOf(x(1))) { emptyList() }.print(1))
    }

    @Test fun idsTravelWithoutSecrets() {
        for ((pid, id, there, other) in listOf(
            listOf(1L, "345", 9L, "345"), listOf(2L, m3uUrl, 5L, m3uUrl),
            listOf(3L, "1~345", 12L, "9~345"), listOf(3L, "2~$m3uUrl", 12L, "5~$m3uUrl"))) {
            val ref = a.refOf(pid as Long, id as String)!!
            clean(ref)
            assertEquals(other, b.idOf(there as Long, ref))
        }
        assertNull("no está en este equipo", b.idOf(5L, a.refOf(2, "http://otro.ejemplo/movie/pepe/supersecreta/88.mkv")!!))
    }

    @Test fun linksAreRebuiltWithTheLocalPassword() {
        for (u in listOf("http://panel.ejemplo:8080/movie/juanito/clavesecreta/345.mkv", "http://panel.ejemplo:8080/series/juanito/clavesecreta/9.mp4", m3uUrl)) {
            val link = a.linkOf(if (u == m3uUrl) 2 else 1, u)!!
            clean(link)
            assertEquals(u.lowercase(), b.urlOf(link)?.lowercase())
        }
        // un episodio visto en la lista maestra lleva la lista de donde viene
        assertEquals("http://PANEL.ejemplo:8080/series/juanito/clavesecreta/9.mp4", b.urlOf(a.linkOf(3, "http://panel.ejemplo:8080/series/juanito/clavesecreta/9.mp4")!!))
        assertNull("un enlace desconocido no se comparte", a.linkOf(1, "http://raro.ejemplo/x?token=abc"))
        assertNull(a.linkOf(1, "file:///sdcard/grabacion.ts"))
    }

    @Test fun logosWithTheListAddressStayHome() {
        assertEquals("https://image.tmdb.org/t/p/w300/a.jpg", a.safeLogo("https://image.tmdb.org/t/p/w300/a.jpg"))
        assertNull(a.safeLogo("http://panel.ejemplo:8080/images/a.jpg"))
        assertNull(a.safeLogo("http://cdn.x/juanito/clavesecreta/a.jpg"))
        assertNull(a.safeLogo(null))
    }
}
