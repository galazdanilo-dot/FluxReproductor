package com.danilo.fluxiptv.data

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.danilo.fluxiptv.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Grabación programada o en curso */
data class RecJob(
    val id: Long,
    val pid: Long,
    val streamId: String,
    val channel: String,
    val title: String,
    val start: Long,
    val end: Long,
) {
    fun encode() = listOf(id, pid, streamId, channel, title, start, end).joinToString("\u001F")

    companion object {
        fun decode(s: String): RecJob? {
            val p = s.split('\u001F')
            if (p.size != 7) return null
            return RecJob(
                p[0].toLongOrNull() ?: return null, p[1].toLongOrNull() ?: return null, p[2], p[3], p[4],
                p[5].toLongOrNull() ?: return null, p[6].toLongOrNull() ?: return null,
            )
        }
    }
}

/**
 * Grabaciones: guarda el canal en vivo (MPEG-TS) en un pendrive (si hay) o en la memoria.
 * Corre como servicio en primer plano para que Android no lo corte con la pantalla apagada.
 */
object Recorder {
    private const val CHANNEL = "grabaciones"
    private val _active = MutableStateFlow<RecJob?>(null)
    /** Grabación en curso (una a la vez) */
    val active: StateFlow<RecJob?> = _active.asStateFlow()
    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes.asStateFlow()
    internal fun bump() { _changes.value++ }

    // ---------------- dónde guardar
    /** Carpetas posibles: primero pendrive/tarjeta (si hay), luego memoria interna */
    fun folders(ctx: Context): List<File> {
        val dirs = ctx.getExternalFilesDirs(null).filterNotNull()
        val removable = dirs.filter { d -> try { Environment.isExternalStorageRemovable(d) } catch (_: Exception) { false } }
        return (removable + dirs.filter { it !in removable }).map { File(it, "Grabaciones").apply { mkdirs() } }
    }

    fun folder(ctx: Context): File = folders(ctx).first()

    fun recordings(ctx: Context): List<File> =
        folders(ctx).flatMap { it.listFiles()?.filter { f -> f.isFile && f.name.endsWith(".ts") }.orEmpty() }
            .sortedByDescending { it.lastModified() }

    fun freeSpaceGb(ctx: Context): Double = folder(ctx).usableSpace / 1_073_741_824.0

    // ---------------- programación
    private fun sp(ctx: Context) = ctx.getSharedPreferences("recordings", Context.MODE_PRIVATE)

    fun scheduled(ctx: Context): List<RecJob> =
        sp(ctx).getStringSet("jobs", emptySet()).orEmpty().mapNotNull { RecJob.decode(it) }
            .filter { it.end > System.currentTimeMillis() }.sortedBy { it.start }

    private fun saveJobs(ctx: Context, jobs: List<RecJob>) {
        sp(ctx).edit().putStringSet("jobs", jobs.map { it.encode() }.toSet()).apply(); bump()
    }

    /** Graba ahora (hasta [end]) o programa para más tarde */
    fun schedule(ctx: Context, job: RecJob) {
        saveJobs(ctx, scheduled(ctx).filter { it.id != job.id } + job)
        if (job.start <= System.currentTimeMillis() + 30_000) startNow(ctx, job) else setAlarm(ctx, job)
    }

    fun cancel(ctx: Context, job: RecJob) {
        saveJobs(ctx, scheduled(ctx).filter { it.id != job.id })
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(alarmIntent(ctx, job))
        if (_active.value?.id == job.id) ctx.startService(Intent(ctx, RecordingService::class.java).setAction(RecordingService.STOP))
    }

    fun isScheduled(ctx: Context, pid: Long, streamId: String, start: Long) =
        scheduled(ctx).any { it.pid == pid && it.streamId == streamId && it.start == start }

