package com.danilo.fluxiptv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.ProgramHit
import com.danilo.fluxiptv.data.Reminder
import com.danilo.fluxiptv.data.Reminders
import com.danilo.fluxiptv.player.PlayerActivity
import kotlinx.coroutines.launch

@Composable
internal fun ProgramHitDialog(vm: MainViewModel, h: ProgramHit, active: com.danilo.fluxiptv.data.Playlist?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val askNotif = rememberNotificationPermission()
    val p = h.program
    val t = System.currentTimeMillis()
    val live = p.start <= t && p.stop > t
    val future = p.start > t
    val tick by Reminders.changes.collectAsState()
    val hasRem = remember(tick) { Reminders.has(ctx, p.playlistId, h.sStreamId, p.start) }
    val canReplay = active?.let { vm.repo.resolvePlaylist(it, h.sStreamId) }?.type == com.danilo.fluxiptv.data.PlaylistType.XTREAM && h.sArchiveDays > 0 &&
        p.start < t && p.start > t - h.sArchiveDays * 86_400_000L

    fun withStream(block: (com.danilo.fluxiptv.data.Stream) -> Unit) {
        scope.launch {
            val s = vm.repo.library.listByIds(p.playlistId, Kind.LIVE, listOf(h.sStreamId)).firstOrNull()
            if (s != null) block(s)
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = FluxColors.Surface,
        title = { Text(p.title, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("${h.sName} · ${dayLabel(p.start)} ${hhmm(p.start)} - ${hhmm(p.stop)}", color = FluxColors.Accent, fontSize = 13.sp)
                if (live) Text(minutesLeft(p.stop), color = FluxColors.TextDim, fontSize = 12.sp)
                if (hasRem) Text("Te avisaremos ${Reminders.LEAD_MIN} min antes", color = FluxColors.Good, fontSize = 12.sp)
                p.desc?.let { Spacer(Modifier.height(10.dp)); Text(it, color = FluxColors.Text, fontSize = 14.sp) }
            }
        },
        confirmButton = {
            Row {
                RecordButton(p.playlistId, h.sStreamId, h.sName, p.title, p.start, p.stop)
                if (future) TvButton(onClick = {
                    askNotif()
                    Reminders.toggle(ctx, Reminder(p.playlistId, h.sStreamId, h.sCategoryId, p.start, p.title, h.sName))
                }) { com.danilo.fluxiptv.ui.moderna.IconText(if (hasRem) Icons.Outlined.NotificationsOff else Icons.Outlined.NotificationsNone, if (hasRem) "Quitar aviso" else "Recordarme") }
                if (canReplay) TvButton(onClick = {
                    val pl = active
                    if (pl != null) withStream { s ->
                        val (url, alt) = vm.repo.catchupUrls(pl, s, p)
                        PlayerActivity.startQueue(ctx, pl.id, listOf("${p.title} · ${s.name}"), listOf(url),
                            listOf("cu:${s.streamId}:${p.start}"), 0, s.logo, listOf(alt))
                    }
                    onClose()
                }) { Text(if (live) "Desde el inicio" else "Ver repetición") }
                TvButton(onClick = {
                    withStream { s -> PlayerActivity.startStream(ctx, s, s.categoryId) }
                    onClose()
                }) { Text(if (live) "Ver en vivo" else "Ir al canal") }
            }
        },
        dismissButton = { TvButton(onClick = onClose) { Text("Cerrar") } },
    )
}
