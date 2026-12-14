package io.github.offlineglass.hook.adapters.bilibili

import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.util.WeakHashMap

/**
 * Intercepts host [View] geometry and background writes on Bilibili search
 * header views before they reach layout or draw, eliminating the single-frame
 * edge-to-edge flash when focus/IME re-triggers host input layout passes.
 */
internal object BilibiliSearchGeometryGuard {

    private class LockedGeometry {
        var padding: IntArray? = null
        var margins: IntArray? = null
        var size: IntArray? = null
        var hasBackgroundLock: Boolean = false
        var background: Drawable? = null

        fun isEmpty(): Boolean =
            padding == null && margins == null && size == null && !hasBackgroundLock
    }

    private val locks = WeakHashMap<View, LockedGeometry>()
    private val backgroundLockSafe = WeakHashMap<Class<*>, Boolean>()

    @Volatile
    private var installed = false

    fun install() {
        if (installed) return
        installed = true

        runCatching {
            XposedBridge.hookMethod(
                View::class.java.getDeclaredMethod(
                    "setPadding",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                ),
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val view = param.thisObject as? View ?: return
                        val target = synchronized(locks) { locks[view]?.padding?.copyOf() } ?: return
                        val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
                        val physical = resolvePhysicalPadding(
                            target[0], target[1], target[2], target[3], rtl,
                        )
                        param.args[0] = physical[0]
                        param.args[1] = physical[1]
                        param.args[2] = physical[2]
                        param.args[3] = physical[3]
                    }
                },
            )

            XposedBridge.hookMethod(
                View::class.java.getDeclaredMethod(
                    "setPaddingRelative",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                ),
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val view = param.thisObject as? View ?: return
                        val target = synchronized(locks) { locks[view]?.padding?.copyOf() } ?: return
                        param.args[0] = target[0]
                        param.args[1] = target[1]
                        param.args[2] = target[2]
                        param.args[3] = target[3]
                    }
                },
            )

            XposedBridge.hookMethod(
                View::class.java.getDeclaredMethod(
                    "setLayoutParams",
                    ViewGroup.LayoutParams::class.java,
                ),
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val view = param.thisObject as? View ?: return
                        val lp = param.args[0] as? ViewGroup.LayoutParams ?: return
                        val (targetSize, targetMargins) = synchronized(locks) {
                            val entry = locks[view] ?: return
                            entry.size?.copyOf() to entry.margins?.copyOf()
                        }
                        if (targetSize != null) {
                            lp.width = targetSize[0]
                            lp.height = targetSize[1]
                        }
                        if (targetMargins != null && lp is ViewGroup.MarginLayoutParams) {
                            val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
                            val physical = resolvePhysicalMargins(
                                targetMargins[0],
                                targetMargins[1],
                                targetMargins[2],
                                targetMargins[3],
                                rtl,
                            )
                            lp.setMargins(physical[0], physical[1], physical[2], physical[3])
                            lp.marginStart = targetMargins[0]
                            lp.marginEnd = targetMargins[2]
                            lp.resolveLayoutDirection(view.layoutDirection)
                        }
                    }
                },
            )

            XposedBridge.hookMethod(
                View::class.java.getDeclaredMethod(
                    "setBackgroundDrawable",
                    Drawable::class.java,
                ),
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val view = param.thisObject as? View ?: return
                        val (locked, desired) = synchronized(locks) {
                            val entry = locks[view] ?: return
                            if (!entry.hasBackgroundLock) return
                            true to entry.background
                        }
                        if (!locked) return
                        val incoming = param.args[0] as? Drawable
                        if (incoming !== desired) {
                            if (view.background === desired) {
                                param.result = null
                            } else {
                                param.args[0] = desired
                            }
                        }
                    }
                },
            )
        }.onFailure { err ->
            installed = false
            XposedBridge.log("[LiquidTab][SearchGeometry] install failed: ${err.message}")
        }
    }

    fun lockPadding(view: View, start: Int, top: Int, end: Int, bottom: Int) {
        synchronized(locks) {
            val entry = locks.getOrPut(view) { LockedGeometry() }
            val current = entry.padding
            if (current != null) {
                current[0] = start
                current[1] = top
                current[2] = end
                current[3] = bottom
            } else {
                entry.padding = intArrayOf(start, top, end, bottom)
            }
        }
    }

    fun lockMargins(view: View, start: Int, top: Int, end: Int, bottom: Int) {
        synchronized(locks) {
            val entry = locks.getOrPut(view) { LockedGeometry() }
            val current = entry.margins
            if (current != null) {
                current[0] = start
                current[1] = top
                current[2] = end
                current[3] = bottom
            } else {
                entry.margins = intArrayOf(start, top, end, bottom)
            }
        }
    }

    fun lockSize(view: View, width: Int, height: Int) {
        synchronized(locks) {
            val entry = locks.getOrPut(view) { LockedGeometry() }
            val current = entry.size
            if (current != null) {
                current[0] = width
                current[1] = height
            } else {
                entry.size = intArrayOf(width, height)
            }
        }
    }

    fun lockBackground(view: View, background: Drawable?) {
        synchronized(locks) {
            // Some host widgets override setBackgroundColor and expect their
            // drawable to become a ColorDrawable before their tint helper runs.
            // Replacing it with null can make that helper call the override
            // recursively until the host's main thread overflows its stack.
            val safe = backgroundLockSafe.getOrPut(view.javaClass) {
                runCatching {
                    view.javaClass.getMethod("setBackgroundColor", Int::class.javaPrimitiveType)
                        .declaringClass == View::class.java
                }.getOrDefault(false)
            }
            if (!safe) {
                locks[view]?.let { entry ->
                    entry.hasBackgroundLock = false
                    entry.background = null
                    if (entry.isEmpty()) locks.remove(view)
                }
                return
            }
            val entry = locks.getOrPut(view) { LockedGeometry() }
            entry.hasBackgroundLock = true
            entry.background = background
        }
    }

    fun unlockPaddingAndMargins(view: View) {
        synchronized(locks) {
            val entry = locks[view] ?: return
            entry.padding = null
            entry.margins = null
            if (entry.isEmpty()) locks.remove(view)
        }
    }

    fun unlockBackground(view: View) {
        synchronized(locks) {
            val entry = locks[view] ?: return
            entry.hasBackgroundLock = false
            entry.background = null
            if (entry.isEmpty()) locks.remove(view)
        }
    }

    fun unlockAll(views: Iterable<View>) {
        synchronized(locks) {
            views.forEach { locks.remove(it) }
        }
    }

    internal fun resolvePhysicalPadding(
        start: Int,
        top: Int,
        end: Int,
        bottom: Int,
        rtl: Boolean,
    ): IntArray = resolveRelativeInsets(start, top, end, bottom, rtl)

    internal fun resolvePhysicalMargins(
        start: Int,
        top: Int,
        end: Int,
        bottom: Int,
        rtl: Boolean,
    ): IntArray = resolveRelativeInsets(start, top, end, bottom, rtl)

    private fun resolveRelativeInsets(
        start: Int,
        top: Int,
        end: Int,
        bottom: Int,
        rtl: Boolean,
    ): IntArray = intArrayOf(
        if (rtl) end else start,
        top,
        if (rtl) start else end,
        bottom,
    )
}
