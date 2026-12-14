package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.Bitmap
import android.graphics.BlendModeColorFilter
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Animatable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** Correct foreground icons only while an opted-in top row is drawing. */
internal object BilibiliTopBarIconContrast {
    private val vectorDepth = ThreadLocal<Int>()
    private val correctedFilters = List(2) { WeakHashMap<ColorFilter, ColorFilter>() }
    private val bitmapProbes = WeakHashMap<Bitmap, BitmapProbe>()
    private data class BitmapProbe(val generation: Int, val dark: Boolean, val correction: Boolean)
    private data class GlyphProbe(val state: Int, val level: Int, val generation: Int, val dark: Boolean, val correction: Boolean)
    private val drawableProbes = WeakHashMap<Drawable, GlyphProbe>()
    private val bitmapFields = mutableMapOf<Class<*>, Field?>()
    private val painterImageFields = mutableMapOf<Class<*>, Field?>()
    private val opaqueTints = listOf(BilibiliVisualPolicy.LIGHT_FOREGROUND, BilibiliVisualPolicy.DARK_FOREGROUND)
        .map { PorterDuffColorFilter(it, PorterDuff.Mode.SRC_IN) }
    private val iconLayers = opaqueTints.map { tint -> Paint().apply { colorFilter = tint } }
    private fun palette(dark: Boolean) = if (dark) 1 else 0
    private val porterColor by lazy { PorterDuffColorFilter::class.java.declaredFields.single {
        !Modifier.isStatic(it.modifiers) && it.type == Int::class.javaPrimitiveType
    }.apply { isAccessible = true } }
    private val porterMode by lazy { PorterDuffColorFilter::class.java.declaredFields.single {
        !Modifier.isStatic(it.modifiers) && it.type == PorterDuff.Mode::class.java
    }.apply { isAccessible = true } }

    private fun tintColor(filter: ColorFilter?): Int? = when (filter) {
        is BlendModeColorFilter -> filter.color.takeIf { filter.mode == BlendMode.SRC_IN || filter.mode == BlendMode.SRC_ATOP }
        is PorterDuffColorFilter -> runCatching {
            val mode = porterMode.get(filter)
            if (mode == PorterDuff.Mode.SRC_IN || mode == PorterDuff.Mode.SRC_ATOP) porterColor.getInt(filter) else null
        }.getOrNull()
        else -> null
    }

    internal fun correctedFilter(filter: ColorFilter, dark: Boolean): ColorFilter? = corrected(filter, dark)

    private fun corrected(filter: ColorFilter, dark: Boolean): ColorFilter? {
        val color = tintColor(filter) ?: return null
        val next = BilibiliVisualPolicy.topBarText(color, dark)
        if (next == color) return null
        return correctedFilters[palette(dark)].getOrPut(filter) {
            when (filter) {
                is BlendModeColorFilter -> BlendModeColorFilter(next, filter.mode)
                is PorterDuffColorFilter -> PorterDuffColorFilter(next, porterMode.get(filter) as PorterDuff.Mode)
                else -> filter
            }
        }
    }

    fun install(loader: ClassLoader) {
        installImages()
        installVectorPaths()
        runCatching { installPainters(loader) }
            .onFailure { XposedBridge.log("[LiquidTab][TopBar] Compose icon contract unavailable: $it") }
    }

