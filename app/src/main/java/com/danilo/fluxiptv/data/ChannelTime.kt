package com.danilo.fluxiptv.data

import java.util.Calendar
import java.util.TimeZone

/**
 * Horas escritas dentro de los nombres de canales ("19:00 - MLS - New England vs. Miami"):
 * las pasa de la zona horaria del proveedor a la hora de la app (Chile o la del equipo),
 * respetando el horario de verano/invierno de ambos lados.
 */
object ChannelTime {
    /** Opciones que se muestran en Ajustes: id de zona horaria → nombre */
    val zones = listOf(
        "" to "Sin convertir",
        "America/New_York" to "EE.UU. Este (Nueva York)",
        "America/Chicago" to "EE.UU. Centro",
        "America/Los_Angeles" to "EE.UU. Pacífico",
        "America/Mexico_City" to "México",
        "America/Bogota" to "Colombia / Perú",
        "America/Argentina/Buenos_Aires" to "Argentina",
        "Europe/Madrid" to "España",
        "UTC" to "UTC",
    )

    // una hora suelta: "19:00", "9:30" (no toma "2024:10" ni "1:00:00")
    private val TIME = Regex("""(?<![\d:])([01]?\d|2[0-3]):([0-5]\d)(?![\d:])""")

    /** Devuelve una función que convierte las horas de un nombre, o null si no hay que convertir */
    fun converter(tzId: String): ((String) -> String)? {
        if (tzId.isBlank()) return null
        val src = TimeZone.getTimeZone(tzId)
        val dst = TimeZone.getDefault()   // la app ya fija aquí la hora de Chile (o la del equipo)
        if (src.id == dst.id) return null
        val cache = HashMap<String, String>()
        return { name ->
            if (!name.contains(':')) name
            else TIME.replace(name) { m ->
                cache.getOrPut(m.value) {
                    val c = Calendar.getInstance(src)   // hoy, en la zona del proveedor
                    c.set(Calendar.HOUR_OF_DAY, m.groupValues[1].toInt())
                    c.set(Calendar.MINUTE, m.groupValues[2].toInt())
                    c.set(Calendar.SECOND, 0)
                    val out = Calendar.getInstance(dst).apply { timeInMillis = c.timeInMillis }
                    String.format(java.util.Locale.US, "%02d:%02d", out.get(Calendar.HOUR_OF_DAY), out.get(Calendar.MINUTE))
                }
            }
        }
    }
}
