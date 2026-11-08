package io.github.offlineglass.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import dev.liquidglass.GlassPopupAnchor
import dev.liquidglass.GlassPopupValueText
import dev.liquidglass.glassPopupAnchor
import dev.liquidglass.ios27.*

/** List / Inset Pop-up: plain value + indicator, matching the library's ListDetailPage. */
@Composable
internal fun BarStylePopupRow(title: String, value: String, anchor: GlassPopupAnchor,
    focus: FocusRequester, menuMounted: Boolean, open: () -> Unit) {
    Ios27ListRow(title, disclosure = false, trailing = {
        Box(Modifier.focusRequester(focus)
            .focusProperties { canFocus = !menuMounted }
            .graphicsLayer { alpha = if (menuMounted) 0f else 1f }
            .ios27PressedClickable(shape = RoundedCornerShape(percent = 50),
                onClick = { if (!menuMounted) open() })
            .heightIn(min = 48.dp).widthIn(min = 48.dp)
            .then(if (menuMounted) Modifier.clearAndSetSemantics {} else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = "$title：$value"; role = Role.Button },
            contentAlignment = Alignment.Center) {
            // Morph to the visible foreground, not the enlarged touch target.
            BarStylePopupValue(value, Modifier.glassPopupAnchor(anchor))
        }
    })
}

/** Identical foreground for the list anchor, the moving droplet and final handoff. */
@Composable
internal fun BarStylePopupValue(value: String, modifier: Modifier = Modifier) {
    val colors = LocalIos27PageColors.current
    Row(modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassPopupValueText(value, style = Ios27Tokens.Type.Body.copy(color = colors.secondaryLabel))
        Ios27IndicatorGlyph(Ios27IndicatorVariant.PopupMenu, color = colors.secondaryLabel)
    }
}
