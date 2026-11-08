package io.github.offlineglass.hook.adapters.netease

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Canvas
import android.util.TypedValue
import android.view.View
import java.lang.ref.WeakReference

/** Compose native text over the real window/background scene BEFORE MeloX blurs
 * it. Blurring transparent glyphs alone leaves the sharp original text visible
 * through their transparent pixels; opaque artwork concealed that missing step.
 */
internal class NeteaseBackdropScene(activity: Activity, private val native: View) {
    private val activityRef = WeakReference(activity)
    private val attribute = TypedValue()
    private val origin = IntArray(2)
    private val location = IntArray(2)

    fun drawBackground(canvas: Canvas) {
        val activity = activityRef.get() ?: return
        val dark = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val fallback = if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        val background = if (activity.theme.resolveAttribute(android.R.attr.colorBackground, attribute, true) &&
            attribute.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT
        ) attribute.data else fallback
        // A window scene must be opaque even if its theme attribute is transparent.
        canvas.drawColor(background or 0xFF000000.toInt())

        native.getLocationInWindow(origin)
        val ancestors = ArrayList<View>()
        var view = native.parent as? View
        while (view != null) {
            ancestors += view
            view = view.parent as? View
        }
        // These are only ancestor DRAWABLES. Never draw their child tree: it
        // includes the glass sibling and would introduce recursive sampling.
        for (ancestor in ancestors.asReversed()) {
            val drawable = ancestor.background ?: continue
            if (ancestor.width <= 0 || ancestor.height <= 0) continue
            ancestor.getLocationInWindow(location)
            val checkpoint = canvas.save()
            val oldBounds = drawable.copyBounds()
            try {
                canvas.translate((location[0] - origin[0]).toFloat(), (location[1] - origin[1]).toFloat())
                drawable.setBounds(0, 0, ancestor.width, ancestor.height)
                drawable.draw(canvas)
            } finally {
                drawable.bounds = oldBounds
                canvas.restoreToCount(checkpoint)
            }
        }
    }
}
