package com.danilo.fluxiptv.ui.moderna

import com.danilo.fluxiptv.ui.Section

/** Pestañas de la vista moderna. Cada una abre una sección existente de Flux (MORE solo en el celular). */
enum class ModernTab(val label: String) {
    SEARCH("Buscar"), HOME("Inicio"), MOVIES("Películas"), SERIES("Serie"),
    LIVE("TV en directo"), SPORTS("Deportes"), SETTINGS("Ajustes"), MORE("Más"),
}

val ModernTab.section: Section?
    get() = when (this) {
        ModernTab.SEARCH -> Section.SEARCH
        ModernTab.HOME -> Section.HOME
        ModernTab.MOVIES -> Section.MOVIES
        ModernTab.SERIES -> Section.SERIES
        ModernTab.LIVE -> Section.LIVE
        ModernTab.SPORTS -> Section.AGENDA
        ModernTab.SETTINGS -> Section.SETTINGS
        ModernTab.MORE -> null
    }

/** TV: píldora superior (buscar y ajustes van como íconos en los extremos). */
fun tvTabs(): List<ModernTab> = listOf(
    ModernTab.SEARCH, ModernTab.HOME, ModernTab.MOVIES, ModernTab.SERIES,
    ModernTab.LIVE, ModernTab.SPORTS, ModernTab.SETTINGS,
)

/** Celular: píldora inferior de cinco botones. */
fun phoneTabs(): List<ModernTab> = listOf(ModernTab.HOME, ModernTab.MOVIES, ModernTab.SERIES, ModernTab.SEARCH, ModernTab.MORE)

/** Lo que va dentro de "Más" en el celular. */
fun moreItems(): List<ModernTab> = listOf(ModernTab.LIVE, ModernTab.SPORTS, ModernTab.SETTINGS)

/** Qué pestaña se marca para una sección (las secciones sin pestaña propia marcan la que las contiene). */
fun tabFor(section: Section, phone: Boolean): ModernTab {
    val tab = when (section) {
        Section.HOME, Section.FAVORITES -> ModernTab.HOME
        Section.MOVIES -> ModernTab.MOVIES
        Section.SERIES -> ModernTab.SERIES
        Section.SEARCH -> ModernTab.SEARCH
        Section.LIVE, Section.GUIDE -> ModernTab.LIVE
        Section.AGENDA, Section.LEAGUES, Section.SPORT_NBA, Section.SPORT_F1, Section.SPORT_UFC, Section.SPORT_TENNIS, Section.SPORT_NFL -> ModernTab.SPORTS
        Section.SETTINGS -> ModernTab.SETTINGS
    }
    return if (phone && tab in moreItems()) ModernTab.MORE else tab
}

/**
 * Secciones que viven dentro de una pestaña (se eligen con la fila de sub-pestañas).
 * Así Guía, Ligas y Favoritos siguen accesibles hasta que las etapas 3–4 las integren.
 */
fun subSections(tab: ModernTab): List<Section> = when (tab) {
    ModernTab.LIVE -> listOf(Section.LIVE, Section.GUIDE)
    ModernTab.SPORTS -> listOf(Section.AGENDA, Section.SPORT_NBA, Section.SPORT_F1, Section.SPORT_UFC, Section.SPORT_TENNIS, Section.SPORT_NFL, Section.LEAGUES)
    ModernTab.HOME -> listOf(Section.HOME, Section.FAVORITES)
    else -> listOfNotNull(tab.section)
}

fun subLabel(section: Section): String = when (section) {
    Section.LIVE -> "Lista"
    Section.GUIDE -> "Guía"
    Section.AGENDA -> "Fútbol"
    Section.SPORT_NBA -> "NBA"
    Section.SPORT_F1 -> "F1"
    Section.SPORT_UFC -> "UFC"
    Section.SPORT_TENNIS -> "Tenis"
    Section.SPORT_NFL -> "NFL"
    Section.LEAGUES -> "Gestionar"
    Section.HOME -> "Inicio"
    Section.FAVORITES -> "Favoritos"
    else -> section.label
}


/** Sección que abre cada pestaña: TV en directo abre la Lista (la Guía queda en la sub-pestaña de al lado) */
fun defaultSection(tab: ModernTab, phone: Boolean): Section? =
    if (tab == ModernTab.LIVE) Section.LIVE else tab.section
