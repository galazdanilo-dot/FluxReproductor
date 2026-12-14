package com.danilo.fluxiptv.data

/**
 * En qué horario escribe una lista las horas de sus canales-evento, aprendido de las horas reales de los
 * partidos (ESPN, 365Scores, la página: todas en la hora de la app). Daleplay pone «11:30 Coventry vs Aston
 * Villa» para un partido de las 13:30 en Chile: escribe 2 h antes (Colombia). Se redondea a horas enteras:
 * muchas listas ponen el inicio de la transmisión, 10-20 min antes del pitazo, y eso no es otro horario.
 */
object EventShift {
    private const val HOUR = 3_600_000L
    /** partidos que tienen que coincidir antes de correr la hora (uno mal escrito no basta) */
    const val MIN_AGREE = 3

    /** [pairs]: (hora leída del nombre, hora real del partido). Horas a sumar, o null si no hay certeza. */
    fun learn(pairs: List<Pair<Long, Long>>): Int? {
        val shifts = pairs.map { (ev, game) -> Math.round((game - ev).toDouble() / HOUR).toInt() }.filter { it in -12..12 }
        val (best, n) = shifts.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return null
        return if (n >= MIN_AGREE && n * 2 > shifts.size) best else null
    }

    /**
     * Una lista puede mezclar horarios: Daleplay pone el fútbol en hora de Colombia y la NBA en la de Chile,
     * cada uno en su categoría. [pairs]: (categoría, (hora del nombre, hora real)). Categoría → horas.
     */
    fun learnByCategory(pairs: List<Pair<String, Pair<Long, Long>>>): Map<String, Int> =
        pairs.groupBy({ it.first }, { it.second }).mapNotNull { (cat, ps) -> learn(ps)?.let { cat to it } }.toMap()

    fun encode(m: Map<String, Int>): String = m.entries.joinToString("\n") { "${it.value}\t${it.key}" }
    fun decode(s: String?): Map<String, Int> = s.orEmpty().lines().mapNotNull { l ->
        val i = l.indexOf('\t'); if (i < 0) null else l.substring(0, i).toIntOrNull()?.let { l.substring(i + 1) to it }
    }.toMap()
}
