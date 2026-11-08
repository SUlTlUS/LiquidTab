package io.github.offlineglass.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zeaze.tianyinwallpaper.backdrop.backdrops.rememberCanvasBackdrop
import dev.liquidglass.GlassButton
import dev.liquidglass.ios27.LocalIos27PageColors

@Composable
internal fun ManagerCompactTopBar(title: String, onBack: (() -> Unit)? = null) {
    val colors = LocalIos27PageColors.current
    val backdrop = rememberCanvasBackdrop { drawRect(colors.page) }
    Row(Modifier.fillMaxWidth().statusBarsPadding()
        .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (onBack != null) GlassButton(onClick = onBack, backdrop = backdrop,
            modifier = Modifier.size(48.dp), contentPadding = PaddingValues(12.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回上一页", tint = colors.label)
        }
        Text(title, Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineLarge, color = colors.label)
    }
}
