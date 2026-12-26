package com.danilo.fluxiptv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Categorías como las escriben los proveedores → como se leen en el menú */
class CategoryNameTest {
    private fun check(raw: String, shown: String) = assertEquals(shown, displayCategoryName(raw))

    @Test fun lettersSpreadOut() {
        check("✨ E V E N T O S   D E P O R T I V O S ✨", "Eventos Deportivos")
        check("✈ C U L T U R A ✈", "Cultura")
        check("★ C I N E  P R E M I U M", "Cine Premium")
        check("D E P O R T E S\u00A0\u00A0P R O", "Deportes Pro")
    }

    @Test fun capitals() {
        check("→ FUTBÓL CHILE ←", "Futból Chile")
        check("NOTICIAS DE LA REGIÓN", "Noticias de la Región")
        check("MOVIES CHANNELS - USA", "Movies Channels - USA")
        check("NBA | NFL HD", "NBA | NFL HD")
        check("ESPN 4K", "ESPN 4K")
        check("SPORTS (MX)", "Sports (MX)")
    }

    @Test fun decorations() {
        check("El Viaje De Santa 🎅🏻 🎄", "El Viaje De Santa")
        check("🇨🇱 CHILE", "Chile")
        check("𝐂𝐈𝐍𝐄", "Cine")
        check("|AR| DEPORTES", "AR | Deportes")
    }

    @Test fun leavesGoodNamesAlone() {
        check("Visto recientemente", "Visto recientemente")
        check("Kids+", "Kids+")
        check("Música 80s", "Música 80s")
        check("DirecTV Sports", "DirecTV Sports")
        check("Cine (Latino)", "Cine (Latino)")
        check("#Vamos", "#Vamos")
    }

    @Test fun neverEmptyAndKeepsUnlockedMark() {
        check("⚽⚽", "⚽⚽")
        check("***", "***")
        check("🔓 ADULTOS", "🔓 Adultos")
    }
}
