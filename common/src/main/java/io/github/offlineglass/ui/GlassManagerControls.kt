package io.github.offlineglass.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.zeaze.tianyinwallpaper.backdrop.backdrops.rememberCanvasBackdrop
import dev.liquidglass.GlassBackdropProvider
import dev.liquidglass.GlassSwitch
import dev.liquidglass.ios27.*

@Composable
internal fun ManagerGlassSection(
    title: String? = null, footer: String? = null, modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalIos27PageColors.current
    val backdrop = rememberCanvasBackdrop { drawRect(colors.group) }
    Ios27ListSection(modifier, title = title, footer = footer) {
        CompositionLocalProvider(LocalContentColor provides colors.label) {
            GlassBackdropProvider(backdrop) { content() }
        }
    }
}

@Composable
internal fun ManagerGlassList(
    padding: PaddingValues, state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(state = state, modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 12.dp,
                bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

/** Expanded touch target and disabled input handling around the library's draggable switch. */
@Composable
internal fun ManagerGlassToggle(label: String, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Box(Modifier.size(72.dp, 48.dp)
        .graphicsLayer { alpha = if (enabled) 1f else .45f }
        .pointerInput(enabled) {
            if (!enabled) awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
        .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        GlassSwitch(checked, { if (enabled) change(it) }, Modifier.clearAndSetSemantics { })
    }
}
