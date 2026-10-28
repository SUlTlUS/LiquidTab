package io.github.liquidtab.cainiao

import android.app.Activity
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.*
import io.github.offlineglass.hook.adapters.cainiao.targetSpec
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Only the app-specific mounting bridge; rendering belongs to GlassHostLayout. */
object BottomGlass {
    private val hosts = WeakHashMap<Activity, WeakReference<GlassHostLayout>>()
    private val pending = WeakHashMap<Activity, Boolean>()
    @JvmStatic fun attach(activity: Activity) {
        if (Build.VERSION.SDK_INT < 35 || hosts[activity]?.get()?.isAttachedToWindow == true || pending[activity] == true) return
        pending[activity] = true
        val reference = WeakReference(activity)
        val root = activity.window.decorView
        fun attempt(remaining: Int) {
            val owner = reference.get() ?: return
            if (owner.isDestroyed || owner.isFinishing) { pending.remove(owner); return }
            try {
                val candidate = NavigationFinder.find(root, targetSpec)
                val content = owner.findViewById<View>(android.R.id.content) as? FrameLayout
                if (candidate != null && content != null && content.width > 0) {
                    val config = GlassConfig()
                    val density = content.resources.displayMetrics.density
                    val host = GlassHostLayout(owner, config, candidate.slotCount,
                        navigationSource = candidate.view).apply {
                        elevation = 14f * density
                        translationZ = 2f * density
                        clipChildren = false
                        clipToPadding = false
                    }
                    val params = FrameLayout.LayoutParams(glassHostWidthPx(content, candidate.slotCount, config, density),
                        glassHostHeightPx(density, config, owner.packageName), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                    params.bottomMargin = glassHostBottomMarginPx(content, config)
                    content.addView(host, params)
                    hosts[owner] = WeakReference(host)
                    pending.remove(owner)
                    android.util.Log.i("CainiaoBottomGlass", "Mounted real LiquidTab component with Cainiao adapter")
                } else if (remaining > 0) root.postDelayed({ attempt(remaining - 1) }, 250)
                else pending.remove(owner)
            } catch (error: Throwable) {
                pending.remove(owner)
                android.util.Log.e("CainiaoBottomGlass", "Component attach failed", error)
            }
        }
        root.post { attempt(40) }
    }
}

object ComponentLog { @JvmStatic fun log(text: String) { android.util.Log.d("CainiaoBottomGlass", text) } }

/** Regular Java reflection for the component's optional native-view queries. */
object DirectReflect {
    @JvmStatic fun callMethod(instance: Any, name: String, vararg args: Any?): Any? {
        var type: Class<*>? = instance.javaClass
        while (type != null) {
            val methods = type.declaredMethods.filter { it.name == name && it.parameterCount == args.size }
            for (method in methods) {
                try { method.isAccessible = true; return method.invoke(instance, *args) }
                catch (_: IllegalArgumentException) { }
            }
            type = type.superclass
        }
        throw NoSuchMethodException(name)
    }
}
