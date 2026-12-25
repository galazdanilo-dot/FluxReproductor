package com.danilo.fluxiptv.data.cloud

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CloudApiTest {
    private val calls = ArrayList<Triple<String, String, String?>>()
    private var reply: (String) -> CloudApi.Reply = { CloudApi.Reply(200, "{}", 0) }
    private val api = CloudApi("CLAVE", "proy", "cli", "sec") { _, url, body, token -> calls += Triple(url, body.orEmpty(), token); reply(url) }

    private fun messageOf(block: () -> Unit): String { try { block() } catch (e: CloudApi.CloudError) { return e.message!! }; fail("no falló"); return "" }

    @Test fun signsInAndKeepsTheSession() {
        reply = { CloudApi.Reply(200, """{"localId":"u1","idToken":"t1","refreshToken":"r1","expiresIn":"3600","email":"a@b.cl"}""", 0) }
        val s = api.email("a@b.cl", "secreta1", create = false, link = null)
        assertEquals("u1", s.uid); assertEquals("r1", s.refresh)
        assertTrue(calls.last().first.contains("signInWithPassword"))
        api.email("a@b.cl", "secreta1", create = true, link = "t0")
        assertTrue(calls.last().first.contains("signUp")); assertEquals("t0", JSONObject(calls.last().second).getString("idToken"))
    }

    @Test fun errorsAreInSpanish() {
        fun err(code: String) { reply = { CloudApi.Reply(400, """{"error":{"message":"$code"}}""", 0) } }
        err("INVALID_LOGIN_CREDENTIALS"); assertEquals("El correo o la clave no son correctos.", messageOf { api.email("a", "b", false, null) })
        err("EMAIL_EXISTS"); assertEquals("Ese correo ya tiene cuenta.", messageOf { api.email("a", "b", true, null) })
        err("WEAK_PASSWORD : Password should be at least 6 characters"); assertEquals("La clave debe tener al menos 6 letras o números.", messageOf { api.email("a", "b", true, null) })
        err("ALGO_RARO"); assertFalse(messageOf { api.email("a", "b", true, null) }.contains("ALGO_RARO"))
    }

    @Test fun googleWaitsForThePhone() {
        reply = { CloudApi.Reply(200, """{"device_code":"d","user_code":"AB-CD","verification_url":"https://www.google.com/device","expires_in":1800,"interval":5}""", 0) }
        val g = api.googleStart(); assertEquals("AB-CD", g.userCode); assertEquals(5, g.everySec)
        reply = { CloudApi.Reply(428, """{"error":"authorization_pending"}""", 0) }
        assertEquals(null, api.googlePoll(g))
        reply = { CloudApi.Reply(403, """{"error":"access_denied"}""", 0) }
        assertEquals("Se canceló el acceso desde el celular.", messageOf { api.googlePoll(g) })
        reply = { CloudApi.Reply(400, """{"error":"expired_token"}""", 0) }
        assertEquals("El código venció. Pide uno nuevo.", messageOf { api.googlePoll(g) })
        reply = { CloudApi.Reply(200, """{"id_token":"gid"}""", 0) }
        assertEquals("gid", api.googlePoll(g))
    }

    @Test fun writesAndReadsTheSameValues() {
        val f = mapOf("t" to "ñandú", "n" to 7L, "b" to true, "l" to listOf("a", "b"))
        api.commit("tok", listOf(CloudApi.Write("homes/h/profiles/p", f, stamp = true)))
        val w = JSONObject(calls.last().second).getJSONArray("writes").getJSONObject(0)
        assertEquals("tok", calls.last().third)
        assertEquals("projects/proy/databases/(default)/documents/homes/h/profiles/p", w.getJSONObject("update").getString("name"))
        assertEquals("REQUEST_TIME", w.getJSONArray("updateTransforms").getJSONObject(0).getString("setToServerValue"))
        w.getJSONObject("update").getJSONObject("fields").put("u", JSONObject().put("timestampValue", "2026-12-25T10:00:00.5Z"))
        reply = { CloudApi.Reply(200, """[{"document":${w.getJSONObject("update")}},{"readTime":"x"}]""", 0) }
        val d = api.changes("tok", "homes/h/profiles", "", 300).single()
        assertEquals("p", d.id); assertEquals(f, d.data - "u"); assertEquals("2026-12-25T10:00:00.5Z", d.data["u"])
    }

    @Test fun missingDocumentIsNull() {
        reply = { CloudApi.Reply(404, "{}", 0) }
        assertEquals(null, api.get("t", "pairs/ABCDEFGH"))
    }

    @Test fun codesAreEasyToRead() {
        repeat(200) { assertTrue(CloudApi.newCode().matches(Regex("[A-HJ-NP-Z2-9]{8}"))) }
        assertEquals("ABCD2345", CloudApi.cleanCode(" abcd-2345 "))
        assertEquals(null, CloudApi.cleanCode("ABCD234")); assertEquals(null, CloudApi.cleanCode("ABCD2340"))
    }

    @Test fun knowsIfTheMailIsReallyTheirs() {
        reply = { CloudApi.Reply(200, """{"users":[{"localId":"u","emailVerified":true}]}""", 0) }; assertTrue(api.verified("t"))
        reply = { CloudApi.Reply(200, """{"users":[{"localId":"u"}]}""", 0) }; assertEquals(false, api.verified("t"))
        reply = { CloudApi.Reply(200, "{}", 0) }; assertEquals(false, api.verified("t"))
    }

    @Test fun readsTheGuestList() {
        reply = { CloudApi.Reply(200, """{"documents":[{"name":"p/invited/a@b.cl","fields":{"admin":{"booleanValue":true}}},{"name":"p/invited/c@d.cl"}]}""", 0) }
        assertEquals(listOf("a@b.cl" to true, "c@d.cl" to null), api.list("t", "invited").map { it.id to it.data["admin"] })
        reply = { CloudApi.Reply(200, "{}", 0) }; assertTrue(api.list("t", "invited").isEmpty())
    }

    @Test fun guestMailsAreSavedInOneWay() {
        assertEquals("ana.p@x.cl", CloudApi.cleanMail("  Ana.P@X.cl "))
        for (bad in listOf("ana", "ana@x", "a b@x.cl", "a/b@x.cl", "")) assertEquals(null, CloudApi.cleanMail(bad))
    }
}
