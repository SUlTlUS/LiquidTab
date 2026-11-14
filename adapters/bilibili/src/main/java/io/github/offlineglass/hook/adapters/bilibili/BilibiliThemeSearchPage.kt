package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class BilibiliThemeSearchPage(activity: Activity) : Dialog(activity, pageTheme(activity)) {
    private val owner = activity.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val input = EditText(context)
    private val searchRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val searchButton = Button(context)
    private val searchTab = Button(context)
    private val downloadedTab = Button(context)
    private val moreButton = Button(context)
    private val clearButton = Button(context)
    private val partsButton = Button(context)
    private val status = TextView(context)
    private val list = ListView(context)
    private val adapter = CoverAdapter(mutableListOf())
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
    private var downloadedMode = false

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
        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(context).apply { text = "主题皮肤"; textSize = 22f }, weighted())
        header.addView(Button(context).apply { text = "关闭"; setOnClickListener { dismiss() } })
        root.addView(header)
        val tabs = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        tabs.addView(searchTab.apply { text = "在线搜索"; setOnClickListener { openSearch() } }, weighted())
        tabs.addView(downloadedTab.apply { text = "已下载"; setOnClickListener { openDownloads() } }, weighted())
        root.addView(tabs)
        root.addView(partsButton.apply {
            text = partsLabel()
            setOnClickListener { openPartsDialog() }
        })
        input.apply {
            hint = "搜索主题名称"
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setSingleLine(true)
            setOnEditorActionListener { _, action, _ ->
                if (action != EditorInfo.IME_ACTION_SEARCH) false else { search(false); true }
            }
        }
        searchRow.addView(input, weighted())
        searchRow.addView(searchButton.apply { text = "搜索"; setOnClickListener { search(false) } })
        root.addView(searchRow)
        root.addView(status.apply { setPadding(0, dp(8), 0, dp(8)); text = currentSkin() })
        list.adapter = adapter
        list.setOnItemClickListener { _, _, index, _ ->
            if (busy) return@setOnItemClickListener
            if (downloadedMode) downloads.getOrNull(index)?.let(::applyLocal)
            else results.getOrNull(index)?.let(::select)
        }
        list.setOnItemLongClickListener { _, _, index, _ ->
            if (!downloadedMode || busy) false else {
                downloads.getOrNull(index)?.let(::confirmRemove)
                true
            }
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val footer = LinearLayout(context).apply { gravity = Gravity.END }
        footer.addView(clearButton.apply { text = "恢复默认"; setOnClickListener { clearSkin() } })
        footer.addView(moreButton.apply { text = "加载更多"; setOnClickListener { search(true) } })
        root.addView(footer)
        root.isFocusableInTouchMode = true
        root.requestFocus()
        root.setOnApplyWindowInsetsListener { view, insets ->
            val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            view.setPadding(safe.left + dp(16), safe.top + dp(8), safe.right + dp(16), safe.bottom + dp(8))
            insets
        }
        setContentView(root)
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        window?.setDecorFitsSystemWindows(false)
        root.requestApplyInsets()
        refreshRows()
        updateControls()
        loadDownloads()
    }

    override fun onStop() {
        scope.cancel()
        super.onStop()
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
    }

    private fun openSearch() {
        downloadedMode = false
        refreshRows()
        status.text = if (results.isEmpty()) currentSkin() else "选择主题以查看并应用皮肤"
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
        status.text = if (downloads.isEmpty()) "还没有下载过主题，先在在线搜索里下载一套"
            else "已下载 ${downloads.size} 套 · 点击应用，长按删除"
    }

    private fun search(append: Boolean) {
        val keyword = if (append) query else input.text.toString().trim()
        if (busy || keyword.isEmpty() || append && !hasMore) return
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(input.windowToken, 0)
        input.clearFocus()
        val nextPage = if (append) page + 1 else 1
        run("正在搜索…") {
            val found = withContext(Dispatchers.IO) { BilibiliThemeCatalog.search(keyword, nextPage) }
            if (!append) results.clear()
            results += found.results.filterNot(results::contains)
            query = keyword
            page = nextPage
            hasMore = found.hasMore
            refreshRows()
            status.text = if (results.isEmpty()) "没有找到匹配的主题" else "选择主题以查看并应用皮肤"
        }
    }

    private fun select(result: BilibiliThemeCatalog.Result) = run("正在读取主题…") {
        val skins = withContext(Dispatchers.IO) { BilibiliThemeCatalog.themes(result) }
        if (skins.isEmpty()) {
            status.text = "此主题没有可应用的皮肤素材"
            return@run
        }
        val rows = skins.map {
            val extras = it.extras.keys.count { key -> key in BilibiliThemeExtras.ASSETS }
            Row("", it.name, it.cover, result.cover, false,
                "${it.images.size} 项素材" + if (extras > 0) " · $extras 项扩展" else "")
        }
        AlertDialog.Builder(context).setTitle("选择皮肤")
            .setAdapter(CoverAdapter(rows.toMutableList())) { _, index -> applySkin(result, skins[index]) }
            .setNegativeButton("取消", null).show()
        status.text = currentSkin()
    }

    private fun applySkin(result: BilibiliThemeCatalog.Result, theme: BilibiliThemeCatalog.Theme) =
        run("正在下载 ${theme.name}…") {
            val images = withContext(Dispatchers.IO) { BilibiliThemeCatalog.download(theme) }
            val coverBytes = withContext(Dispatchers.IO) {
                theme.cover.takeIf { it.isNotBlank() }?.let { cachedOrDownload(it) }
                    ?.takeIf { it.size <= BilibiliSkinLibrary.MAX_COVER_BYTES }
            }
            val extras = withContext(Dispatchers.IO) { BilibiliThemeCatalog.downloadExtras(theme) }
            val skin = withContext(NonCancellable) {
                withContext(Dispatchers.IO) {
                    val key = BilibiliSkinLibrary.put(owner, result.name, theme.name,
                        theme.cover, coverBytes, images)
                    BilibiliSkinExtrasStore.put(owner, key, extras, theme.mineLoop)
                    BilibiliSkinLibrary.setCurrent(owner, key)
                    BilibiliLocalSkin.save(owner, theme.name, images)
                }.also { BilibiliLocalSkin.publish(it) }
            }
            status.text = "已应用 ${skin.name}" +
                if (extras.isEmpty()) "" else " · ${extras.size} 项扩展素材"
            BilibiliSkinExtrasHooks.notifySkinChanged(owner)
            loadDownloads()
            if (downloadedMode) refreshRows()
        }

    private fun applyLocal(entry: BilibiliSkinIndex.Entry) = run("正在应用 ${entry.name}…") {
        val stored = withContext(Dispatchers.IO) { BilibiliSkinLibrary.load(owner, entry.key) }
        withContext(NonCancellable) {
            val skin = withContext(Dispatchers.IO) {
                BilibiliSkinExtrasStore.invalidate(entry.key)
                BilibiliSkinLibrary.setCurrent(owner, entry.key)
                BilibiliLocalSkin.save(owner, stored.name, stored.images)
            }
            BilibiliLocalSkin.publish(skin)
        }
        val hasExtras = withContext(Dispatchers.IO) {
            BilibiliThemeExtras.ASSETS.any { BilibiliSkinExtrasStore.uri(owner, entry.key, it) != null }
        }
        status.text = "已应用 ${stored.name}" +
            if (hasExtras) "" else " · 无扩展素材，请重新下载一次（空间背景将用顶图兜底）"
        BilibiliSkinExtrasHooks.notifySkinChanged(owner)
        refreshRows()
    }

    private fun partsLabel(): String {
        val state = BilibiliSkinPartsStore.state(owner)
        return "部位开关 · ${BilibiliSkinParts.ORDER.count { it in state }}/${BilibiliSkinParts.ORDER.size}"
    }

    /**
     * All choices are staged in memory and committed together on "应用", so
     * cancelling the dialog never leaves a half-written switch state behind.
     */
    private fun openPartsDialog() {
        if (busy) return
        val parts = BilibiliSkinParts.ORDER
        val labels = parts.map { BilibiliSkinParts.LABELS.getValue(it) as CharSequence }.toTypedArray()
        val state = BilibiliSkinPartsStore.state(owner).toMutableSet()
        val checked = parts.map { it in state }.toBooleanArray()
        AlertDialog.Builder(context)
            .setTitle("皮肤部位开关")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                val part = parts[which]
                if (isChecked) state.add(part) else state.remove(part)
            }
            .setPositiveButton("应用") { _, _ -> applyParts(state) }
            .setNeutralButton("全部开启") { _, _ -> applyParts(parts.toSet()) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun applyParts(enabled: Set<String>) {
        BilibiliSkinPartsStore.setAll(owner, enabled)
        partsButton.text = partsLabel()
        status.text = currentSkin()
        // Getters read the switches from disk, but the host caches a navigation
        // snapshot and Compose recordings: force one repaint so they rebuild now.
        BilibiliLocalSkin.publish(BilibiliLocalSkin.artwork)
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
        val wasCurrent = BilibiliSkinLibrary.current(owner) == entry.key
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) {
                BilibiliSkinLibrary.remove(owner, entry.key)
                BilibiliSkinExtrasStore.remove(owner, entry.key)
            }
            if (wasCurrent) {
                withContext(Dispatchers.IO) { BilibiliLocalSkin.clear(owner) }
                BilibiliLocalSkin.publish(null)
            }
        }
        downloads.removeAll { it.key == entry.key }
        updateTabs()
        refreshRows()
        status.text = if (wasCurrent) "已删除并恢复默认皮肤" else "已删除 ${entry.name}"
        BilibiliSkinExtrasHooks.notifySkinChanged(owner)
    }

    private fun clearSkin() = run("正在恢复…") {
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) {
                BilibiliLocalSkin.clear(owner)
                BilibiliSkinLibrary.setCurrent(owner, null)
            }
            BilibiliLocalSkin.publish(null)
        }
        status.text = "已恢复默认皮肤"
        BilibiliSkinExtrasHooks.notifySkinChanged(owner)
        if (downloadedMode) refreshRows()
    }

    private fun run(progress: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        status.text = progress
        updateControls()
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                status.text = failure.message?.takeIf { it.any { char -> char in '\u4e00'..'\u9fff' } }
                    ?: "暂时无法加载主题，请重试"
            } finally {
                busy = false
                updateControls()
            }
        }
    }

    private fun refreshRows() {
        val current = BilibiliSkinLibrary.current(owner)
        failed.clear()
        adapter.rows.clear()
        if (downloadedMode) {
            adapter.rows.addAll(downloads.map {
                Row(it.key, it.name, it.cover.takeIf { it.isNotBlank() }, null, true,
                    if (it.key == current) "使用中" else "已下载")
            })
        } else {
            adapter.rows.addAll(results.map { result ->
                Row("", result.name, result.cover, null, false,
                    if (downloads.any { it.group == result.name }) "已下载" else "")
            })
        }
        adapter.notifyDataSetChanged()
        searchTab.alpha = if (downloadedMode) 0.6f else 1f
        downloadedTab.alpha = if (downloadedMode) 1f else 0.6f
        searchRow.visibility = if (downloadedMode) View.GONE else View.VISIBLE
    }

    private fun updateTabs() {
        downloadedTab.text = "已下载 (${downloads.size})"
    }

    private fun updateControls() {
        val searchMode = !downloadedMode
        input.isEnabled = !busy && searchMode
        list.isEnabled = !busy
        searchButton.isEnabled = !busy && searchMode
        searchTab.isEnabled = !busy
        downloadedTab.isEnabled = !busy
        moreButton.isEnabled = !busy && searchMode && hasMore
        clearButton.isEnabled = !busy && BilibiliLocalSkin.artwork != null
        partsButton.isEnabled = !busy
    }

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
            // 1. Cover stored with the skin. 2. Old skin: build a stand-in from
            // its header artwork. 3. Poster URL kept in the index.
            BilibiliSkinLibrary.coverBytes(owner, row.key)?.takeIf { it.isNotEmpty() }?.let { return it }
            BilibiliSkinLibrary.artworkCover(owner, row.key)?.let { return it }
        }
        for (address in listOfNotNull(row.cover, row.fallback).distinct().filter { it.isNotBlank() }) {
            cachedOrDownload(address)?.let { return it }
        }
        return null
    }

    private fun coverBitmap(row: Row): Bitmap? = coverBytes(row)?.let {
        BilibiliSkinLibrary.decodeCover(it)
    }

    private fun loadCover(row: Row, image: ImageView, tag: String) {
        if (failed.contains(tag)) return
        val hasSource = row.localCover || listOfNotNull(row.cover, row.fallback)
            .any { it.isNotBlank() }
        if (!hasSource || !inFlight.add(tag)) return
        scope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) { runCatching { coverBitmap(row) }.getOrNull() }
                if (bitmap != null) covers.put(tag, bitmap) else failed.add(tag)
                if (image.tag == tag) image.setImageBitmap(bitmap)
            } finally {
                inFlight.remove(tag)
            }
        }
    }

    private fun rowView() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(6), 0, dp(6))
        addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.argb(32, 128, 128, 128))
        }, LinearLayout.LayoutParams(dp(76), dp(56)).apply { rightMargin = dp(12) })
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(context).apply { textSize = 16f })
        texts.addView(TextView(context).apply { textSize = 12f; alpha = 0.7f })
        addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private inner class CoverAdapter(val rows: MutableList<Row>) : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int): Row = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView as? LinearLayout ?: rowView()
            val image = view.getChildAt(0) as ImageView
            val texts = view.getChildAt(1) as LinearLayout
            val title = texts.getChildAt(0) as TextView
            val badge = texts.getChildAt(1) as TextView
            val row = rows[position]
            title.text = row.name
            badge.text = row.badge
            badge.visibility = if (row.badge.isEmpty()) View.GONE else View.VISIBLE
            val tag = coverTag(row)
            image.tag = tag
            val cached = covers.get(tag)
            if (cached != null) image.setImageBitmap(cached) else {
                image.setImageBitmap(null)
                loadCover(row, image, tag)
            }
            return view
        }
    }

    private fun currentSkin() = BilibiliLocalSkin.artwork?.let { "当前皮肤 · ${it.name}" } ?: "当前使用默认皮肤"
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
    private fun weighted() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    companion object {
        private fun pageTheme(activity: Activity): Int = if (activity.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) android.R.style.Theme_Material_NoActionBar
            else android.R.style.Theme_Material_Light_NoActionBar
    }
}
