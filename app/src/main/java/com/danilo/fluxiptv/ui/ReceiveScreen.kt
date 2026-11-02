package com.danilo.fluxiptv.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.FluxApp
import com.danilo.fluxiptv.data.TransferServer
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** Muestra un QR: el celular lo escanea y agrega la lista desde su navegador */
@Composable
fun ReceiveScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as FluxApp
    val scope = rememberCoroutineScope()
    val url = remember { mutableStateOf<String?>(null) }
    val started = remember { mutableStateOf(false) }
    val events = remember { mutableStateListOf<String>() }

    DisposableEffect(Unit) {
        val server = TransferServer(app) { msg -> events.add(0, msg) }
        url.value = server.start(scope)
        started.value = true
        onDispose { server.stop() }
    }

    val qr = remember(url.value) { url.value?.let { qrBitmap(it, 600) } }

    Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BrandLogo(28)
            Spacer(Modifier.height(6.dp))
            Text("Agregar desde el celular", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            when {
                qr != null -> {
                    Box(Modifier.background(Color.White, RoundedCornerShape(18.dp)).padding(14.dp)) {
                        Image(qr.asImageBitmap(), "Código QR", Modifier.size(230.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("1. Conecta el celular a la misma red Wi-Fi", color = FluxColors.Text, fontSize = 15.sp)
                    Text("2. Escanea el código con la cámara del celular", color = FluxColors.Text, fontSize = 15.sp)
                    Text("3. En la página que se abre puedes agregar listas, la clave de TMDB, la de OpenSubtitles o pegar tu configuración",
                        color = FluxColors.Text, fontSize = 15.sp)
                    Spacer(Modifier.height(10.dp))
                    Text("O entra desde el navegador a:", color = FluxColors.TextDim, fontSize = 13.sp)
                    Text(url.value ?: "", color = FluxColors.Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                started.value -> Text(
                    "Este equipo no está conectado a una red Wi-Fi o cable. Conéctalo e intenta de nuevo.",
                    color = FluxColors.Live, fontSize = 15.sp,
                )
            }
            Spacer(Modifier.height(18.dp))
            events.forEach { e -> Text("✅ $e", color = FluxColors.Good, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip(if (events.isEmpty()) "Cancelar" else "Listo", events.isNotEmpty(), onClose)
            }
            Spacer(Modifier.width(1.dp))
        }
    }
}

internal fun qrBitmap(text: String, size: Int): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
    for (x in 0 until size) for (y in 0 until size) bmp.setPixel(x, y, if (m[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
    return bmp
}
