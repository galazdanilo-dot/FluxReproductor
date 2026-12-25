package com.danilo.fluxiptv.data.cloud

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.danilo.fluxiptv.BuildConfig
import com.danilo.fluxiptv.FluxApp
import com.danilo.fluxiptv.data.Favorite
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Net
import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.UserStore
import com.danilo.fluxiptv.data.Watching
import com.danilo.fluxiptv.data.WatchProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Perfiles compartidos entre los equipos de una casa. Se entra con un código, con Google o con correo: las tres llevan
 * al mismo «hogar». Todo se guarda primero aquí, como siempre; sin internet se pone al día después.
 */
object CloudShare {
    data class Status(val on: Boolean = false, val account: String? = null, val lastAt: Long = 0, val error: String? = null, val busy: Boolean = false,
        /** Flux Familia: puede invitar y quitar personas */ val admin: Boolean = false)

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()
    /** Sin la identificación del proyecto (compilado por otra persona) la función no aparece */
    val available get() = BuildConfig.FB_KEY.isNotBlank() && BuildConfig.FB_PROJECT.isNotBlank()
    val hasGoogle get() = api.hasGoogle

    private lateinit var app: FluxApp
    private val sp by lazy { app.getSharedPreferences("cloud", Context.MODE_PRIVATE) }   // no entra en el respaldo de Google
    private val file by lazy { java.io.File(app.filesDir, "cloud_state.json") }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var job: Job? = null
    @Volatile private var offset = 0L
    @Volatile private var quietUntil = 0L
    private var session: CloudApi.Session? = null
    private var sessionUntil = 0L

    private val client by lazy { Net.api.newBuilder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(40, TimeUnit.SECONDS).build() }
    private val api by lazy {
        CloudApi(BuildConfig.FB_KEY, BuildConfig.FB_PROJECT, BuildConfig.GOOGLE_TV_ID, BuildConfig.GOOGLE_TV_SECRET) { method, url, body, token ->
            val type = (if (body?.startsWith("{") == true) "application/json" else "application/x-www-form-urlencoded").toMediaType()
            val req = Request.Builder().url(url).method(method, body?.toRequestBody(type)).header("X-Firebase-Locale", "es")   // los correos de comprobación, en español
                .apply { token?.let { header("Authorization", "Bearer $it") } }.build()
            client.newCall(req).execute().use { r ->
                val at = r.headers.getDate("Date")?.time ?: 0L
                // el encabezado viene en segundos: diferencias chicas no son un reloj malo
                if (at > 0) offset = (at - System.currentTimeMillis()).let { if (kotlin.math.abs(it) < 5_000) 0 else it }
                CloudApi.Reply(r.code, r.body?.string().orEmpty(), at)
            }
        }
    }
    private val local by lazy { AppData(app, sp) }
    private val home: String? get() = sp.getString("home", null)

