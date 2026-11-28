package com.danilo.fluxiptv

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.Section
import com.danilo.fluxiptv.ui.AppRoot
import com.danilo.fluxiptv.ui.moderna.ModernTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    /** Botón de búsqueda / micrófono del control remoto: abre Buscar y escucha */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_SEARCH || keyCode == KeyEvent.KEYCODE_VOICE_ASSIST) {
            vm.section.value = Section.SEARCH
            vm.voiceRequest.value++
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /** Desde el reproductor: "⚙ Ajustes" abre directo esa sección */
    private fun openSectionFrom(i: android.content.Intent?) {
        if (i?.getStringExtra(EXTRA_SECTION) == "settings") vm.section.value = Section.SETTINGS
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openSectionFrom(intent)
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Algunos inicios de TV (Xiaomi) abren OTRA pantalla principal encima si la app ya estaba
        // abierta; con "abrir en el último canal" se sumaba además otro reproductor, y se apilaban
        // (medido: 6 pantallas, 3 reproductores vivos). Si ya hay app abierta, se vuelve a ella tal cual.
        if (!isTaskRoot && intent?.action == android.content.Intent.ACTION_MAIN &&
            (intent.hasCategory(android.content.Intent.CATEGORY_LAUNCHER) || intent.hasCategory(android.content.Intent.CATEGORY_LEANBACK_LAUNCHER))
        ) { finish(); return }
        com.danilo.fluxiptv.player.preferNormalRate(this)   // TVs que quedan a 48 Hz (TCL)
        setContent { ModernTheme { AppRoot(vm) } }
        // la app pinta su propio fondo en toda la pantalla: el de la ventana quedaba debajo, tapado, y se
        // pintaba igual en cada cuadro (medido en la Mi Box 27/11: con la GPU justa, una capa entera de más)
        window.decorView.post { window.setBackgroundDrawable(null) }
        openSectionFrom(intent)
        // "Abrir en el último canal": solo al abrir la app (no al volver del reproductor ni al rotar)
        if (savedInstanceState == null && intent?.action == android.content.Intent.ACTION_MAIN) {
            val app = application as FluxApp
            if (app.prefs.current.startLast) {
                val pid = app.prefs.current.activePlaylistId
                app.userStore.recents(pid).firstOrNull()?.let { sid ->
                    startActivity(com.danilo.fluxiptv.player.PlayerActivity.intentFor(
                        this, pid, com.danilo.fluxiptv.data.Kind.LIVE, com.danilo.fluxiptv.data.VirtualCat.RECENT, sid,
                    ))
                }
            }
        }
    }
}
