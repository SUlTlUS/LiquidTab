package io.github.offlineglass.rendering

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RenderNode
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.LocalSettings

/** Debug-only GPU acceptance fixture. The sampled page and headers are siblings. */
class ViewportGlassPreviewActivity : Activity() {
    private val glasses = ArrayList<NativeViewportGlass>()
    private val motionSamples = ArrayList<Pair<View, NativeViewportGlass>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        verifyClipLeases()
        val dark = intent.getBooleanExtra("dark", false)
        val d = resources.displayMetrics.density
        fun dp(value: Int) = (value * d).toInt()
        val root = FrameLayout(this).apply { setBackgroundColor(if (dark) Color.BLACK else Color.WHITE) }
        val page = object : View(this) {
            init { minimumHeight = dp(6000) }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas: Canvas) {
                for (row in 0 until 100) {
                    val y = dp(row * 60).toFloat()
                    paint.color = Color.HSVToColor(floatArrayOf((row * 31f) % 360f, 0.65f, if (dark) 0.55f else 0.95f))
                    canvas.drawRect(0f, y, width.toFloat(), y + dp(60), paint)
                    paint.color = if (dark) Color.WHITE else Color.BLACK
                    paint.textSize = dp(22).toFloat()
                    canvas.drawText("SCROLL $row  |  0123456789", dp(16).toFloat(), y + dp(38), paint)
                    for (col in 0 until 12) {
                        paint.color = if ((col + row) % 2 == 0) 0x88FFFFFF.toInt() else 0x66000000
                        canvas.drawRect(dp(col * 32).toFloat(), y, dp(col * 32 + 8).toFloat(), y + dp(60), paint)
                    }
                }
            }
        }
        val scroll = ScrollView(this).apply {
            addView(page, FrameLayout.LayoutParams(-1, dp(6000)))
        }
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        val recording = RenderNode("SketchPreviewPageOnly")
        val config = GlassConfig(
            topGlass = LocalSettings.snapshot(this).glass.topGlass.let { value ->
                if (intent.hasExtra("style")) value.copy(style = io.github.offlineglass.config.TopBarStyle.fromValue(
                    intent.getIntExtra("style", value.style.value))) else value
            },
            liquidGlassEnabled = intent.getBooleanExtra("liquid", true),
            solidBarEnabled = intent.getBooleanExtra("solid", false),
            outlineEnabled = intent.getBooleanExtra("outline", true),
        )
        val source = object : View(this) {
            override fun onDraw(canvas: Canvas) {
                recording.setPosition(0, 0, scroll.width, scroll.height)
                val recordedCanvas = recording.beginRecording()
                try {
                    recordedCanvas.translate(-scroll.scrollX.toFloat(), -scroll.scrollY.toFloat())
                    page.draw(recordedCanvas)
                } finally { recording.endRecording() }
            }
        }
        // Records only the ScrollView; neither glass nor this recorder is in its subtree.
        root.addView(source, FrameLayout.LayoutParams(-1, -1))
        fun header(label: String, top: Int, width: Int, radius: Float? = null) {
            val text = object : TextView(this) {
                override fun onDraw(canvas: Canvas) {
                    ViewportGlassContent.draw(this, canvas) { super.onDraw(canvas) }
                }
            }.apply {
                this.text = label
                gravity = Gravity.CENTER
                textSize = 17f
                setTextColor(if (dark) Color.WHITE else Color.BLACK)
                isClickable = true
                clipToOutline = true
            }
            val glass = NativeViewportGlass(text).apply {
                cornerRadiusDp = radius
                backdropBaseColor = if (dark) Color.BLACK else Color.WHITE
            }
            glasses += glass
            motionSamples += text to glass
            text.background = glass
            val container = FrameLayout(this).apply { clipChildren = true; clipToPadding = true }
            container.addView(text, FrameLayout.LayoutParams(-1, -1))
            root.addView(container, FrameLayout.LayoutParams(if (width < 0) width else dp(width), dp(48), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = dp(top)
                leftMargin = dp(12)
                rightMargin = dp(12)
            })
            text.viewTreeObserver.addOnPreDrawListener {
                glass.updateRecorded(config, dark, scroll, recording)
                true
            }
        }
        header("Sketch glass · scroll behind me", 16, -1)
        header("★ Native action", 80, 164)
        header("+", 144, 48)
        header("Input surface", 208, -1, 12f)
        scroll.setOnScrollChangeListener { _, _, _, _, _ ->
            source.invalidate()
            glasses.forEach { it.refreshBackdrop() }
        }
        setContentView(root)
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        ViewportGlassTouches.observe(window.decorView, event)
        if (event.actionMasked == android.view.MotionEvent.ACTION_MOVE) {
            motionSamples.filter { it.second.motionActive }.forEach { (view, _) ->
                generateSequence(view as View?) { it.parent as? View }.forEach {
                    check(!it.clipToOutline && it.clipBounds == null)
                    if (it is android.view.ViewGroup) check(!it.clipChildren && !it.clipToPadding)
                }
                android.util.Log.i("LiquidTabPreview", "active motion ancestor clips PASS")
            }
        }
        if (event.actionMasked == android.view.MotionEvent.ACTION_UP || event.actionMasked == android.view.MotionEvent.ACTION_CANCEL) {
            window.decorView.postDelayed({
                if (glasses.none { it.motionActive }) {
                    motionSamples.forEach { (view, _) ->
                        check(view.clipToOutline && (view.parent as android.view.ViewGroup).clipChildren)
                    }
                    android.util.Log.i("LiquidTabPreview", "released motion clips restored PASS")
                }
            }, 800L)
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onDestroy() {
        glasses.forEach { it.release() }
        super.onDestroy()
    }

    private fun verifyClipLeases() {
        val outer = FrameLayout(this).apply { clipChildren = true; clipToPadding = false; clipToOutline = true }
        val inner = View(this).apply { clipBounds = android.graphics.Rect(1, 2, 30, 40) }
        outer.addView(inner)
        val first = ViewportGlassClipLease()
        val second = ViewportGlassClipLease()
        first.acquire(listOf(inner)); second.acquire(listOf(inner))
        check(!outer.clipChildren && !outer.clipToOutline && inner.clipBounds == null)
        first.release()
        check(!outer.clipChildren && !outer.clipToOutline && inner.clipBounds == null)
        second.release()
        check(outer.clipChildren && !outer.clipToPadding && outer.clipToOutline)
        check(inner.clipBounds == android.graphics.Rect(1, 2, 30, 40))
        android.util.Log.i("LiquidTabPreview", "clip lease overlap/restore PASS")
    }
}