    fun start(a: FluxApp) {
        app = a
        if (!available) return
        _status.value = Status(on = home != null, account = sp.getString("account", null), lastAt = sp.getLong("last", 0), admin = sp.getBoolean("admin", false))
        ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_START) soon(4_000) else if (e == Lifecycle.Event.ON_STOP) soon(300)
        })
        scope.launch { app.prefs.state.map { it.activePlaylistId }.distinctUntilChanged().collect { noteList() } }
        // lista agregada o recién cargada, o un ajuste cambiado
        scope.launch { app.db.playlists().observeAll().map { l -> l.map { "${it.id}|${it.url}|${it.username}|${it.password}|${it.name}|${it.lastUpdated > 0}" } }.distinctUntilChanged().drop(1).collect { soon(3_000) } }
        scope.launch { app.prefs.state.map { local.settings() }.distinctUntilChanged().drop(1).collect { soon(3_000) } }
        scope.launch { app.userStore.profileFlow.drop(1).collect { soon(500) } }
        scope.launch {
            while (true) {
                delay(120_000)
                if (home != null && ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) soon(0)
            }
        }
    }

    /** Sincroniza en un rato; si ya había una pedida, vale la última. Con un video abierto solo se sube */
    fun soon(waitMs: Long) {
        if (!available || home == null || System.currentTimeMillis() < quietUntil) return
        job?.takeIf { waiting }?.cancel()
        waiting = true
        job = scope.launch {
            delay(waitMs); waiting = false
            runCatching { sync(all = false) }
        }
    }
    @Volatile private var waiting = false

    /** Mensaje de error, o null si quedó al día */
    suspend fun syncNow(): String? = work { sync(all = true); status.value.error }

    private suspend fun sync(all: Boolean) = lock.withLock {
        val h = home ?: return@withLock
        val t0 = android.os.SystemClock.elapsedRealtime()
        try {
            val state = SyncState.decode(runCatching { file.readText() }.getOrNull())
            val token = token()
            try {
                SyncEngine(api, local, h, state).run(token, SyncEngine.Clock(offset), pull = !Watching.screens.now, all = all)
            } finally { save(state) }
            val now = System.currentTimeMillis()
            sp.edit().putLong("last", now).apply()
            local.fresh = false
            _status.value = _status.value.copy(lastAt = now, error = null)
            Log.i("FluxCloud", "sincronizado en ${android.os.SystemClock.elapsedRealtime() - t0} ms · ${state.profiles.size} perfiles · ${state.marks.size} datos")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) {
            if ((e as? CloudApi.CloudError)?.code?.contains("429") == true) quietUntil = System.currentTimeMillis() + 3_600_000
            Log.w("FluxCloud", "no se sincronizó: ${(e as? CloudApi.CloudError)?.code ?: e.javaClass.simpleName}")
            _status.value = _status.value.copy(error = message(e))
        }
    }

    private fun save(s: SyncState) {
        val tmp = java.io.File(file.path + ".tmp"); tmp.writeText(s.encode()); tmp.renameTo(file)
    }

    // ---------------- entrar y salir. Devuelven el error para mostrar, o null
    /** Primer equipo, con código: crea el hogar */
    suspend fun create(): String? = work { val s = api.anonymous(); connect(newHome(s, account = false, mail = null), s, null, wait = false) }

    /** Código para sumar otro equipo, y hasta cuándo sirve (reloj de este equipo) */
    suspend fun inviteCode(): Result<Pair<String, Long>> = withContext(Dispatchers.IO) {
        try {
            run {
                val h = home ?: throw CloudApi.CloudError("Este equipo todavía no comparte perfiles.")
                val code = CloudApi.newCode(); val until = System.currentTimeMillis() + 10 * 60_000
                api.commit(token(), listOf(CloudApi.Write("pairs/$code", mapOf("home" to h, "expires" to java.util.Date(until + offset)))))
                Result.success(code to until)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.failure(CloudApi.CloudError(message(e))) }
    }

    suspend fun join(typed: String): String? = work {
        val code = CloudApi.cleanCode(typed) ?: throw CloudApi.CloudError("El código tiene 8 letras y números. Revísalo.")
        val s = api.anonymous()
        val bad = CloudApi.CloudError("Ese código no existe o ya venció. Pide uno nuevo en el otro equipo.")
        val h = api.get(s.token, "pairs/$code")?.data?.get("home") as? String ?: throw bad
        try { api.commit(s.token, listOf(member(h, s, code))) } catch (e: CloudApi.CloudError) { throw if (e.code == "FORBIDDEN") bad else e }
        connect(h, s, null)
    }

    /** [move]: ya se aceptó dejar los perfiles de este código y pasar a los de esa cuenta */
    suspend fun email(mail: String, pass: String, create: Boolean, move: Boolean = false): String? = work {
        val link = if (home != null && !move) token() else null
        val s = api.email(mail, pass, create, if (create) link else null)
        account(s, linked = create && link != null, name = s.email ?: mail.trim().lowercase())
    }

    suspend fun resetPassword(mail: String): String? = work { api.resetPassword(mail) }

    suspend fun googleStart(): Result<CloudApi.Google> = withContext(Dispatchers.IO) {
        try { Result.success(api.googleStart()) } catch (e: Exception) { Result.failure(CloudApi.CloudError(message(e))) }
    }

    /** Espera a que se apruebe en el celular. Devuelve el permiso de Google */
    suspend fun googleWait(g: CloudApi.Google): Result<String> = withContext(Dispatchers.IO) {
        val end = android.os.SystemClock.elapsedRealtime() + g.expiresSec * 1000L
        while (android.os.SystemClock.elapsedRealtime() < end) {
            delay(g.everySec.coerceAtLeast(5) * 1000L + 500)
            try { api.googlePoll(g)?.let { return@withContext Result.success(it) } }
            catch (e: CloudApi.CloudError) { return@withContext Result.failure(e) }
            catch (_: java.io.IOException) {}   // un corte de internet no anula la espera
        }
        Result.failure(CloudApi.CloudError("El código venció. Pide uno nuevo."))
    }

    suspend fun google(idToken: String, move: Boolean = false): String? = work {
        val link = if (home != null && !move) token() else null
        val s = api.google(idToken, link)
        account(s, linked = link != null, name = s.email ?: "Google")
    }

    /** Los avisos con que se pregunta antes de pasar este equipo a los perfiles de una cuenta que ya existía */
    fun alreadyExists(error: String?) = error == "Ese correo ya tiene cuenta." || error == "Esa cuenta ya tiene perfiles guardados."

    /** Este equipo deja de compartir; lo que tiene guardado se queda aquí */
    suspend fun leave() = withContext(Dispatchers.IO) {
        lock.withLock {
            val h = home
            // con cuenta, los equipos comparten la misma identidad: sacarla dejaría fuera a los demás
            if (h != null && sp.getString("account", null) == null) runCatching {
                val t = token(); api.commit(t, listOf(CloudApi.Write("homes/$h/members/${sp.getString("uid", "")}", null)))
            }
            forget()
            _status.value = Status()
        }
    }

    /** Antes de eliminar o editar una lista a mano: solo así se quita (o se reemplaza) en la cuenta */
    suspend fun listChanging(id: Long) {
        val h = home.takeIf { available } ?: return
        val print = Portable(h, app.db.playlists().all()) { emptyList() }.print(id) ?: return
        sp.edit().putStringSet("removed", sp.getStringSet("removed", emptySet()).orEmpty() + print).apply()
        soon(3_000)
    }

    // ---------------- piezas
    private suspend fun account(s: CloudApi.Session, linked: Boolean, name: String) {
        val admin = gate(s, name)
        val mine = api.get(s.token, "accounts/${s.uid}")?.data?.get("home") as? String
        val h = when {
            linked -> home!!.also { api.commit(s.token, listOf(CloudApi.Write("accounts/${s.uid}", mapOf("home" to it, "at" to now())))) }
            mine != null -> mine
            else -> newHome(s, account = true, mail = name)
        }
        connect(h, s, name, admin = admin)
    }

    /** Solo entra quien está en la lista de invitados (también lo exige el servidor). Devuelve si administra */
    private fun gate(s: CloudApi.Session, mail: String): Boolean {
        if (!api.verified(s.token)) {
            api.sendVerify(s.token)
            throw CloudApi.CloudError("Te mandamos un mensaje a $mail. Ábrelo, toca el enlace y aprieta «Entrar» aquí. Si no llega, mira en spam.", "VERIFY")
        }
        val guest = api.get(s.token, "invited/${mail.lowercase()}")
            ?: throw CloudApi.CloudError("$mail no está invitado a Flux Familia. Pídele a quien te pasó la app que te agregue.", "NOT_INVITED")
        return guest.data["admin"] == true
    }

    // ---------------- invitados (solo quien administra)
    data class Guest(val mail: String, val admin: Boolean)

    suspend fun guests(): Result<List<Guest>> = withContext(Dispatchers.IO) {
        try { Result.success(api.list(token(), "invited").map { Guest(it.id, it.data["admin"] == true) }.sortedBy { !it.admin }) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.failure(CloudApi.CloudError(message(e))) }
    }

    suspend fun invite(typed: String): String? = work {
        val m = CloudApi.cleanMail(typed) ?: throw CloudApi.CloudError("Ese correo no está bien escrito.")
        // si ya estaba, no se toca: volver a escribirlo le quitaría lo que tenga
        if (api.get(token(), "invited/$m") == null) api.commit(token(), listOf(CloudApi.Write("invited/$m", mapOf("at" to now()))))
        null
    }

    suspend fun uninvite(mail: String): String? = work { api.commit(token(), listOf(CloudApi.Write("invited/$mail", null))); null }

    private fun now() = System.currentTimeMillis() + offset
    private fun deviceName() = (android.provider.Settings.Global.getString(app.contentResolver, "device_name") ?: android.os.Build.MODEL ?: "Equipo").take(40)
    private fun member(h: String, s: CloudApi.Session, code: String?) =
        CloudApi.Write("homes/$h/members/${s.uid}", mapOf("name" to deviceName(), "at" to now(), "code" to code))

    private fun newHome(s: CloudApi.Session, account: Boolean, mail: String?): String {
        val h = CloudApi.newId()
        api.commit(s.token, listOf(CloudApi.Write("homes/$h", mapOf("owner" to s.uid, "at" to now(), "mail" to mail?.lowercase())), member(h, s, null)) +
            if (account) listOf(CloudApi.Write("accounts/${s.uid}", mapOf("home" to h, "at" to now()))) else emptyList())
        return h
    }

    private suspend fun connect(h: String, s: CloudApi.Session, account: String?, wait: Boolean = true, admin: Boolean = false) {
        lock.withLock {
            local.fresh = app.db.playlists().all().isEmpty()
            // otro hogar: se parte de cero para juntar lo de este equipo con lo de allá
            if (h != home) file.delete()
            sp.edit().putString("home", h).putString("uid", s.uid).putString("account", account).putBoolean("admin", admin).putString("key", Vault.close(s.refresh)).apply()
            keep(s)
            _status.value = _status.value.copy(on = true, account = account, error = null, admin = admin)   // sigue «ocupado» hasta que llegue todo
        }
        // equipo nuevo: se espera, para que al cerrar la ventana ya esté todo
        noteList()
        if (wait) sync(all = true) else soon(0)
        if (status.value.error == null) { local.fresh = false; noteList() }
    }

    /** La lista en uso, para que un equipo nuevo abra en la misma */
    private suspend fun noteList() {
        val h = home ?: return
        if (local.fresh) return
        val p = Portable(h, app.db.playlists().all()) { emptyList() }.print(app.prefs.current.activePlaylistId) ?: return
        if (p != sp.getString("list", null)) { sp.edit().putString("list", p).apply(); soon(3_000) }
    }

    private fun keep(s: CloudApi.Session) { session = s; sessionUntil = android.os.SystemClock.elapsedRealtime() + (s.expiresSec - 300) * 1000 }

    private fun token(): String {
        session?.takeIf { android.os.SystemClock.elapsedRealtime() < sessionUntil }?.let { return it.token }
        val r = sp.getString("key", null)?.let(Vault::open) ?: throw CloudApi.CloudError("Este equipo ya no tiene permiso. Conéctalo de nuevo.", "TOKEN_EXPIRED")
        val s = api.renew(r)
        if (s.refresh != r) sp.edit().putString("key", Vault.close(s.refresh)).apply()
        keep(s)
        return s.token
    }

    private fun forget() { sp.edit().clear().apply(); file.delete(); session = null }

    private suspend fun work(block: suspend () -> Any?): String? = withContext(Dispatchers.IO) {
        _status.value = _status.value.copy(busy = true)
        try { block() as? String } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { message(e) }
        finally { _status.value = _status.value.copy(busy = false) }
    }

    private fun message(e: Exception) = when (e) {
        is CloudApi.CloudError -> e.message!!
        is java.io.IOException -> "Sin conexión a internet. Se pondrá al día cuando vuelva."
        else -> "No se pudo conectar con los perfiles compartidos. Prueba en un rato."
    }
}

