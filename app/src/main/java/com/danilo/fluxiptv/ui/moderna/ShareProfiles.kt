package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.cloud.CloudApi
import com.danilo.fluxiptv.data.cloud.CloudShare
import com.danilo.fluxiptv.ui.Field
import com.danilo.fluxiptv.ui.qrBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val FAMILY = com.danilo.fluxiptv.AppIdentity.FAMILY
private enum class ShareStep { CODE, JOIN, GOOGLE, EMAIL, LEAVE, GUESTS }

/** Ajustes → Perfiles: los mismos perfiles en todos los equipos. Cada persona elige código, Google o correo */
@Composable
fun ShareProfiles() {
    if (!CloudShare.available) return
    val st by CloudShare.status.collectAsState()
    var step by remember { mutableStateOf<ShareStep?>(null) }
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun toast(s: String) = android.widget.Toast.makeText(ctx, s, android.widget.Toast.LENGTH_LONG).show()

    if (!st.on) SGroup("Mi cuenta", note = "Entras en otra TV o celular y aparece todo: tus listas, perfiles, favoritos y lo que estabas viendo. Tus listas se guardan en la cuenta con su usuario y clave, así que no la prestes.") {
        SRow("Con un código", sub = "Sin cuenta: este equipo muestra un código y en el otro se escribe una vez", chevron = true) {
            if (!st.busy) scope.launch { CloudShare.create()?.let(::toast) ?: run { step = ShareStep.CODE } }
        }
        SRow("Tengo un código", sub = "Otro equipo ya comparte y te mostró uno", chevron = true) { step = ShareStep.JOIN }
        if (CloudShare.hasGoogle) SRow("Con mi cuenta de Google", sub = "Lo apruebas en el celular, sin escribir en la TV", chevron = true) { step = ShareStep.GOOGLE }
        SRow("Con correo y clave", sub = "Entra o crea tu cuenta", chevron = true) { step = ShareStep.EMAIL }
    }
    else SGroup("Mi cuenta", note = if (FAMILY) null else if (st.account == null) "Agrega una cuenta para no perder lo guardado si algún día cambias todos tus equipos." else null) {
        val whenText = if (st.busy) "Sincronizando…" else if (st.lastAt == 0L) "Pendiente" else java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date(st.lastAt))
        SRow("Sincronizar ahora", value = whenText, sub = st.error ?: st.account?.let { "Cuenta: $it" } ?: "Conectado con código") {
            if (!st.busy) scope.launch { toast(CloudShare.syncNow() ?: "Todo al día") }
        }
        SRow("Agregar otro equipo", sub = "Muestra un código para escribir en el otro", chevron = true) { step = ShareStep.CODE }
        if (st.admin) SRow("Mi familia", sub = "Quién puede entrar a Flux Familia", chevron = true) { step = ShareStep.GUESTS }
        if (st.account == null && !FAMILY) {      // en Flux Familia, un equipo con código es de quien lo invitó
            if (CloudShare.hasGoogle) SRow("Agregar mi cuenta de Google", chevron = true) { step = ShareStep.GOOGLE }
            SRow("Agregar correo y clave", chevron = true) { step = ShareStep.EMAIL }
        }
        SRow("Salir de la cuenta en este equipo", danger = true) { step = ShareStep.LEAVE }
    }

    val close = { step = null }
    when (step) {
        ShareStep.CODE -> CodeDialog(close)
        ShareStep.JOIN -> TextDialog("Tengo un código", "", "Código de 8 letras y números",
            "En el otro equipo: Ajustes → Perfiles → Agregar otro equipo.", close, "Entrar") { t ->
            CloudShare.join(t).also { if (it == null) { close(); toast("Listo: este equipo ya tiene todo lo tuyo") } }
        }
        ShareStep.GOOGLE -> GoogleDialog(close) { toast("Listo: tus perfiles quedaron en tu cuenta") }
        ShareStep.EMAIL -> EmailDialog(st.on, close) { toast("Listo: tus perfiles quedaron en tu cuenta") }
        ShareStep.LEAVE -> SDialog("Salir de la cuenta", close) {
            SNote("Lo que ya está en este equipo se queda aquí, pero deja de actualizarse con los otros." +
                if (FAMILY) " Para volver a usar Flux Familia hay que entrar de nuevo." else if (st.account == null) " Si este es el único equipo conectado, lo compartido no se podrá recuperar." else "")
            FirstRow("Cancelar") { close() }
            SRow("Salir", danger = true) { close(); scope.launch { CloudShare.leave() } }
        }
        ShareStep.GUESTS -> GuestsDialog(close)
        null -> Unit
    }
}

