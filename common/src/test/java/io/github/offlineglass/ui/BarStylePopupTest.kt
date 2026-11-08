package io.github.offlineglass.ui

import org.junit.Assert.*
import org.junit.Test

class BarStylePopupTest {
    @Test fun menusContainOnlyTwoFlatExclusiveChoicesAndDispatchThePickedStyle() {
        for (selected in listOf(26, 27)) {
            var picked: Int? = null
            val choices = barStyleMenuActions(selected) { picked = it }
            assertEquals(listOf("iOS 26", "iOS 27"), choices.map { it.text })
            assertEquals(1, choices.count { it.selected })
            assertTrue(choices.all { it.subActions.isNullOrEmpty() })
            choices[0].onClick!!.invoke()
            assertEquals(26, picked)
            choices[1].onClick!!.invoke()
            assertEquals(27, picked)
        }
    }
}
