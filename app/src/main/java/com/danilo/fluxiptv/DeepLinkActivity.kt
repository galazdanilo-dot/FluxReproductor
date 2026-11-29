package com.danilo.fluxiptv

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.player.PlayerActivity

/** Recibe los enlaces flux:// (tarjetas de la pantalla de inicio de Android TV) */
class DeepLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        val pid = uri?.getQueryParameter("pid")?.toLongOrNull()
        val sid = uri?.getQueryParameter("sid")
        val cat = uri?.getQueryParameter("cat")
        // flux2://last: el último canal visto (al reinstalar la app vuelve al canal que se estaba viendo)
        val app = application as FluxApp
        val lastPid = app.prefs.current.activePlaylistId
        val lastSid = if (uri?.authority == "last") app.userStore.recents(lastPid).firstOrNull() else null
        if (uri?.authority == "play" && pid != null && sid != null && cat != null) {
            startActivity(PlayerActivity.intentFor(this, pid, Kind.LIVE, cat, sid).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else if (lastSid != null) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            startActivity(PlayerActivity.intentFor(this, lastPid, Kind.LIVE, com.danilo.fluxiptv.data.VirtualCat.RECENT, lastSid)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            // si la app ya está abierta, vuelve a su pantalla principal (sin apilar otra)
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }
}
