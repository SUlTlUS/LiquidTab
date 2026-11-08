package io.github.offlineglass.rendering

import android.view.MotionEvent
import android.view.View
import java.util.WeakHashMap

/** UI-thread registry. Weak keys cannot retain an Activity after its adapter disappears. */
internal object ViewportGlassTouches {
    private val surfaces = WeakHashMap<NativeViewportGlass, Unit>()

    fun register(glass: NativeViewportGlass) { surfaces[glass] = Unit }
    fun unregister(glass: NativeViewportGlass) { surfaces.remove(glass) }

    fun observe(root: View, event: MotionEvent) {
        surfaces.keys.toList().forEach { it.observeTouch(root, event) }
    }
}