    private fun alarmIntent(ctx: Context, job: RecJob) = PendingIntent.getBroadcast(
        ctx, job.id.toInt(), Intent(ctx, RecordAlarmReceiver::class.java).putExtra("job", job.encode()),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun setAlarm(ctx: Context, job: RecJob) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = job.start - 60_000   // un minuto antes, por si el programa empieza adelantado
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent(ctx, job))
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent(ctx, job))
        } catch (_: SecurityException) { am.set(AlarmManager.RTC_WAKEUP, at, alarmIntent(ctx, job)) }
    }

    fun rescheduleAll(ctx: Context) = scheduled(ctx).forEach { if (it.start > System.currentTimeMillis()) setAlarm(ctx, it) }

    internal fun startNow(ctx: Context, job: RecJob) {
        val i = Intent(ctx, RecordingService::class.java).setAction(RecordingService.START).putExtra("job", job.encode())
        try { ContextCompat.startForegroundService(ctx, i) } catch (_: Exception) {}
    }

    internal fun setActive(job: RecJob?) { _active.value = job; bump() }

    internal fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Grabaciones", NotificationManager.IMPORTANCE_LOW))
            }
        }
    }

    internal fun notification(ctx: Context, text: String): Notification {
        ensureChannel(ctx)
        val stop = PendingIntent.getService(
            ctx, 1, Intent(ctx, RecordingService::class.java).setAction(RecordingService.STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("⏺ Grabando")
            .setContentText(text)
            .setOngoing(true)
            .addAction(0, "Detener", stop)
            .build()
    }

    fun fileName(job: RecJob): String {
        val date = SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.US).format(Date(job.start))
        val safe = "${job.channel} - ${job.title}".replace(Regex("[\\\\/:*?\"<>|]"), " ").replace(Regex("\\s+"), " ").trim().take(80)
        return "$date $safe.ts"
    }
}

class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.background)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            job?.cancel(); finish(); return START_NOT_STICKY
        }
        val rec = intent?.getStringExtra("job")?.let { RecJob.decode(it) } ?: run { stopSelf(); return START_NOT_STICKY }
        startForeground(77, Recorder.notification(this, "${rec.title} · ${rec.channel}"))
        if (Recorder.active.value != null) return START_NOT_STICKY   // ya hay una grabación en curso
        Recorder.setActive(rec)
        job = scope.launch { record(rec) }
        return START_NOT_STICKY
    }

    private suspend fun record(rec: RecJob) {
        val app = applicationContext as com.danilo.fluxiptv.FluxApp
        val file = File(Recorder.folder(this), Recorder.fileName(rec))
        try {
            val p = app.db.playlists().get(rec.pid) ?: return
            val s = app.db.library().listByIds(rec.pid, Kind.LIVE, listOf(rec.streamId)).firstOrNull() ?: return
            // TS directo: es el formato que mejor se graba (un solo archivo continuo)
            val url = app.repo.playUrl(p, s, LiveFormat.TS)
            val ua = app.repo.userAgentFor(p, s)
            file.outputStream().buffered(256 * 1024).use { out ->
                // si el servidor corta, se reconecta y sigue escribiendo en el mismo archivo
                while (kotlinx.coroutines.currentCoroutineContext().isActive && System.currentTimeMillis() < rec.end) {
                    try {
                        // canal de portal: enlace nuevo en cada conexión (vencen al rato)
                        val real = app.repo.realUrl(url)
                        Net.player.newCall(Request.Builder().url(real).header("User-Agent", ua).build()).execute().use { r ->
                            val src = r.body?.byteStream() ?: return@use
                            val buf = ByteArray(64 * 1024)
                            while (kotlinx.coroutines.currentCoroutineContext().isActive && System.currentTimeMillis() < rec.end) {
                                val n = src.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                            }
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        kotlinx.coroutines.delay(3000)
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            if (file.exists() && file.length() < 512 * 1024) file.delete()   // nada útil grabado
            val sp = getSharedPreferences("recordings", MODE_PRIVATE)
            sp.edit().putStringSet("jobs", sp.getStringSet("jobs", emptySet()).orEmpty()
                .filter { RecJob.decode(it)?.id != rec.id }.toSet()).apply()
            finish()
        }
    }

    private fun finish() {
        Recorder.setActive(null)
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() { scope.coroutineContext[Job]?.cancel(); super.onDestroy() }

    companion object {
        const val START = "start"
        const val STOP = "stop"
    }
}

class RecordAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val job = RecJob.decode(intent.getStringExtra("job") ?: return) ?: return
        Recorder.startNow(ctx, job)
    }
}
