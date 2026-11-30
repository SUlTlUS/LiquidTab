package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.os.Build
import android.widget.ImageView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zeaze.tianyinwallpaper.backdrop.backdrops.LayerBackdrop
import com.zeaze.tianyinwallpaper.backdrop.backdrops.layerBackdrop
import com.zeaze.tianyinwallpaper.backdrop.backdrops.rememberLayerBackdrop
import com.zeaze.tianyinwallpaper.backdrop.backdrops.rememberCanvasBackdrop
import dev.liquidglass.GlassBackdropProvider
import dev.liquidglass.GlassButton
import dev.liquidglass.GlassButtonGroup
import dev.liquidglass.GlassEffects
import dev.liquidglass.GlassStandard
import dev.liquidglass.GlassTab
import dev.liquidglass.GlassTabBar
import dev.liquidglass.GlassTabBarDefaults
import dev.liquidglass.GlassTheme
import com.zeaze.tianyinwallpaper.catalog.components.LiquidSlider
import dev.liquidglass.ios27.Ios27PageTheme
import dev.liquidglass.ios27.LocalIos27PageColors
import io.github.offlineglass.config.BottomBarStyle
import io.github.offlineglass.rendering.bottomBarGlassStandard
import java.nio.ByteBuffer
import kotlinx.coroutines.delay

/** The Sketch sample uses a recorded page and separate liquid-glass chrome. */
internal data class BilibiliThemeSketchState(
    val rows: List<BilibiliThemeSketchRow> = emptyList(),
    val downloaded: Boolean = false,
    val downloadCount: Int = 0,
    val status: String = "",
    val busy: Boolean = false,
    val hasMore: Boolean = false,
    val currentAvailable: Boolean = false,
)
internal data class BilibiliThemeSketchRow(
    val name: String, val subtitle: String, val coverKey: String, val isCurrent: Boolean,
)
internal data class BilibiliThemeSketchMaterial(
    val key: String,
    val title: String,
    val description: String,
    val image: ImageBitmap?,
    val category: String = "其他素材",
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val animatedBytes: ByteArray? = null,
    val videoPath: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BilibiliThemeSketchMaterial) return false
        return key == other.key &&
            title == other.title &&
            description == other.description &&
            image == other.image &&
            category == other.category &&
            widthPx == other.widthPx &&
            heightPx == other.heightPx &&
            (animatedBytes contentEquals other.animatedBytes) &&
            videoPath == other.videoPath
    }

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + description.hashCode()
        result = 31 * result + (image?.hashCode() ?: 0)
        result = 31 * result + category.hashCode()
        result = 31 * result + widthPx
        result = 31 * result + heightPx
        result = 31 * result + (animatedBytes?.contentHashCode() ?: 0)
        result = 31 * result + (videoPath?.hashCode() ?: 0)
        return result
    }
}

private sealed interface BilibiliDetailZoomTarget {
    data class Poster(val title: String, val subtitle: String, val image: ImageBitmap) : BilibiliDetailZoomTarget
    data class Material(val material: BilibiliThemeSketchMaterial) : BilibiliDetailZoomTarget
}

internal val DEFAULT_EXPANDED_MATERIAL_CATEGORIES = setOf("加载动画", "个人主页背景")

internal fun isMaterialCategoryExpandedByDefault(category: String): Boolean =
    category in DEFAULT_EXPANDED_MATERIAL_CATEGORIES

internal data class BilibiliThemeSketchNavigationSlot(
    val label: String,
    val normalIcon: ImageBitmap?,
    val selectedIcon: ImageBitmap?,
    val isAction: Boolean = false,
)

