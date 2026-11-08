package io.github.offlineglass.hook.adapters.anigamer

import android.view.View
import android.view.ViewGroup
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** The native CoordinatorLayout actions must clear the independent glass dock. */
internal class AnigamerBottomChrome(private val navigation: ViewGroup) {
    private val shell = navigation.parent as? ViewGroup
    private val coordinator = (shell?.parent as? ViewGroup)?.takeIf {
        it.javaClass.name == "androidx.coordinatorlayout.widget.CoordinatorLayout"
    }
    private val shadows = LinkedHashMap<View, Float>()
    private val elevations = LinkedHashMap<View, Pair<Float, Float>>()
    private val actions = LinkedHashMap<View, FloatingAction>()
    private val hostLocation = IntArray(2)
    private val parentLocation = IntArray(2)

    fun update(host: View, active: Boolean, density: Float) {
        if (!active) {
            restore()
            return
        }
        // AH has both an explicit sibling shadow and its own platform elevation.
        shell?.let { parent ->
            for (index in 0 until parent.childCount) {
                val child = parent.getChildAt(index)
                if (AdapterNavigationSearch.resourceEntryName(child) == "bottom_bar_shadow") {
                    shadows.getOrPut(child) { child.alpha }
                    child.alpha = 0f
                }
            }
        }
        suppressElevation(navigation)
        shell?.let(::suppressElevation)

        val parent = coordinator ?: return
        if (host.height <= 0 || parent.height <= 0) return
        // Inspect only the verified activity's direct floating controls, never page content.
        val iterator = actions.iterator()
        while (iterator.hasNext()) {
            val (view, action) = iterator.next()
            if (view.parent !== parent || view.layoutParams !== action.params) {
                action.restore()
                iterator.remove()
            }
        }
        for (index in 0 until parent.childCount) {
            val view = parent.getChildAt(index)
            if (view !in actions && AdapterNavigationSearch.resourceEntryName(view) in actionIds) {
                FloatingAction.bind(view)?.let { actions[view] = it }
            }
        }
        val bottomMargin = actions.values.minOfOrNull { it.params.bottomMargin } ?: return
        parent.getLocationOnScreen(parentLocation)
        host.getLocationOnScreen(hostLocation)
        // One lift for the whole stack preserves the 72dp separation of secondary FABs.
        // Read live native margins: edge-to-edge insets and VIP membership can change them.
        val translation = anigamerFloatingTranslation(
            parentLocation[1] + parent.height - parent.paddingBottom,
            bottomMargin, hostLocation[1], 12f * density,
        )
        actions.values.forEach { it.view.translationY = translation }
    }

    private fun suppressElevation(view: View) {
        elevations.getOrPut(view) { view.elevation to view.translationZ }
        view.elevation = 0f
        view.translationZ = 0f
    }

    fun restore() {
        actions.values.forEach(FloatingAction::restore)
        actions.clear()
        shadows.forEach { (view, alpha) -> view.alpha = alpha }
        shadows.clear()
        elevations.forEach { (view, saved) ->
            view.elevation = saved.first
            view.translationZ = saved.second
        }
        elevations.clear()
    }

    private class FloatingAction(
        val view: View,
        val params: ViewGroup.MarginLayoutParams,
        private val behavior: Any,
        private val field: Field,
        private val setter: Method,
        private val originalTranslation: Float,
    ) {
        fun restore() {
            // Restore only the behavior we detached; do not overwrite a native replacement.
            runCatching {
                if (field.get(params) == null) setter.invoke(params, behavior)
            }
            view.translationY = originalTranslation
        }

        companion object {
            fun bind(view: View): FloatingAction? = runCatching {
                val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return null
                // Host R8 renames LayoutParams and its behavior field/setter. Resolve
                // the unique Behavior type and signature instead of those member names.
                val field = params.javaClass.declaredFields.singleOrNull {
                    !Modifier.isStatic(it.modifiers) &&
                        it.type.name == "androidx.coordinatorlayout.widget.CoordinatorLayout\$Behavior"
                }?.apply { isAccessible = true } ?: return null
                val behavior = field.get(params) ?: return null
                if (behavior.javaClass.name != "com.aurelhubert.ahbottomnavigation.AHBottomNavigationBehavior") return null
                val setter = params.javaClass.methods.singleOrNull {
                    it.returnType == Void.TYPE && it.parameterTypes.contentEquals(arrayOf(field.type))
                } ?: return null
                val action = FloatingAction(view, params, behavior, field, setter, view.translationY)
                // AH animates translationY by the control's own height on nested scroll.
                // Stop the in-flight scroll animation once before detaching that behavior.
                view.animate().cancel()
                setter.invoke(params, null as Any?)
                action
            }.getOrNull()
        }
    }

    private companion object {
        val actionIds = setOf("fab", "selector_view", "season_info_fab", "acg_quiz_fab")
    }
}

/** Translation is derived from native geometry each frame, never from our previous lift. */
internal fun anigamerFloatingTranslation(parentBottom: Int, nativeBottomMargin: Int, glassTop: Int, gap: Float): Float =
    minOf(0f, glassTop.toFloat() - gap - (parentBottom.toFloat() - nativeBottomMargin))
