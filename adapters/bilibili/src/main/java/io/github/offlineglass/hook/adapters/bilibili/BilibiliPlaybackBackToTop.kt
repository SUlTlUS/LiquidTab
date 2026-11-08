package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.offlineglass.config.GlassConfig
import java.util.WeakHashMap

/** 9.16.1 DetailScrollButtonService owns click, visibility and Top/Down state. */
internal class BilibiliPlaybackBackToTop(private val decor: View) {
    private val buttons = LinkedHashMap<View, Button>()

    fun update(config: GlassConfig, dark: Boolean, source: View) {
        buttons.keys.filter { !it.isAttachedToWindow || it.rootView !== decor }.toList().forEach {
            buttons.remove(it)?.restore()
        }
        roots.keys.toList().filter { it.isAttachedToWindow && it.rootView === decor }.forEach { root ->
            if (!root.isShown) return@forEach
            val button = buttons[root] ?: bind(root)?.also { buttons[root] = it } ?: return@forEach
            button.update(config, dark, source)
        }
    }

    private fun bind(root: View): Button? {
        val plate = root.findViewById<View>(root.biliId("button")) as? ImageView ?: return null
        val icon = root.findViewById<View>(root.biliId("icon")) as? ImageView ?: return null
        val label = root.findViewById<View>(root.biliId("text")) as? TextView ?: return null
        if (plate.width <= 0 || plate.height <= 0) return null
        return Button(plate, icon, label)
    }

    fun restore() { buttons.values.forEach { it.restore() }; buttons.clear() }

    private class Button(private val plate: ImageView, icon: View, label: View) {
        private var nativeImage = plate.drawable
        private var nativeBackground = plate.background
        private var placeholder = SizeOnlyDrawable(nativeImage)
        private val glass = BilibiliTopBarGlass(plate).apply {
            outerShadowEnabled = false
            inputSurface = true
            setMotionContent(listOf(icon, label))
        }
        private val shadow = BilibiliPlaybackShadow(plate)
        // The plate, icon and label are siblings. Native elevation on the plate
        // changes their draw order, so lift the foreground branches as a group.
        private val foreground = listOf(icon, label).mapNotNull { content ->
            generateSequence(content) { it.parent as? View }.firstOrNull { it.parent === plate.parent }
        }.distinct().associateWith { ForegroundLayer(it.translationZ) }

        fun update(config: GlassConfig, dark: Boolean, source: View) {
            // The native circular plate (including its baked shadow) is an image,
            // not a background. Preserve its sizing; never alter the click View.
            if (plate.drawable !== placeholder) {
                nativeImage = plate.drawable
                placeholder = SizeOnlyDrawable(nativeImage)
            }
            if (plate.drawable !== placeholder) plate.setImageDrawable(placeholder)
            if (plate.background !== glass) { nativeBackground = plate.background; plate.background = glass }
            shadow.update(config, dark)
            val front = plate.z + plate.resources.displayMetrics.density * .1f
            foreground.forEach { (view, layer) ->
                if (layer.applied != null && view.translationZ != layer.applied) layer.original = view.translationZ
                val z = maxOf(layer.original, front - view.elevation)
                if (view.translationZ != z) view.translationZ = z
                layer.applied = z
            }
            glass.backdropBaseColor = if (dark) 0xff17181a.toInt() else android.graphics.Color.WHITE
            glass.update(config, dark, source)
            if (source.isDirty) glass.refreshBackdrop()
        }

        fun restore() {
            // Settle transient clipping before restoring native outline properties.
            glass.release()
            shadow.restore()
            foreground.forEach { (view, layer) ->
                if (view.translationZ == layer.applied) view.translationZ = layer.original
            }
            if (plate.background === glass) plate.background = nativeBackground
            if (plate.drawable === placeholder) plate.setImageDrawable(nativeImage)
        }
    }

    private class ForegroundLayer(var original: Float, var applied: Float? = null)

    /** A transparent image retains wrap-content/intrinsic measurement exactly. */
    private class SizeOnlyDrawable(private val source: Drawable?) : Drawable() {
        override fun draw(canvas: Canvas) = Unit
        override fun getIntrinsicWidth() = source?.intrinsicWidth ?: -1
        override fun getIntrinsicHeight() = source?.intrinsicHeight ?: -1
        override fun getMinimumWidth() = source?.minimumWidth ?: 0
        override fun getMinimumHeight() = source?.minimumHeight ?: 0
        override fun getPadding(padding: Rect): Boolean = source?.getPadding(padding) ?: super.getPadding(padding)
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSPARENT
    }

    companion object {
        private val roots = WeakHashMap<View, Unit>()
        private var installed = false
        private var supported: Boolean? = null

        fun install() {
            if (installed) return
            installed = true
            runCatching {
                XposedBridge.hookAllMethods(LayoutInflater::class.java, "inflate", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val layout = param.args.firstOrNull() as? Int ?: return
                        val root = param.result as? ViewGroup ?: return
                        if (layout != BilibiliApkContract.resource(root.context, "theseus_intro_scroll_button", "layout")) return
                        runCatching {
                            val matches = supported ?: (root.context.packageName == "tv.danmaku.bili" &&
                                BilibiliApkContract.isTarget(root.context))
                                .also { supported = it }
                            if (matches) {
                                roots[root] = Unit
                            }
                        }.onFailure { android.util.Log.w("LiquidTabPlayback", "Back-to-top binding unavailable", it) }
                    }
                })
            }.onFailure { android.util.Log.w("LiquidTabPlayback", "Back-to-top inflater hook unavailable", it) }
        }
    }
}
