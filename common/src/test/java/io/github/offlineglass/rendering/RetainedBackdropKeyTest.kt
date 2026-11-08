package io.github.offlineglass.rendering

import org.junit.Assert.*
import org.junit.Test

class RetainedBackdropKeyTest {
    @Test fun changingChildContentDoesNotReplaceItsLiveReference() {
        class LiveChild(var revision: Int)
        val child = LiveChild(0)
        val first = RetainedBackdropKey(child, 400, 80, 0f, -1f, -1)
        repeat(120) {
            child.revision++
            assertEquals(first, RetainedBackdropKey(child, 400, 80, 0f, -1f, -1))
        }
        assertSame(child, first.source)
        assertEquals(120, (first.source as LiveChild).revision)
    }

    @Test fun everyMappingAndSourceChangeInvalidatesTheWrapper() {
        val first = RetainedBackdropKey(Any(), 400, 80, 0f, -1f, -1)
        val changes = listOf(first.copy(source = Any()), first.copy(width = 401), first.copy(height = 81),
            first.copy(translationX = .25f), first.copy(translationY = -1.25f), first.copy(baseColor = 0),
            first.copy(baseColor = null), first.copy(originX = 1), first.copy(originY = -1))
        for (changed in changes) assertNotEquals(first, changed)
    }
}
