package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaFireUpdateTest {
    private val a = "a".repeat(64); private val b = "b".repeat(64); private val c = "c".repeat(64)

    @Test fun sameAsInstalledIsUpToDate() = assertEquals(false to a, MediaFireUpdate.decide(a, a, null))

    // versión de prueba instalada a mano: lo publicado es otro pero ya estaba antes
    @Test fun firstLookDoesNotWarnAboutWhatWasAlreadyThere() = assertEquals(false to b, MediaFireUpdate.decide(a, b, null))

    @Test fun stillTheSamePublishedFileDoesNotWarn() = assertEquals(false to b, MediaFireUpdate.decide(a, b, b))

    @Test fun newUploadWarns() {
        assertEquals(true to a, MediaFireUpdate.decide(a, b, a))   // se instaló lo publicado y luego se subió otra
        assertEquals(true to b, MediaFireUpdate.decide(a, c, b))   // versión de prueba y luego se publicó otra
    }

    @Test fun readsHashFromMediaFire() {
        val json = """{"response":{"action":"file/get_info","file_info":{"quickkey":"4gxagujd6n0cnph","size":"10848791",
            "hash":"3f5654c4f030e2b63c535581e7951a8415435e59c9aff80e0f429fb6c7a3d57b"},"result":"Success"}}"""
        assertEquals("3f5654c4f030e2b63c535581e7951a8415435e59c9aff80e0f429fb6c7a3d57b", MediaFireUpdate.publishedHash(json))
        assertEquals(null, MediaFireUpdate.publishedHash("""{"response":{"result":"Error"}}"""))
    }
}
