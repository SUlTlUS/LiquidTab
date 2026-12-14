package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.os.Build
import android.os.Bundle
import android.util.LruCache
import android.view.ViewGroup
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class BilibiliThemeSearchPage(private val host: Activity) : Dialog(host, pageTheme(host)) {
    private val owner = host.applicationContext
    private val sketchHost by lazy { BilibiliThemeSketchHost(host) }
    private val sketchState = mutableStateOf(BilibiliThemeSketchState())
    private val sketchCovers = mutableStateMapOf<String, ImageBitmap>()
    private val showingPartsPage = mutableStateOf(false)
    private val partsEnabled = mutableStateMapOf<String, Boolean>()
    private val partsIconScale = androidx.compose.runtime.mutableFloatStateOf(1f)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val rows = mutableListOf<Row>()
    private val keywordInput = mutableStateOf("")
    private var statusText = ""
        set(value) {
            field = value
            publishSketch()
        }
    private val results = mutableListOf<BilibiliThemeCatalog.Result>()
    private val downloads = mutableListOf<BilibiliSkinIndex.Entry>()
    private val inFlight = HashSet<String>()
    private val failed = HashSet<String>()
    private val covers = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = maxOf(1, value.byteCount / 1024)
    }
    private var query = ""
    private var page = 0
    private var hasMore = false
    private var busy = false
    private var openingPartsPage = false
    private var downloadedMode = true

    private data class Row(
        val key: String,
        val name: String,
        val cover: String?,
        /** Second poster to try when a skin's own cover is missing or dead. */
        val fallback: String?,
        val localCover: Boolean,
        val badge: String,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        statusText = currentSkin()
        val root = sketchHost.view
        sketchHost.setContent {
            val dark = host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
            if (showingPartsPage.value) {
                BilibiliThemeSketchPartsScreen(
                    dark = dark,
                    enabled = partsEnabled,
                    iconScale = partsIconScale.floatValue,
                    onIconScaleChange = { partsIconScale.floatValue = it },
                    onToggle = { key, value -> partsEnabled[key] = value },
                    onBack = { showingPartsPage.value = false },
                    onApply = {
                        val selected = partsEnabled.filterValues { it }.keys.toSet()
                        val iconScale = partsIconScale.floatValue
                        showingPartsPage.value = false
                        applyParts(selected, iconScale)
                    },
                    onEnableAll = {
                        BilibiliSkinParts.ORDER.forEach { partsEnabled[it] = true }
                    },
                )
            } else {
                BilibiliThemeSketchScreen(
                    dark = dark,
                    state = sketchState.value,
                    images = sketchCovers,
                    keyword = keywordInput.value,
                    onClose = ::dismiss,
                    onSearchTab = {},
                    onDownloadedTab = { openDownloads() },
                    onKeyword = { keywordInput.value = it },
                    onSearch = {},
                    onOpenRow = { index ->
                        if (!busy) {
                            downloads.getOrNull(index)?.let(::showLocalDetails)
                        }
                    },
                    onDeleteRow = { index ->
                        if (downloadedMode && !busy) downloads.getOrNull(index)?.let(::confirmRemove)
                    },
                    onLoadCover = ::loadSketchCover,
                    onMore = {},
                    onParts = ::openPartsPage,
                    onClear = { clearSkin() },
                    onImport = ::pickImport,
                    onImportFormat = ::showImportFormat,
                    onExport = ::exportCurrent,
                )
            }
        }
        setContentView(root)
        configureThemeWindow()
        root.requestApplyInsets()
        refreshRows()
        updateControls()
        loadDownloads()
    }

    override fun onStop() {
        BilibiliThemeDocuments.cancel(host)
        scope.cancel()
        sketchHost.release()
        super.onStop()
    }

    /** An observed snapshot drives Sketch composables without making skin I/O composable. */
    private fun publishSketch() {
        val current = BilibiliSkinLibrary.current(owner)
        sketchState.value = BilibiliThemeSketchState(
            rows = rows.map {
                BilibiliThemeSketchRow(it.name, it.badge, coverTag(it),
                    it.key.isNotBlank() && it.key == current)
            },
            downloaded = downloadedMode,
            downloadCount = downloads.size,
            status = statusText,
            busy = busy,
            hasMore = hasMore,
            currentAvailable = current != null,
        )
    }

    private fun loadSketchCover(index: Int) {
        val row = rows.getOrNull(index) ?: return
        val tag = coverTag(row)
        covers.get(tag)?.let {
            sketchCovers[tag] = it.asImageBitmap()
            return
        }
        if (tag in sketchCovers || failed.contains(tag) || !inFlight.add(tag)) return
        scope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    runCatching { coverBitmap(row) }.getOrNull()
                }
                if (bitmap == null) failed.add(tag)
                else {
                    covers.put(tag, bitmap)
                    sketchCovers[tag] = bitmap.asImageBitmap()
                }
            } finally {
                inFlight.remove(tag)
            }
        }
    }

    private fun loadDownloads() = scope.launch {
        val found = try {
            withContext(Dispatchers.IO) { runCatching { BilibiliSkinLibrary.entries(owner) }.getOrNull().orEmpty() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        }
        downloads.clear()
        downloads.addAll(found)
        updateTabs()
        if (downloadedMode) refreshRows()
        publishSketch()
    }

    private fun openSearch() {
        downloadedMode = false
        refreshRows()
        statusText = if (results.isEmpty()) currentSkin() else "选择主题以查看并应用皮肤"
        updateControls()
    }

    private fun openDownloads() = run("正在读取已下载…") {
        val found = withContext(Dispatchers.IO) {
            runCatching { BilibiliSkinLibrary.entries(owner) }.getOrNull().orEmpty()
        }
        downloads.clear()
        downloads.addAll(found)
        downloadedMode = true
        updateTabs()
        refreshRows()
        statusText = if (downloads.isEmpty()) "还没有本地皮肤，请导入皮肤包"
            else "本地皮肤 ${downloads.size} 套 · 点击查看详情，长按删除"
    }

    private fun search(append: Boolean) {
        val keyword = if (append) query else keywordInput.value.trim()
        if (busy || keyword.isEmpty() || append && !hasMore) return
        val nextPage = if (append) page + 1 else 1
        run("正在搜索…") {
            val found = withContext(Dispatchers.IO) { BilibiliThemeCatalog.search(keyword, nextPage) }
            if (!append) results.clear()
            results += found.results.filterNot(results::contains)
            query = keyword
            page = nextPage
            hasMore = found.hasMore
            refreshRows()
            statusText = if (results.isEmpty()) "没有找到匹配的主题" else "选择主题以查看并应用皮肤"
        }
    }

    private fun select(result: BilibiliThemeCatalog.Result) = run("正在读取主题…") {
        val skins = withContext(Dispatchers.IO) { BilibiliThemeCatalog.themes(result) }
        if (skins.isEmpty()) {
            statusText = "此主题没有可应用的皮肤素材"
            return@run
        }
        val rows = skins.map {
            val extras = it.extras.keys.count { key -> key in BilibiliThemeExtras.ASSETS }
            Row("", it.name, it.cover, result.cover, false,
                "${it.images.size} 项素材" + if (extras > 0) " · $extras 项扩展" else "")
        }
        if (skins.size == 1) showRemoteDetails(result, skins.first())
        else {
            val choices = rows.map { BilibiliThemeSketchRow(it.name, it.badge, coverTag(it), false) }
            BilibiliThemeVersionsPage(host, result.name, choices,
                cover = { index -> rows.getOrNull(index)?.let(::coverBitmap) },
                onChoose = { index -> skins.getOrNull(index)?.let { showRemoteDetails(result, it) } }).show()
        }
        statusText = currentSkin()
    }

    private fun showRemoteDetails(result: BilibiliThemeCatalog.Result, theme: BilibiliThemeCatalog.Theme) {
        val count = theme.extras.keys.count { it in BilibiliThemeExtras.ASSETS }
        val details = listOf("基础皮肤素材 · ${theme.images.size} 项", "扩展素材 · $count 项") +
            featureLines(theme.images.keys, theme.extras.keys) + "应用后可离线切换"
        val detail = BilibiliThemeDetailPage(host, theme.name, result.name, details,
            "下载并应用", { applySkin(result, theme) })
        detail.show()
        loadDetailCover(detail, Row("", theme.name, result.cover,
            theme.cover.takeIf { result.cover.isBlank() }, false, ""))
        loadRemoteMaterials(detail, theme)
    }

    private fun showLocalDetails(entry: BilibiliSkinIndex.Entry) = run("正在读取皮肤详情…") {
        val stored = withContext(Dispatchers.IO) { BilibiliSkinLibrary.load(owner, entry.key) }
        val current = BilibiliSkinLibrary.current(owner) == entry.key
        val extraBytes = withContext(Dispatchers.IO) {
            BilibiliThemeExtras.ASSETS.mapNotNull { asset ->
                BilibiliSkinExtrasStore.bytes(owner, entry.key, asset)?.let { asset to it }
            }.toMap()
        }
        val extraKeys = extraBytes.keys
        val extraCount = extraBytes.size
        val details = listOf(if (current) "状态 · 正在使用" else "状态 · 已下载",
            "基础皮肤素材 · ${stored.images.size} 项", "扩展素材 · $extraCount 项") +
            featureLines(stored.images.keys, extraKeys) + "已保存到本机，可离线应用"
        val detail = BilibiliThemeDetailPage(host, entry.name, entry.group, details,
            if (current) "重新应用" else "应用皮肤", { applyLocal(entry) },
            { exportLocal(entry) }, { confirmRemove(entry) })
        val storedCover = withContext(Dispatchers.IO) {
            stored.cover?.let(BilibiliSkinLibrary::decodePoster)
        }
        detail.setCover(storedCover)
        val navigationPreview = withContext(Dispatchers.IO) {
            buildNavigationPreview(stored.images)
        }
        detail.setNavigationPreview(navigationPreview)
        val videoPaths = BilibiliSkinExtrasStore.uri(owner, entry.key, BilibiliThemeExtras.MINE_VIDEO)
            ?.removePrefix("file://")
            ?.let { mapOf(BilibiliThemeExtras.MINE_VIDEO to it) }
            .orEmpty()
        val materials = withContext(Dispatchers.IO) {
            buildDetailMaterials(
                imageBytes = stored.images,
                extraBytes = extraBytes,
                declaredImageKeys = stored.images.keys,
                declaredExtraKeys = extraKeys,
                videoPaths = videoPaths,
            )
        }
        detail.setMaterials(materials)
        detail.finishPreviewLoading()
        detail.show()
    }

    private fun featureLines(images: Set<String>, extras: Set<String>): List<String> =
        BilibiliSkinParts.ORDER.map { part ->
            val available = when (part) {
                BilibiliSkinParts.HEADER -> images.any { it.startsWith("head_") }
                BilibiliSkinParts.NAVIGATION -> images.any { it.startsWith("tail_") }
                BilibiliSkinParts.MINE_STATIC -> extras.any { BilibiliSkinParts.partFor(it) == part } ||
                    images.any { it == "head_bg" || it == "head_tab_bg" }
                else -> extras.any { BilibiliSkinParts.partFor(it) == part } ||
                    part == BilibiliSkinParts.MINE_VIDEO && BilibiliThemeExtras.PACKAGE in extras
            }
            "${if (available) "✓" else "—"} ${BilibiliSkinParts.LABELS.getValue(part)}"
        }

    private fun loadDetailCover(detail: BilibiliThemeDetailPage, row: Row) {
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                val original = listOfNotNull(row.cover, row.fallback)
                    .filter(String::isNotBlank)
                    .firstNotNullOfOrNull { address ->
                        runCatching {
                            BilibiliSkinLibrary.decodePoster(BilibiliThemeCatalog.originalCover(address))
                        }.getOrNull()
                    }
                original ?: runCatching { coverBitmap(row) }.getOrNull()
            }
            if (bitmap != null && detail.isShowing) {
                detail.setCover(bitmap)
            }
        }
    }

    private fun loadRemoteMaterials(detail: BilibiliThemeDetailPage, theme: BilibiliThemeCatalog.Theme) {
        scope.launch {
            try {
                val images = withContext(Dispatchers.IO) {
                    BilibiliThemeCatalog.previewImages(theme)
                }
                val navigationPreview = withContext(Dispatchers.IO) {
                    buildNavigationPreview(images)
                }
                val preliminaryMaterials = withContext(Dispatchers.IO) {
                    buildDetailMaterials(
                        imageBytes = images,
                        extraBytes = emptyMap(),
                        declaredImageKeys = theme.images.keys,
                        declaredExtraKeys = emptySet(),
                        packageAvailable = false,
                    )
                }
                if (detail.isShowing) {
                    detail.setNavigationPreview(navigationPreview)
                    detail.setMaterials(preliminaryMaterials)
                }
                val extras = withContext(Dispatchers.IO) {
                    BilibiliThemeCatalog.downloadExtras(theme)
                }
                val videoPaths = withContext(Dispatchers.IO) {
                    extras[BilibiliThemeExtras.MINE_VIDEO]
                        ?.let { writeVideoPreviewFile(theme.name, it) }
                        ?.let { mapOf(BilibiliThemeExtras.MINE_VIDEO to it) }
                        .orEmpty()
                }
                val fullMaterials = withContext(Dispatchers.IO) {
                    buildDetailMaterials(
                        imageBytes = images,
                        extraBytes = extras,
                        declaredImageKeys = theme.images.keys,
                        declaredExtraKeys = theme.extras.keys,
                        packageAvailable = BilibiliThemeExtras.PACKAGE in theme.extras,
                        videoPaths = videoPaths,
                    )
                }
                if (detail.isShowing) detail.setMaterials(fullMaterials)
            } finally {
                if (detail.isShowing) detail.finishPreviewLoading()
            }
        }
    }

    private fun buildNavigationPreview(imageBytes: Map<String, ByteArray>): BilibiliThemeSketchNavigationPreview {
        fun decode(key: String): ImageBitmap? =
            imageBytes[key]?.let(BilibiliSkinLibrary::decodeSkin)?.asImageBitmap()
        return BilibiliThemeSketchNavigationPreview(
            headerBackground = decode("head_bg") ?: decode("head_tab_bg"),
            background = decode("tail_bg"),
            slots = listOf(
                BilibiliThemeSketchNavigationSlot(
                    label = "首页",
                    normalIcon = decode("tail_icon_main"),
                    selectedIcon = decode("tail_icon_selected_main"),
                ),
                BilibiliThemeSketchNavigationSlot(
                    label = "动态",
                    normalIcon = decode("tail_icon_channel"),
                    selectedIcon = decode("tail_icon_selected_channel"),
                ),
                BilibiliThemeSketchNavigationSlot(
                    label = "",
                    normalIcon = decode(BilibiliSkinIcons.PUBLISH) ?: decode(BilibiliSkinIcons.DYNAMIC),
                    selectedIcon = decode(BilibiliSkinIcons.PUBLISH_SELECTED) ?: decode(BilibiliSkinIcons.DYNAMIC_SELECTED),
                    isAction = true,
                ),
                BilibiliThemeSketchNavigationSlot(
                    label = "会员购",
                    normalIcon = decode("tail_icon_shop"),
                    selectedIcon = decode("tail_icon_selected_shop"),
                ),
                BilibiliThemeSketchNavigationSlot(
                    label = "我的",
                    normalIcon = decode("tail_icon_myself"),
                    selectedIcon = decode("tail_icon_selected_myself"),
                ),
            ),
        )
    }

    private fun writeVideoPreviewFile(themeName: String, bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        return runCatching {
            val dir = File(owner.cacheDir, "liquidtab-video-preview").apply { mkdirs() }
            val safeKey = themeName.hashCode().toUInt().toString(16)
            val target = File(dir, "$safeKey.mp4")
            target.writeBytes(bytes)
            val cached = dir.listFiles()?.filter(File::isFile)?.sortedBy { it.lastModified() }.orEmpty()
            if (cached.size > 3) {
                cached.dropLast(3).forEach { it.delete() }
            }
            target.absolutePath
        }.getOrNull()
    }

    /** Convert every available image and binary component into a visible detail item. */
    private fun buildDetailMaterials(
        imageBytes: Map<String, ByteArray>,
        extraBytes: Map<String, ByteArray>,
        declaredImageKeys: Set<String>,
        declaredExtraKeys: Set<String>,
        packageAvailable: Boolean = false,
        videoPaths: Map<String, String> = emptyMap(),
    ): List<BilibiliThemeSketchMaterial> {
        val items = buildList {
            val imageKeys = BilibiliLocalSkin.keys.filter {
                it in declaredImageKeys || imageBytes.containsKey(it)
            }
            imageKeys.forEach { key ->
                add(createDetailMaterial(key, imageBytes[key], isExtra = false, videoPath = null))
            }
            val extraKeys = BilibiliThemeExtras.ASSETS.filter {
                it != BilibiliThemeExtras.LOADING_FRAME &&
                    (it in declaredExtraKeys || extraBytes.containsKey(it))
            }
            extraKeys.forEach { key ->
                add(createDetailMaterial(key, extraBytes[key], isExtra = true, videoPath = videoPaths[key]))
            }
            if (packageAvailable) {
                add(BilibiliThemeSketchMaterial(
                    key = BilibiliThemeExtras.PACKAGE,
                    title = "扩展素材包",
                    description = "ZIP 素材包 · 内含视频、动画及图片组件",
                    image = null,
                    category = detailMaterialCategory(BilibiliThemeExtras.PACKAGE),
                ))
            }
        }
        val order = listOf("顶部皮肤", "底部导航皮肤", "个人主页背景", "加载动画", "播放器装扮", "扩展素材包")
        return items.sortedBy { item ->
            order.indexOf(item.category).let { if (it >= 0) it else order.size }
        }
    }

    private fun createDetailMaterial(
        key: String,
        bytes: ByteArray?,
        isExtra: Boolean,
        videoPath: String?,
    ): BilibiliThemeSketchMaterial {
        val decodedImage = if (key == BilibiliThemeExtras.MINE_VIDEO) {
            null
        } else {
            bytes?.let(BilibiliSkinLibrary::decodeSkin)?.asImageBitmap()
        }
        val videoMeta = if (key == BilibiliThemeExtras.MINE_VIDEO && videoPath != null) {
            BilibiliHostVideoPreviewView.probe(videoPath)
        } else {
            null
        }
        val image = videoMeta?.firstFrame?.asImageBitmap() ?: decodedImage
        val animatedAsset = key == BilibiliThemeExtras.LOADING
        val sprite = if (animatedAsset && image != null) {
            BilibiliThemeAnimation.detectSpriteStrip(image.width, image.height)
        } else {
            null
        }
        val decodedDrawable = if (animatedAsset && bytes != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
            }.getOrNull()
        } else {
            null
        }
        val animatedDrawable = decodedDrawable is Animatable
        val widthPx = when {
            videoMeta != null && videoMeta.widthPx > 0 -> videoMeta.widthPx
            decodedDrawable is Animatable && decodedDrawable.intrinsicWidth > 0 -> decodedDrawable.intrinsicWidth
            sprite != null -> sprite.frameWidthPx
            image != null -> image.width
            else -> 0
        }
        val heightPx = when {
            videoMeta != null && videoMeta.heightPx > 0 -> videoMeta.heightPx
            decodedDrawable is Animatable && decodedDrawable.intrinsicHeight > 0 -> decodedDrawable.intrinsicHeight
            sprite != null -> sprite.frameHeightPx
            image != null -> image.height
            else -> 0
        }
        val dimensions = if (widthPx > 0 && heightPx > 0) "${widthPx}×${heightPx}" else null
        val size = bytes?.let {
            if (it.size >= 1024 * 1024) String.format("%.1f MB", it.size / (1024f * 1024f))
            else "${(it.size / 1024).coerceAtLeast(1)} KB"
        }
        val type = when {
            bytes == null -> if (isExtra) "扩展素材加载失败" else "图片素材加载失败"
            key == BilibiliThemeExtras.MINE_VIDEO -> "视频素材 · MP4"
            animatedDrawable -> "动图素材"
            sprite != null -> "动画帧素材 · ${sprite.frameCount} 帧"
            image != null -> "图片素材"
            bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() ->
                "动画/资源包 · ZIP"
            else -> "动画或二进制素材"
        }
        return BilibiliThemeSketchMaterial(
            key = key,
            title = detailMaterialTitle(key),
            description = listOfNotNull(type, dimensions, size).joinToString(" · "),
            image = image,
            category = detailMaterialCategory(key),
            widthPx = widthPx,
            heightPx = heightPx,
            animatedBytes = bytes?.takeIf { animatedAsset },
            videoPath = videoPath?.takeIf { key == BilibiliThemeExtras.MINE_VIDEO },
        )
    }

    private fun detailMaterialCategory(key: String): String = when {
        key == "head_bg" || key == "head_tab_bg" -> "顶部皮肤"
        key.startsWith("tail_") -> "底部导航皮肤"
        key == BilibiliThemeExtras.MINE_VIDEO ||
            key == BilibiliThemeExtras.MINE_BG ||
            key == BilibiliThemeExtras.MINE_SQUARED -> "个人主页背景"
        key == BilibiliThemeExtras.LOADING -> "加载动画"
        key.startsWith("play_") || key == BilibiliThemeExtras.PLAY_ICON -> "播放器装扮"
        else -> "扩展素材包"
    }

    private fun detailMaterialTitle(key: String): String = when (key) {
        "head_bg" -> "顶栏背景"
        "head_tab_bg" -> "顶栏标签背景"
        "tail_bg" -> "底部导航背景"
        "tail_icon_main" -> "首页图标"
        "tail_icon_selected_main" -> "首页选中图标"
        "tail_icon_channel" -> "频道图标"
        "tail_icon_selected_channel" -> "频道选中图标"
        "tail_icon_dynamic" -> "动态／发布按钮图标"
        "tail_icon_selected_dynamic" -> "动态／发布按钮选中图标"
        "tail_icon_shop" -> "会员购图标"
        "tail_icon_selected_shop" -> "会员购选中图标"
        "tail_icon_myself" -> "我的图标"
        "tail_icon_selected_myself" -> "我的选中图标"
        BilibiliSkinIcons.PUBLISH -> "发布按钮图标"
        BilibiliSkinIcons.PUBLISH_SELECTED -> "发布按钮选中图标"
        BilibiliThemeExtras.MINE_VIDEO -> "我的页背景视频"
        BilibiliThemeExtras.MINE_BG -> "我的页背景"
        BilibiliThemeExtras.MINE_SQUARED -> "我的页方形背景"
        BilibiliThemeExtras.LOADING -> "加载动画"
        BilibiliThemeExtras.PLAY_LEFT -> "播放页拖动左侧素材"
        BilibiliThemeExtras.PLAY_MIDDLE -> "播放页拖动中间素材"
        BilibiliThemeExtras.PLAY_RIGHT -> "播放页拖动右侧素材"
        BilibiliThemeExtras.PLAY_PREVIEW -> "播放页预览图标"
        BilibiliThemeExtras.PLAY_DRAG_ICON -> "播放页拖动图标"
        BilibiliThemeExtras.PLAY_ICON -> "播放页功能图标"
        BilibiliThemeExtras.PACKAGE -> "扩展素材包"
        else -> key
    }

    private fun applySkin(result: BilibiliThemeCatalog.Result, theme: BilibiliThemeCatalog.Theme) =
        run("正在下载 ${theme.name}…") {
            val downloaded = withContext(Dispatchers.IO) { BilibiliThemeCatalog.download(theme) }
            val images = downloaded.images
            val coverBytes = withContext(Dispatchers.IO) {
                result.cover.takeIf { it.isNotBlank() }?.let { cachedOrDownload(it) }
                    ?.takeIf { it.size <= BilibiliSkinLibrary.MAX_COVER_BYTES }
            }
            val effectPreviewBytes = withContext(Dispatchers.IO) {
                theme.cover.takeIf { it.isNotBlank() && it != result.cover }
                    ?.let { cachedOrDownload(it) }
                    ?.takeIf { it.size <= BilibiliSkinLibrary.MAX_COVER_BYTES }
            }
            val extras = downloaded.extras
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) {
                    BilibiliLocalSkin.validateImages(images)
                    val key = BilibiliSkinLibrary.put(owner, result.name, theme.name,
                        result.cover, coverBytes, images, effectPreviewBytes, theme.colors)
                    BilibiliSkinExtrasStore.put(owner, key, extras, theme.mineLoop)
                    BilibiliSkinLibrary.setCurrent(owner, key)
                }
                BilibiliSkinExtrasHooks.notifySkinChanged(owner)
            }
            statusText = "已应用 ${theme.name}" +
                if (extras.isEmpty()) "" else " · ${extras.size} 项扩展素材"
            loadDownloads()
            if (downloadedMode) refreshRows()
        }

    private fun applyLocal(entry: BilibiliSkinIndex.Entry) = run("正在应用 ${entry.name}…") {
        val name = withContext(Dispatchers.IO) {
            val stored = BilibiliSkinLibrary.load(owner, entry.key)
            BilibiliLocalSkin.validateImages(stored.images)
            stored.name
        }
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) { BilibiliSkinLibrary.setCurrent(owner, entry.key) }
            BilibiliSkinExtrasHooks.notifySkinChanged(owner)
        }
        val hasExtras = withContext(Dispatchers.IO) {
            BilibiliThemeExtras.ASSETS.any { BilibiliSkinExtrasStore.uri(owner, entry.key, it) != null }
        }
        statusText = "已应用 $name" +
            if (hasExtras) "" else " · 无扩展素材，请重新下载一次（空间背景将用顶图兜底）"
        refreshRows()
    }

    /**
     * Load the staged settings off the UI thread, then switch content inside this
     * dialog's existing Compose window. No second full-screen window is created.
     */
    private fun openPartsPage() {
        if (busy || openingPartsPage) return
        openingPartsPage = true
        scope.launch {
            try {
                val settings = withContext(Dispatchers.IO) {
                    BilibiliSkinPartsStore.state(owner) to BilibiliSkinPartsStore.iconScale(owner)
                }
                if (isShowing) {
                    partsEnabled.clear()
                    BilibiliSkinParts.ORDER.forEach { partsEnabled[it] = it in settings.first }
                    partsIconScale.floatValue = settings.second
                    showingPartsPage.value = true
                }
            } finally {
                openingPartsPage = false
            }
        }
    }

    private fun applyParts(enabled: Set<String>, iconScale: Float) {
        BilibiliSkinPartsStore.setAll(owner, enabled)
        BilibiliSkinPartsStore.setIconScale(owner, iconScale)
        BilibiliLocalSkin.updateSettings(enabled, iconScale)
        statusText = currentSkin()
        BilibiliSkinExtrasHooks.notifySkinChanged(owner)
        refreshRows()
    }

    private fun confirmRemove(entry: BilibiliSkinIndex.Entry) {
        AlertDialog.Builder(context).setTitle(entry.name)
            .setMessage("从已下载列表移除？若正在使用会同时恢复默认皮肤。")
            .setPositiveButton("删除") { _, _ -> removeLocal(entry) }
            .setNegativeButton("取消", null).show()
    }

    private fun removeLocal(entry: BilibiliSkinIndex.Entry) = run("正在删除…") {
        val wasCurrent = withContext(NonCancellable) {
            val previous = withContext(Dispatchers.IO) { BilibiliSkinLibrary.current(owner) }
            try {
                withContext(Dispatchers.IO) {
                    val selected = BilibiliSkinLibrary.remove(owner, entry.key)
                    BilibiliSkinExtrasStore.remove(owner, entry.key)
                    selected
                }
            } finally {
                if (previous == entry.key) {
                    val current = withContext(Dispatchers.IO) { BilibiliSkinLibrary.current(owner) }
                    if (current != previous) BilibiliSkinExtrasHooks.notifySkinChanged(owner)
                }
            }
        }
        downloads.removeAll { it.key == entry.key }
        updateTabs()
        refreshRows()
        statusText = if (wasCurrent) "已删除并恢复默认皮肤" else "已删除 ${entry.name}"
    }

    private fun showImportFormat() {
        AlertDialog.Builder(host)
            .setTitle("如何制作皮肤包")
            .setMessage(
                "静态背景、封面和效果图建议使用 JPG，需要透明背景的图标请使用 PNG。\n\n" +
                    "下方只列出素材名，打包时可以保留格式后缀，例如 head_bg.jpg、tail_icon_main.png、loading.webp、mine_video.mp4。无后缀文件也能导入，同一素材只放一份。\n\n" +
                    "1. 准备清单\n新建 UTF-8 文本文件，文件名必须保留为 manifest.properties，内容例如：\n\n" +
                    "format=liquidtab-bilibili-skin-1\ngroup=我的主题\nname=蓝色皮肤\n\n" +
                    "第一行必须原样填写；group 是分组名，name 是皮肤名，两项都不能为空。\n\n" +
                    "2. 准备图片\n新建 images 文件夹，至少放入一张图片，按下列名称命名。\n\n" +
                    "背景（以下分辨率为参考，不是固定要求）：\n" +
                    "head_bg：顶部背景，参考 1242 × 264\nhead_tab_bg：顶部标签背景，参考 375 × 40\ntail_bg：底栏背景，参考 1242 × 249\n\n" +
                    "完整底栏按首页、动态、发布、会员购、我的排列，每个位置提供普通 / 选中两张图；参考尺寸均为 180 × 135：\n" +
                    "首页：tail_icon_main / tail_icon_selected_main\n" +
                    "动态：tail_icon_channel / tail_icon_selected_channel\n" +
                    "发布：tail_icon_pub_btn_bg / tail_icon_selected_pub_btn_bg\n" +
                    "会员购：tail_icon_shop / tail_icon_selected_shop\n" +
                    "我的：tail_icon_myself / tail_icon_selected_myself\n\n" +
                    "基础图片支持 JPG、PNG、WebP、GIF，每张最多 2 MiB。图标的宽 × 高不超过 512 × 512，背景的宽 × 高不超过 2048 × 2048；非正方形图片按宽高乘积判断。\n\n" +
                    "3. 可选文件\n根目录可放 cover.jpg（封面，参考 177 × 256）和 effect-preview.jpg（效果图，参考 192 × 256）。\n\n" +
                    "扩展素材放在 extras 文件夹，均可选，每项最多 16 MiB。以下名称须完全一致：\n\n" +
                    "我的页背景：\n" +
                    "mine_bg：普通静态背景图片，本示例未包含\n" +
                    "mine_squared_bg：静态背景图片，参考 1242 × 1074\n" +
                    "mine_video：动态背景，文件内容为 MP4 视频，参考 1242 × 1074；如需循环，在清单中添加 mineLoop=true\n\n" +
                    "下拉刷新：\n" +
                    "loading：刷新动画，示例为 300 × 300 的动态 WebP\n" +
                    "loading_frame：刷新动画序列帧长图，示例为 6000 × 300（20 帧，每帧 300 × 300），也可作为备选素材\n\n" +
                    "播放器进度条：\n" +
                    "play_left：拖动图标左侧素材，参考 72 × 72\n" +
                    "play_middle：拖动图标中间素材，参考 72 × 72\n" +
                    "play_right：拖动图标右侧素材，参考 72 × 72\n" +
                    "play_preview：静态预览图，参考 360 × 360，也可作为中间素材的备选\n" +
                    "play_drag_icon：拖动图标兼容素材，本示例未包含\n" +
                    "play_icon：播放器图标兼容素材，本示例未包含\n\n" +
                    "底栏选中动画（SVGA 格式，放在 extras 文件夹内，与 images 中的选中图片同名）：\n" +
                    "tail_icon_selected_main：首页\n" +
                    "tail_icon_selected_channel：动态\n" +
                    "tail_icon_selected_shop：会员购\n" +
                    "tail_icon_selected_myself：我的\n\n" +
                    "4. 打包并导入\n将 manifest.properties、images 和可选素材放在同一目录，选中这些文件或整个主题文件夹压缩为 ZIP。例如：\n\n" +
                    "皮肤.zip\n├─ manifest.properties\n├─ images/\n│  ├─ head_bg.jpg\n│  └─ tail_bg.jpg\n├─ extras/\n│  └─ loading.webp\n└─ cover.jpg\n\n" +
                    "不要加入未列出的文件；解压后总大小最多 80 MiB。回到皮肤页，点击右上角导入按钮选择这个 ZIP。"
            )
            .setPositiveButton("知道了", null)
            .show()
    }

    private fun pickImport() {
        if (busy) return
        runCatching {
            BilibiliThemeDocuments.importFile(host) { uri ->
                if (!isShowing) return@importFile
                run("正在导入皮肤包…") {
                    val imported = withContext(Dispatchers.IO) {
                        val stream = requireNotNull(owner.contentResolver.openInputStream(uri)) { "无法读取皮肤包" }
                        stream.use { BilibiliSkinTransfer.importSkin(owner, it) }
                    }
                    val updated = withContext(Dispatchers.IO) { BilibiliSkinLibrary.entries(owner) }
                    downloads.clear(); downloads.addAll(updated)
                    downloadedMode = true
                    updateTabs(); refreshRows()
                    statusText = "已导入 ${imported.name} · 点击查看详情并应用"
                }
            }
        }.onFailure { statusText = it.message ?: "无法打开文件选择器" }
    }

    private fun exportCurrent() {
        if (busy) return
        val key = BilibiliSkinLibrary.current(owner) ?: return
        val entry = downloads.firstOrNull { it.key == key }
            ?: BilibiliSkinLibrary.entries(owner).firstOrNull { it.key == key } ?: return
        exportLocal(entry)
    }

    private fun exportLocal(entry: BilibiliSkinIndex.Entry) {
        if (busy) return
        runCatching {
            BilibiliThemeDocuments.exportFile(host, entry.name) { uri ->
                if (!isShowing) return@exportFile
                run("正在导出 ${entry.name}…") {
                    withContext(Dispatchers.IO) {
                        val stream = requireNotNull(owner.contentResolver.openOutputStream(uri, "w")) { "无法写入皮肤包" }
                        stream.use { BilibiliSkinTransfer.export(owner, entry.key, it) }
                    }
                    statusText = "已导出 ${entry.name}"
                }
            }
        }.onFailure { statusText = it.message ?: "无法创建导出文件" }
    }

    private fun clearSkin() = run("正在恢复…") {
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) { BilibiliSkinLibrary.setCurrent(owner, null) }
            BilibiliSkinExtrasHooks.notifySkinChanged(owner)
        }
        statusText = "已恢复默认皮肤"
        if (downloadedMode) refreshRows()
    }

    private fun run(progress: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        statusText = progress
        updateControls()
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                statusText = failure.message?.takeIf { it.any { char -> char in '\u4e00'..'\u9fff' } }
                    ?: "暂时无法加载主题，请重试"
            } finally {
                busy = false
                updateControls()
            }
        }
    }

    private fun refreshRows() {
        failed.clear()
        rows.clear()
        if (downloadedMode) {
            rows.addAll(downloads.map {
                Row(it.key, it.name, it.cover.takeIf { cover -> cover.isNotBlank() }, null, true,
                    "")
            })
        } else {
            rows.addAll(results.map { result ->
                Row("", result.name, result.cover, null, false, "")
            })
        }
        publishSketch()
    }

    private fun updateTabs() = publishSketch()
    private fun updateControls() = publishSketch()

    private fun coverTag(row: Row) = if (row.localCover) "local:${row.key}"
        else "remote:${row.cover.orEmpty()}|${row.fallback.orEmpty()}"

    /** Reuse the small thumbnail from disk so reopening the page stays offline-friendly. */
    private fun cachedOrDownload(address: String): ByteArray? {
        BilibiliSkinLibrary.cachedCover(owner, address)?.let { return it }
        val bytes = runCatching { BilibiliThemeCatalog.cover(address) }.getOrNull() ?: return null
        val small = BilibiliSkinLibrary.thumbnail(bytes) ?: bytes
        BilibiliSkinLibrary.cacheCover(owner, address, small)
        return small
    }

    private fun coverBytes(row: Row): ByteArray? {
        if (row.localCover) {
            row.cover?.takeIf { it.isNotBlank() }?.let { address ->
                BilibiliSkinLibrary.cachedCover(owner, address)?.let { return it }
            }
            // Existing downloads may contain the old cropped thumbnail. Show it
            // offline, then refresh the aspect-correct poster asynchronously.
            BilibiliSkinLibrary.coverBytes(owner, row.key)?.takeIf { it.isNotEmpty() }?.let { return it }
            BilibiliSkinLibrary.artworkCover(owner, row.key)?.let { return it }
            return null
        }
        for (address in listOfNotNull(row.cover, row.fallback).distinct().filter { it.isNotBlank() }) {
            cachedOrDownload(address)?.let { return it }
        }
        return null
    }

    private fun coverBitmap(row: Row): Bitmap? = coverBytes(row)?.let {
        BilibiliSkinLibrary.decodeCover(it)
    }

    private fun currentSkin() = BilibiliSkinLibrary.currentName(owner)?.let { "当前皮肤 · $it" } ?: "当前使用默认皮肤"
    companion object {
        private fun pageTheme(activity: Activity): Int = if (activity.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) android.R.style.Theme_Material_NoActionBar
            else android.R.style.Theme_Material_Light_NoActionBar
    }
}
