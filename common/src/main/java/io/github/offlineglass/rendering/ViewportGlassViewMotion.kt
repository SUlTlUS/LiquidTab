package io.github.offlineglass.rendering

import android.graphics.Matrix
import android.view.View
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import android.view.animation.Transformation

/** Native visual-only animation, leaving layout and original hit regions intact. */
internal class ViewportGlassViewMotion(private val transform: (View, Matrix) -> Unit) {
    private class Entry(val previous: Animation?, val motion: Animation)
    private val entries = LinkedHashMap<View, Entry>()

    fun update(views: List<View>, active: Boolean) {
        if (!active) { release(); return }
        views.forEach { view ->
            val current = entries[view]
            if (current != null && view.animation === current.motion) return@forEach
            val previous = view.animation
            val previousTransform = Transformation()
            val motion = object : Animation() {
                init { duration = Long.MAX_VALUE }
                override fun applyTransformation(interpolatedTime: Float, t: Transformation) {
                    transform(view, t.matrix)
                    previous?.let {
                        previousTransform.clear()
                        it.getTransformation(AnimationUtils.currentAnimationTimeMillis(), previousTransform)
                        t.compose(previousTransform)
                    }
                }
            }
            entries[view] = Entry(previous, motion)
            view.startAnimation(motion)
        }
    }

    fun release() {
        entries.forEach { (view, entry) ->
            if (view.animation === entry.motion) {
                view.clearAnimation()
                view.animation = entry.previous
                (view.parent as? View)?.invalidate()
            }
        }
        entries.clear()
    }
}