/** Guarda el permiso cifrado con una clave que no sale del equipo */
private object Vault {
    private fun key(): javax.crypto.SecretKey {
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("flux_cloud", null) as? javax.crypto.SecretKey)?.let { return it }
        return javax.crypto.KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("flux_cloud", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun cipher() = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")

    /** Hay TVs baratas con el almacén de claves roto: ahí queda en los datos privados de la app, que otras no pueden leer */
    fun close(s: String): String = runCatching {
        val c = cipher().apply { init(javax.crypto.Cipher.ENCRYPT_MODE, key()) }
        Base64.encodeToString(c.iv + c.doFinal(s.toByteArray()), Base64.NO_WRAP)
    }.getOrElse { "!$s" }
    fun open(s: String): String? = if (s.startsWith("!")) s.drop(1) else runCatching {
        val b = Base64.decode(s, Base64.NO_WRAP)
        String(cipher().apply { init(javax.crypto.Cipher.DECRYPT_MODE, key(), javax.crypto.spec.GCMParameterSpec(128, b, 0, 12)) }.doFinal(b, 12, b.size - 12))
    }.getOrNull()
}

/** Los datos de la app, como los ve el motor */
private class AppData(private val app: FluxApp, private val sp: android.content.SharedPreferences) : LocalData {
    private val store get() = app.userStore
    /** Este equipo no tenía listas al entrar */
    @Volatile var fresh = false
    override suspend fun playlists() = app.db.playlists().all()
    override fun profiles() = store.profiles()
    override val activeProfile get() = store.activeProfile
    override fun ids(pid: Long) = app.db.library().allIds(pid)
    override suspend fun progress(prof: Long) = app.db.progress().everything().mapNotNull { w -> store.keyOf(prof, w.key)?.takeIf { it.contains(':') }?.let { w.copy(key = it) } }
    override fun resume(prof: Long, pid: Long, key: String) = store.resume(pid, store.keyFor(prof, key))
    override suspend fun favorites(prof: Long) = app.db.library().allFavorites(prof)
    override fun recents(prof: Long, pid: Long) = store.recentsFor(prof, pid)
    override fun nextEp(prof: Long, pid: Long) = store.nextEp(pid, prof)
    override fun saveProfile(p: UserStore.Profile) = store.upsertProfile(p)
    override fun removeProfile(id: Long) = store.deleteProfile(id)
    override suspend fun saveProgress(prof: Long, wp: WatchProgress, info: UserStore.ResumeInfo?) {
        val k = store.keyFor(prof, wp.key)
        info?.let { store.setResume(wp.playlistId, k, it) }   // antes que el avance: «Sigue viendo» lo busca al cambiar
        app.db.progress().save(wp.copy(key = k))
    }
    override suspend fun setFavorite(f: Favorite, on: Boolean) =
        if (on) app.db.library().addFavorite(f) else app.db.library().removeFavorite(f.playlistId, f.kind, f.streamId, f.profileId)
    override fun setRecents(prof: Long, pid: Long, ids: List<String>) = store.setRecentsFor(prof, pid, ids)
    override fun setNextEp(prof: Long, pid: Long, n: UserStore.NextEp?) = store.setNextEp(pid, n, prof)

