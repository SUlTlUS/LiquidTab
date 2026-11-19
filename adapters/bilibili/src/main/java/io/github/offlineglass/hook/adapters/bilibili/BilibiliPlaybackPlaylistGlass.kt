package io.github.offlineglass.hook.adapters.bilibili

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.offlineglass.config.GlassConfig
import java.util.WeakHashMap

/**
 * The "默认收藏夹 / N个视频" floating playlist bar in the portrait detail
 * player. Its layout is theseus_playlist_floating_widget; the floating_title
 * FrameLayout owns all of the native title, counter, animation and click state.
 * Only the opaque background and separate snackbar shadow are replaced.
 */
internal class BilibiliPlaybackPlaylistGlass(private val decor: View) {
    private val bound = LinkedHashMap<View, Surface>()

    fun update(config: GlassConfig, dark: Boolean, source: View) {
        // The source must be a sibling/underlying page, never the floating
        // widget's parent: capturing a glass descendant can recurse in Skia.
        bound.keys.filter { !it.isAttachedToWindow || it.rootView !== decor }.toList().forEach {
            bound.remove(it)?.restore()
        }
        floatingTitles.keys.toList().forEach { title ->
            if (!title.isAttachedToWindow || title.rootView !== decor || !title.isShown ||
                title.width <= 0 || title.height <= 0) return@forEach
            val widget = title.parent as? ViewGroup ?: return@forEach
            val shadowId = widget.biliId("bg_floating")
            val shadow = widget.findViewById<View>(shadowId) ?: return@forEach
            val surface = bound[title] ?: Surface(title, shadow).also { bound[title] = it }
            surface.update(config, dark, source)
        }
    }

    fun restore() {
        bound.values.forEach { it.restore() }
        bound.clear()
    }

    private class Surface(private val title: View, private val shadowView: View) {
        private var nativeBackground: Drawable? = title.background
        private var nativeTint: ColorStateList? = title.backgroundTintList
        private val nativeShadowAlpha = shadowView.alpha
        private val glass = BilibiliTopBarGlass(title).apply {
            // Standard height/2 capsule, with the same Sketch press-and-drag
            // motion as the home/search controls (not the legacy ViewportGlass
            // scaling). Move the native foreground with its glass background.
            inputSurface = true
            outerShadowEnabled = false
            useOriginalSketchMotion = true
            requireVisibleBoundsForTouch = true
            clipContentToSurface = true
            val ink = title.findViewById<View>(title.biliId("title_layout"))
            if (ink != null) setMotionContent(listOf(ink))
        }
        private val shadow = BilibiliPlaybackShadow(title)

        fun update(config: GlassConfig, dark: Boolean, source: View) {
            // The original layout specifies Bg1_float via BOTH its shape and
            // backgroundTint. Leaving the tint in place hides refraction.
            if (title.backgroundTintList != null) {
                nativeTint = title.backgroundTintList
                title.backgroundTintList = null
            }
            if (title.background !== glass) {
                nativeBackground = title.background
                title.background = glass
            }
            // This 88dp native snackbar gradient is separate from the 48dp
            // rounded bar; projecting the glass shadow replaces it.
            if (shadowView.alpha != 0f) shadowView.alpha = 0f
            shadow.update(config, dark)
            glass.backdropBaseColor = if (dark) 0xff17181a.toInt() else Color.WHITE
            glass.update(config, dark, source)
            if (source.isDirty) glass.refreshBackdrop()
        }

        fun restore() {
            shadow.restore()
            glass.release()
            if (title.background === glass) title.background = nativeBackground
            if (title.backgroundTintList == null) title.backgroundTintList = nativeTint
            if (shadowView.alpha == 0f) shadowView.alpha = nativeShadowAlpha
        }
    }

    companion object {
        // Layout identity, not the text of a user's playlist, determines scope.
        // That preserves localized/custom folder names and avoids other bars.
        private val floatingTitles = WeakHashMap<View, Unit>()
        private var installed = false

        fun install() {
            if (installed) return
            installed = true
            XposedBridge.hookAllMethods(LayoutInflater::class.java, "inflate", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val layoutId = param.args.firstOrNull() as? Int ?: return
                    val inflated = param.result as? ViewGroup ?: return
                    if (!BilibiliApkContract.isTarget(inflated.context) ||
                        layoutId != BilibiliApkContract.resource(inflated.context,
                            "theseus_playlist_floating_widget", "layout")) return
                    val title = inflated.findViewById<View>(
                        inflated.biliId("floating_title")) as? FrameLayout ?: return
                    val parent = title.parent as? ViewGroup ?: return
                    if (parent.findViewById<View>(parent.biliId("bg_floating")) == null ||
                        title.findViewById<View>(title.biliId("title_layout")) == null) return
                    floatingTitles[title] = Unit
                }
            })
        }
    }
}
