package io.github.offlineglass.hook.adapters.netease

import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Test

class NeteaseNavigationBridgeTest {
    enum class Click { TAB_CLICK, PROGRAMMATIC }
    enum class Other { PROGRAMMATIC }
    class OriginalModel {
        fun h(): View? = null
        fun c(): View? = null // Another View getter must not override the known tab-container getter.
        fun j() = "mine"
        var clicked = false
        fun l(action: Click) { clicked = action == Click.TAB_CLICK }
    }
    class OriginalNav {
        val model = OriginalModel()
        fun getTabCount() = 3
        fun getSelectedTabPosition() = 1
        fun k(index: Int) = model
    }
    class RenamedModel {
        fun container(): View? = null
        fun identity() = "follow"
        var clicked = false
        fun dispatch(action: Click) { clicked = action == Click.TAB_CLICK }
    }
    class RenamedNav {
        val model = RenamedModel()
        fun getTabCount() = 3
        fun getSelectedTabPosition() = 0
        fun renamedAccessor(index: Int) = model
        fun k(index: Int) = index // Obsolete name alone must not match a wrong signature.
    }
    class AmbiguousNav {
        fun getTabCount() = 3
        fun getSelectedTabPosition() = 0
        fun one(index: Int) = RenamedModel()
        fun two(index: Int) = RenamedModel()
    }
    class WrongActionModel {
        fun container(): View? = null
        fun identity() = "mine"
        fun dispatch(action: Other) = Unit
    }
    class WrongActionNav {
        fun getTabCount() = 3
        fun getSelectedTabPosition() = 0
        fun k(index: Int) = WrongActionModel()
    }
    class AmbiguousCodeModel {
        fun container(): View? = null
        fun first() = "home"
        fun second() = "other"
        fun dispatch(action: Click) = Unit
    }
    class AmbiguousCodeNav {
        fun getTabCount() = 3
        fun getSelectedTabPosition() = 0
        fun k(index: Int) = AmbiguousCodeModel()
    }

    @Test fun originalGetterAndNativeActionRemainCompatible() {
        val plan = NeteaseNavigationBridge.Plan.resolve(OriginalNav::class.java)
        val nav = OriginalNav()
        val model = plan.tabAt.invoke(nav, 1)!!
        assertEquals("h", plan.view.name)
        assertEquals("mine", plan.code.invoke(model))
        assertEquals(1, plan.selected.invoke(nav))
        plan.click.invoke(model, plan.clickAction)
        assertEquals(true, nav.model.clicked)
    }
    @Test fun renamedMethodsResolveByShapeAndClickSemantics() {
        val plan = NeteaseNavigationBridge.Plan.resolve(RenamedNav::class.java)
        val nav = RenamedNav()
        val model = plan.tabAt.invoke(nav, 0)!!
        assertEquals("renamedAccessor", plan.tabAt.name)
        assertEquals("follow", plan.code.invoke(model))
        plan.click.invoke(model, plan.clickAction)
        assertEquals(true, nav.model.clicked)
    }
    @Test(expected = IllegalStateException::class) fun ambiguousAccessorsAreRejected() {
        NeteaseNavigationBridge.Plan.resolve(AmbiguousNav::class.java)
    }
    @Test(expected = IllegalStateException::class) fun actionsWithoutTabClickAreRejected() {
        NeteaseNavigationBridge.Plan.resolve(WrongActionNav::class.java)
    }
    @Test(expected = IllegalStateException::class) fun ambiguousCodesAreRejected() {
        NeteaseNavigationBridge.Plan.resolve(AmbiguousCodeNav::class.java)
    }
}
