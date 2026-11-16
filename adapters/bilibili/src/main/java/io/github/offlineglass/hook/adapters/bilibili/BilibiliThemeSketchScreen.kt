package io.github.offlineglass.hook.adapters.bilibili

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeaze.tianyinwallpaper.backdrop.backdrops.LayerBackdrop
import com.zeaze.tianyinwallpaper.backdrop.backdrops.layerBackdrop
import com.zeaze.tianyinwallpaper.backdrop.backdrops.rememberLayerBackdrop
import com.zeaze.tianyinwallpaper.backdrop.backdrops.rememberCanvasBackdrop
import dev.liquidglass.GlassBackdropProvider
import dev.liquidglass.GlassButton
import dev.liquidglass.GlassButtonGroup
import dev.liquidglass.GlassStandard
import dev.liquidglass.GlassTheme
import com.zeaze.tianyinwallpaper.catalog.components.LiquidSlider
import dev.liquidglass.ios27.Ios27PageTheme
import dev.liquidglass.ios27.LocalIos27PageColors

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
            Modifier.fillMaxWidth(),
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
    effectPreview: ImageBitmap?,
    materials: List<BilibiliThemeSketchMaterial>,
    previewLoading: Boolean,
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
        GlassBackdropProvider(backdrop) {
            Box(Modifier.fillMaxSize().background(page)
                .windowInsetsPadding(WindowInsets.statusBars)) {
                Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp,
                            top = 82.dp, bottom = 36.dp),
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
                                // The cover is independent from skin assets and always
                                // keeps its source aspect ratio (Fit, never Crop).
                                BilibiliSketchPreviewImage(poster, dark, 300, 420)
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
                        if (effectPreview != null) {
                            item {
                                Text("主题效果预览", modifier = Modifier.fillMaxWidth(),
                                    color = colors.label, fontSize = 20.sp,
                                    fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(10.dp))
                                BilibiliSketchPreviewImage(effectPreview, dark, 340, 520)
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
                        if (materials.isNotEmpty()) {
                            itemsIndexed(materials.chunked(2)) { _, pair ->
                                Row(Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.Top) {
                                    pair.forEach { material ->
                                        Column(Modifier.weight(1f)
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(if (dark) Color(0xFF1C1C1E) else Color.White)
                                            .padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(material.title, color = colors.label,
                                                fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            if (material.image != null) {
                                                BilibiliSketchPreviewImage(material.image, dark, 150, 190)
                                            } else {
                                                Box(Modifier.fillMaxWidth().height(132.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(if (dark) Color(0xFF29292D) else Color(0xFFE8E8ED)),
                                                    contentAlignment = Alignment.Center) {
                                                    Text(material.description.substringBefore(" · "),
                                                        color = colors.secondaryLabel, fontSize = 13.sp)
                                                }
                                            }
                                            Text(material.description, color = colors.secondaryLabel,
                                                fontSize = 12.sp, lineHeight = 16.sp,
                                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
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
                }
                // Action icons live in the top toolbar, rather than covering images
                // at the bottom. The title and descriptions stay in scroll content.
                Row(Modifier.fillMaxWidth().align(Alignment.TopCenter)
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
            }
        }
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
