package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun ModernTab.phoneIcon(): ImageVector = when (this) {
    ModernTab.HOME -> Icons.Default.Home
    ModernTab.MOVIES -> Icons.Default.Movie
    ModernTab.SERIES -> Icons.Default.Tv
    ModernTab.SEARCH -> Icons.Default.Search
    else -> Icons.Default.MoreHoriz
}

/** Píldora flotante inferior del celular: Inicio · Películas · Serie · Buscar · Más (el activo en azul). */
@Composable
fun BottomPillBar(selected: ModernTab, onSelect: (ModernTab) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .background(Color(0xFF1C1C1E))
            .padding(6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        phoneTabs().forEach { tab ->
            val active = tab == selected
            val tint = if (active) ModernColors.Accent else ModernColors.Text
            Column(
                Modifier.weight(1f)
                    .clip(RoundedCornerShape(26.dp))
                    .background(if (active) Color.Black else Color.Transparent)
                    .clickable { onSelect(tab) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(tab.phoneIcon(), null, tint = tint, modifier = Modifier.size(26.dp))
                Text(tab.label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium, fontFamily = ModernFonts.Inter, maxLines = 1)
            }
        }
    }
}

@Preview(widthDp = 400, heightDp = 100, backgroundColor = 0xFF000000, showBackground = true)
@Composable
private fun BottomPillBarPreview() {
    ModernTheme { BottomPillBar(selected = ModernTab.MORE, onSelect = {}) }
}