/** Flux Familia: a quién se deja entrar. Lo exige el servidor, no solo la app */
@Composable
private fun GuestsDialog(onClose: () -> Unit) {
    var list by remember { mutableStateOf<List<CloudShare.Guest>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(round) { CloudShare.guests().onSuccess { list = it; error = null }.onFailure { error = it.message } }
    val out = leaving
    if (out != null) SDialog("Quitar a $out", { leaving = null }) {
        SNote("Sus equipos dejan de sincronizar y no podrá volver a entrar. Lo que ya tiene guardado en ellos se queda ahí.")
        FirstRow("Cancelar") { leaving = null }
        SRow("Quitar", danger = true) { scope.launch { error = CloudShare.uninvite(out); leaving = null; round++ } }
    }
    else if (adding) TextDialog("Invitar", "", "Correo de la persona", "El mismo con que entra a Google, o con el que creará su cuenta. Flux no le avisa: mándale tú el enlace de la app.",
        { adding = false }, "Invitar") { t -> CloudShare.invite(t).also { if (it == null) round++ } }
    else SDialog("Mi familia", onClose) {
        error?.let { SNote(it) }
        val l = list
        if (l == null && error == null) SNote("Buscando…")
        FirstRow("Invitar a alguien") { adding = true }
        l?.forEach { g -> if (g.admin) SRow(g.mail, sub = "Administra: puede invitar y quitar") {} else SRow(g.mail, sub = "OK para quitar") { leaving = g.mail } }
        SRow("Listo", onClick = onClose)
    }
}

@Composable
private fun FirstRow(label: String, onClick: () -> Unit) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { fr.requestFocus() } }
    SRow(label, modifier = Modifier.focusRequester(fr), onClick = onClick)
}

@Composable
private fun BigCode(text: String) = Text(text, color = Neon.Cyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = if (text.length > 10) 27.sp else 38.sp, letterSpacing = if (text.length > 10) 2.sp else 4.sp, maxLines = 1, softWrap = false)

@Composable
private fun CodeDialog(onClose: () -> Unit) {
    var code by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableStateOf(0) }
    var left by remember { mutableLongStateOf(0L) }
    LaunchedEffect(round) {
        code = null; error = null
        CloudShare.inviteCode().onSuccess { code = it }.onFailure { error = it.message }
        while (true) { left = ((code?.second ?: 0) - System.currentTimeMillis()) / 1000; delay(1000) }
    }
    SDialog("Agregar otro equipo", onClose) {
        Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val c = code
            when {
                error != null -> SNote(error!!)
                c == null -> SNote("Creando el código…")
                left <= 0 -> SNote("El código venció. Pide uno nuevo.")
                else -> {
                    BigCode(c.first.chunked(4).joinToString("-"))
                    SNote("Sirve ${left / 60}:${"%02d".format(left % 60)} minutos más")
                }
            }
        }
        SNote("En el otro equipo abre Flux, elige «Tengo un código» y escríbelo (si ya tiene listas: Ajustes → Perfiles). Quien lo use verá tus listas y perfiles.")
        FirstRow("Listo", onClose)
        SRow("Pedir otro código") { round++ }
    }
}

@Composable
private fun GoogleDialog(onClose: () -> Unit, onDone: () -> Unit) {
    var g by remember { mutableStateOf<CloudApi.Google?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<String?>(null) }      // la cuenta ya tenía perfiles: su permiso
    var round by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(round) {
        g = null; error = null
        val s = CloudShare.googleStart().getOrElse { error = it.message; return@LaunchedEffect }
        g = s
        val id = CloudShare.googleWait(s).getOrElse { error = it.message; return@LaunchedEffect }
        val e = CloudShare.google(id)
        if (e == null) { onClose(); onDone() } else if (CloudShare.alreadyExists(e)) ask = id else error = e
    }
    SDialog("Mi cuenta de Google", onClose) {
        val id = ask; val s = g
        if (id != null) MoveQuestion(onClose) { scope.launch { val e = CloudShare.google(id, move = true); if (e == null) { onClose(); onDone() } else { ask = null; error = e } } }
        else {
            Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (error != null) SNote(error!!)
                else if (s == null) SNote("Conectando con Google…")
                else {
                    val qr = remember(s.url) { qrBitmap(s.url, 320).asImageBitmap() }
                    Image(qr, null, Modifier.size(140.dp)); Spacer(Modifier.height(8.dp))
                    SNote("Con el celular lee el código QR, o entra a ${s.url.removePrefix("https://www.")}, y escribe:")
                    BigCode(s.userCode)
                    SNote("Esperando que lo apruebes en el celular…")
                }
            }
            FirstRow("Cancelar", onClose)
            if (error != null) SRow("Probar de nuevo") { round++ }
        }
    }
}

