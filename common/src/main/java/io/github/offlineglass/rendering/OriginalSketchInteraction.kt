package io.github.offlineglass.rendering

import android.animation.ValueAnimator
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.zeaze.tianyinwallpaper.catalog.utils.InteractiveHighlight
import io.github.offlineglass.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Only bridges native window events and the unchanged Sketch Compose implementation. */
internal class OriginalSketchInteraction(
    private val target: View,
    private val onBegin: (Float, Float) -> Unit,
    private val onEnd: () -> Unit,
    private val onFrame: (Float, Float, Float, Float, Float, Float, Float) -> Unit,
) {
    private class Owner : LifecycleOwner, SavedStateRegistryOwner {
        val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
        init {
            saved.performAttach(); saved.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }
    }

    private val owner = Owner()
    private val durationScale = object : MotionDurationScale {
        override val scaleFactor: Float get() = ValueAnimator.getDurationScale()
    }
    private val scope = CoroutineScope(AndroidUiDispatcher.Main + SupervisorJob() + durationScale)
    private val recomposer = Recomposer(scope.coroutineContext)
    private val box = Rect()
    private val screen = IntArray(2)
    private val rootPosition = IntArray(2)
    private val overlayRoot = target.rootView as ViewGroup
    private var receiving = false
    private var released = false
    private val host: ComposeView

    init {
        val module = target.context.createPackageContext(BuildConfig.APPLICATION_ID, Context.CONTEXT_IGNORE_SECURITY)
        val context = object : ContextWrapper(target.context) {
            override fun getResources() = module.resources
            override fun getAssets() = module.assets
            override fun getClassLoader() = OriginalSketchInteraction::class.java.classLoader!!
        }
        host = ComposeView(context).apply {
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setParentCompositionContext(recomposer)
            setContent {
                val animationScope = rememberCoroutineScope()
                val highlight = remember(animationScope) { InteractiveHighlight(animationScope) }
                // This empty host renders no replacement icons or glass. Its modifier
                // executes the original gesture/Animatable/graphicsLayer code.
                Box(Modifier.fillMaxSize().graphicsLayer {
                    applyOriginalSketchButtonMotion(highlight)
                    if (BuildConfig.DEBUG) android.util.Log.d("LiquidTabSketchMotion",
                        "press=${highlight.pressProgress} sx=$scaleX sy=$scaleY dx=$translationX dy=$translationY")
                    onFrame(highlight.pressProgress, highlight.offset.x, highlight.offset.y,
                        scaleX, scaleY, translationX, translationY)
                }.then(highlight.gestureModifier))
            }
        }
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        overlayRoot.overlay.add(host)
    }

    fun layout(bounds: Rect) {
        if (released || bounds.isEmpty) return
        target.getLocationInWindow(screen)
        overlayRoot.getLocationInWindow(rootPosition)
        val left = screen[0] - rootPosition[0] + bounds.left
        val top = screen[1] - rootPosition[1] + bounds.top
        if (box == bounds && host.left == left && host.top == top) return
        box.set(bounds)
        host.measure(View.MeasureSpec.makeMeasureSpec(box.width(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(box.height(), View.MeasureSpec.EXACTLY))
        host.layout(left, top, left + box.width(), top + box.height())
    }

    fun observe(event: MotionEvent) {
        if (released || box.isEmpty) return
        target.getLocationOnScreen(screen)
        val x = event.rawX - screen[0]
        val y = event.rawY - screen[1]
        if (BuildConfig.DEBUG && event.actionMasked == MotionEvent.ACTION_DOWN)
            android.util.Log.d("LiquidTabSketchMotion", "down=($x,$y) bounds=$box host=(${host.left},${host.top},${host.width},${host.height})")
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (!box.contains(x.toInt(), y.toInt())) return
            receiving = true
            onBegin(x, y)
        }
        if (!receiving) return
        val local = MotionEvent.obtain(event)
        try {
            local.offsetLocation(event.rawX - event.x - screen[0] - box.left,
                event.rawY - event.y - screen[1] - box.top)
            host.dispatchTouchEvent(local)
        } finally { local.recycle() }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            receiving = false
            onEnd()
        }
    }

    fun cancel() {
        if (!receiving) return
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        try { host.dispatchTouchEvent(event) } finally { event.recycle() }
        receiving = false
        onEnd()
    }

    fun release() {
        if (released) return
        cancel(); released = true
        host.disposeComposition()
        overlayRoot.overlay.remove(host)
        owner.registry.currentState = Lifecycle.State.DESTROYED
        recomposer.cancel(); scope.cancel()
    }
}
