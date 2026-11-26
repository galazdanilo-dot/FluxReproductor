package com.danilo.fluxiptv.data

/**
 * Recuerda el resultado de una función de texto (nombre de canal -> nombre limpio). Al abrir la app el mismo
 * cálculo con expresiones regulares se repetía para miles de canales en cada búsqueda (cerca de 8 s de CPU
 * y mucha basura en memoria en la Mi Box). Se vacía si crece demasiado.
 */
class StrMemo(private val max: Int = 100_000, private val f: (String) -> String?) {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private object None
    @Volatile private var dirty = false

    operator fun invoke(s: String): String? {
        map[s]?.let { return if (it === None) null else it as String }
        val r = f(s)
        if (map.size >= max) map.clear()
        map[s] = r ?: None
        dirty = true
        return r
    }

    /**
     * Guarda lo calculado en [file] (una línea por nombre). [tag] identifica la versión de la app: al
     * instalar otra, lo guardado se descarta (la limpieza de nombres pudo cambiar).
     */
    fun save(file: java.io.File, tag: String) {
        if (!dirty) return
        dirty = false
        val tmp = java.io.File(file.path + ".tmp")
        tmp.bufferedWriter().use { w ->
            w.write("v1 $tag\n")
            for ((k, v) in map) {
                if ('\t' in k || '\n' in k) continue
                w.write(k); w.write("\t"); if (v !== None) w.write(v as String); w.write("\n")
            }
        }
        tmp.renameTo(file)
    }

    /** Carga lo guardado por [save] si es de esta misma versión ([tag]); devuelve cuántos nombres */
    fun load(file: java.io.File, tag: String): Int {
        if (!file.exists()) return 0
        var n = 0
        file.bufferedReader().use { r ->
            if (r.readLine() != "v1 $tag") return 0
            while (true) {
                val line = r.readLine() ?: break
                val i = line.indexOf('\t')
                if (i <= 0) continue
                val v = line.substring(i + 1)
                if (map.putIfAbsent(line.substring(0, i), if (v.isEmpty()) None else v) == null) n++
            }
        }
        return n
    }
}
