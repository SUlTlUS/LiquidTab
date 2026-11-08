package io.github.offlineglass.rendering

import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.offlineglass.hook.BloomTiltTracker

/** Subscribe as soon as the chrome is visible, without waiting for a later draw or resume. */
@Composable
internal fun rememberBloomTiltSignal(): State<Int> {
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val generation = remember(view) { mutableIntStateOf(0) }
    DisposableEffect(view, lifecycle) {
        var registered = false
        fun sync() {
            val wanted = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                view.isAttachedToWindow && view.isShown && view.windowVisibility == View.VISIBLE
            if (wanted == registered) return
            registered = wanted
            if (wanted) BloomTiltTracker.register(view) { generation.intValue++ }
            else BloomTiltTracker.unregister(view)
        }
        val lifecycleObserver = LifecycleEventObserver { _, _ -> sync() }
        val preDraw = ViewTreeObserver.OnPreDrawListener { sync(); true }
        val attach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = sync()
            override fun onViewDetachedFromWindow(v: View) = sync()
        }
        lifecycle.addObserver(lifecycleObserver)
        view.addOnAttachStateChangeListener(attach)
        val tree = view.viewTreeObserver
        tree.addOnPreDrawListener(preDraw)
        sync()
        onDispose {
            lifecycle.removeObserver(lifecycleObserver)
            view.removeOnAttachStateChangeListener(attach)
            if (tree.isAlive) tree.removeOnPreDrawListener(preDraw)
            if (view.viewTreeObserver !== tree && view.viewTreeObserver.isAlive) {
                view.viewTreeObserver.removeOnPreDrawListener(preDraw)
            }
            if (registered) BloomTiltTracker.unregister(view)
        }
    }
    return generation
}