    private fun installImages() {
        val layers = WeakHashMap<XC_MethodHook.MethodHookParam, Pair<Canvas, Int>>()
        XposedBridge.hookAllMethods(ImageView::class.java, "onDraw", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val dark = BilibiliTopBarContrast.darkScope() ?: return
                val image = param.thisObject as? ImageView ?: return
                if (!BilibiliVisualPolicy.isIconSize(image.width.toFloat(), image.height.toFloat(),
                        image.resources.displayMetrics.density)) return
                var ancestor: View? = image
                repeat(5) {
                    val view = ancestor ?: return@repeat
                    if (view.id != View.NO_ID) {
                        val name = runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()
                        if (BilibiliVisualPolicy.protectsImage(name)) return
                    }
                    ancestor = view.parent as? View
                }
                val drawable = image.drawable ?: return
                val nativeFilter = image.colorFilter ?: drawable.colorFilter
                val tint = if (nativeFilter != null) {
                    tintColor(nativeFilter) ?: return
                } else image.imageTintList?.let {
                    val mode = image.imageTintBlendMode
                    if (mode != null && mode != BlendMode.SRC_IN && mode != BlendMode.SRC_ATOP) return
                    it.getColorForState(image.drawableState, it.defaultColor)
                }
                if (tint != null) {
                    if (BilibiliVisualPolicy.topBarText(tint, dark) == tint) return
                } else if (!needsDrawableCorrection(drawable, dark)) return
                val canvas = param.args.firstOrNull() as? Canvas ?: return
                // Apply color after native tint/alpha. Its opacity is already in
                // the rendered glyph, so the correction itself must be opaque.
                val save = canvas.saveLayer(0f, 0f, image.width.toFloat(), image.height.toFloat(), iconLayers[palette(dark)])
                layers[param] = canvas to save
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                if (layers.isEmpty()) return
                layers.remove(param)?.let { (canvas, save) -> canvas.restoreToCount(save) }
            }
        })
    }

    private fun needsDrawableCorrection(drawable: Drawable, dark: Boolean): Boolean {
        if (drawable is Animatable) return false
        val current = drawable.current
        if (current is Animatable) return false
        if (current is BitmapDrawable && current.colorFilter == null) return needsBitmapCorrection(current.bitmap, dark)
        val generation = (current as? BitmapDrawable)?.bitmap?.generationId ?: 0
        val state = current.state.contentHashCode()
        drawableProbes[current]?.takeIf {
            it.state == state && it.level == current.level && it.generation == generation && it.dark == dark
        }?.let { return it.correction }
        val result = runCatching {
            val bounds = current.bounds
            if (bounds.width() <= 0 || bounds.height() <= 0) return@runCatching false
            val probe = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(probe)
                canvas.scale(32f / bounds.width(), 32f / bounds.height())
                canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
                current.draw(canvas)
                val pixels = IntArray(32 * 32)
                probe.getPixels(pixels, 0, 32, 0, 0, 32, 32)
                BilibiliVisualPolicy.isLowContrastGlyph(pixels, dark)
            } finally { probe.recycle() }
        }.getOrDefault(false)
        drawableProbes[current] = GlyphProbe(state, current.level, generation, dark, result)
        return result
    }

    private fun needsBitmapCorrection(bitmap: Bitmap, dark: Boolean): Boolean {
        if (bitmap.isRecycled || bitmap.config == Bitmap.Config.HARDWARE || bitmap.width > 512 || bitmap.height > 512) return false
        val generation = bitmap.generationId
        bitmapProbes[bitmap]?.takeIf { it.generation == generation && it.dark == dark }?.let { return it.correction }
        val result = runCatching {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            BilibiliVisualPolicy.isLowContrastGlyph(pixels, dark)
        }.getOrDefault(false)
        bitmapProbes[bitmap] = BitmapProbe(generation, dark, result)
        return result
    }

    private fun installPainters(loader: ClassLoader) {
        val painter = XposedHelpers.findClass("androidx.compose.ui.graphics.painter.Painter", loader)
        val filterType = XposedHelpers.findClass("androidx.compose.ui.graphics.ColorFilter", loader)
        val nativeField = filterType.declaredFields.single { it.type == ColorFilter::class.java }.apply { isAccessible = true }
        val wrap = filterType.getDeclaredConstructor(ColorFilter::class.java).apply { isAccessible = true }
        val replacements = List(2) { WeakHashMap<Any, Any>() }
        val defaultTints = opaqueTints.map { wrap.newInstance(it) }
        val previous = WeakHashMap<XC_MethodHook.MethodHookParam, Int>()
        val draw = painter.declaredMethods.single { method ->
            val types = method.parameterTypes
            method.returnType == Void.TYPE && types.size == 4 &&
                types[0].name == "androidx.compose.ui.graphics.drawscope.DrawScope" &&
                types[1] == Long::class.javaPrimitiveType && types[2] == Float::class.javaPrimitiveType && types[3] == filterType
        }
        XposedBridge.hookMethod(draw, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val dark = BilibiliTopBarContrast.darkScope() ?: return
                val size = param.args.getOrNull(1) as? Long ?: return
                val width = Float.fromBits((size ushr 32).toInt())
                val height = Float.fromBits(size.toInt())
                val density = BilibiliTopBarContrast.density() ?:
                    runCatching { XposedHelpers.callMethod(param.args[0], "getDensity") as Float }.getOrDefault(1f)
                if (!BilibiliVisualPolicy.isIconSize(width, height, density)) return
                val owner = param.thisObject ?: return
                val type = owner.javaClass.name
                val filter = param.args[3]
                if (filter != null) {
                    val native = nativeField.get(filter) as? ColorFilter
                    val next = native?.let { corrected(it, dark) }
                    if (next != null) param.args[3] = replacements[palette(dark)].getOrPut(filter) { wrap.newInstance(next) }
                } else {
                    if (!painterImageFields.containsKey(owner.javaClass)) {
                        painterImageFields[owner.javaClass] = owner.javaClass.declaredFields.firstOrNull { it.type.name == "androidx.compose.ui.graphics.ImageBitmap" }
                            ?.apply { isAccessible = true }
                    }
                    val imageField = painterImageFields[owner.javaClass]
                    val image = imageField?.get(owner)
                    val field = image?.let {
                        if (!bitmapFields.containsKey(it.javaClass)) {
                            bitmapFields[it.javaClass] = it.javaClass.declaredFields.firstOrNull { member -> member.type == Bitmap::class.java }
                                ?.apply { isAccessible = true }
                        }
                        bitmapFields[it.javaClass]
                    }
                    val bitmap = image?.let { field?.get(it) } as? Bitmap
                    if (bitmap != null && needsBitmapCorrection(bitmap, dark)) param.args[3] = defaultTints[palette(dark)]
                }
                if (type == "androidx.compose.ui.graphics.vector.VectorPainter") {
                    val depth = vectorDepth.get() ?: 0
                    previous[param] = depth
                    vectorDepth.set(depth + 1)
                }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                if (previous.isEmpty()) return
                previous.remove(param)?.let { if (it == 0) vectorDepth.remove() else vectorDepth.set(it) }
            }
        })
    }

    private fun installVectorPaths() {
        data class Saved(val paint: Paint, val color: Int, val filter: ColorFilter?)
        val saved = WeakHashMap<XC_MethodHook.MethodHookParam, Saved>()
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if ((vectorDepth.get() ?: 0) == 0) return
                val dark = BilibiliTopBarContrast.darkScope() ?: return
                val paint = param.args.lastOrNull() as? Paint ?: return
                val original = paint.colorFilter
                val filter = original?.let { corrected(it, dark) }
                val color = if (original == null && paint.shader == null) BilibiliVisualPolicy.topBarText(paint.color, dark) else paint.color
                if (filter == null && color == paint.color) return
                saved[param] = Saved(paint, paint.color, original)
                if (filter != null) paint.colorFilter = filter
                if (color != paint.color) paint.color = color
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                if (saved.isEmpty()) return
                saved.remove(param)?.let { it.paint.color = it.color; it.paint.colorFilter = it.filter }
            }
        }
        val owners = linkedSetOf<Class<*>>()
        (listOf(Canvas::class.java) + listOf("android.graphics.RecordingCanvas", "android.graphics.BaseRecordingCanvas")
            .mapNotNull { runCatching { Class.forName(it) }.getOrNull() }).forEach { owner ->
            owners.addAll(generateSequence(owner as Class<*>?) { it.superclass }.toList())
        }
        owners.forEach { XposedBridge.hookAllMethods(it, "drawPath", hook) }
    }
}
