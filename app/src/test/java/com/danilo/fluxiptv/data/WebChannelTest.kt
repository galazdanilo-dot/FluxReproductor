package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WebChannelTest {
    @Test fun dsportsPlusFromPageMatchesListNames() {
        // la página escribe «DSPORTS+ Plus (613/1613)»: el «+» y el «Plus» son lo mismo
        val page = WebChannel.key("DSPORTS+ Plus")
        assertEquals("DSPORT PLUS", page)
        assertEquals(page, WebChannel.key("DSPORTS+"))
        assertEquals(page, WebChannel.key("CL: DSPORTS + HD"))
        assertEquals(page, WebChannel.key("DIRECTV SPORTS PLUS"))
    }

    @Test fun ignoresListTagsAndOptionMarks() {
        // la lista activa escribe «FCL• TNT SPORTS PREMIUM (HD) »3«»: etiqueta delante y opción al final
        assertEquals("TNT SPORTS PREMIUM", WebChannel.key("FCL• TNT SPORTS PREMIUM (HD) »3«"))
        assertEquals(WebChannel.key("TNT Sports Premium"), WebChannel.key("FCL• TNT SPORTS PREMIUM (HD) »3«"))
        assertEquals("DSPORT 4", WebChannel.key("FCL• DSPORTS 4 (HD) »1«"))
        assertEquals("DSPORT 1", WebChannel.key("CL• DSPORTS (HD) »2«"))
        assertEquals("DSPORT 1", WebChannel.key("CL• DIRECTV SPORTS (HD) »1«"))
        assertEquals("DSPORT PLUS", WebChannel.key("CL• DSPORTS+ (HD) »1«"))
        assertEquals("CANAL 13", WebChannel.key("CL• CANAL 13 (HD) »1«"))
    }

    @Test fun keepsExistingRules() {
        assertEquals("DSPORT 1", WebChannel.key("DSports"))
        assertEquals("DSPORT 1", WebChannel.key("DirecTV Sports"))
        assertEquals("DSPORT 2", WebChannel.key("DSPORTS 2"))
        assertEquals("DISNEY PLUS PREMIUM", WebChannel.key("Disney+ Premium"))
        assertEquals("ESPN 4", WebChannel.key("CL ESPN 4"))
    }
}
