package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stadium
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun ModernTab.moreIcon(): ImageVector = when (this) {
    ModernTab.LIVE -> Icons.Default.Sensors
    ModernTab.SPORTS -> Icons.Default.Stadium
    else -> Icons.Default.Settings
}

/** "Más" del celular: lista simple con TV en directo, Deportes y Ajustes. */
@Composable
fun MoreScreen(onOpen: (ModernTab) -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text(
            "Más", color = ModernColors.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = ModernFonts.Inter,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 18.dp),
        )
        Divider(start = 72.dp)
        moreItems().forEach { tab ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(tab) }.padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(tab.moreIcon(), null, tint = ModernColors.Accent, modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(22.dp))
                Text(tab.label, color = ModernColors.Text, fontSize = 22.sp, fontFamily = ModernFonts.Inter, modifier = Modifier.weight(1f))
                Icon(Icons.Default.ChevronRight, null, tint = Color(0x66FFFFFF))
            }
            Divider(start = 72.dp)
        }
    }
}

@Composable
private fun Divider(start: androidx.compose.ui.unit.Dp) {
    Box(Modifier.padding(start = start).fillMaxWidth().height(0.5.dp).background(Color(0x33FFFFFF)))
}

@Preview(widthDp = 400, heightDp = 500, backgroundColor = 0xFF000000, showBackground = true)
@Composable
private fun MoreScreenPreview() {
    ModernTheme { MoreScreen(onOpen = {}) }
}
