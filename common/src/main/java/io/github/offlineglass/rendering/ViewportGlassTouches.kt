package io.github.offlineglass.rendering

import android.view.MotionEvent
import android.view.View
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** UI-thread registry. Weak keys cannot retain an Activity after its adapter disappears. */
internal object ViewportGlassTouches {
    private val surfaces = WeakHashMap<NativeViewportGlass, Unit>()
    // Nested Activity.dispatchTouchEvent hooks can see the same live event.
    // Comparing just its reference is unsafe: Android recycles MotionEvents
    // and may reuse that *same object* for a later MOVE or UP. Losing UP
    // leaves Sketch's press/drag animation permanently active.
    private var lastEvent: WeakReference<MotionEvent>? = null
    private var lastRoot: WeakReference<View>? = null
    private var lastStamp: EventStamp? = null

    private data class EventStamp(
        val downTime: Long,
        val eventTimeNanos: Long,
        val action: Int,
        val pointers: Int,
        val rawX: Float,
        val rawY: Float,
    )

    fun register(glass: NativeViewportGlass) { surfaces[glass] = Unit }
    fun unregister(glass: NativeViewportGlass) { surfaces.remove(glass) }

    fun observe(root: View, event: MotionEvent) {
        if (surfaces.isEmpty()) return
        val stamp = EventStamp(event.downTime, event.eventTimeNanos,
            event.action, event.pointerCount, event.rawX, event.rawY)
        if (lastEvent?.get() === event && lastRoot?.get() === root && lastStamp == stamp) return
        if (lastEvent?.get() !== event) lastEvent = WeakReference(event)
        if (lastRoot?.get() !== root) lastRoot = WeakReference(root)
        lastStamp = stamp
        surfaces.keys.toList().forEach { it.observeTouch(root, event) }
    }
}
