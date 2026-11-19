package io.github.offlineglass.hook.adapters.mxplayer

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeaze.tianyinwallpaper.backdrop.Backdrop
import dev.liquidglass.GlassEffects
import dev.liquidglass.GlassPane
import dev.liquidglass.GlassStyle
import dev.liquidglass.GlassTheme
import io.github.offlineglass.config.BottomBarStyle
import io.github.offlineglass.rendering.bottomBarGlassStandard
import java.util.WeakHashMap

/** Relocates MX Player's bottom folder-path strip into a top clearance window without breaking host visibility signals. */
internal class MxPlayerFolderPathController(
    activity: Activity,
    private val scene: ViewGroup,
) {
    data class Snapshot(
        val path: String,
        val topInContentPx: Int,
        val layoutChanged: Boolean,
    )

    private data class SavedListPadding(val top: Int, val clipToPadding: Boolean, var appliedExtra: Int)
    private data class SavedStatusState(
        val alpha: Float,
        val accessibility: Int,
        val layoutHeight: Int,
    )

    private val rlStatusId = activity.resources.getIdentifier("rl_status", "id", activity.packageName)
    private val tvStatusId = activity.resources.getIdentifier("tv_status", "id", activity.packageName)
    private val listId = activity.resources.getIdentifier("list", "id", activity.packageName)
    private val tempOrigin = IntArray(2)
    private val contentOrigin = IntArray(2)

    private var savedStatus: SavedStatusState? = null
    private var collapsedStatusView: View? = null
    private var activeListView: ViewGroup? = null
    private val savedListPadding = WeakHashMap<ViewGroup, SavedListPadding>()

    fun update(active: Boolean, content: FrameLayout, clearancePx: Int): Snapshot {
        if (!active) {
            val changed = restore()
            return Snapshot("", 0, changed)
        }
        val rlStatus = if (rlStatusId != 0) scene.findViewById<View>(rlStatusId) else null
        val tvStatus = if (rlStatus != null && tvStatusId != 0) rlStatus.findViewById<TextView>(tvStatusId) else null
        val listHost = if (listId != 0) scene.findViewById<ViewGroup>(listId) else null

        val pathVisible = rlStatus != null && rlStatus.visibility == View.VISIBLE && listHost != null
        val pathText = if (pathVisible) tvStatus?.text?.toString()?.trim().orEmpty() else ""

        if (!pathVisible || pathText.isEmpty()) {
            val changed = restore()
            return Snapshot("", 0, changed)
        }

        var layoutChanged = suppressBottomStatus(rlStatus)

        listHost.getLocationInWindow(tempOrigin)
        content.getLocationInWindow(contentOrigin)
        val topPx = (tempOrigin[1] - contentOrigin[1]).coerceAtLeast(0)

        val scrollable = findScrollableChild(listHost)
        if (scrollable !== activeListView) {
            layoutChanged = restoreActiveList() || layoutChanged
            activeListView = scrollable
        }
        if (scrollable != null) {
            layoutChanged = applyListClearance(scrollable, clearancePx) || layoutChanged
        }

        return Snapshot(pathText, topPx, layoutChanged)
    }

    private fun suppressBottomStatus(rlStatus: View): Boolean {
        if (collapsedStatusView !== rlStatus) {
            restoreStatusOnly()
            collapsedStatusView = rlStatus
            savedStatus = SavedStatusState(
                alpha = rlStatus.alpha,
                accessibility = rlStatus.importantForAccessibility,
                layoutHeight = rlStatus.layoutParams?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        rlStatus.alpha = 0f
        rlStatus.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        rlStatus.isClickable = false
        val lp = rlStatus.layoutParams ?: return false
        if (lp.height != 0) {
            lp.height = 0
            rlStatus.layoutParams = lp
            return true
        }
        return false
    }

    private fun applyListClearance(list: ViewGroup, clearancePx: Int): Boolean {
        val state = savedListPadding[list] ?: SavedListPadding(
            top = list.paddingTop,
            clipToPadding = list.clipToPadding,
            appliedExtra = 0,
        ).also { savedListPadding[list] = it }

        var changed = false
        if (clearancePx > 0 && list.clipToPadding) {
            list.clipToPadding = false
            changed = true
        } else if (clearancePx == 0 && list.clipToPadding != state.clipToPadding) {
            list.clipToPadding = state.clipToPadding
            changed = true
        }
        val targetTop = state.top + clearancePx
        if (list.paddingTop != targetTop) {
            list.setPadding(list.paddingLeft, targetTop, list.paddingRight, list.paddingBottom)
            state.appliedExtra = clearancePx
            changed = true
        }
        return changed
    }

    private fun restoreStatusOnly(): Boolean {
        val view = collapsedStatusView ?: return false
        val saved = savedStatus
        collapsedStatusView = null
        savedStatus = null
        if (saved == null) return false
        view.alpha = saved.alpha
        view.importantForAccessibility = saved.accessibility
        val lp = view.layoutParams ?: return false
        if (lp.height != saved.layoutHeight) {
            lp.height = saved.layoutHeight
            view.layoutParams = lp
            return true
        }
        return false
    }

    private fun restoreActiveList(): Boolean {
        val view = activeListView ?: return false
        activeListView = null
        val saved = savedListPadding.remove(view) ?: return false
        var changed = false
        if (view.clipToPadding != saved.clipToPadding) {
            view.clipToPadding = saved.clipToPadding
            changed = true
        }
        if (view.paddingTop != saved.top) {
            view.setPadding(view.paddingLeft, saved.top, view.paddingRight, view.paddingBottom)
            changed = true
        }
        return changed
    }

    fun restore(): Boolean {
        val statusChanged = restoreStatusOnly()
        val listChanged = restoreActiveList()
        return statusChanged || listChanged
    }

    private fun findScrollableChild(root: ViewGroup): ViewGroup? {
        val queue = ArrayDeque<Pair<View, Int>>()
        queue += root to 0
        var visited = 0
        while (queue.isNotEmpty() && visited++ < 120) {
            val (node, depth) = queue.removeFirst()
            if (node is ViewGroup && node.isShown && isScrollContainer(node)) {
                return node
            }
            if (node is ViewGroup && depth < 5) {
                for (i in 0 until node.childCount) {
                    queue += node.getChildAt(i) to (depth + 1)
                }
            }
        }
        return null
    }

    private fun isScrollContainer(view: ViewGroup): Boolean {
        if (view is AbsListView) return true
        var cls: Class<*>? = view.javaClass
        while (cls != null && cls != ViewGroup::class.java) {
            val name = cls.name
            if (name.endsWith("RecyclerView") || name.endsWith("ListView")) return true
            cls = cls.superclass
        }
        return false
    }
}

@Composable
internal fun MxPlayerFolderPathCapsule(
    path: String,
    topOffsetPx: Int,
    backdrop: Backdrop,
    dark: Boolean,
    barStyle: BottomBarStyle,
    accentColor: Color,
    onMeasuredHeight: (Int) -> Unit,
) {
    if (path.isBlank()) return
    val topDp = with(LocalDensity.current) { topOffsetPx.toDp() }
    val textColor = if (dark) Color.White.copy(alpha = 0.92f) else Color(0xFF1C1C1E).copy(alpha = 0.90f)
    GlassTheme(
        standard = bottomBarGlassStandard(barStyle),
        effects = GlassEffects(),
        darkTheme = dark,
        accentColor = accentColor,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = topDp + 8.dp, start = 16.dp, end = 16.dp, bottom = 12.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .onGloballyPositioned { onMeasuredHeight(it.size.height) },
            ) {
                GlassPane(
                    modifier = Modifier.matchParentSize(),
                    style = GlassStyle.regular(dark),
                    sketchBackdropOverride = backdrop,
                )
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FolderGlyph(color = textColor, modifier = Modifier.size(14.dp))
                    Text(
                        text = path,
                        color = textColor,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val strokeWidth = (w * 0.105f).coerceAtLeast(1.2f)
        val folderPath = Path().apply {
            val r = w * 0.14f
            moveTo(w * 0.08f + r, h * 0.18f)
            lineTo(w * 0.38f, h * 0.18f)
            lineTo(w * 0.48f, h * 0.30f)
            lineTo(w * 0.92f - r, h * 0.30f)
            quadraticTo(w * 0.92f, h * 0.30f, w * 0.92f, h * 0.30f + r)
            lineTo(w * 0.92f, h * 0.84f - r)
            quadraticTo(w * 0.92f, h * 0.84f, w * 0.92f - r, h * 0.84f)
            lineTo(w * 0.08f + r, h * 0.84f)
            quadraticTo(w * 0.08f, h * 0.84f, w * 0.08f, h * 0.84f - r)
            lineTo(w * 0.08f, h * 0.18f + r)
            quadraticTo(w * 0.08f, h * 0.18f, w * 0.08f + r, h * 0.18f)
            close()
        }
        drawPath(
            path = folderPath,
            color = color,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