internal data class BilibiliThemeSketchNavigationPreview(
    val headerBackground: ImageBitmap? = null,
    val background: ImageBitmap?,
    val slots: List<BilibiliThemeSketchNavigationSlot>,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BilibiliThemeSketchScreen(
    dark: Boolean,
    state: BilibiliThemeSketchState,
    images: Map<String, ImageBitmap>,
    keyword: String,
    onClose: () -> Unit,
    onSearchTab: () -> Unit,
    onDownloadedTab: () -> Unit,
    onKeyword: (String) -> Unit,
    onSearch: () -> Unit,
    onOpenRow: (Int) -> Unit,
    onDeleteRow: (Int) -> Unit,
    onLoadCover: (Int) -> Unit,
    onMore: () -> Unit,
    onParts: () -> Unit,
    onClear: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
) {
    BilibiliSketchTheme(dark) {
        val colors = LocalIos27PageColors.current
        val page = colors.page
        val backdrop = rememberLayerBackdrop { drawRect(page); drawContent() }
        val keyboard = LocalSoftwareKeyboardController.current
        GlassBackdropProvider(backdrop) {
            Box(Modifier.fillMaxSize().background(page)
                .windowInsetsPadding(WindowInsets.statusBars)) {
                Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize().imePadding(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 82.dp, bottom = 88.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column {
                                Text("主题皮肤", color = colors.label, fontSize = 34.sp,
                                    fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp)
                                Spacer(Modifier.height(4.dp))
                                Text(state.status.ifBlank { "探索与管理你的皮肤收藏" },
                                    color = colors.secondaryLabel, fontSize = 13.sp, lineHeight = 19.sp)
                            }
                        }
                        if (!state.downloaded) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                                    .background(if (dark) Color(0xFF1C1C1E) else Color.White)
                                    .height(52.dp).padding(horizontal = 15.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(Icons.Default.Search, null, tint = colors.secondaryLabel,
                                        modifier = Modifier.size(21.dp))
                                    BasicTextField(
                                        value = keyword,
                                        onValueChange = onKeyword,
                                        textStyle = androidx.compose.ui.text.TextStyle(color = colors.label, fontSize = 16.sp),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); onSearch() }),
                                        decorationBox = { inner ->
                                            Box {
                                                if (keyword.isBlank()) Text("搜索主题名称",
                                                    color = colors.secondaryLabel, fontSize = 16.sp)
                                                inner()
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text("搜索", color = colors.accent,
                                        fontWeight = FontWeight.SemiBold, modifier = Modifier
                                            .combinedClickable(onClick = { keyboard?.hide(); onSearch() },
                                                onLongClick = null).padding(4.dp))
                                }
                            }
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Row(Modifier.fillMaxWidth().padding(top = 9.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(if (state.downloaded) "已下载皮肤" else "在线主题",
                                    color = colors.label, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f))
                                Text("${state.rows.size} 项", color = colors.secondaryLabel, fontSize = 13.sp)
                            }
                        }
                        if (state.rows.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.fillMaxWidth().height(178.dp)
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(if (dark) Color(0xFF1C1C1E) else Color.White),
                                    contentAlignment = Alignment.Center) {
                                    Text(if (state.busy) "正在载入…" else if (state.downloaded)
                                        "还没有下载过皮肤" else "搜索喜欢的主题试试",
                                        color = colors.secondaryLabel, fontSize = 15.sp)
                                }
                            }
                        }
                        gridItemsIndexed(state.rows, key = { index, row -> "${row.coverKey}:$index" }) { index, row ->
                            LaunchedEffect(row.coverKey) {
                                if (images[row.coverKey] == null) onLoadCover(index)
                            }
                            BilibiliSketchGridSkinCard(
                                row = row, cover = images[row.coverKey], dark = dark,
                                enabled = !state.busy,
                                onClick = { onOpenRow(index) },
                                onLongClick = if (state.downloaded) ({ onDeleteRow(index) }) else null)
                        }
                        if (!state.downloaded && state.hasMore) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text("加载更多主题", modifier = Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(if (dark) Color(0xFF1C1C1E) else Color.White)
                                    .combinedClickable(enabled = !state.busy,
                                        onClick = onMore, onLongClick = null)
                                    .padding(18.dp), color = colors.accent)
                            }
                        }
                    }
                }

                // Sketch's page recording remains below these floating controls.
                // The top now contains only the back action and icon tools.
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(onClick = onClose, backdrop = backdrop,
                        modifier = Modifier.size(44.dp), height = 44.dp,
                        contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = colors.label)
                    }
                    Spacer(Modifier.weight(1f))
                    GlassButtonGroup {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GlassButton(onClick = onImport, backdrop = backdrop,
                                enabled = !state.busy, modifier = Modifier.size(44.dp),
                                height = 44.dp, contentPadding = PaddingValues(0.dp)) {
                                Icon(Icons.Default.FileUpload, "导入皮肤", tint = colors.label)
                            }
                            GlassButton(onClick = onExport, backdrop = backdrop,
                                enabled = !state.busy && state.currentAvailable,
                                modifier = Modifier.size(44.dp), height = 44.dp,
                                contentPadding = PaddingValues(0.dp)) {
                                Icon(Icons.Default.FileDownload, "导出当前皮肤", tint = colors.label)
                            }
                            GlassButton(onClick = { keyboard?.hide(); onParts() }, backdrop = backdrop,
                                enabled = !state.busy, modifier = Modifier.size(44.dp),
                                height = 44.dp, contentPadding = PaddingValues(0.dp)) {
                                Icon(Icons.Default.Tune, "皮肤部位设置", tint = colors.label)
                            }
                            GlassButton(onClick = onClear, backdrop = backdrop,
                                enabled = !state.busy && state.currentAvailable,
                                modifier = Modifier.size(44.dp), height = 44.dp,
                                contentPadding = PaddingValues(0.dp)) {
                                Icon(Icons.Default.RestartAlt, "恢复默认皮肤", tint = colors.label)
                            }
                        }
                    }
                }
                // The library now refracts the fused Goo silhouette itself.
                GlassButtonGroup(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(onClick = onSearchTab, backdrop = backdrop,
                            modifier = Modifier.weight(1f), height = 52.dp, enabled = !state.busy,
                            contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("在线搜索",
                                color = if (!state.downloaded) colors.accent else colors.label,
                                maxLines = 1, fontSize = 14.sp)
                        }
                        GlassButton(onClick = onDownloadedTab, backdrop = backdrop,
                            modifier = Modifier.weight(1f), height = 52.dp, enabled = !state.busy,
                            contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("已下载 (${state.downloadCount})",
                                color = if (state.downloaded) colors.accent else colors.label,
                                maxLines = 1, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BilibiliSketchGridSkinCard(
    row: BilibiliThemeSketchRow,
    cover: ImageBitmap?,
    dark: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val colors = LocalIos27PageColors.current
    val cardShape = RoundedCornerShape(16.dp)
    val imageShape = RoundedCornerShape(12.dp)
    val posterRatio = cover?.let {
        it.width.toFloat() / it.height.coerceAtLeast(1).toFloat()
    } ?: (3f / 4f)
    Column(
        Modifier.fillMaxWidth()
            .clip(cardShape)
            .then(if (row.isCurrent) Modifier.border(1.5.dp, colors.accent, cardShape) else Modifier)
            .combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick)
            .padding(if (row.isCurrent) 2.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(posterRatio)
                .clip(imageShape)
                .background(if (dark) Color(0xFF29292D) else Color(0xFFE8E8ED)),
            contentAlignment = Alignment.Center,
        ) {
            if (cover != null) {
                Image(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (row.isCurrent) {
                Icon(Icons.Default.CheckCircle, "正在使用",
                    tint = colors.accent, modifier = Modifier.size(22.dp))
            }
            Text(
                row.name,
                color = colors.label,
                fontSize = 15.sp,
                fontWeight = if (row.isCurrent) FontWeight.Medium else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 19.sp,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BilibiliSketchSkinCard(
    row: BilibiliThemeSketchRow,
    cover: ImageBitmap?,
    dark: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val colors = LocalIos27PageColors.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(if (dark) Color(0xFF1C1C1E) else Color.White)
        .combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick)
        .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        val size = cover?.let { BilibiliPosterGeometry.fit(it.width, it.height, 96, 156) } ?: (96 to 134)
        Box(Modifier.width(96.dp).height(156.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(size.first.dp, size.second.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (dark) Color(0xFF34343A) else Color(0xFFE8E8ED))) {
                if (cover != null) Image(cover, null, Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(row.name, color = colors.label, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (row.subtitle.isNotBlank()) Text(row.subtitle,
                color = if (row.isCurrent) colors.accent else colors.secondaryLabel,
                fontSize = 12.sp, lineHeight = 17.sp, maxLines = 3)
            Text("查看皮肤详情", color = colors.accent, fontSize = 12.sp)
        }
        Icon(Icons.Default.ChevronRight, null,
            tint = colors.secondaryLabel, modifier = Modifier.size(18.dp))
    }
}

@Composable
internal fun BilibiliThemeSketchDetailScreen(
    dark: Boolean,
    name: String,
    group: String,
    detail: List<String>,
    poster: ImageBitmap?,
    materials: List<BilibiliThemeSketchMaterial>,
    previewLoading: Boolean,
    navigationPreview: BilibiliThemeSketchNavigationPreview?,
    hostClassLoader: ClassLoader,
    hostStatusTopPx: Int,
    barStyle: BottomBarStyle,
    frosted: Boolean,
    accentColor: Color,
    iconScale: Float,
    actionText: String,
    onClose: () -> Unit,
    onApply: () -> Unit,
    onExport: (() -> Unit)?,
    onRemove: (() -> Unit)?,
) {
    BilibiliSketchTheme(dark) {
        val colors = LocalIos27PageColors.current
        val page = colors.page
        val backdrop = rememberLayerBackdrop { drawRect(page); drawContent() }
        val density = LocalDensity.current
        val fallbackStatusTop = with(density) { hostStatusTopPx.toDp() }
        val statusTop = maxOf(
            WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
            fallbackStatusTop,
        )
        val listState = rememberLazyListState()
        val scrolledDown by remember {
            derivedStateOf {
                listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
            }
        }
        val headerSkinAlpha by animateFloatAsState(
            targetValue = if (scrolledDown) 96f / 255f else 1f,
            animationSpec = tween(durationMillis = 220),
            label = "headerSkinAlpha",
        )
        var zoomTarget by remember { mutableStateOf<BilibiliDetailZoomTarget?>(null) }
        var expandedCategories by remember { mutableStateOf(DEFAULT_EXPANDED_MATERIAL_CATEGORIES) }
        val sections = remember(materials) {
            materials.groupBy { it.category }.entries.toList()
        }
        GlassBackdropProvider(backdrop) {
            Box(Modifier.fillMaxSize().background(page)) {
                Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = listState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp,
                            top = statusTop + 88.dp, bottom = 128.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        item {
                            Text(name, modifier = Modifier.fillMaxWidth(),
                                color = colors.label, fontSize = 28.sp,
                                fontWeight = FontWeight.Bold)
                            Text(group, modifier = Modifier.fillMaxWidth(),
                                color = colors.secondaryLabel, fontSize = 14.sp)
                        }
                        item {
                            Text("封面", modifier = Modifier.fillMaxWidth(),
                                color = colors.label, fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(10.dp))
                            if (poster != null) {
                                // Show natural pixel size (capped to container width) so small
                                // thumbnails never upscale blurry and full posters stay crisp.
                                val posterRatio = (poster.width.toFloat() /
                                    poster.height.coerceAtLeast(1)).coerceAtLeast(0.1f)
                                val maxActualWidthDp = with(density) { poster.width.toDp() }
                                Box(
                                    Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        Modifier.widthIn(max = maxActualWidthDp)
                                            .fillMaxWidth()
                                            .aspectRatio(posterRatio)
                                            .clip(RoundedCornerShape(24.dp))
                                            .background(if (dark) Color(0xFF2C2C32) else Color(0xFFE5E5EA))
                                            .clickable {
                                                zoomTarget = BilibiliDetailZoomTarget.Poster(
                                                    title = "封面",
                                                    subtitle = "${poster.width}×${poster.height}",
                                                    image = poster,
                                                )
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Image(
                                            bitmap = poster,
                                            contentDescription = null,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Fit,
                                            filterQuality = FilterQuality.High,
                                        )
                                    }
                                }
                            } else {
                                Box(Modifier.fillMaxWidth().height(180.dp)
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(if (dark) Color(0xFF1C1C1E) else Color.White),
                                    contentAlignment = Alignment.Center) {
                                    Text(if (previewLoading) "正在加载封面…"
                                        else "暂无封面",
                                        color = colors.secondaryLabel, fontSize = 14.sp)
                                }
                            }
                        }
                        item {
                            Row(Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text("全部素材", color = colors.label, fontSize = 20.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f))
                                Text("${materials.size} 项", color = colors.secondaryLabel, fontSize = 13.sp)
                            }
                        }
                        if (sections.isNotEmpty()) {
                            sections.forEach { (categoryTitle, groupItems) ->
                                val expanded = categoryTitle in expandedCategories
                                item(key = "cat:$categoryTitle") {
                                    val chevronRotation by animateFloatAsState(
                                        targetValue = if (expanded) 90f else 0f,
                                        animationSpec = tween(durationMillis = 180),
                                        label = "catChevron:$categoryTitle",
                                    )
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(if (dark) Color(0xFF1C1C1E) else Color.White)
                                            .clickable {
                                                expandedCategories = if (expanded) {
                                                    expandedCategories - categoryTitle
                                                } else {
                                                    expandedCategories + categoryTitle
                                                }
                                            }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            categoryTitle,
                                            color = colors.label,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            "${groupItems.size} 项",
                                            color = colors.secondaryLabel,
                                            fontSize = 12.sp,
                                        )
                                        Icon(
                                            Icons.Default.ChevronRight,
                                            contentDescription = if (expanded) "收起" else "展开",
                                            tint = colors.secondaryLabel,
                                            modifier = Modifier.size(18.dp)
                                                .graphicsLayer { rotationZ = chevronRotation },
                                        )
                                    }
                                }
                                if (expanded) {
                                    val rows = partitionMaterialRows(groupItems)
                                    itemsIndexed(
                                        rows,
                                        key = { _, rowItems -> "row:${rowItems.joinToString(",") { it.key }}" },
                                    ) { _, rowItems ->
                                        if (rowItems.size == 1 && rowItems.first().prefersFullWidth()) {
                                            BilibiliDetailMaterialCard(
                                                material = rowItems.first(),
                                                dark = dark,
                                                labelColor = colors.label,
                                                secondaryLabel = colors.secondaryLabel,
                                                hostClassLoader = hostClassLoader,
                                                pauseVideo = zoomTarget != null,
                                                scrollInProgress = listState.isScrollInProgress,
                                                onClick = { zoomTarget = BilibiliDetailZoomTarget.Material(rowItems.first()) },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        } else {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                verticalAlignment = Alignment.Top,
                                            ) {
                                                rowItems.forEach { material ->
                                                    BilibiliDetailMaterialCard(
                                                        material = material,
                                                        dark = dark,
                                                        labelColor = colors.label,
                                                        secondaryLabel = colors.secondaryLabel,
                                                        hostClassLoader = hostClassLoader,
                                                        pauseVideo = zoomTarget != null,
                                                        scrollInProgress = listState.isScrollInProgress,
                                                        onClick = { zoomTarget = BilibiliDetailZoomTarget.Material(material) },
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                }
                                                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (previewLoading) {
                            item {
                                Box(Modifier.fillMaxWidth().height(112.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(if (dark) Color(0xFF1C1C1E) else Color.White),
                                    contentAlignment = Alignment.Center) {
                                    Text("正在读取全部皮肤素材…",
                                        color = colors.secondaryLabel, fontSize = 14.sp)
                                }
                            }
                        } else {
                            item {
                                Box(Modifier.fillMaxWidth().height(112.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(if (dark) Color(0xFF1C1C1E) else Color.White),
                                    contentAlignment = Alignment.Center) {
                                    Text("暂无其他素材",
                                        color = colors.secondaryLabel, fontSize = 14.sp)
                                }
                            }
                        }
                        item {
                            Column(Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(24.dp))
                                .background(if (dark) Color(0xFF1C1C1E) else Color.White)
                                .padding(horizontal = 18.dp, vertical = 10.dp)) {
                                detail.forEachIndexed { index, line ->
                                    if (index != 0) Spacer(Modifier.height(4.dp))
                                    Text(line, Modifier.fillMaxWidth().padding(vertical = 7.dp),
                                        color = colors.label, fontSize = 14.sp, lineHeight = 20.sp)
                                }
                            }
                        }
                    }
                    navigationPreview?.headerBackground?.let { headerArtwork ->
                        BilibiliDetailHeaderSkinPreview(
                            artwork = headerArtwork,
                            bandHeight = statusTop + 120.dp,
                            alpha = headerSkinAlpha,
                            modifier = Modifier.align(Alignment.TopCenter),
                        )
                    }
                }
                // Action icons live in the top toolbar, rather than covering images
                // at the bottom. The title and descriptions stay in scroll content.
                Row(Modifier.fillMaxWidth().align(Alignment.TopCenter)
                    .padding(start = 16.dp, end = 16.dp, top = statusTop + 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(onClick = onClose, backdrop = backdrop,
                        modifier = Modifier.size(44.dp), height = 44.dp,
                        contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = colors.label)
                    }
                    Spacer(Modifier.weight(1f))
                    GlassButtonGroup {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassButton(onClick = onApply, backdrop = backdrop,
                                modifier = Modifier.size(48.dp), height = 48.dp,
                                contentPadding = PaddingValues(0.dp)) {
                                Icon(Icons.Default.CheckCircle, actionText, tint = colors.accent)
                            }
                            if (onExport != null) GlassButton(onClick = onExport,
                                backdrop = backdrop, modifier = Modifier.size(48.dp),
                                height = 48.dp, contentPadding = PaddingValues(0.dp)) {
                                Icon(Icons.Default.FileDownload, "导出皮肤包", tint = colors.label)
                            }
                            if (onRemove != null) GlassButton(onClick = onRemove,
                                backdrop = backdrop, modifier = Modifier.size(48.dp),
                                height = 48.dp, contentPadding = PaddingValues(0.dp)) {
                                Icon(Icons.Default.DeleteOutline, "删除本地皮肤",
                                    tint = Color(0xFFE5484D))
                            }
                        }
                    }
                }
                BilibiliDetailNavigationPreviewBar(
                    preview = navigationPreview,
                    backdrop = backdrop,
                    dark = dark,
                    barStyle = barStyle,
                    frosted = frosted,
                    accentColor = accentColor,
                    iconScale = iconScale,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        zoomTarget?.let { target ->
            BilibiliDetailZoomDialog(
                target = target,
                dark = dark,
                hostClassLoader = hostClassLoader,
                statusTop = statusTop,
                onDismiss = { zoomTarget = null },
            )
        }
    }
}

private fun BilibiliThemeSketchMaterial.prefersFullWidth(): Boolean =
    key == BilibiliThemeExtras.MINE_VIDEO ||
        key == BilibiliThemeExtras.PACKAGE ||
        widthPx >= 480 ||
        (widthPx > 0 && heightPx > 0 && widthPx >= heightPx * 2.5f)

private fun partitionMaterialRows(
    items: List<BilibiliThemeSketchMaterial>,
): List<List<BilibiliThemeSketchMaterial>> = buildList {
    val compactBuffer = mutableListOf<BilibiliThemeSketchMaterial>()
    fun flushCompact() {
        if (compactBuffer.isNotEmpty()) {
            addAll(compactBuffer.chunked(2))
            compactBuffer.clear()
        }
    }
    items.forEach { item ->
        if (item.prefersFullWidth()) {
            flushCompact()
            add(listOf(item))
        } else {
            compactBuffer += item
        }
    }
    flushCompact()
}

@Composable
private fun BilibiliDetailMaterialCard(
    material: BilibiliThemeSketchMaterial,
    dark: Boolean,
    labelColor: Color,
    secondaryLabel: Color,
    hostClassLoader: ClassLoader,
    pauseVideo: Boolean,
    scrollInProgress: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (dark) Color(0xFF1C1C1E) else Color.White)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            material.title,
            color = labelColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        BilibiliDetailMaterialPreview(
            material = material,
            dark = dark,
            secondaryLabel = secondaryLabel,
            hostClassLoader = hostClassLoader,
            pauseVideo = pauseVideo,
            scrollInProgress = scrollInProgress,
        )
        Text(
            material.description,
            color = secondaryLabel,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BilibiliDetailMaterialPreview(
    material: BilibiliThemeSketchMaterial,
    dark: Boolean,
    secondaryLabel: Color,
    hostClassLoader: ClassLoader,
    enlarged: Boolean = false,
    pauseVideo: Boolean = false,
    scrollInProgress: Boolean = false,
) {
    val density = LocalDensity.current
    val previewSurface = if (dark) Color(0xFF2C2C32) else Color(0xFFE5E5EA)
    val videoPath = material.videoPath
    if (videoPath != null) {
        val ratio = if (material.widthPx > 0 && material.heightPx > 0) {
            (material.widthPx.toFloat() / material.heightPx).coerceIn(0.4f, 3f)
        } else {
            16f / 9f
        }
        val widthConstraint = if (!enlarged && material.widthPx > 0) {
            Modifier.widthIn(max = with(density) { material.widthPx.toDp() })
        } else {
            Modifier
        }
        var frameReady by remember(videoPath, enlarged) { mutableStateOf(false) }
        Box(
            Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                widthConstraint
                    .fillMaxWidth()
                    .aspectRatio(ratio)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                if (material.image != null && !frameReady) {
                    Image(
                        bitmap = material.image,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.High,
                    )
                }
                AndroidView(
                    factory = { context ->
                        BilibiliHostVideoPreviewView(context, hostClassLoader).apply {
                            setStartDelayMs(if (enlarged) 0L else 150L)
                            setOnFrameReadyListener { frameReady = true }
                            setScrolling(scrollInProgress)
                            setPaused(pauseVideo)
                            setVideoPath(videoPath)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    update = { view ->
                        view.setStartDelayMs(if (enlarged) 0L else 150L)
                        view.setOnFrameReadyListener { frameReady = true }
                        view.setScrolling(scrollInProgress)
                        view.setPaused(pauseVideo)
                        view.setVideoPath(videoPath)
                    },
                    onRelease = { view ->
                        view.setOnFrameReadyListener(null)
                        view.releasePlayer()
                    },
                )
                if (!frameReady && !enlarged) {
                    Box(
                        Modifier.size(36.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        return
    }
    if (material.key == BilibiliThemeExtras.LOADING) {
        if (BilibiliDetailAnimatedMaterial(material, dark, enlarged)) return
    }
    val image = material.image
    if (image != null) {
        val ratio = (image.width.toFloat() / image.height.coerceAtLeast(1)).coerceAtLeast(0.1f)
        val actualWidthDp = with(density) { image.width.toDp() }
        val sizeModifier = if (enlarged) {
            Modifier.fillMaxWidth().aspectRatio(ratio)
        } else {
            Modifier.widthIn(max = actualWidthDp).fillMaxWidth().aspectRatio(ratio)
        }
        Box(
            Modifier.fillMaxWidth()
                .then(if (enlarged) Modifier else Modifier.heightIn(min = 56.dp))
                .clip(RoundedCornerShape(14.dp))
                .background(if (enlarged) Color.Transparent else previewSurface.copy(alpha = 0.65f))
                .padding(if (enlarged) 0.dp else 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = sizeModifier.clip(RoundedCornerShape(10.dp)),
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High,
            )
        }
    } else {
        Box(
            Modifier.fillMaxWidth().height(92.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (dark) Color(0xFF29292D) else Color(0xFFE8E8ED)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                material.description.substringBefore(" · "),
                color = secondaryLabel,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun BilibiliDetailAnimatedMaterial(
    material: BilibiliThemeSketchMaterial,
    dark: Boolean,
    enlarged: Boolean = false,
): Boolean {
    val density = LocalDensity.current
    val bytes = material.animatedBytes
    val decodedDrawable = remember(bytes) {
        if (bytes != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
            }.getOrNull()
        } else {
            null
        }
    }
    if (decodedDrawable is Animatable) {
        val rawWidth = decodedDrawable.intrinsicWidth.takeIf { it > 0 } ?: 120
        val rawHeight = decodedDrawable.intrinsicHeight.takeIf { it > 0 } ?: 120
        val ratio = (rawWidth.toFloat() / rawHeight).coerceAtLeast(0.1f)
        val actualWidthDp = with(density) { rawWidth.toDp() }
        val boxModifier = if (enlarged) {
            val (fitW, fitH) = BilibiliPosterGeometry.fit(rawWidth, rawHeight, 320, 460)
            Modifier.size(fitW.dp, fitH.dp)
        } else {
            Modifier.widthIn(max = actualWidthDp).fillMaxWidth().aspectRatio(ratio)
        }
        Box(
            Modifier.fillMaxWidth()
                .then(if (enlarged) Modifier else Modifier.heightIn(min = 56.dp))
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (enlarged) Color.Transparent
                    else (if (dark) Color(0xFF2C2C32) else Color(0xFFE5E5EA)).copy(alpha = 0.65f),
                )
                .padding(if (enlarged) 0.dp else 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                boxModifier.clip(RoundedCornerShape(12.dp)),
            ) {
                AndroidView(
                    factory = { context ->
                        ImageView(context).apply {
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            setImageDrawable(decodedDrawable)
                            decodedDrawable.start()
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    update = { view ->
                        if (view.drawable !== decodedDrawable) {
                            view.setImageDrawable(decodedDrawable)
                        }
                        if (!decodedDrawable.isRunning) {
                            decodedDrawable.start()
                        }
                    },
                    onRelease = { view ->
                        decodedDrawable.stop()
                        view.setImageDrawable(null)
                    },
                )
            }
        }
        return true
    }
    val image = material.image ?: return false
    val strip = remember(image) {
        BilibiliThemeAnimation.detectSpriteStrip(image.width, image.height)
    } ?: return false
    val ratio = (strip.frameWidthPx.toFloat() / strip.frameHeightPx.coerceAtLeast(1)).coerceAtLeast(0.1f)
    val actualWidthDp = with(density) { strip.frameWidthPx.toDp() }
    val canvasModifier = if (enlarged) {
        val (fitW, fitH) = BilibiliPosterGeometry.fit(strip.frameWidthPx, strip.frameHeightPx, 320, 460)
        Modifier.size(fitW.dp, fitH.dp)
    } else {
        Modifier.widthIn(max = actualWidthDp).fillMaxWidth().aspectRatio(ratio)
    }
    var frameIndex by remember(strip) { mutableIntStateOf(0) }
    LaunchedEffect(strip) {
        while (true) {
            delay(85L)
            frameIndex = (frameIndex + 1) % strip.frameCount
        }
    }
    Box(
        Modifier.fillMaxWidth()
            .then(if (enlarged) Modifier else Modifier.heightIn(min = 56.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (enlarged) Color.Transparent
                else (if (dark) Color(0xFF2C2C32) else Color(0xFFE5E5EA)).copy(alpha = 0.65f),
            )
            .padding(if (enlarged) 0.dp else 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            canvasModifier.clip(RoundedCornerShape(12.dp)),
        ) {
            val srcOffset = if (strip.horizontal) {
                IntOffset(frameIndex * strip.frameWidthPx, 0)
            } else {
                IntOffset(0, frameIndex * strip.frameHeightPx)
            }
            drawImage(
                image = image,
                srcOffset = srcOffset,
                srcSize = IntSize(strip.frameWidthPx, strip.frameHeightPx),
                dstSize = IntSize(
                    size.width.toInt().coerceAtLeast(1),
                    size.height.toInt().coerceAtLeast(1),
                ),
                filterQuality = FilterQuality.High,
            )
        }
    }
    return true
}

@Composable
private fun BilibiliDetailZoomDialog(
    target: BilibiliDetailZoomTarget,
    dark: Boolean,
    hostClassLoader: ClassLoader,
    statusTop: Dp,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val (title, subtitle) = when (target) {
            is BilibiliDetailZoomTarget.Poster -> target.title to target.subtitle
            is BilibiliDetailZoomTarget.Material -> target.material.title to target.material.description
        }
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable(onClick = onDismiss),
        ) {
            Box(
                Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = statusTop + 68.dp),
                contentAlignment = Alignment.Center,
            ) {
                when (target) {
                    is BilibiliDetailZoomTarget.Poster -> {
                        BilibiliZoomableImage(target.image, onTap = onDismiss)
                    }
                    is BilibiliDetailZoomTarget.Material -> {
                        val material = target.material
                        when {
                            material.videoPath != null || material.key == BilibiliThemeExtras.LOADING -> {
                                BilibiliDetailMaterialPreview(
                                    material = material,
                                    dark = dark,
                                    secondaryLabel = Color.White.copy(alpha = 0.72f),
                                    hostClassLoader = hostClassLoader,
                                    enlarged = true,
                                )
                            }
                            material.image != null -> {
                                BilibiliZoomableImage(material.image, onTap = onDismiss)
                            }
                            else -> {
                                Text(
                                    material.description,
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 15.sp,
                                )
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(start = 16.dp, end = 16.dp, top = statusTop + 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle,
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box(
                    Modifier.size(40.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Close, "关闭放大预览", tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun BilibiliZoomableImage(
    image: ImageBitmap,
    onTap: () -> Unit,
) {
    var scale by remember(image) { mutableFloatStateOf(1f) }
    var offset by remember(image) { mutableStateOf(Offset.Zero) }
    val ratio = (image.width.toFloat() / image.height.coerceAtLeast(1)).coerceAtLeast(0.1f)
    Image(
        bitmap = image,
        contentDescription = null,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
            .pointerInput(image) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                    offset = if (nextScale > 1.01f) offset + pan else Offset.Zero
                    scale = nextScale
                }
            }
            .pointerInput(image) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                    onTap = { onTap() },
                )
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        contentScale = ContentScale.Fit,
        filterQuality = FilterQuality.High,
    )
}

@Composable
private fun BilibiliDetailHeaderSkinPreview(
    artwork: ImageBitmap,
    bandHeight: Dp,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier
            .fillMaxWidth()
            .height(bandHeight)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val artworkHeight = size.width / artwork.width.coerceAtLeast(1) * artwork.height
        val bottom = minOf(size.height, artworkHeight)
        if (bottom <= 0f) return@Canvas
        clipRect(0f, 0f, size.width, bottom) {
            drawImage(
                image = artwork,
                dstSize = IntSize(
                    size.width.toInt().coerceAtLeast(1),
                    artworkHeight.toInt().coerceAtLeast(1),
                ),
                alpha = alpha,
                filterQuality = FilterQuality.High,
            )
        }
        val fadePx = 28.dp.toPx().coerceAtMost(bottom)
        val fadeStart = ((bottom - fadePx) / size.height).coerceIn(0f, 1f)
        val fadeEnd = (bottom / size.height).coerceIn(fadeStart, 1f)
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Black,
                fadeStart to Color.Black,
                fadeEnd to Color.Transparent,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }
}

@Composable
private fun BilibiliDetailNavigationPreviewBar(
    preview: BilibiliThemeSketchNavigationPreview?,
    backdrop: LayerBackdrop,
    dark: Boolean,
    barStyle: BottomBarStyle,
    frosted: Boolean,
    accentColor: Color,
    iconScale: Float,
    modifier: Modifier = Modifier,
) {
    val slots = preview?.slots ?: remember {
        listOf(
            BilibiliThemeSketchNavigationSlot("首页", null, null),
            BilibiliThemeSketchNavigationSlot("动态", null, null),
            BilibiliThemeSketchNavigationSlot("", null, null, isAction = true),
            BilibiliThemeSketchNavigationSlot("会员购", null, null),
            BilibiliThemeSketchNavigationSlot("我的", null, null),
        )
    }
    var selectedIndex by remember { mutableIntStateOf(0) }
    val standard = bottomBarGlassStandard(barStyle)
    val effectiveScale = iconScale.coerceIn(
        BilibiliSkinPartsStore.MIN_ICON_SCALE,
        BilibiliSkinPartsStore.MAX_ICON_SCALE,
    )
    GlassTheme(
        standard = standard,
        effects = GlassEffects(),
        darkTheme = dark,
        accentColor = accentColor,
    ) {
        GlassTabBar(
            items = slots.mapIndexed { index, slot ->
                GlassTab(slot.label) { iconModifier, color, selected ->
                    val artwork = if (selected) {
                        slot.selectedIcon ?: slot.normalIcon
                    } else {
                        slot.normalIcon ?: slot.selectedIcon
                    }
                    if (artwork != null) {
                        val slotScale = if (slot.isAction) effectiveScale else effectiveScale.coerceAtMost(1.38f)
                        Image(
                            bitmap = artwork,
                            contentDescription = null,
                            modifier = iconModifier.graphicsLayer {
                                scaleX = slotScale
                                scaleY = slotScale
                            },
                            contentScale = ContentScale.Fit,
                        )
                    } else {
                        Icon(
                            imageVector = when (index) {
                                0 -> Icons.Default.Home
                                1 -> Icons.Default.Explore
                                2 -> Icons.Default.Add
                                3 -> Icons.Default.ShoppingBag
                                else -> Icons.Default.Person
                            },
                            contentDescription = null,
                            modifier = iconModifier,
                            tint = color,
                        )
                    }
                }
            },
            selectedIndex = selectedIndex,
            onSelectedIndexChange = { index ->
                if (slots.getOrNull(index)?.isAction != true) {
                    selectedIndex = index
                }
            },
            modifier = modifier.fillMaxWidth(),
            backdrop = backdrop,
            standard = standard,
            effects = GlassEffects(),
            layout = GlassTabBarDefaults.layout(showSearchButton = false, avoidNavigationBar = true),
            accentColor = accentColor,
            frosted = frosted,
            fontFamily = FontFamily.Default,
            actionIndices = slots.mapIndexedNotNull { index, slot -> index.takeIf { slot.isAction } }.toSet(),
            panelDecoration = preview?.background?.let { bg ->
                {
                    drawImage(
                        image = bg,
                        dstSize = IntSize(
                            size.width.toInt().coerceAtLeast(1),
                            size.height.toInt().coerceAtLeast(1),
                        ),
                        alpha = 96f / 255f,
                        filterQuality = FilterQuality.High,
                    )
                }
            },
        )
    }
}

@Composable
private fun BilibiliSketchPreviewImage(
    image: ImageBitmap,
    dark: Boolean,
    maxWidth: Int,
    maxHeight: Int,
) {
    val (width, height) = BilibiliPosterGeometry.fit(image.width, image.height, maxWidth, maxHeight)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(width.dp, height.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (dark) Color(0xFF2C2C32) else Color(0xFFE5E5EA))) {
            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}

@Composable
internal fun BilibiliThemeSketchChooserScreen(
    dark: Boolean,
    title: String,
    choices: List<BilibiliThemeSketchRow>,
    images: Map<String, ImageBitmap>,
    onBack: () -> Unit,
    onChoose: (Int) -> Unit,
    onLoadCover: (Int) -> Unit,
) {
    BilibiliSketchTheme(dark) {
        val colors = LocalIos27PageColors.current
        val page = colors.page
        val backdrop = rememberLayerBackdrop { drawRect(page); drawContent() }
        GlassBackdropProvider(backdrop) {
            Box(Modifier.fillMaxSize().background(page)
                .windowInsetsPadding(WindowInsets.statusBars)) {
                Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 84.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Text(title, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                                color = colors.label)
                            Spacer(Modifier.height(4.dp))
                            Text("选择皮肤版本查看详细素材，确认后再下载应用",
                                color = colors.secondaryLabel, fontSize = 13.sp)
                        }
                        itemsIndexed(choices) { index, choice ->
                            LaunchedEffect(choice.coverKey) {
                                if (images[choice.coverKey] == null) onLoadCover(index)
                            }
                            BilibiliSketchSkinCard(choice, images[choice.coverKey], dark,
                                enabled = true, onClick = { onChoose(index) }, onLongClick = null)
                        }
                    }
                }
                Row(Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 10.dp)) {
                    GlassButton(onClick = onBack, backdrop = backdrop,
                        modifier = Modifier.size(44.dp), height = 44.dp,
                        contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = colors.label)
                    }
                }
            }
        }
    }
}

@Composable
internal fun BilibiliThemeSketchPartsScreen(
    dark: Boolean,
    enabled: Map<String, Boolean>,
    iconScale: Float,
    onIconScaleChange: (Float) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onBack: () -> Unit,
    onApply: () -> Unit,
    onEnableAll: () -> Unit,
) {
    BilibiliSketchTheme(dark) {
        val colors = LocalIos27PageColors.current
        val page = colors.page
        // The parts page reuses the browser's existing Compose window; keep its
        // backdrop lightweight instead of recording another full-screen layer.
        val backdrop = rememberCanvasBackdrop { drawRect(page) }
        GlassBackdropProvider(backdrop) {
            Box(Modifier.fillMaxSize().background(page)
                .windowInsetsPadding(WindowInsets.statusBars)) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 84.dp, bottom = 116.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Text("皮肤部位", fontSize = 30.sp, fontWeight = FontWeight.Bold,
                                color = colors.label)
                            Spacer(Modifier.height(6.dp))
                            Text("选择要使用的皮肤素材；保存前不会更改当前配置",
                                color = colors.secondaryLabel, fontSize = 13.sp)
                        }
                        item {
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                                .background(if (dark) Color(0xFF1C1C1E) else Color.White)
                                .padding(horizontal = 16.dp, vertical = 14.dp)) {
                                BilibiliSkinParts.ORDER.forEachIndexed { index, key ->
                                    Row(Modifier.fillMaxWidth().height(66.dp).padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(BilibiliSkinParts.LABELS.getValue(key),
                                            color = colors.label, fontSize = 15.sp,
                                            modifier = Modifier.weight(1f), maxLines = 2)
                                        dev.liquidglass.GlassSwitch(
                                            checked = enabled[key] == true,
                                            onCheckedChange = { checked -> onToggle(key, checked) },
                                            darkTheme = dark)
                                    }
                                    if (index < BilibiliSkinParts.ORDER.lastIndex) {
                                        androidx.compose.material3.HorizontalDivider(
                                            Modifier.padding(start = 16.dp), thickness = 0.5.dp,
                                            color = colors.secondaryLabel.copy(alpha = 0.17f))
                                    }
                                }
                            }
                        }
                        item {
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                                .background(if (dark) Color(0xFF1C1C1E) else Color.White)
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("底栏图标大小", color = colors.label, fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f))
                                    Text("${(iconScale * 100).toInt()}%",
                                        color = colors.accent, fontSize = 14.sp)
                                }
                                LiquidSlider(
                                    value = { iconScale },
                                    onValueChange = onIconScaleChange,
                                    valueRange = BilibiliSkinPartsStore.MIN_ICON_SCALE..BilibiliSkinPartsStore.MAX_ICON_SCALE,
                                    visibilityThreshold = .001f,
                                    backdrop = backdrop,
                                    isLightTheme = !dark,
                                    modifier = Modifier.fillMaxWidth(),
                                    dragWholeTrack = true,
                                )
                                Row(Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("较小 80%", color = colors.secondaryLabel, fontSize = 12.sp)
                                    Text("默认 116%", color = colors.secondaryLabel, fontSize = 12.sp)
                                    Text("较大 160%", color = colors.secondaryLabel, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                Row(Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 10.dp)) {
                    GlassButton(onClick = onBack, backdrop = backdrop, modifier = Modifier.size(44.dp),
                        height = 44.dp, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = colors.label)
                    }
                }
                GlassButtonGroup(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(onClick = onEnableAll, backdrop = backdrop,
                            modifier = Modifier.weight(1f), height = 52.dp) {
                            Text("全部开启", color = colors.label)
                        }
                        GlassButton(onClick = onApply, backdrop = backdrop,
                            modifier = Modifier.weight(1f), height = 52.dp) {
                            Text("应用设置", color = colors.accent,
                                fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BilibiliSketchTheme(dark: Boolean, content: @Composable () -> Unit) {
    GlassTheme(standard = GlassStandard.Ios27, darkTheme = dark,
        accentColor = Color(0xFFFB7299), backgroundColor =
            if (dark) Color.Black else Color(0xFFF2F2F7)) {
        Ios27PageTheme(dark) { content() }
    }
}
