package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.util.TypedValue
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.TextView
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.lang.reflect.Proxy
import java.util.concurrent.Executors

/**
 * Displays a skin's mine-page video using Bilibili's host IjkMediaPlayer first
 * and swapping to a fresh TextureView backed by platform MediaPlayer if
 * IjkMediaPlayer is unavailable, obfuscated, errors out, or stalls.
 *
 * Player release runs off the main thread after detaching the Surface so fast
 * list scrolling never stalls or deadlocks on native decoder teardown.
 */
internal class BilibiliHostVideoPreviewView(
    context: Context,
    private val hostClassLoader: ClassLoader,
) : FrameLayout(context) {
    private var currentPath: String? = null
    private var paused = false
    private var scrolling = false
    private var startDelayMs = 150L
    private var onFrameReady: (() -> Unit)? = null

    private var activeTextureView: TextureView? = null
    private var surface: Surface? = null
    private var ijkPlayer: Any? = null
    private var platformPlayer: MediaPlayer? = null
    private var videoWidth = 0
    private var videoHeight = 0
    private var hasRenderedFrame = false
    private var pendingStartToken: Runnable? = null
    private var watchdogToken: Runnable? = null
    private var statusView: TextView? = null

    fun setOnFrameReadyListener(listener: (() -> Unit)?) {
        onFrameReady = listener
    }

    fun setStartDelayMs(delayMs: Long) {
        startDelayMs = delayMs.coerceAtLeast(0L)
    }

    fun setScrolling(inProgress: Boolean) {
        if (scrolling == inProgress) return
        scrolling = inProgress
        if (!inProgress && !paused && currentPath != null && activeTextureView == null && isAttachedToWindow) {
            scheduleStart(useIjkFirst = true)
        }
    }

    fun setPaused(pause: Boolean) {
        if (paused == pause) return
        paused = pause
        if (pause) {
            releasePlayer()
        } else if (currentPath != null && isAttachedToWindow && !scrolling) {
            scheduleStart(useIjkFirst = true)
        }
    }

    fun setVideoPath(path: String) {
        val cleanPath = path.removePrefix("file://")
        if (currentPath == cleanPath && (ijkPlayer != null || platformPlayer != null || pendingStartToken != null)) return
        currentPath = cleanPath
        if (!paused && isAttachedToWindow && !scrolling) {
            scheduleStart(useIjkFirst = true)
        }
    }

    fun releasePlayer() {
        pendingStartToken?.let { removeCallbacks(it) }
        pendingStartToken = null
        watchdogToken?.let { removeCallbacks(it) }
        watchdogToken = null

        val oldIjk = ijkPlayer
        ijkPlayer = null
        val oldPlatform = platformPlayer
        platformPlayer = null
        val oldSurface = surface
        surface = null

        // Do NOT mutate ViewGroup children (removeAllViews) here: releasePlayer() is called
        // synchronously from onDetachedFromWindow() / onSurfaceTextureDestroyed() during
        // ViewGroup.dispatchDetachedFromWindow(), where modifying mChildren crashes.
        activeTextureView?.surfaceTextureListener = null
        activeTextureView = null
        videoWidth = 0
        videoHeight = 0
        hasRenderedFrame = false

        oldIjk?.let { player ->
            val clazz = player.javaClass
            runCatching { clazz.getMethod("setSurface", Surface::class.java).invoke(player, null) }
            clearIjkListener(clazz, player, "setOnPreparedListener")
            clearIjkListener(clazz, player, "setOnVideoSizeChangedListener")
            clearIjkListener(clazz, player, "setOnCompletionListener")
            clearIjkListener(clazz, player, "setOnErrorListener")
        }
        oldPlatform?.let { player ->
            runCatching { player.setOnPreparedListener(null) }
            runCatching { player.setOnVideoSizeChangedListener(null) }
            runCatching { player.setOnErrorListener(null) }
            runCatching { player.setSurface(null) }
        }
        // Release the Surface synchronously before onSurfaceTextureDestroyed returns true.
        runCatching { oldSurface?.release() }

        if (oldIjk != null || oldPlatform != null) {
            releaseExecutor.execute {
                oldIjk?.let { player ->
                    runCatching { player.javaClass.getMethod("release").invoke(player) }
                }
                oldPlatform?.let { player ->
                    runCatching { player.release() }
                }
            }
        }
    }

    private fun clearIjkListener(playerClass: Class<*>, player: Any, setterName: String) {
        runCatching {
            playerClass.methods.firstOrNull { it.name == setterName && it.parameterCount == 1 }
                ?.invoke(player, null)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!paused && !scrolling && currentPath != null && activeTextureView == null) {
            scheduleStart(useIjkFirst = true)
        }
    }

    override fun onDetachedFromWindow() {
        releasePlayer()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyFitTransform()
    }

    private fun scheduleStart(useIjkFirst: Boolean) {
        pendingStartToken?.let { removeCallbacks(it) }
        val token = Runnable {
            pendingStartToken = null
            if (!paused && !scrolling && isAttachedToWindow && currentPath != null) {
                startFreshSurface(useIjkFirst = useIjkFirst)
            }
        }
        pendingStartToken = token
        if (startDelayMs == 0L) {
            post(token)
        } else {
            postDelayed(token, startDelayMs)
        }
    }

    private fun startFreshSurface(useIjkFirst: Boolean) {
        if (!isAttachedToWindow || paused) return
        val path = currentPath ?: return
        val file = File(path)
        if (!file.isFile || file.length() <= 0L) {
            showStatus("视频文件不存在或为空")
            return
        }
        releasePlayer()
        removeAllViews()
        statusView = null
        val textureView = TextureView(context).apply {
            isOpaque = false
        }
        activeTextureView = textureView
        addView(textureView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                if (!isAttachedToWindow || activeTextureView !== textureView || paused) return
                val outputSurface = Surface(st).also { surface = it }
                if (!useIjkFirst || !startHostIjkPlayer(textureView, path, outputSurface)) {
                    startPlatformPlayer(textureView, path, outputSurface)
                }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                if (activeTextureView === textureView) applyFitTransform()
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                if (activeTextureView === textureView) releasePlayer()
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                if (activeTextureView !== textureView) return
                if (!hasRenderedFrame) {
                    hasRenderedFrame = true
                    watchdogToken?.let { removeCallbacks(it) }
                    watchdogToken = null
                    onFrameReady?.invoke()
                }
            }
        }
    }

    private fun startHostIjkPlayer(
        textureView: TextureView,
        path: String,
        outputSurface: Surface,
    ): Boolean {
        val playerClass = runCatching {
            Class.forName(BilibiliMineLoopContract.IJK_PLAYER, false, hostClassLoader)
        }.getOrNull() ?: return false
        val preparedSetter = playerClass.methods.firstOrNull {
            it.name == "setOnPreparedListener" && it.parameterCount == 1
        } ?: return false
        return runCatching {
            val player = playerClass.getDeclaredConstructor().newInstance()
            ijkPlayer = player
            runCatching {
                val setOption = playerClass.getMethod(
                    "setOption",
                    Int::class.javaPrimitiveType,
                    String::class.java,
                    Long::class.javaPrimitiveType,
                )
                setOption.invoke(player, BilibiliMineLoopContract.OPT_CATEGORY_PLAYER,
                    BilibiliMineLoopContract.PREVIEW_TAG_OPTION, 1L)
                setOption.invoke(player, BilibiliMineLoopContract.OPT_CATEGORY_PLAYER, "start-on-prepared", 1L)
                BilibiliMineLoopContract.STEADY_PLAYER_OPTIONS.forEach { (name, value) ->
                    setOption.invoke(player, BilibiliMineLoopContract.OPT_CATEGORY_PLAYER, name, value)
                }
            }
            runCatching {
                playerClass.getMethod("setVolume", Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
                    .invoke(player, 0f, 0f)
            }
            runCatching {
                playerClass.getMethod("setLooping", Boolean::class.javaPrimitiveType)
                    .invoke(player, true)
            }
            val startMethod = playerClass.getMethod("start")
            val seekMethod = runCatching {
                playerClass.getMethod("seekTo", Long::class.javaPrimitiveType)
            }.getOrNull()
            val getW = runCatching { playerClass.getMethod("getVideoWidth") }.getOrNull()
            val getH = runCatching { playerClass.getMethod("getVideoHeight") }.getOrNull()

            preparedSetter.invoke(
                player,
                createProxy(preparedSetter.parameterTypes[0]) { _, _, _ ->
                    post {
                        if (ijkPlayer === player && activeTextureView === textureView) {
                            videoWidth = runCatching { (getW?.invoke(player) as? Int) ?: 0 }.getOrDefault(0)
                            videoHeight = runCatching { (getH?.invoke(player) as? Int) ?: 0 }.getOrDefault(0)
                            applyFitTransform()
                            runCatching { startMethod.invoke(player) }
                                .onFailure { BilibiliLog.i("ijk start failed: $it") }
                        }
                    }
                    null
                },
            )

            playerClass.methods.firstOrNull {
                it.name == "setOnVideoSizeChangedListener" && it.parameterCount == 1
            }?.let { setter ->
                val proxy = createProxy(setter.parameterTypes[0]) { _, _, args ->
                    val w = args?.getOrNull(1) as? Int ?: 0
                    val h = args?.getOrNull(2) as? Int ?: 0
                    if (w > 0 && h > 0) {
                        post {
                            if (ijkPlayer === player && activeTextureView === textureView) {
                                videoWidth = w
                                videoHeight = h
                                applyFitTransform()
                            }
                        }
                    }
                    null
                }
                setter.invoke(player, proxy)
            }

            playerClass.methods.firstOrNull {
                it.name == "setOnCompletionListener" && it.parameterCount == 1
            }?.let { setter ->
                val proxy = createProxy(setter.parameterTypes[0]) { _, _, _ ->
                    post {
                        if (ijkPlayer === player && activeTextureView === textureView) {
                            runCatching {
                                seekMethod?.invoke(player, 0L)
                                startMethod.invoke(player)
                            }
                        }
                    }
                    null
                }
                setter.invoke(player, proxy)
            }

            playerClass.methods.firstOrNull {
                it.name == "setOnErrorListener" && it.parameterCount == 1
            }?.let { setter ->
                val proxy = createProxy(setter.parameterTypes[0]) { _, _, args ->
                    BilibiliLog.i("ijk async error: what=${args?.getOrNull(1)} extra=${args?.getOrNull(2)}")
                    post {
                        if (ijkPlayer === player && !paused && currentPath == path) {
                            startFreshSurface(useIjkFirst = false)
                        }
                    }
                    true
                }
                setter.invoke(player, proxy)
            }

            setIjkDataSource(playerClass, player, path)
            playerClass.getMethod("setSurface", Surface::class.java).invoke(player, outputSurface)
            playerClass.getMethod("prepareAsync").invoke(player)

            val watchdog = Runnable {
                if (ijkPlayer === player && !hasRenderedFrame && !paused && currentPath == path) {
                    BilibiliLog.i("ijk timed out before first frame, swapping to platform MediaPlayer")
                    startFreshSurface(useIjkFirst = false)
                }
            }
            watchdogToken = watchdog
            postDelayed(watchdog, 900L)
            true
        }.onFailure {
            BilibiliLog.i("ijk setup failed, falling back to MediaPlayer: $it")
            ijkPlayer = null
            releaseExecutor.execute {
                // Any partially initialized instance is discarded cleanly off the main thread.
            }
        }.getOrDefault(false)
    }

    private fun setIjkDataSource(playerClass: Class<*>, player: Any, path: String) {
        val byPath = runCatching {
            playerClass.getMethod("setDataSource", String::class.java).invoke(player, path)
        }
        if (byPath.isSuccess) return
        val byFileUri = runCatching {
            playerClass.getMethod("setDataSource", String::class.java).invoke(player, "file://$path")
        }
        if (byFileUri.isSuccess) return
        val byContextUri = runCatching {
            playerClass.getMethod("setDataSource", Context::class.java, Uri::class.java)
                .invoke(player, context, Uri.fromFile(File(path)))
        }
        if (byContextUri.isSuccess) return
        val byFd = runCatching {
            FileInputStream(File(path)).use { fis ->
                playerClass.getMethod("setDataSource", FileDescriptor::class.java).invoke(player, fis.fd)
            }
        }
        if (byFd.isSuccess) return
        byPath.getOrThrow()
    }

    private fun createProxy(
        listenerType: Class<*>,
        handler: (proxy: Any, methodName: String, args: Array<Any?>?) -> Any?,
    ): Any = Proxy.newProxyInstance(hostClassLoader, arrayOf(listenerType)) { proxy, method, args ->
        when (method.name) {
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> listenerType.name
            else -> handler(proxy, method.name, args)
        }
    }

    private fun startPlatformPlayer(
        textureView: TextureView,
        path: String,
        outputSurface: Surface,
    ) {
        runCatching {
            val player = MediaPlayer()
            platformPlayer = player
            FileInputStream(File(path)).use { fis ->
                player.setDataSource(fis.fd)
            }
            player.setSurface(outputSurface)
            player.isLooping = true
            player.setVolume(0f, 0f)
            player.setOnVideoSizeChangedListener { _, w, h ->
                if (w > 0 && h > 0) {
                    post {
                        if (platformPlayer === player && activeTextureView === textureView) {
                            videoWidth = w
                            videoHeight = h
                            applyFitTransform()
                        }
                    }
                }
            }
            player.setOnPreparedListener {
                post {
                    if (platformPlayer === player && activeTextureView === textureView) {
                        videoWidth = it.videoWidth
                        videoHeight = it.videoHeight
                        applyFitTransform()
                        runCatching { it.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT) }
                        runCatching { it.start() }
                            .onFailure { err -> showStatus("视频启动失败: ${err.javaClass.simpleName}") }
                    }
                }
            }
            player.setOnErrorListener { _, what, extra ->
                post { showStatus("视频解码失败 ($what/$extra)") }
                true
            }
            player.prepareAsync()
        }.onFailure {
            BilibiliLog.i("platform MediaPlayer failed: $it")
            showStatus("视频加载失败: ${it.javaClass.simpleName}")
        }
    }

    private fun showStatus(message: String) {
        val label = statusView ?: TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            val padH = (10 * resources.displayMetrics.density).toInt()
            val padV = (5 * resources.displayMetrics.density).toInt()
            setPadding(padH, padV, padH, padV)
            gravity = Gravity.CENTER
        }.also { tv ->
            statusView = tv
            addView(
                tv,
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
            )
        }
        label.text = message
    }

    private fun applyFitTransform() {
        val textureView = activeTextureView ?: return
        val viewW = textureView.width.toFloat().takeIf { it > 0f } ?: width.toFloat()
        val viewH = textureView.height.toFloat().takeIf { it > 0f } ?: height.toFloat()
        val vw = videoWidth.toFloat()
        val vh = videoHeight.toFloat()
        if (viewW <= 0f || viewH <= 0f || vw <= 0f || vh <= 0f) return
        val scale = minOf(viewW / vw, viewH / vh)
        val matrix = Matrix()
        matrix.setScale(vw * scale / viewW, vh * scale / viewH, viewW / 2f, viewH / 2f)
        textureView.setTransform(matrix)
    }

    companion object {
        private val releaseExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "LiquidTab-VideoRelease").apply { isDaemon = true }
        }

        data class VideoMetadata(
            val widthPx: Int,
            val heightPx: Int,
            val firstFrame: Bitmap?,
        )

        fun probe(path: String): VideoMetadata? {
            val file = File(path.removePrefix("file://"))
            if (!file.isFile || file.length() <= 0L) return null
            val retriever = MediaMetadataRetriever()
            return try {
                FileInputStream(file).use { fis ->
                    retriever.setDataSource(fis.fd)
                }
                val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                    ?: frame?.width ?: 0
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                    ?: frame?.height ?: 0
                VideoMetadata(widthPx = w, heightPx = h, firstFrame = frame)
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }
}
