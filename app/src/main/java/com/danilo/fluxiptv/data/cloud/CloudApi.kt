package com.danilo.fluxiptv.data.cloud

import org.json.JSONArray
import org.json.JSONObject

/**
 * Firebase por su API web (acceso y base de datos): sin sus librerías, que pesan en las TVs lentas.
 * [http] recibe método, dirección, cuerpo y permiso; se inyecta para probar sin internet.
 */
class CloudApi(
    private val key: String, private val project: String, private val googleId: String, private val googleSecret: String,
    private val http: (method: String, url: String, body: String?, token: String?) -> Reply,
) {
    /** [serverAt]: hora del servidor (encabezado Date), 0 si no vino */
    data class Reply(val code: Int, val body: String, val serverAt: Long)
    /** [code]: el motivo según el servidor (para decidir); el mensaje es para mostrar */
    class CloudError(message: String, val code: String = "") : java.io.IOException(message)
    data class Session(val uid: String, val token: String, val refresh: String, val expiresSec: Long, val email: String?)
    data class Google(val device: String, val userCode: String, val url: String, val expiresSec: Int, val everySec: Int)
    data class Doc(val id: String, val data: Map<String, Any?>) { val cursor get() = "${data["u"]}|$id" }
    /** [data] null = borrar el documento; [stamp]: anota la hora del servidor en «u» */
    data class Write(val path: String, val data: Map<String, Any?>?, val stamp: Boolean = false)

    val hasGoogle get() = googleId.isNotBlank()

    // ---------------- acceso
    fun anonymous(): Session = session(auth("signUp", JSONObject().put("returnSecureToken", true)))

    /** [link]: permiso del equipo que ya compartía con código, para sumarle esta cuenta sin perder nada */
    fun email(mail: String, pass: String, create: Boolean, link: String?): Session = session(auth(if (create) "signUp" else "signInWithPassword",
        JSONObject().put("email", mail.trim()).put("password", pass).put("returnSecureToken", true).apply { if (create && link != null) put("idToken", link) }))

    fun resetPassword(mail: String) {
        auth("sendOobCode", JSONObject().put("requestType", "PASSWORD_RESET").put("email", mail.trim()))
    }

    /** ¿Se comprobó que el correo es suyo? Con Google siempre; con clave, al tocar el enlace que le llega */
    fun verified(token: String): Boolean =
        auth("lookup", JSONObject().put("idToken", token)).optJSONArray("users")?.optJSONObject(0)?.optBoolean("emailVerified") == true

    fun sendVerify(token: String) { auth("sendOobCode", JSONObject().put("requestType", "VERIFY_EMAIL").put("idToken", token)) }

    fun google(idToken: String, link: String?): Session = session(auth("signInWithIdp", JSONObject()
        .put("postBody", "id_token=${enc(idToken)}&providerId=google.com").put("requestUri", "http://localhost")
        .put("returnSecureToken", true).put("returnIdpCredential", true).apply { if (link != null) put("idToken", link) }))

    fun renew(refresh: String): Session {
        val o = ok(http("POST", "https://securetoken.googleapis.com/v1/token?key=$key",
            JSONObject().put("grant_type", "refresh_token").put("refresh_token", refresh).toString(), null))
        return Session(o.getString("user_id"), o.getString("id_token"), o.getString("refresh_token"), o.optLong("expires_in", 3600), null)
    }

    /** Acceso de Google para televisores: la TV muestra un código y se aprueba en el celular */
    fun googleStart(): Google {
        val o = ok(http("POST", "https://oauth2.googleapis.com/device/code", form("client_id" to googleId, "scope" to "openid email"), null))
        return Google(o.getString("device_code"), o.getString("user_code"), o.optString("verification_url", "https://www.google.com/device"),
            o.optInt("expires_in", 1800), o.optInt("interval", 5))
    }

    /** El permiso de Google, o null si todavía no se aprueba en el celular */
    fun googlePoll(g: Google): String? {
        val r = http("POST", "https://oauth2.googleapis.com/token", form("client_id" to googleId, "client_secret" to googleSecret,
            "device_code" to g.device, "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"), null)
        val o = runCatching { JSONObject(r.body) }.getOrDefault(JSONObject())
        if (r.code == 200) return o.getString("id_token")
        when (o.optString("error")) {
            "authorization_pending", "slow_down" -> return null
            "access_denied" -> throw CloudError("Se canceló el acceso desde el celular.", "access_denied")
            "expired_token", "invalid_grant" -> throw CloudError("El código venció. Pide uno nuevo.", "expired")
            else -> throw CloudError("Google no respondió bien. Prueba de nuevo.", o.optString("error"))
        }
    }

    // ---------------- base de datos
    private val root = "projects/$project/databases/(default)/documents"
    private val base = "https://firestore.googleapis.com/v1/$root"

    fun get(token: String, path: String): Doc? {
        val r = http("GET", "$base/$path", null, token)
        return if (r.code == 404) null else doc(ok(r))
    }

    fun list(token: String, collection: String): List<Doc> {
        val a = ok(http("GET", "$base/$collection?pageSize=300", null, token)).optJSONArray("documents") ?: return emptyList()
        return (0 until a.length()).map { doc(a.getJSONObject(it)) }
    }

    fun commit(token: String, writes: List<Write>) {
        // el servidor acepta hasta 500 por vez; con menos, una red lenta no pierde todo
        for (part in writes.chunked(200)) {
            val arr = JSONArray()
            for (w in part) arr.put(
                if (w.data == null) JSONObject().put("delete", "$root/${w.path}")
                else JSONObject().put("update", JSONObject().put("name", "$root/${w.path}").put("fields", fields(w.data))).apply {
                    if (w.stamp) put("updateTransforms", JSONArray().put(JSONObject().put("fieldPath", "u").put("setToServerValue", "REQUEST_TIME")))
                })
            ok(http("POST", "$base:commit", JSONObject().put("writes", arr).toString(), token))
        }
    }

    /** Lo que cambió en una colección después de [since] ([Doc.cursor] del último visto; vacío = todo). Se avanza por
     *  hora y nombre: los que se subieron juntos tienen la misma hora y, solo por hora, se saltaban al cortar la página */
    fun changes(token: String, collection: String, since: String, limit: Int): List<Doc> {
        val q = JSONObject().put("from", JSONArray().put(JSONObject().put("collectionId", collection.substringAfterLast('/')))).put("limit", limit)
            .put("orderBy", JSONArray().put(JSONObject().put("field", JSONObject().put("fieldPath", "u")).put("direction", "ASCENDING"))
                .put(JSONObject().put("field", JSONObject().put("fieldPath", "__name__")).put("direction", "ASCENDING")))
        if (since.isNotEmpty()) q.put("startAt", JSONObject().put("before", false).put("values", JSONArray()
            .put(JSONObject().put("timestampValue", since.substringBefore('|')))
            .put(JSONObject().put("referenceValue", "$root/$collection/${since.substringAfter('|')}"))))
        val r = http("POST", "$base/${collection.substringBeforeLast('/')}:runQuery", JSONObject().put("structuredQuery", q).toString(), token)
        if (r.code != 200) fail(r)
        val a = JSONArray(r.body)
        return (0 until a.length()).mapNotNull { a.getJSONObject(it).optJSONObject("document")?.let(::doc) }
    }

    private fun doc(o: JSONObject): Doc {
        val f = o.optJSONObject("fields") ?: JSONObject()
        return Doc(o.getString("name").substringAfterLast('/'), f.keys().asSequence().associateWith { read(f.getJSONObject(it)) })
    }

    private fun fields(m: Map<String, Any?>) = JSONObject().apply { m.forEach { (k, v) -> value(v)?.let { put(k, it) } } }
    private fun value(v: Any?): JSONObject? = when (v) {
        null -> null
        is String -> JSONObject().put("stringValue", v)
        is Boolean -> JSONObject().put("booleanValue", v)
        is Int, is Long -> JSONObject().put("integerValue", v.toString())
        is java.util.Date -> JSONObject().put("timestampValue", utc(v))
        is List<*> -> JSONObject().put("arrayValue", JSONObject().put("values", JSONArray().apply { v.forEach { x -> value(x)?.let { put(it) } } }))
        else -> error("tipo no soportado")
    }
    private fun read(o: JSONObject): Any? = when {
        o.has("stringValue") -> o.getString("stringValue")
        o.has("booleanValue") -> o.getBoolean("booleanValue")
        o.has("integerValue") -> o.getString("integerValue").toLong()
        o.has("timestampValue") -> o.getString("timestampValue")
        o.has("arrayValue") -> o.getJSONObject("arrayValue").optJSONArray("values")?.let { a -> (0 until a.length()).map { read(a.getJSONObject(it)) } } ?: emptyList<Any?>()
        else -> null
    }

    // ---------------- respuestas
    private fun auth(op: String, body: JSONObject) = ok(http("POST", "https://identitytoolkit.googleapis.com/v1/accounts:$op?key=$key", body.toString(), null))
    private fun session(o: JSONObject): Session {
        // con Google, si la cuenta ya era de otro, avisa aquí en vez de con un error
        if (!o.has("idToken")) throw CloudError("Esa cuenta ya tiene perfiles guardados.", o.optString("errorMessage", "NO_TOKEN"))
        return Session(o.getString("localId"), o.getString("idToken"), o.getString("refreshToken"), o.optString("expiresIn", "3600").toLongOrNull() ?: 3600,
            o.optString("email").ifBlank { null })
    }
    private fun ok(r: Reply): JSONObject = if (r.code in 200..299) JSONObject(r.body.ifBlank { "{}" }) else fail(r)

    private fun fail(r: Reply): Nothing {
        val e = runCatching {
            val b = r.body.trim(); (if (b.startsWith("[")) JSONArray(b).getJSONObject(0) else JSONObject(b)).optJSONObject("error")
        }.getOrNull()
        val code = (e?.optString("message").orEmpty()).substringBefore(' ').ifBlank { "HTTP_${r.code}" }
        throw CloudError(when {
            code in setOf("INVALID_LOGIN_CREDENTIALS", "INVALID_PASSWORD", "EMAIL_NOT_FOUND") -> "El correo o la clave no son correctos."
            code == "EMAIL_EXISTS" -> "Ese correo ya tiene cuenta."
            code == "FEDERATED_USER_ID_ALREADY_LINKED" -> "Esa cuenta ya tiene perfiles guardados."
            code == "WEAK_PASSWORD" -> "La clave debe tener al menos 6 letras o números."
            code == "INVALID_EMAIL" || code == "MISSING_EMAIL" -> "Ese correo no está bien escrito."
            code == "MISSING_PASSWORD" -> "Escribe la clave."
            code == "TOO_MANY_ATTEMPTS_TRY_LATER" -> "Demasiados intentos. Espera unos minutos."
            code in GONE -> "Este equipo ya no tiene permiso. Conéctalo de nuevo."
            r.code == 429 -> "Se llegó al límite gratis de hoy. Mañana sigue solo."
            r.code == 403 -> "Este equipo no tiene permiso en esos perfiles."
            else -> "No se pudo conectar con los perfiles compartidos. Prueba en un rato."
        }, if (r.code == 403) "FORBIDDEN" else code)
    }

    companion object {
        /** El permiso guardado ya no sirve: hay que conectar el equipo otra vez */
        val GONE = setOf("USER_NOT_FOUND", "USER_DISABLED", "TOKEN_EXPIRED", "INVALID_REFRESH_TOKEN")
        private const val LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"   // sin O/0 ni I/1
        fun newCode(): String = java.security.SecureRandom().let { r -> (1..8).map { LETTERS[r.nextInt(LETTERS.length)] }.joinToString("") }
        fun cleanCode(s: String): String? = s.uppercase().filter { it.isLetterOrDigit() }.takeIf { c -> c.length == 8 && c.all { it in LETTERS } }
        /** El correo como se guarda en la lista de invitados, o null si no parece un correo */
        fun cleanMail(s: String): String? = s.trim().lowercase().takeIf { Regex("[^@ /]+@[^@ /]+[.][^@ /]+").matches(it) }
        fun newId(): String = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        private fun form(vararg p: Pair<String, String>) = p.joinToString("&") { "${it.first}=${enc(it.second)}" }
        private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
        fun utc(d: java.util.Date): String = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(d)
    }
}
