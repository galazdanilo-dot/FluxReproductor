package com.danilo.fluxiptv.data

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.danilo.fluxiptv.R
import com.danilo.fluxiptv.player.PlayerActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Aviso programado para cuando empiece un programa */
data class Reminder(
    val pid: Long,
    val streamId: String,
    val categoryId: String,
    val start: Long,
    val title: String,
    val channel: String,
    /** minutos antes del inicio en que avisa (0 = al empezar) */
    val lead: Int = Reminders.LEAD_MIN,
) {
    // el inicio va siempre al final de la clave (se usa para limpiar las viejas); el aviso normal
    // conserva la clave de antes, así no se duplican los ya guardados
    val key: String get() = if (lead == Reminders.LEAD_MIN) "$pid|$streamId|$start" else "$pid|$streamId|L$lead|$start"
    fun encode(): String = listOf(pid, streamId, categoryId, start, title, channel, lead).joinToString(SEP)

    companion object {
        private const val SEP = "\u001F"
        fun decode(s: String): Reminder? {
            val p = s.split(SEP)
            if (p.size != 6 && p.size != 7) return null
            val pid = p[0].toLongOrNull() ?: return null
            val start = p[3].toLongOrNull() ?: return null
            return Reminder(pid, p[1], p[2], start, p[4], p[5], p.getOrNull(6)?.toIntOrNull() ?: Reminders.LEAD_MIN)
        }
    }
}

object Reminders {
    /** Minutos de anticipación del aviso */
    const val LEAD_MIN = 2
    private const val CHANNEL_ID = "recordatorios"

    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes.asStateFlow()

    /**
     * Avisos que acaban de sonar, para mostrarlos DENTRO de la app: en Android TV las notificaciones
     * no aparecen en pantalla mientras se ve un canal (quedan solo en el panel).
     */
    private val _fired = kotlinx.coroutines.flow.MutableSharedFlow<Reminder>(extraBufferCapacity = 4)
    val fired: kotlinx.coroutines.flow.SharedFlow<Reminder> = _fired

    private fun sp(ctx: Context) = ctx.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    private fun raw(ctx: Context): Set<String> = sp(ctx).getStringSet("all", emptySet()).orEmpty().toSet()

    fun all(ctx: Context): List<Reminder> {
        val limit = System.currentTimeMillis() - 10 * 60_000L
        return raw(ctx).mapNotNull { Reminder.decode(it) }.filter { it.start > limit }.sortedBy { it.start }
    }

    /** Avisos de partidos que empezaron hace menos de [sinceMs] o están por empezar (para los goles) */
    fun recent(ctx: Context, sinceMs: Long): List<Reminder> {
        val limit = System.currentTimeMillis() - sinceMs
        return raw(ctx).mapNotNull { Reminder.decode(it) }.filter { it.start > limit }.distinctBy { it.streamId + "|" + it.start }
    }

    /**
     * Avisos del partido [title] (a ±2 h de [start]) que apuntan a otro canal, con su reemplazo en el canal
     * elegido. Elegir canal no movía los avisos: en la onn quedaron dos de Colo Colo en «CA | MAX» (10/12).
     */
    fun repoint(list: List<Reminder>, title: String, start: Long, pid: Long, streamId: String, categoryId: String, channel: String): List<Pair<Reminder, Reminder>> =
        list.filter { r -> kotlin.math.abs(r.start - start) < 2 * 3_600_000L && SportsBoard.sameMatch(r.title, title) && (r.pid != pid || r.streamId != streamId) }
            .map { r -> r to r.copy(pid = pid, streamId = streamId, categoryId = categoryId, channel = channel) }

    /** Mueve al canal elegido los avisos de ese partido (ver [repoint]) */
    fun moveTo(ctx: Context, title: String, start: Long, pid: Long, streamId: String, categoryId: String, channel: String): Int {
        val moved = repoint(all(ctx), title, start, pid, streamId, categoryId, channel)
        moved.forEach { (from, to) -> remove(ctx, from); add(ctx, to) }
        return moved.size
    }

    /** ¿Hay un aviso normal (el del botón "Recordarme") para ese programa? */
    fun has(ctx: Context, pid: Long, streamId: String, start: Long): Boolean =
        all(ctx).any { it.pid == pid && it.streamId == streamId && it.start == start && it.lead == LEAD_MIN }

    fun add(ctx: Context, r: Reminder) {
        val set = raw(ctx).filter { Reminder.decode(it)?.key != r.key }.toMutableSet()
        set += r.encode()
        sp(ctx).edit().putStringSet("all", set).apply()
        schedule(ctx, r)
        _changes.value++
    }

    fun remove(ctx: Context, r: Reminder, cancelAlarm: Boolean = true) {
        val set = raw(ctx).filter { Reminder.decode(it)?.key != r.key }.toSet()
        sp(ctx).edit().putStringSet("all", set).apply()
        if (cancelAlarm) {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(pending(ctx, r))
        }
        _changes.value++
    }

    fun toggle(ctx: Context, r: Reminder): Boolean =
        if (has(ctx, r.pid, r.streamId, r.start)) { remove(ctx, r); false } else { add(ctx, r); true }

    private fun pending(ctx: Context, r: Reminder): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, r.key.hashCode(),
            Intent(ctx, ReminderReceiver::class.java).putExtra("r", r.encode()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun schedule(ctx: Context, r: Reminder) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = maxOf(r.start - r.lead * 60_000L, System.currentTimeMillis() + 2_000L)
        val pi = pending(ctx, r)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)      // puede llegar con algo de atraso
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (_: SecurityException) {
            am.set(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun rescheduleAll(ctx: Context) = all(ctx).forEach { schedule(ctx, it) }

    internal fun fire(r: Reminder) { _fired.tryEmit(r) }

    internal fun notify(ctx: Context, r: Reminder) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Recordatorios de programas", NotificationManager.IMPORTANCE_HIGH)
                )
            }
        }
        val open = PendingIntent.getActivity(
            ctx, r.key.hashCode(),
            PlayerActivity.intentFor(ctx, r.pid, Kind.LIVE, r.categoryId, r.streamId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val mins = ((r.start - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0)
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(r.title)
            .setContentText(if (mins > 0) "Empieza en $mins min en ${r.channel} · toca para ver" else "Empieza ahora en ${r.channel} · toca para ver")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(r.key.hashCode(), n) } catch (_: SecurityException) {}
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val r = Reminder.decode(intent.getStringExtra("r") ?: return) ?: return
        Reminders.notify(ctx, r)
        Reminders.fire(r)
        Reminders.remove(ctx, r, cancelAlarm = false)
    }
}

/** Las alarmas se borran al reiniciar el equipo: se vuelven a programar */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Reminders.rescheduleAll(ctx)
            Recorder.rescheduleAll(ctx)
        }
    }
}
