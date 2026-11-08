package io.github.offlineglass.rendering

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.offlineglass.config.GlassConfig

/** Regression fixture: native Views behind fixed parent icon clips, without Xposed. */
class ViewportGlassNativeMotionActivity : Activity() {
    private lateinit var glass: NativeViewportGlass
    private lateinit var icons: List<View>
    private var gestureRevision = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        fun dp(n: Int) = (n * d).toInt()
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF34343C.toInt()) }
        root.addView(TextView(this).apply {
            text = "Original Sketch interaction source\nOriginal X/Y deformation and two springs."
            setTextColor(Color.WHITE)
            textSize = 17f
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(-1, dp(100), Gravity.TOP).apply { topMargin = dp(32) })
        val header = FrameLayout(this)
        val cachedActions = object : FrameLayout(this) {
            override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
                val saved = canvas.save()
                try {
                    // Reproduce a native toolbar that clips each icon in dispatchDraw,
                    // independently of clipChildren/clipBounds/clipToOutline properties.
                    if (intent.getBooleanExtra("clip_icons", false))
                        canvas.clipRect(child.left, child.top, child.right, child.bottom)
                    return super.drawChild(canvas, child, drawingTime)
                } finally { canvas.restoreToCount(saved) }
            }
        }
        header.addView(cachedActions, FrameLayout.LayoutParams(-1, -1))
        fun glyph(red: Boolean) = object : Drawable() {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun draw(canvas: Canvas) {
                val cx = bounds.exactCenterX()
                val cy = bounds.exactCenterY()
                if (red) {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.RED
                    canvas.drawCircle(cx, cy, dp(14).toFloat(), paint)
                }
                paint.color = Color.WHITE
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(2).toFloat()
                if (red) {
                    canvas.drawLine(cx - dp(7), cy, cx + dp(7), cy, paint)
                    canvas.drawLine(cx, cy - dp(7), cx, cy + dp(7), paint)
                } else {
                    canvas.drawCircle(cx - dp(2), cy - dp(2), dp(9).toFloat(), paint)
                    canvas.drawLine(cx + dp(5), cy + dp(5), cx + dp(12), cy + dp(12), paint)
                }
            }
            override fun setAlpha(alpha: Int) = Unit
            override fun setColorFilter(colorFilter: ColorFilter?) = Unit
            @Deprecated("Deprecated in Android")
            override fun getOpacity() = PixelFormat.TRANSLUCENT
            override fun getIntrinsicWidth() = dp(40)
            override fun getIntrinsicHeight() = dp(40)
        }
        val search = ImageView(this).apply { setImageDrawable(glyph(false)); isClickable = true }
        val publish = View(this).apply { background = glyph(true); isClickable = true }
        search.setOnClickListener { android.util.Log.i("LiquidTabNativeMotion", "native search click PASS") }
        publish.setOnClickListener { android.util.Log.i("LiquidTabNativeMotion", "native publish click PASS") }
        cachedActions.addView(search, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER_VERTICAL or Gravity.LEFT).apply { leftMargin = dp(20) })
        cachedActions.addView(publish, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER_VERTICAL or Gravity.RIGHT).apply { rightMargin = dp(20) })
        icons = listOf(search, publish)
        glass = NativeViewportGlass(header).apply {
            useOriginalSketchMotion = true
            setMotionContent(icons, animateWholeView = true)
        }
        header.background = glass
        root.addView(header, FrameLayout.LayoutParams(dp(200), dp(48), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(200) })
        header.viewTreeObserver.addOnPreDrawListener {
            glass.update(GlassConfig(backdropCapture = false), true, null)
            true
        }
        setContentView(root)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) gestureRevision++
        ViewportGlassTouches.observe(window.decorView, event)
        if (event.actionMasked == MotionEvent.ACTION_MOVE && glass.motionActive) {
            check(icons.all { it.alpha == 1f && it.animation != null })
            check(icons.all { it.translationX == 0f && it.translationY == 0f && it.scaleX == 1f && it.scaleY == 1f })
            android.util.Log.i("LiquidTabNativeMotion", "original Sketch motion active; native alpha and properties unchanged PASS")
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            val releasedRevision = gestureRevision
            window.decorView.postDelayed({
                if (releasedRevision != gestureRevision) return@postDelayed
                check(!glass.motionActive && icons.all { it.alpha == 1f && it.animation == null })
                android.util.Log.i("LiquidTabNativeMotion", "native icon alpha restored PASS")
            }, 1000L)
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onDestroy() { gestureRevision++; glass.release(); super.onDestroy() }
}
