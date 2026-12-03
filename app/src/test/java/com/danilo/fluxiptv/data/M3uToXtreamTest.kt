package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Enlaces M3U que en verdad son cuentas Xtream (get.php?username=…&password=…), 03/12/2026 */
class M3uToXtreamTest {
    private fun m3u(url: String, epg: String = "") = Playlist(name = "Mi lista", type = PlaylistType.M3U, url = url, epgUrl = epg, userAgent = "UA")

    @Test fun getPhpBecomesXtream() {
        val x = XtreamApi.asXtream(m3u("http://srv.example.com:8080/get.php?username=ana&password=x1y2&type=m3u_plus&output=ts"))!!
        assertEquals(PlaylistType.XTREAM, x.type)
        assertEquals("http://srv.example.com:8080", x.url)
        assertEquals("ana", x.username); assertEquals("x1y2", x.password)
        // se conserva lo demás de la lista
        assertEquals("Mi lista", x.name); assertEquals("UA", x.userAgent)
    }

    @Test fun parametersInAnyOrderAndEncoded() {
        val x = XtreamApi.asXtream(m3u("https://srv.example.com/get.php?type=m3u&password=a%40b&username=juan%20p"))!!
        assertEquals("https://srv.example.com", x.url)
        assertEquals("juan p", x.username); assertEquals("a@b", x.password)
    }

    @Test fun pathBeforeGetPhpIsKept() {
        assertEquals("http://h.example.com:80/iptv", XtreamApi.asXtream(m3u("http://h.example.com:80/iptv/get.php?username=u&password=p"))!!.url)
    }

    @Test fun guideOfTheSameServerIsDropped() {
        // la guía xmltv.php de la misma cuenta la pone Xtream solo; una guía de otro lado se mantiene
        assertEquals("", XtreamApi.asXtream(m3u("http://s.example.com/get.php?username=u&password=p", "http://s.example.com/xmltv.php?username=u&password=p"))!!.epgUrl)
        assertEquals("http://epg.example.org/g.xml", XtreamApi.asXtream(m3u("http://s.example.com/get.php?username=u&password=p", "http://epg.example.org/g.xml"))!!.epgUrl)
    }

    @Test fun plainM3uStaysM3u() {
        assertNull(XtreamApi.asXtream(m3u("https://raw.example.com/lista.m3u")))
        assertNull(XtreamApi.asXtream(m3u("http://s.example.com/get.php?username=u")))           // sin clave
        assertNull(XtreamApi.asXtream(m3u("http://s.example.com/get.php?username=&password=p"))) // usuario vacío
        assertNull(XtreamApi.asXtream(Playlist(name = "x", type = PlaylistType.XTREAM, url = "http://s.example.com", username = "u", password = "p")))
    }
}
