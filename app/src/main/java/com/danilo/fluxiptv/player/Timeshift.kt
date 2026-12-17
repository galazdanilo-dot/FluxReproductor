package com.danilo.fluxiptv.player

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.danilo.fluxiptv.data.Net
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile

/**
 * Pausar TV en vivo (timeshift).
 *
 * Descarga el canal (MPEG-TS) a la memoria del equipo en trozos de 8 MB mientras lo ves o lo
 * tienes en pausa; el reproductor lee desde ese archivo con [Source]. Así una pausa larga no corta
 * la conexión con el servidor y se puede retroceder lo ya grabado. Usa UNA sola conexión al
 * servidor (el reproductor no se conecta directo mientras está activo).
 */
class Timeshift(
    private val dir: File,
    private val url: String,
    private val userAgent: String,
    private val maxBytes: Long,
) {
    @Volatile var written = 0L; private set          // bytes totales recibidos (posición absoluta)
    @Volatile var firstAvail = 0L; private set       // primer byte aún guardado (los más viejos se borran)
    @Volatile var running = true; private set
    @Volatile var notTs = false; private set         // el servidor no entrega TS: no sirve para timeshift
    @Volatile var status: String? = null; private set
    val startedAt = SystemClock.elapsedRealtime()

    // muestras (byte, momento de llegada) cada ~0,5 s para convertir bytes <-> tiempo
    private val marks = ArrayList<LongArray>()
    @Volatile private var call: okhttp3.Call? = null
    private val lock = Object()
    private val thread = Thread({ downloadLoop() }, "timeshift").apply { isDaemon = true; start() }

    private fun chunkFile(i: Long) = File(dir, "c$i.ts")

    // archivo del bloque que se está grabando (sólo lo usa el hilo de descarga)
    private var wIdx = -1L
    private var wFile: RandomAccessFile? = null

    private fun closeWriter() {
        try { wFile?.close() } catch (_: Exception) {}
        wFile = null; wIdx = -1L
    }

    private fun downloadLoop() {
        try { downloadLoopInner() } finally { closeWriter() }
    }

    private fun downloadLoopInner() {
        dir.deleteRecursively(); dir.mkdirs()
        var fails = 0
        val buf = ByteArray(64 * 1024)
        while (running) {
            try {
                val req = Request.Builder().url(com.danilo.fluxiptv.data.StalkerLinks.resolve(url)).header("User-Agent", userAgent).build()
                val c = Net.live.newCall(req)   // timeout corto: un servidor pegado se reconecta en segundos
                call = c
                if (!running) break
                c.execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val input = resp.body!!.byteStream()
                    var checked = written > 0
                    status = null
                    while (running) {
                        val n = input.read(buf)
                        if (n < 0) throw IOException("fin de la transmisión")
                        if (n == 0) continue
                        if (!checked && n >= 377) {
                            // un TS tiene el byte 0x47 cada 188 bytes; si no, es HLS u otra cosa
                            val ok = (0 until 188).any { buf[it] == 0x47.toByte() && buf[it + 188] == 0x47.toByte() }
                            if (!ok) { notTs = true; running = false; return }
                            checked = true
                        }
                        append(buf, n)
                        fails = 0
                    }
                }
            } catch (e: Exception) {
                if (!running) break
                fails++
                status = "Reconectando la grabación ($fails)…"
                // el primer reintento es inmediato (casi siempre basta); después, espera creciente
                try { if (fails > 1) Thread.sleep(minOf(500L * fails, 4000L)) } catch (_: InterruptedException) { break }
            }
        }
    }

    private fun append(b: ByteArray, n: Int) {
        var off = 0
        while (off < n) {
            val idx = written / CHUNK
            val inChunk = (written % CHUNK).toInt()
            val take = minOf(n - off, CHUNK - inChunk)
            if (idx != wIdx) {
                closeWriter()
                wFile = RandomAccessFile(chunkFile(idx), "rw"); wIdx = idx
            }
            wFile!!.let { f -> f.seek(inChunk.toLong()); f.write(b, off, take) }
            off += take
            written += take
        }
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            if (marks.isEmpty() || now - marks.last()[1] >= 500) marks.add(longArrayOf(written, now))
        }
        // borrar lo más viejo si se pasa del límite
        while (written - firstAvail > maxBytes) {
            val idx = firstAvail / CHUNK
            chunkFile(idx).delete()
            firstAvail = (idx + 1) * CHUNK
            synchronized(lock) { while (marks.size > 2 && marks[1][0] <= firstAvail) marks.removeAt(0) }
        }
    }

    /** Momento (elapsedRealtime) en que llegó el byte [off]. */
    fun timeAt(off: Long): Long = synchronized(lock) {
        if (marks.isEmpty()) return startedAt
        var prevB = 0L; var prevT = startedAt
        for (m in marks) {
            if (m[0] >= off) {
                val span = (m[0] - prevB).coerceAtLeast(1)
                return prevT + (m[1] - prevT) * (off - prevB) / span
            }
            prevB = m[0]; prevT = m[1]
        }
        marks.last()[1]
    }

    /** Byte que llegó en el momento [t] (elapsedRealtime). */
    fun offsetAt(t: Long): Long = synchronized(lock) {
        if (marks.isEmpty()) return firstAvail
        var prevB = firstAvail; var prevT = timeAt(firstAvail)
        for (m in marks) {
            if (m[1] >= t) {
                val span = (m[1] - prevT).coerceAtLeast(1)
                val b = prevB + (m[0] - prevB) * (t - prevT).coerceAtLeast(0) / span
                return (b - b % 188).coerceIn(firstAvail, written)
            }
            prevB = m[0]; prevT = m[1]
        }
        written - written % 188
    }

    /** Segundos que se pueden retroceder desde el momento actual. */
    fun availableSeconds(): Int = ((SystemClock.elapsedRealtime() - timeAt(firstAvail)) / 1000).toInt()

    fun stop() {
        running = false
        try { call?.cancel() } catch (_: Exception) {}   // libera la conexión al servidor de inmediato
        thread.interrupt()
        Thread { try { Thread.sleep(500) } catch (_: Exception) {}; dir.deleteRecursively() }.start()
    }

    /** Archivo abierto por un lector (el reproductor lee muchos trozos chicos del mismo bloque). */
    internal class Reader {
        var idx = -1L
        var file: RandomAccessFile? = null
        fun close() { try { file?.close() } catch (_: Exception) {}; file = null; idx = -1L }
    }

    /** Lee desde [off] esperando datos nuevos (como "tail -f"). */
    internal fun read(pos: Long, b: ByteArray, o: Int, len: Int, r: Reader): Int {
        var p = pos
        while (true) {
            if (p < firstAvail) return -2                       // ya se borró: el lector debe saltar
            if (p < written) {
                val idx = p / CHUNK
                val inChunk = (p % CHUNK).toInt()
                val avail = minOf(len.toLong(), written - p, (CHUNK - inChunk).toLong()).toInt()
                return try {
                    if (r.idx != idx || r.file == null) {
                        r.close()
                        r.file = RandomAccessFile(chunkFile(idx), "r"); r.idx = idx
                    }
                    r.file!!.let { f -> f.seek(inChunk.toLong()); f.read(b, o, avail) }
                } catch (_: IOException) { r.close(); -2 }
            }
            if (!running) return C.RESULT_END_OF_INPUT
            try { Thread.sleep(40) } catch (_: InterruptedException) { throw InterruptedIOException() }
        }
    }

    /** Fuente de datos para ExoPlayer: uri "timeshift://x?off=N" */
    @UnstableApi
    class Source(private val ts: Timeshift) : BaseDataSource(true) {
        private var uri: Uri? = null
        private var pos = 0L
        private val reader = Reader()

        override fun open(dataSpec: DataSpec): Long {
            uri = dataSpec.uri
            transferInitializing(dataSpec)
            val base = dataSpec.uri.getQueryParameter("off")?.toLongOrNull() ?: 0L
            pos = (base + dataSpec.position).coerceAtLeast(ts.firstAvail)
            transferStarted(dataSpec)
            return C.LENGTH_UNSET.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            var n = ts.read(pos, buffer, offset, length, reader)
            if (n == -2) { pos = ts.firstAvail; n = ts.read(pos, buffer, offset, length, reader) }
            if (n == -2) return C.RESULT_END_OF_INPUT
            if (n > 0) { pos += n; bytesTransferred(n) }
            return n
        }

        override fun getUri(): Uri? = uri

        override fun close() {
            reader.close()
            if (uri != null) { uri = null; transferEnded() }
        }

        class Factory(private val ts: Timeshift) : DataSource.Factory {
            override fun createDataSource(): DataSource = Source(ts)
        }
    }

    companion object {
        const val CHUNK = 8 * 1024 * 1024
    }
}