@Composable
private fun EmailDialog(sharing: Boolean, onClose: () -> Unit, onDone: () -> Unit) {
    var mail by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun go(create: Boolean, move: Boolean = false) {
        if (busy) return
        busy = true; note = null
        scope.launch {
            val e = CloudShare.email(mail, pass, create, move)
            busy = false
            if (e == null) { onClose(); onDone() } else { ask = false; note = e }
        }
    }
    SDialog("Correo y clave", onClose) {
        if (ask) MoveQuestion({ ask = false }) { go(create = false, move = true) }
        else {
            Column(Modifier.padding(horizontal = 10.dp)) {
                Field("Correo", mail, KeyboardType.Email) { mail = it }
                Spacer(Modifier.height(8.dp))
                Field("Clave (6 o más)", pass, password = !show) { pass = it }
            }
            SNote(if (busy) "Conectando…" else note ?: "Usa una clave nueva, distinta de la de tu correo.")
            SRow("Entrar") { if (sharing) ask = true else go(create = false) }
            SRow("Crear mi cuenta") { go(create = true) }
            SRow(if (show) "Ocultar la clave" else "Mostrar la clave") { show = !show }
            SRow("Olvidé mi clave") { scope.launch { note = CloudShare.resetPassword(mail) ?: "Si el correo tiene cuenta, le llegará un mensaje para cambiar la clave." } }
        }
    }
}

/** Este equipo ya compartía con código y la cuenta tiene otros perfiles */
@Composable
private fun MoveQuestion(onNo: () -> Unit, onYes: () -> Unit) {
    SNote("Este equipo pasará a los perfiles de esa cuenta y lo que tiene se suma allá. Los equipos que entraron con código tendrán que conectarse de nuevo.")
    FirstRow("Cancelar", onNo)
    SRow("Sí, pasar a esa cuenta", onClick = onYes)
}

/** Primera pantalla de un equipo sin listas: se entra a la cuenta y aparece todo */
@Composable
fun WelcomeScreen(onAddList: () -> Unit) {
    val st by CloudShare.status.collectAsState()
    var step by remember { mutableStateOf<ShareStep?>(null) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    val waiting = st.busy && step == null
    LaunchedEffect(waiting) { if (!waiting) { delay(120); runCatching { first.requestFocus() } } }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        com.danilo.fluxiptv.ui.BrandLogo(34)
        Spacer(Modifier.height(16.dp))
        Text("Entra y sigue donde quedaste", color = androidx.compose.ui.graphics.Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 26.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text("Tus listas, perfiles, favoritos y lo que estabas viendo", color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 15.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 22.dp))
        Column(Modifier.widthIn(max = 520.dp)) {
            if (st.on && st.error != null) SGroup {      // entró, pero se cortó antes de traer las cosas
                SNote(st.error!!)
                SRow("Probar de nuevo", modifier = Modifier.focusRequester(first)) { if (!st.busy) scope.launch { CloudShare.syncNow() } }
                if (FAMILY) SRow("Salir de la cuenta") { scope.launch { CloudShare.leave() } }
                else SRow("Agregar una lista", chevron = true, onClick = onAddList)
            } else SGroup {
                if (CloudShare.hasGoogle) SRow("Entrar con Google", sub = "Lo apruebas en el celular, sin escribir en la TV", chevron = true, modifier = Modifier.focusRequester(first)) { step = ShareStep.GOOGLE }
                SRow("Entrar con correo y clave", sub = "También para crear tu cuenta", chevron = true,
                    modifier = if (CloudShare.hasGoogle) Modifier else Modifier.focusRequester(first)) { step = ShareStep.EMAIL }
                SRow("Tengo un código", sub = "Lo muestra otro equipo: Ajustes → Perfiles → Agregar otro equipo", chevron = true) { step = ShareStep.JOIN }
                if (FAMILY) SNote("Solo para personas invitadas.")
                else SRow("Usar sin cuenta", sub = "Agregar una lista solo en este equipo", chevron = true, onClick = onAddList)
            }
        }
    }
    val close = { step = null }
    when (step) {
        ShareStep.GOOGLE -> GoogleDialog(close) {}
        ShareStep.EMAIL -> EmailDialog(false, close) {}
        ShareStep.JOIN -> TextDialog("Tengo un código", "", "Código de 8 letras y números", "Al entrar se cargan tus listas y perfiles; puede tardar unos segundos.", close, "Entrar") { t -> CloudShare.join(t).also { if (it == null) close() } }
        else -> Unit
    }
}