    override suspend fun saveList(p: Playlist): Long {
        val dao = app.db.playlists()
        if (p.id != 0L) { dao.upsert(p); return p.id }
        val id = dao.insert(p)
        // equipo nuevo: queda abierta la primera que llega
        if (dao.get(app.prefs.current.activePlaylistId) == null) app.prefs.update { it.copy(activePlaylistId = id) }
        return id
    }
    override suspend fun removeList(id: Long) {
        app.repo.dropPlaylist(id)
        if (app.prefs.current.activePlaylistId == id) app.db.playlists().all().firstOrNull()?.let { n -> app.prefs.update { it.copy(activePlaylistId = n.id) } }
    }
    override fun removedLists(): Set<String> = sp.getStringSet("removed", emptySet()).orEmpty().toSet()
    override fun forgetRemoved(prints: Set<String>) { if (prints.isNotEmpty()) sp.edit().putStringSet("removed", removedLists() - prints).apply() }

    private val kinds = listOf(Kind.LIVE, Kind.MOVIE, Kind.SERIES)
    override fun listExtra(pid: Long): String {
        val o = org.json.JSONObject()
        for (k in kinds) {
            store.hidden(pid, k).sorted().takeIf { it.isNotEmpty() }?.let { o.put("h$k", org.json.JSONArray(it)) }
            store.order(pid, k).takeIf { it.isNotEmpty() }?.let { o.put("o$k", org.json.JSONArray(it)) }
            store.locked(pid, k).sorted().takeIf { it.isNotEmpty() }?.let { o.put("l$k", org.json.JSONArray(it)) }
        }
        return o.toString().takeIf { it.length < 300_000 } ?: "{}"
    }
    override fun setListExtra(pid: Long, extra: String) {
        val o = runCatching { org.json.JSONObject(extra) }.getOrNull() ?: return
        fun get(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        for (k in kinds) store.setCategories(pid, k, get("h$k").toSet(), get("o$k"), get("l$k").toSet())
    }
    override fun settings(): Map<String, String> = app.prefs.current.let { mapOf("list" to sp.getString("list", "").orEmpty(), "tmdbKey" to it.tmdbKey, "subsKey" to it.subsKey,
        "autoSubs" to it.autoSubs.toString(), "myTeams" to it.myTeams, "homeRows" to it.homeRows, "timeZone" to it.timeZone, "pin" to store.pinHash(), "adult" to store.adultFilter().toString()) }
    override fun setSettings(m: Map<String, String>) {
        if (m == settings()) return
        m["pin"]?.let(store::setPinHash); m["adult"]?.let { v -> if (v.toBoolean() != store.adultFilter()) store.setAdultFilter(v.toBoolean()) }
        app.prefs.update { it.copy(tmdbKey = m["tmdbKey"] ?: it.tmdbKey, subsKey = m["subsKey"] ?: it.subsKey,
            autoSubs = m["autoSubs"]?.toBoolean() ?: it.autoSubs, myTeams = m["myTeams"] ?: it.myTeams, homeRows = m["homeRows"] ?: it.homeRows, timeZone = m["timeZone"] ?: it.timeZone) }
        m["list"]?.let { l ->
            sp.edit().putString("list", l).apply()
            // equipo nuevo: abre la misma lista que se usaba. En los demás, cada uno sigue con la suya
            if (fresh) kotlinx.coroutines.runBlocking { app.db.playlists().all() }.let { all ->
                val port = Portable(sp.getString("home", "").orEmpty(), all) { emptyList() }
                all.firstOrNull { port.print(it.id) == l }?.let { p -> app.prefs.update { it.copy(activePlaylistId = p.id) } }
            }
        }
    }
}
