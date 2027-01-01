package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class StalkerSessionTest {
    private val mac = "00:1A:79:00:00:01"

    /** Portal falso: responde según la acción; registra cada pedido. */
    private class Fake(val handler: (url: String, n: Int) -> Pair<Int, String>) : PortalHttp {
        val calls = ArrayList<Pair<String, Map<String, String>>>()
        val timeouts: MutableList<Long> = java.util.Collections.synchronizedList(ArrayList())
        override fun get(url: String, headers: Map<String, String>, timeoutMs: Long): Pair<Int, String> {
            // varios hilos piden a la vez: sin esto se perdía un pedido de la cuenta y la prueba fallaba a veces
            val n = synchronized(calls) {
                calls += url to headers
                timeouts += timeoutMs
                calls.count { it.first.action() == url.action() }
            }
            return handler(url, n)
        }
    }

    companion object {
        fun String.action() = Regex("action=([a-z_]+)").find(this)?.groupValues?.get(1) ?: ""
        const val OK_HS = """{"js":{"token":"T1"}}"""
        const val OK_PROFILE = """{"js":{"status":0,"blocked":"0"}}"""
        const val LINK = """{"js":{"cmd":"ffmpeg http://portal.test/play/x?ext=.ts"}}"""
    }

    private fun normal(url: String, n: Int): Pair<Int, String> = when (url.action()) {
        "handshake" -> 200 to OK_HS
        "get_profile" -> 200 to OK_PROFILE
        "create_link" -> 200 to LINK
        else -> 200 to """{"js":[]}"""
    }

    private val sleeps = ArrayList<Long>()
    private fun session(f: Fake) = StalkerSession("http://portal.test/c/", mac, f) { sleeps += it }

    @Test fun findsSecondEndpoint() {
        val f = Fake { url, n -> if (url.startsWith("http://portal.test/portal.php")) 404 to "" else normal(url, n) }
        assertEquals("http://portal.test/play/x?ext=.ts", session(f).createLink("ffmpeg http://localhost/ch/1_"))
        assertTrue(f.calls.last().first.startsWith("http://portal.test/c/portal.php?type=itv&action=create_link"))
    }

    @Test fun neverSendsXUserAgent() {
        val f = Fake(::normal)
        session(f).createLink("ffmpeg http://localhost/ch/1_")
        assertTrue(f.calls.none { (_, h) -> h.keys.any { it.equals("X-User-Agent", ignoreCase = true) } })
    }

    @Test fun sendsCookieAndBearer() {
        val f = Fake(::normal)
        session(f).createLink("ffmpeg http://localhost/ch/1_")
        val (url, h) = f.calls.last()
        assertEquals("mac=$mac; stb_lang=en; timezone=America/Santiago", h["Cookie"])
        assertEquals("Bearer T1", h["Authorization"])
        assertEquals(StalkerApi.UA, h["User-Agent"])
        assertTrue(url.endsWith("&JsHttpRequest=1-xml"))
        assertTrue(url.contains("cmd=ffmpeg+http%3A%2F%2Flocalhost%2Fch%2F1_") || url.contains("cmd=ffmpeg%20http%3A%2F%2Flocalhost%2Fch%2F1_"))
    }

    @Test fun expiredTokenRedoesHandshake() {
        val f = Fake { url, n -> if (url.action() == "create_link" && n == 1) 401 to "" else normal(url, n) }
        assertEquals("http://portal.test/play/x?ext=.ts", session(f).createLink("ffmpeg http://localhost/ch/1_"))
        assertEquals(2, f.calls.count { it.first.action() == "handshake" })
    }

    @Test fun aBlankAnswerRedoesHandshake() {
        val f = Fake { url, n -> if (url.action() == "create_link" && n == 1) 200 to "" else normal(url, n) }
        assertEquals("http://portal.test/play/x?ext=.ts", session(f).createLink("ffmpeg http://localhost/ch/1_"))
        assertEquals(2, f.calls.count { it.first.action() == "handshake" })
    }

    @Test fun alwaysBlankIsReturnedAsIs() {
        val f = Fake { url, n -> if (url.action() == "get_all_channels") 200 to "" else normal(url, n) }
        assertEquals("", session(f).call("type=itv&action=get_all_channels"))
        assertEquals(2, f.calls.count { it.first.action() == "handshake" })
    }

    @Test fun retriesOn522() {
        val f = Fake { url, n -> if (url.action() == "create_link" && n == 1) 522 to "error code: 522" else normal(url, n) }
        assertEquals("http://portal.test/play/x?ext=.ts", session(f).createLink("ffmpeg http://localhost/ch/1_"))
        assertEquals(listOf(1000L), sleeps)
    }

    @Test fun givesUpAfterThreeFailures() {
        val f = Fake { url, n -> if (url.action() == "create_link") 522 to "error code: 522" else normal(url, n) }
        try {
            session(f).createLink("ffmpeg http://localhost/ch/1_"); fail()
        } catch (e: StalkerException) {
            assertEquals("No se pudo conectar al portal", e.message)
        }
        assertEquals(3, f.calls.count { it.first.action() == "create_link" })
        assertEquals(listOf(1000L, 2000L), sleeps)
    }

    @Test fun checkOk() {
        assertNull(session(Fake(::normal)).check())
    }

    @Test fun checkReportsBlocked() {
        val f = Fake { url, n -> if (url.action() == "get_profile") 200 to """{"js":{"status":0,"blocked":"1"}}""" else normal(url, n) }
        assertEquals("La cuenta está bloqueada", session(f).check())
    }

    @Test fun checkReportsRejectedMac() {
        val f = Fake { url, n -> if (url.action() == "handshake") 200 to """{"js":[]}""" else normal(url, n) }
        assertEquals("El portal no acepta esta MAC", session(f).check())
    }

    @Test fun checkReportsUnreachable() {
        val f = Fake { _, _ -> -1 to "" }
        assertEquals("No se pudo conectar al portal", session(f).check())
    }

    @Test fun slowListDownloadDoesNotBlockChannelLink() {
        val release = java.util.concurrent.CountDownLatch(1)
        val f = Fake { url, n ->
            if (url.action() == "get_all_channels") { release.await(5, java.util.concurrent.TimeUnit.SECONDS); 200 to """{"js":[]}""" }
            else normal(url, n)
        }
        val s = session(f)
        s.check()
        val list = Thread { s.call("type=itv&action=get_all_channels") }.apply { start() }
        Thread.sleep(200)
        var link: String? = null
        val zap = Thread { link = s.createLink("ffmpeg http://localhost/ch/1_") }.apply { start() }
        zap.join(2_000)
        val done = !zap.isAlive
        release.countDown(); list.join(); zap.join()
        assertTrue("el enlace esperó a que terminara la lista", done)
        assertEquals("http://portal.test/play/x?ext=.ts", link)
    }

    @Test fun concurrentAuthFailuresLoginOnce() {
        var expired = true
        val f = Fake { url, n ->
            when (url.action()) {
                "create_link" -> if (expired) 401 to "" else normal(url, n)
                "handshake" -> { if (n > 1) expired = false; normal(url, n) }
                else -> normal(url, n)
            }
        }
        val s = session(f)
        s.check()
        val t = (1..3).map { Thread { s.createLink("ffmpeg http://localhost/ch/1_") }.apply { start() } }
        t.forEach { it.join() }
        assertTrue(f.calls.count { it.first.action() == "handshake" } <= 3)
    }

    @Test fun clientErrorIsNotAnEmptyAnswer() {
        val f = Fake { url, n -> if (url.action() == "get_all_channels") 429 to "Too Many Requests" else normal(url, n) }
        try {
            session(f).call("type=itv&action=get_all_channels"); fail()
        } catch (e: StalkerException) {
            assertEquals("El portal respondió 429", e.message)
        }
    }

    // el portal a veces deja un pedido colgado ~20 s (522 de Cloudflare): mejor cortar antes y reintentar
    @Test fun openingAChannelNeverWaitsLongOnOneRequest() {
        val f = Fake(::normal)
        val s = session(f)
        s.createLink("ffmpeg http://localhost/ch/1_")
        s.createLink("ffmpeg http://localhost/ch/2_") // ya con sesión
        assertTrue(f.timeouts.toString(), f.timeouts.all { it <= 3_000 })
    }

    // ~1 de cada 5 pedidos se queda colgado ~20 s: reintentar al tiro, sin pausa (la espera ya pasó)
    @Test fun channelLinkSurvivesFourStuckRequestsInARow() {
        val stuck = -1 to "InterruptedIOException: timeout"
        val f = Fake { url, n -> if (url.action() == "create_link" && n <= 4) stuck else normal(url, n) }
        assertEquals("http://portal.test/play/x?ext=.ts", session(f).createLink("ffmpeg http://localhost/ch/1_"))
        assertEquals(emptyList<Long>(), sleeps)
    }

    @Test fun stuckGreetingDoesNotSkipTheRightAddress() {
        val f = Fake { url, n ->
            if (url.startsWith("http://portal.test/portal.php") && url.action() == "handshake" && n == 1) -1 to "InterruptedIOException: timeout"
            else normal(url, n)
        }
        session(f).createLink("ffmpeg http://localhost/ch/1_")
        assertTrue(f.calls.last().first.startsWith("http://portal.test/portal.php?type=itv&action=create_link"))
    }

    private fun page(url: String, total: Int): String {
        val n = Regex("[?&]p=(\\d+)").find(url)!!.groupValues[1].toInt()
        val ids = ((n - 1) * 14 + 1..minOf(n * 14, total))
        return """{"js":{"total_items":$total,"max_page_items":14,"data":[${ids.joinToString(",") { """{"id":"$it","name":"C$it","number":"$it","tv_genre_id":"3","cmd":"ffmpeg http://localhost/ch/$it"}""" }}]}}"""
    }

    @Test fun readsChannelsPageByPage() = kotlinx.coroutines.runBlocking {
        val f = Fake { url, n -> if (url.action() == "get_ordered_list") 200 to page(url, 40) else normal(url, n) }
        val (l, missing) = session(f).channelsByPages()
        assertEquals((1..40).map { "$it" }, l.map { it.id }); assertEquals(0, missing)
        assertEquals(3, f.calls.count { it.first.action() == "get_ordered_list" })
    }

    @Test fun aPageThatNeverArrivesIsCounted() = kotlinx.coroutines.runBlocking {
        val f = Fake { url, n -> if (url.action() == "get_ordered_list") 200 to (if ("&p=2&" in url) "" else page(url, 40)) else normal(url, n) }
        val (l, missing) = session(f).channelsByPages()
        assertEquals(26, l.size); assertEquals(1, missing)
    }

    @Test fun emptyPortalHasNoPages() = kotlinx.coroutines.runBlocking {
        val (l, missing) = session(Fake(::normal)).channelsByPages()
        assertTrue(l.isEmpty()); assertEquals(0, missing)
    }

    @Test fun shapeNeverShowsTheData() {
        assertEquals("sin js", StalkerApi.shape("").substringAfter(", "))
        val s = StalkerApi.shape("""{"js":{"status":0,"mac":"$mac","token":"SECRETO"}}""")
        assertTrue("status=0" in s); assertTrue(mac !in s && "SECRETO" !in s)
    }
}
