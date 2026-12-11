package com.danilo.fluxiptv.data

/**
 * País de cada liga nacional de ESPN (número de la liga en su "uid"), sacado de la lista de ligas de ESPN
 * (leagues/dropdown, 10/12/2026). Deportes lo pone delante del nombre de las ligas que Flux no conoce:
 * «Apertura Playoffs Semifinals» no decía que era Honduras. Los torneos entre países no están.
 */
internal object LeagueCountry {
    private val table = listOf(
        "Argentina" to "745 3903 3904 8107 8346 19264 19705 23348",
        "Australia" to "3906 18992",
        "Austria" to "3907",
        "Bélgica" to "3901 20116",
        "Bolivia" to "620 20525 23284",
        "Brasil" to "630 2265 2272 4007 8207 8306 10872 19721",
        "Canadá" to "23286",
        "Chile" to "640 8312 8364 20524",
        "China" to "8376 19948",
        "Colombia" to "650 8313 19112",
        "Costa Rica" to "4005",
        "Dinamarca" to "3913",
        "Ecuador" to "660",
        "Inglaterra" to "700 3914 3915 3916 3917 3918 3920 5329 8097 18481 20226 23390 23480 24405",
        "España" to "740 3921 3951 8102 17929 20381 20956",
        "Francia" to "710 3926 3952 8357 20159 20955",
        "Alemania" to "720 3927 3954 8101 8304 19871",
        "Grecia" to "3955",
        "Guatemala" to "3928",
        "Honduras" to "3929",
        "India" to "8316 18505",
        "Italia" to "730 3931 3956 8103",
        "Japón" to "750 17931",
        "Arabia Saudita" to "21231 22057",
        "México" to "760 3932 17893 23541",
        "Países Bajos" to "725 3933 3957 8305 10749 19945 20115 20798",
        "Noruega" to "3960 19989",
        "Paraguay" to "3934 20526",
        "Perú" to "670",
        "Portugal" to "715 20186 20922",
        "Sudáfrica" to "3937",
        "Rusia" to "3939 20731",
        "Escocia" to "735 3940 3959 5330 5331 20133 20134 24457",
        "El Salvador" to "3943",
        "Suecia" to "3945 19968",
        "Turquía" to "3946",
        "Uruguay" to "680 3948",
        "Estados Unidos" to "770 4002 5337 5487 5499 8301 19868 19915 22059 23633",
        "Venezuela" to "3949",
    )
    private val byId: Map<String, String> = table.flatMap { (country, ids) -> ids.split(' ').map { it to country } }.toMap()

    fun of(uid: String?): String? = uid?.let { byId[it] }
}
