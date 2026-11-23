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

    @Test fun keepsExistingRules() {
        assertEquals("DSPORT 1", WebChannel.key("DSports"))
        assertEquals("DSPORT 1", WebChannel.key("DirecTV Sports"))
        assertEquals("DSPORT 2", WebChannel.key("DSPORTS 2"))
        assertEquals("DISNEY PLUS PREMIUM", WebChannel.key("Disney+ Premium"))
        assertEquals("ESPN 4", WebChannel.key("CL ESPN 4"))
    }
}
