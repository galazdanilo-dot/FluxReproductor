package com.danilo.fluxiptv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Preferencias del usuario por lista: canales recientes y categorías ocultas/ordenadas.
 * Se guardan aparte de la caché de canales, así sobreviven a cada actualización de la lista.
 */
class UserStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("user", Context.MODE_PRIVATE)
    private val _changes = MutableStateFlow(0L)
    /** Cambia cada vez que se modifica algo (para refrescar la UI) */
    val changes: StateFlow<Long> = _changes.asStateFlow()
    private fun bump() { _changes.value = _changes.value + 1 }

    init {
        // recién instalada: lo de adultos parte bloqueado (al crear la clave se puede desbloquear)
        val fresh = runCatching {
            val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            pi.firstInstallTime == pi.lastUpdateTime
        }.getOrDefault(false)
        Parental.initialAdultFilter(fresh, sp.contains("adultAuto"))?.let { sp.edit().putBoolean("adultAuto", it).apply() }
    }

    // ---------------- perfiles
    data class Profile(val id: Long, val name: String, val kids: Boolean, val color: Int)

    private val _profile = MutableStateFlow(sp.getLong("activeProfile", 0L))
    /** Perfil en uso (0 = principal) */
    val profileFlow: StateFlow<Long> = _profile.asStateFlow()
    val activeProfile: Long get() = _profile.value

    fun profiles(): List<Profile> {
        val list = sp.getString("profiles", "").orEmpty().split('\n').filter { it.isNotBlank() }.mapNotNull { line ->
            val p = line.split('\u001F')
            if (p.size < 4) null else Profile(p[0].toLongOrNull() ?: return@mapNotNull null, p[1], p[2] == "1", p[3].toIntOrNull() ?: 0)
        }
        // el perfil principal siempre existe
        return if (list.none { it.id == 0L }) listOf(Profile(0, "Principal", false, 0)) + list else list
    }

    private fun saveProfiles(list: List<Profile>) {
        sp.edit().putString("profiles", list.joinToString("\n") { listOf(it.id, it.name, if (it.kids) "1" else "0", it.color).joinToString("\u001F") }).apply()
        bump()
    }

    fun upsertProfile(p: Profile): Profile {
        val list = profiles().toMutableList()
        val withId = if (p.id < 0) p.copy(id = (list.maxOfOrNull { it.id } ?: 0) + 1) else p
        val i = list.indexOfFirst { it.id == withId.id }
        if (i >= 0) list[i] = withId else list += withId
        saveProfiles(list)
        return withId
    }

    fun deleteProfile(id: Long) {
        if (id == 0L) return
        saveProfiles(profiles().filter { it.id != id })
        if (activeProfile == id) setActiveProfile(0)
    }

    fun setActiveProfile(id: Long) {
        sp.edit().putLong("activeProfile", id).apply()
        _profile.value = id
        unlocked = false
        bump()
    }

    fun currentProfile(): Profile = profiles().firstOrNull { it.id == activeProfile } ?: profiles().first()
    fun isKids(): Boolean = currentProfile().kids

    /** Clave de progreso propia de cada perfil (el principal usa la clave tal cual) */
    fun scoped(key: String): String =
        if (activeProfile == 0L || PROFILE_KEY.containsMatchIn(key)) key else "p$activeProfile|$key"

    /** ¿Esta clave de progreso pertenece al perfil actual? Devuelve la clave sin prefijo o null */
    fun unscoped(key: String): String? {
        val m = PROFILE_KEY.find(key)
        return if (m == null) (if (activeProfile == 0L) key else null)
        else if (m.groupValues[1].toLong() == activeProfile) key.substring(m.value.length) else null
    }

    // ---------------- lo mismo, de un perfil cualquiera (para compartirlo entre equipos)
    fun keyFor(prof: Long, key: String): String = if (prof == 0L) key else "p$prof|$key"
    /** Clave sin prefijo si es de ese perfil, o null */
    fun keyOf(prof: Long, key: String): String? {
        val m = PROFILE_KEY.find(key)
        return if ((m?.groupValues?.get(1)?.toLong() ?: 0L) != prof) null else key.substring(m?.value?.length ?: 0)
    }
    fun recentsFor(prof: Long, pid: Long): List<String> = sp.getString(recKey(pid, prof), "").orEmpty().split('\n').filter { it.isNotEmpty() }
    fun setRecentsFor(prof: Long, pid: Long, ids: List<String>) { sp.edit().putString(recKey(pid, prof), ids.take(MAX_RECENTS).joinToString("\n")).apply(); bump() }

    // ---------------- minutos vistos por canal (para "Tus más vistos")
    private fun watchKey(pid: Long) = "w_${activeProfile}_$pid"

    private fun watchMap(pid: Long): MutableMap<String, Int> =
        sp.getString(watchKey(pid), "").orEmpty().split('\n').mapNotNull {
            val i = it.lastIndexOf('='); if (i <= 0) null else it.substring(0, i) to (it.substring(i + 1).toIntOrNull() ?: 0)
        }.toMap().toMutableMap()

    fun addWatchMinute(pid: Long, streamId: String) {
        val m = watchMap(pid)
        m[streamId] = (m[streamId] ?: 0) + 1
        // conservar solo los 100 más vistos
        val top = m.entries.sortedByDescending { it.value }.take(100)
        sp.edit().putString(watchKey(pid), top.joinToString("\n") { "${it.key}=${it.value}" }).apply()
    }

    /** Ids de los canales más vistos (mínimo 5 minutos) */
    fun mostWatched(pid: Long, n: Int = 15): List<String> =
        watchMap(pid).entries.filter { it.value >= 5 }.sortedByDescending { it.value }.take(n).map { it.key }

    // ---------------- recientes (canales en vivo), por perfil
    private fun recKey(pid: Long, prof: Long = activeProfile) = if (prof == 0L) "rec_$pid" else "rec_${prof}_$pid"

    fun recents(pid: Long): List<String> =
        sp.getString(recKey(pid), "").orEmpty().split('\n').filter { it.isNotEmpty() }

    fun addRecent(pid: Long, streamId: String) {
        if (recents(pid).firstOrNull() == streamId) return
        val list = (listOf(streamId) + recents(pid).filter { it != streamId }).take(MAX_RECENTS)
        sp.edit().putString(recKey(pid), list.joinToString("\n")).apply()
        bump()
    }

    fun clearRecents(pid: Long) { sp.edit().remove(recKey(pid)).apply(); bump() }

    // ---------------- control parental
    // palabras completas: "hot" no debe tapar "Hotel" ni "Photo"; sin "sex" suelto ("Sex and the City") ni "Adult Swim" (dibujos)
    private val adultRx = Regex("(?i)(\\b(adult[oa]?s?(?! swim)|xxx|porn\\w*|er[oó]tic[oa]?s?|erotik|sexy|playboy|hustler|brazzers|penthouse|dorcel|redlight|venus|hot ?tv|private (gold|tv)|for adults|solo adultos)\\b|\\+ ?18|18 ?\\+)")
    /** Desbloqueado durante esta sesión (se vuelve a bloquear al cerrar la app) */
    @Volatile var unlocked: Boolean = false
        private set

    private fun hash(pin: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(("flux:" + pin).toByteArray())
            .joinToString("") { "%02x".format(it) }

    /** El PIN (ya revuelto) viaja con la cuenta: en una TV nueva lo bloqueado sigue bloqueado */
    fun pinHash(): String = sp.getString("pin", null).orEmpty()
    fun setPinHash(h: String) { if (h != pinHash()) { sp.edit().apply { if (h.isEmpty()) remove("pin") else putString("pin", h) }.apply(); bump() } }

    fun hasPin(): Boolean = sp.getString("pin", null) != null

    fun setPin(pin: String?) {
        if (pin == null) sp.edit().remove("pin").apply() else sp.edit().putString("pin", hash(pin)).apply()
        unlocked = false
        bump()
    }

    fun checkPin(pin: String): Boolean = sp.getString("pin", null) == hash(pin)

    fun unlock() { unlocked = true; bump() }
    fun lockNow() { unlocked = false; bump() }

    fun locked(pid: Long, kind: String): Set<String> =
        sp.getStringSet("lock_${pid}_$kind", emptySet()).orEmpty().toSet()

    fun setLocked(pid: Long, kind: String, categoryId: String, lock: Boolean) {
        val s = locked(pid, kind).toMutableSet()
        if (lock) s += categoryId else s -= categoryId
        sp.edit().putStringSet("lock_${pid}_$kind", s).apply()
        bump()
    }

    /**
     * Categorías que hoy deben ocultarse/pedir PIN (vacío si no hay PIN o ya se desbloqueó).
     * En un perfil infantil las bloqueadas NUNCA se muestran, aunque se haya puesto el PIN.
     */
    fun blocked(pid: Long, kind: String): Set<String> =
        if (parentalOn()) locked(pid, kind) else emptySet()

    /** Control parental en efecto ahora: perfil infantil, o PIN puesto y sin desbloquear en esta sesión */
    fun isAdultName(name: String): Boolean = adultRx.containsMatchIn(name)

    fun parentalOn(): Boolean = Parental.on(isKids(), hasPin(), unlocked, adultFilter())

    /** "Ocultar contenido de adultos": bloquea solo las categorías nuevas de adultos y esconde canales con nombre de adultos */
    fun adultFilter(): Boolean = sp.getBoolean("adultAuto", false)
    fun setAdultFilter(on: Boolean) { sp.edit().putBoolean("adultAuto", on).apply(); bump() }

    /**
     * Bloquea las categorías cuyo nombre parece de adultos (solo escribe si hay nuevas: se llama cada vez
     * que cambian las categorías, para cubrir las que agrega el proveedor). Devuelve cuántas bloqueó.
     */
    fun lockAdult(pid: Long, kind: String, cats: List<Category>): Int {
        val old = locked(pid, kind)
        val ids = cats.filter { adultRx.containsMatchIn(it.name) && it.categoryId !in old }.map { it.categoryId }
        if (ids.isEmpty()) return 0
        sp.edit().putStringSet("lock_${pid}_$kind", old + ids).apply()
        bump()
        return ids.size
    }

    // ---------------- continuar viendo (URL e imagen de cada película/episodio a medias)
    data class ResumeInfo(val url: String, val logo: String?, val altUrl: String?)

    fun setResume(pid: Long, key: String, info: ResumeInfo) {
        sp.edit().putString("res_${pid}_$key", listOf(info.url, info.logo.orEmpty(), info.altUrl.orEmpty()).joinToString("\u001F")).apply()
    }

    fun resume(pid: Long, key: String): ResumeInfo? {
        val p = sp.getString("res_${pid}_$key", null)?.split('\u001F') ?: return null
        return ResumeInfo(p[0], p.getOrNull(1)?.ifBlank { null }, p.getOrNull(2)?.ifBlank { null })
    }

    // ---------------- zona horaria del servidor (catch-up)
    fun serverTz(pid: Long): String? = sp.getString("tz_$pid", null)

    /** Corrección manual de la hora de la guía (minutos) para listas con la EPG desfasada */
    fun epgShiftMin(pid: Long): Int = sp.getInt("epgShift_$pid", 0)
    /** Zona horaria en que el proveedor escribe las horas dentro de los nombres de canales ("" = no convertir) */
    fun nameTz(pid: Long): String = sp.getString("nameTz_$pid", "") ?: ""
    /** Horas que corre la lista sus canales-evento, aprendidas de las horas reales de los partidos ([EventShift]) */
    fun eventShift(pid: Long): Map<String, Int> = EventShift.decode(sp.getString("eventShifts_$pid", null))
    /** Lo aprendido reemplaza lo anterior de esas categorías; las demás quedan como estaban */
    fun learnEventShift(pid: Long, learned: Map<String, Int>) {
        val cur = eventShift(pid); val next = cur + learned
        if (next != cur) sp.edit().putString("eventShifts_$pid", EventShift.encode(next)).apply()
    }
    /** Desde cuándo existe cada canal-evento con la hora sola ([EventSeen]) */
    @Synchronized fun eventSeen(pid: Long): EventSeen = EventSeen.parse(sp.getString("eventSeen_$pid", null))
    @Synchronized fun setEventSeen(pid: Long, s: EventSeen) { sp.edit().putString("eventSeen_$pid", s.encode()).apply() }
    fun setNameTz(pid: Long, tz: String) { sp.edit().putString("nameTz_$pid", tz).apply(); bump() }
    /** Corrección elegida a mano en Ajustes: la detección automática ya no la toca */
    fun setEpgShift(pid: Long, min: Int) { sp.edit().putInt("epgShift_$pid", min).putBoolean("epgShiftManual_$pid", true).remove("epgShiftAuto_$pid").apply(); bump() }
    fun epgShiftManual(pid: Long): Boolean = sp.getBoolean("epgShiftManual_$pid", false)
    /** La corrigió la app sola (EpgClock) */
    fun epgShiftAuto(pid: Long): Boolean = sp.getBoolean("epgShiftAuto_$pid", false)
    fun setEpgShiftAuto(pid: Long, min: Int) { sp.edit().putInt("epgShift_$pid", min).putBoolean("epgShiftAuto_$pid", true).apply(); bump() }
    /** Última guía revisada por EpgClock (su fecha de descarga), para revisarla una vez */
    fun epgClockChecked(pid: Long): Long = sp.getLong("epgClock_$pid", 0)
    fun setEpgClockChecked(pid: Long, at: Long) { sp.edit().putLong("epgClock_$pid", at).apply() }
    fun setServerTz(pid: Long, tz: String?) { sp.edit().putString("tz_$pid", tz).apply() }

    /** Conexiones simultáneas que permite la cuenta (Xtream "max_connections"; 0 = no se sabe) */
    fun maxConnections(pid: Long): Int = sp.getInt("maxCon_$pid", 0)
    fun setMaxConnections(pid: Long, n: Int) { sp.edit().putInt("maxCon_$pid", n).apply() }

    // ---------------- categorías
    fun hidden(pid: Long, kind: String): Set<String> =
        sp.getStringSet("hid_${pid}_$kind", emptySet()).orEmpty().toSet()

    fun setHidden(pid: Long, kind: String, categoryId: String, hide: Boolean) {
        val s = hidden(pid, kind).toMutableSet()
        if (hide) s += categoryId else s -= categoryId
        sp.edit().putStringSet("hid_${pid}_$kind", s).apply()
        bump()
    }

    fun order(pid: Long, kind: String): List<String> =
        sp.getString("ord_${pid}_$kind", "").orEmpty().split('\n').filter { it.isNotEmpty() }

    fun setOrder(pid: Long, kind: String, ids: List<String>) {
        sp.edit().putString("ord_${pid}_$kind", ids.joinToString("\n")).apply()
        bump()
    }

    /** Todo lo de las categorías de una vez (llega de otro equipo) */
    fun setCategories(pid: Long, kind: String, hidden: Set<String>, order: List<String>, locked: Set<String>) {
        sp.edit().putStringSet("hid_${pid}_$kind", hidden).putString("ord_${pid}_$kind", order.joinToString("\n")).putStringSet("lock_${pid}_$kind", locked).apply()
        bump()
    }

    fun resetCategories(pid: Long, kind: String) {
        sp.edit().remove("hid_${pid}_$kind").remove("ord_${pid}_$kind").apply()
        bump()
    }

    /** Aplica el orden personalizado y (opcionalmente) quita las ocultas */
    fun arrange(pid: Long, kind: String, cats: List<Category>, includeHidden: Boolean = false): List<Category> {
        val idx = HashMap<String, Int>()
        order(pid, kind).forEachIndexed { i, id -> idx[id] = i }
        val sorted = cats.sortedWith(
            compareBy<Category> { idx[it.categoryId] ?: Int.MAX_VALUE }.thenBy { it.sortOrder }
        )
        if (includeHidden) return sorted
        val h = hidden(pid, kind)
        return if (h.isEmpty()) sorted else sorted.filter { it.categoryId !in h }
    }

    // ---------------- canales: nombre/logo propios, canales ocultos, canales que fallan
    data class ChannelEdit(val name: String? = null, val logo: String? = null)

    private fun readMap(key: String): Map<String, org.json.JSONObject> = try {
        val o = org.json.JSONObject(sp.getString(key, "{}") ?: "{}")
        o.keys().asSequence().associateWith { o.getJSONObject(it) }
    } catch (_: Exception) { emptyMap() }

    private fun writeMap(key: String, m: Map<String, org.json.JSONObject>) {
        val o = org.json.JSONObject(); m.forEach { (k, v) -> o.put(k, v) }
        sp.edit().putString(key, o.toString()).apply(); bump()
    }

    // caché en memoria (se lee mucho al armar las listas)
    private var editCache: Pair<Long, Map<String, ChannelEdit>>? = null

    fun edits(pid: Long): Map<String, ChannelEdit> {
        editCache?.let { if (it.first == pid) return it.second }
        val m = readMap("chEdit_$pid").mapValues { (_, o) ->
            ChannelEdit(o.optString("n").ifBlank { null }, o.optString("l").ifBlank { null })
        }
        editCache = pid to m
        return m
    }

    fun setEdit(pid: Long, sid: String, name: String?, logo: String?) {
        val m = readMap("chEdit_$pid").toMutableMap()
        if (name.isNullOrBlank() && logo.isNullOrBlank()) m.remove(sid)
        else m[sid] = org.json.JSONObject().put("n", name?.trim().orEmpty()).put("l", logo?.trim().orEmpty())
        editCache = null
        writeMap("chEdit_$pid", m)
    }

    fun hiddenChannels(pid: Long): Set<String> = sp.getStringSet("hidCh_$pid", emptySet()).orEmpty().toSet()

    fun setChannelHidden(pid: Long, sid: String, hide: Boolean) {
        val set = hiddenChannels(pid).toMutableSet()
        if (hide) set += sid else set -= sid
        sp.edit().putStringSet("hidCh_$pid", set).apply(); bump()
    }

    /** Canales que no se pudieron ver (sid -> veces) */
    fun failures(pid: Long): Map<String, Int> = readMap("fail_$pid").mapValues { (_, o) -> o.optInt("c") }

    /** Cuándo falló cada canal por última vez (0 = registro antiguo, sin hora) */
    fun failureTimes(pid: Long): Map<String, Long> = readMap("fail_$pid").mapValues { (_, o) -> o.optLong("t") }

    fun markFailure(pid: Long, sid: String) {
        val m = readMap("fail_$pid").toMutableMap()
        m[sid] = org.json.JSONObject().put("c", (m[sid]?.optInt("c") ?: 0) + 1).put("t", System.currentTimeMillis())
        writeMap("fail_$pid", m)
    }

    fun clearFailure(pid: Long, sid: String) {
        val m = readMap("fail_$pid")
        if (sid in m) writeMap("fail_$pid", m - sid)
    }

    // ---------------- series: próximo episodio para el Inicio
    data class NextEp(val title: String, val logo: String?, val titles: List<String>, val urls: List<String>, val keys: List<String>)

    fun nextEp(pid: Long, prof: Long = activeProfile): NextEp? = try {
        val o = org.json.JSONObject(sp.getString("nextEp_${pid}_$prof", null) ?: return null)
        fun arr(k: String) = o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } }
        NextEp(o.getString("t"), o.optString("l").ifBlank { null }, arr("ts"), arr("us"), arr("ks"))
    } catch (_: Exception) { null }

    fun setNextEp(pid: Long, n: NextEp?, prof: Long = activeProfile) {
        val k = "nextEp_${pid}_$prof"
        if (n == null) sp.edit().remove(k).apply()
        else sp.edit().putString(k, org.json.JSONObject()
            .put("t", n.title).put("l", n.logo ?: "")
            .put("ts", org.json.JSONArray(n.titles)).put("us", org.json.JSONArray(n.urls)).put("ks", org.json.JSONArray(n.keys))
            .toString()).apply()
        bump()
    }

    // ---------------- favoritos: orden y número propios
    fun favOrder(pid: Long): List<String> =
        sp.getString("favOrder_${pid}_$activeProfile", "").orEmpty().split('\n').filter { it.isNotEmpty() }

    fun setFavOrder(pid: Long, ids: List<String>) {
        sp.edit().putString("favOrder_${pid}_$activeProfile", ids.joinToString("\n")).apply(); bump()
    }

    fun favNumbers(pid: Long): Map<String, Int> = readMap("favNum_$pid").mapValues { (_, o) -> o.optInt("n") }

    fun setFavNumber(pid: Long, sid: String, n: Int?) {
        val m = readMap("favNum_$pid").toMutableMap()
        if (n == null || n <= 0) m.remove(sid) else m[sid] = org.json.JSONObject().put("n", n)
        writeMap("favNum_$pid", m)
    }

    /**
     * Aplica nombre/logo propios, pasa a tu hora las horas escritas en los nombres y quita los canales
     * ocultos y los que esconde el control parental (de categorías bloqueadas o con nombre de adultos:
     * así no aparecen tampoco en favoritos, recientes, búsqueda ni al cambiar de canal).
     */
    fun decorate(pid: Long, list: List<Stream>): List<Stream> {
        val hid = hiddenChannels(pid)
        val ed = edits(pid)
        val tz = nameTz(pid)
        val parental = parentalOn()
        // canales-evento con la zona escrita («14:00 CDMX»): la hora pasa a la de la app aunque no haya nada más que hacer
        if (hid.isEmpty() && ed.isEmpty() && tz.isEmpty() && !parental)
            return list.map { s -> if (s.kind == Kind.LIVE) Agenda.localName(s.name).let { n -> if (n == s.name) s else s.copy(name = n) } else s }
                .let { out -> if (out.indices.all { out[it] === list[it] }) list else out }
        val adult = parental && adultFilter()
        val locks = HashMap<String, Set<String>>()
        val conv = ChannelTime.converter(tz)
        return list.mapNotNull { s ->
            if (s.streamId in hid) null
            else if (parental && (s.categoryId in locks.getOrPut(s.kind) { locked(pid, s.kind) } || (adult && adultRx.containsMatchIn(s.name)))) null
            else {
                val d = ed[s.streamId]?.let { e -> s.copy(name = e.name ?: s.name, logo = e.logo ?: s.logo) } ?: s
                if (d.kind != Kind.LIVE) d
                else Agenda.localName(d.name).let { n ->
                    // si el nombre decía su zona ya quedó en la hora de la app: no se vuelve a convertir
                    if (n != d.name) d.copy(name = n) else if (conv != null) d.copy(name = conv(d.name)) else d
                }
            }
        }
    }

    /** Favoritos en el orden y con los números elegidos (los nuevos van al final) */
    fun arrangeFavorites(pid: Long, list: List<Stream>): List<Stream> {
        val order = favOrder(pid)
        val nums = favNumbers(pid)
        val idx = HashMap<String, Int>(); order.forEachIndexed { i, id -> idx[id] = i }
        val sorted = if (order.isEmpty()) list else list.sortedBy { idx[it.streamId] ?: (100_000 + list.indexOf(it)) }
        return decorate(pid, sorted).map { s -> nums[s.streamId]?.let { s.copy(num = it) } ?: s }
    }

    companion object {
        const val MAX_RECENTS = 20
        private val PROFILE_KEY = Regex("^p(\\d+)\\|")
    }
}

/** Reglas del control parental (sin Android, para probarlas) */
internal object Parental {
    /** Valor inicial de «Ocultar contenido de adultos»: activado al instalar; null = no tocar */
    fun initialAdultFilter(freshInstall: Boolean, alreadySet: Boolean): Boolean? =
        if (freshInstall && !alreadySet) true else null

    /** Hay que ocultar lo bloqueado: perfil infantil, PIN sin desbloquear, o sin PIN con lo de adultos oculto */
    fun on(kids: Boolean, hasPin: Boolean, unlocked: Boolean, adultFilter: Boolean): Boolean =
        kids || (if (hasPin) !unlocked else adultFilter)
}

