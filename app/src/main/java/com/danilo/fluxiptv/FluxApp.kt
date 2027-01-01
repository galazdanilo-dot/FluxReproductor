package com.danilo.fluxiptv

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.danilo.fluxiptv.data.AppDatabase
import com.danilo.fluxiptv.data.Net
import com.danilo.fluxiptv.data.Prefs
import com.danilo.fluxiptv.data.Repository
import com.danilo.fluxiptv.data.UserStore

class FluxApp : Application(), ImageLoaderFactory {
    lateinit var prefs: Prefs; private set
    lateinit var db: AppDatabase; private set
    lateinit var repo: Repository; private set
    lateinit var userStore: UserStore; private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        com.danilo.fluxiptv.data.CrashLog.install(this)
        prefs = Prefs(this)
        // toda la app en hora de Chile (aunque la TV box tenga mal la zona horaria)
        com.danilo.fluxiptv.data.AppTime.apply(prefs.current.timeZone)
        com.danilo.fluxiptv.data.Net.secureDns = prefs.current.secureDns
        com.danilo.fluxiptv.ui.Themes.apply(prefs.current.theme)
        com.danilo.fluxiptv.ui.MatchLang.load(this)
        com.danilo.fluxiptv.ui.VodLang.load(this)
        com.danilo.fluxiptv.data.VodSource.load(this)
        com.danilo.fluxiptv.data.PortalVod.load(this)
        com.danilo.fluxiptv.ui.SharedProgress.Alias.load(this)
        com.danilo.fluxiptv.ui.Perf.apply(this, prefs.current.performance)
        // equipos modestos (Mi Box 3): una sola vez se apaga la vista previa de la lista, que usa un
        // segundo decodificador y una segunda conexión (lo que más pega canales y pone lenta la lista)
        val sp = getSharedPreferences("flux", MODE_PRIVATE)
        // diseño nuevo: una sola vez se pasa al tema Dorado (se puede cambiar en Ajustes → Tema)
        if (!sp.getBoolean("goldOnce", false)) {
            prefs.update { it.copy(theme = "dorado") }
            com.danilo.fluxiptv.ui.Themes.apply("dorado")
            sp.edit().putBoolean("goldOnce", true).apply()
        }
        // las fotos de canales (1.7) se quitaron: se borran las que quedaron guardadas
        Thread { java.io.File(filesDir, "thumbs").deleteRecursively(); deleteSharedPreferences("tmdbpl") }.start()
        // la vista previa consume una segunda conexión y otro decodificador: se apaga una vez en todos los equipos
        if (!sp.getBoolean("previewOffAll", false)) {
            prefs.update { it.copy(preview = false) }
            sp.edit().putBoolean("previewOffAll", true).apply()
        }
        if (com.danilo.fluxiptv.ui.Perf.lite && !sp.getBoolean("tunedLite", false)) {
            prefs.update { it.copy(preview = false, timeshift = if (it.timeshift == "always") "pause" else it.timeshift) }
            sp.edit().putBoolean("tunedLite", true).apply()
        }
        // saber qué pantalla está al frente (para el control remoto desde el celular)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: android.app.Activity) {
                com.danilo.fluxiptv.data.RemoteServer.currentActivity = a
                com.danilo.fluxiptv.data.MemLog.screen = a.javaClass.simpleName
            }
            override fun onActivityPaused(a: android.app.Activity) {
                if (com.danilo.fluxiptv.data.RemoteServer.currentActivity === a) com.danilo.fluxiptv.data.RemoteServer.currentActivity = null
            }
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
            private fun isVideo(a: android.app.Activity) =
                a is com.danilo.fluxiptv.player.PlayerActivity || a is com.danilo.fluxiptv.player.MultiViewActivity
            override fun onActivityStarted(a: android.app.Activity) { if (isVideo(a)) com.danilo.fluxiptv.data.Watching.screens.started() }
            override fun onActivityStopped(a: android.app.Activity) { if (isVideo(a)) { com.danilo.fluxiptv.data.Watching.screens.stopped(); com.danilo.fluxiptv.data.cloud.CloudShare.soon(1_500) } }
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })
        if (remoteEnabled()) com.danilo.fluxiptv.data.RemoteServer.start(this)
        db = AppDatabase.build(this)
        userStore = UserStore(this)
        repo = Repository(db, prefs, userStore)
        // registro de memoria (cierres por falta de memoria en la TCL)
        com.danilo.fluxiptv.data.MemLog.task = {
            val st = repo.sync.value
            listOfNotNull("actualizando lista".takeIf { st.running }, "actualizando guía".takeIf { st.epgRunning }).joinToString(" y ")
        }
        com.danilo.fluxiptv.data.MemLog.start(this)
        keepWebKeys()
        com.danilo.fluxiptv.data.cloud.CloudShare.start(this)
    }

    /**
     * Nombres limpios de los canales (para cruzar partidos con canales): se cargan del archivo al abrir y se
     * guardan un minuto después y al salir de la app. Calcularlos de nuevo en cada apertura dejaba la Mi Box
     * ocupada varios segundos justo cuando uno empieza a moverse por la pantalla.
     */
    private fun keepWebKeys() {
        val file = java.io.File(filesDir, "webkeys.txt")
        val tag = runCatching { packageManager.getPackageInfo(packageName, 0).lastUpdateTime.toString() }.getOrDefault("0")
        val save = { Thread { runCatching { com.danilo.fluxiptv.data.WebChannel.saveCache(file, tag) } }.start() }
        Thread {
            val n = runCatching { com.danilo.fluxiptv.data.WebChannel.loadCache(file, tag) }.getOrDefault(0)
            android.util.Log.i("FluxPerf", "nombres de canal guardados: $n")
        }.apply { priority = Thread.MAX_PRIORITY }.start()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ save() }, 60_000)
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(
            androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) save() },
        )
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW && level != TRIM_MEMORY_UI_HIDDEN) com.danilo.fluxiptv.data.MemLog.trim(level)
    }

    /** Caché agresiva de logos/carátulas: se bajan una vez y no compiten con el video. */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient(Net.images)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(if (com.danilo.fluxiptv.ui.Perf.lite) 0.12 else 0.20).build() }
        // en equipos con poco almacenamiento (Mi Box 3: 8 GB) la caché de imágenes es más chica
        .diskCache {
            val free = cacheDir.usableSpace
            val max = if (free < 2L * 1024 * 1024 * 1024) 80L else if (com.danilo.fluxiptv.ui.Perf.lite) 150L else 300L
            DiskCache.Builder().directory(cacheDir.resolve("img")).maxSizeBytes(max * 1024 * 1024).build()
        }
        .allowRgb565(true) // logos y carátulas con la mitad de memoria
        .respectCacheHeaders(false)
        .crossfade(false)
        .build()

    /** Control desde el celular: activado por defecto en Android TV */
    fun remoteEnabled(): Boolean = getSharedPreferences("flux", MODE_PRIVATE)
        .getBoolean("remoteOn", packageManager.hasSystemFeature("android.software.leanback"))

    fun setRemoteEnabled(on: Boolean) {
        getSharedPreferences("flux", MODE_PRIVATE).edit().putBoolean("remoteOn", on).apply()
        if (on) com.danilo.fluxiptv.data.RemoteServer.start(this)
    }

    companion object {
        lateinit var instance: FluxApp; private set
    }
}
