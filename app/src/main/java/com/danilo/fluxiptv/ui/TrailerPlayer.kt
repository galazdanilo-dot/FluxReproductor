package com.danilo.fluxiptv.ui

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Tráiler dentro de la app: el reproductor oficial de YouTube incrustado a pantalla completa.
 * Atrás lo cierra y vuelves a la ficha (antes se abría la app de YouTube y te sacaba de Flux).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TrailerDialog(youtubeKey: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val key = remember(youtubeKey) { youtubeKey.filter { it.isLetterOrDigit() || it == '-' || it == '_' } }
    val web = remember(key) {
        WebView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(android.graphics.Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false   // que parta solo, sin tocar la pantalla
            webChromeClient = WebChromeClient()
            webViewClient = WebViewClient()                    // los enlaces se quedan dentro de esta ventana
            val html = """
                <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}iframe{border:0;width:100%;height:100%}</style>
                </head><body>
                <iframe src="https://www.youtube.com/embed/$key?autoplay=1&rel=0&playsinline=1&modestbranding=1"
                  allow="autoplay; encrypted-media; picture-in-picture; fullscreen" allowfullscreen
                  referrerpolicy="strict-origin-when-cross-origin"></iframe>
                </body></html>
            """.trimIndent()
            // con una dirección base https el reproductor de YouTube acepta la reproducción incrustada
            loadDataWithBaseURL("https://com.danilo.fluxiptv", html, "text/html", "utf-8", null)
        }
    }
    DisposableEffect(web) {
        onDispose {
            // liberar el reproductor al cerrar (si no, el audio podría seguir sonando)
            web.loadUrl("about:blank")
            web.destroy()
        }
    }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
            Text(
                "Atrás para cerrar el tráiler", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)
                    .background(Color(0x99000000), androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}
