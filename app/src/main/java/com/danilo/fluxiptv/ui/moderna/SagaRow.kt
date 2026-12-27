package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Tmdb
import com.danilo.fluxiptv.ui.Logo
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.TitleGroup
import com.danilo.fluxiptv.ui.TitlePoster

/** Una película de la saga: la que tienes se abre; la que no está en tus listas sale apagada; [here] = la de esta ficha */
@Composable
internal fun SagaPoster(vm: MainViewModel, p: Tmdb.SagaPart, g: TitleGroup?, here: Boolean, onOpen: (TitleGroup) -> Unit) {
    val year = p.title.year?.toString().orEmpty()
    Column(Modifier.width(120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (g != null && !here) TitlePoster(vm, g) { onOpen(g) }
        else Column(Modifier.width(120.dp).padding(3.dp)) {
            val shape = RoundedCornerShape(14.dp)
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).then(if (here) Modifier.border(2.dp, Neon.Cyan, shape) else Modifier)) {
                Logo(p.poster, Modifier.fillMaxSize().alpha(if (here) 1f else 0.35f), contentScale = ContentScale.Crop, fallback = p.title.names[0])
                Text(if (here) "Esta" else "No está en tus listas", color = if (here) Color(0xFF04121A) else Color.White, fontSize = 11.sp, lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                        .then(Modifier.clip(RoundedCornerShape(6.dp))).then(if (here) Modifier.background(Neon.Cyan) else Modifier.background(Color(0xB3000000)))
                        .padding(horizontal = 6.dp, vertical = 2.dp))
            }
            Spacer(Modifier.height(4.dp))
            Text(p.title.names[0], color = if (here) Color.White else ModernColors.TextDim, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(year, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 11.sp, lineHeight = 14.sp, modifier = Modifier.padding(top = 5.dp))
    }
}
