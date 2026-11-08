package io.github.offlineglass.hook.adapters.netease

import org.junit.Assert.*
import org.junit.Test

class NeteaseScrollGestureTest {
    @Test fun firstDragKeepsTheDistanceBeforeTouchSlop() {
        val gesture = NeteaseScrollGesture(8f)
        gesture.begin(100f, 100f)
        assertNull(gesture.move(100f, 94f))
        assertNull(gesture.move(100f, 83f))
        assertEquals(true, gesture.move(100f, 82f))
    }

    @Test fun reversingFingerExpandsWithoutAccumulatingTheOppositeDirection() {
        val gesture = NeteaseScrollGesture(8f)
        gesture.begin(0f, 100f)
        assertEquals(true, gesture.move(0f, 70f))
        assertNull(gesture.move(0f, 66f))
        assertNull(gesture.move(0f, 80f))
        assertEquals(false, gesture.move(0f, 84f))
    }

    @Test fun horizontalCarouselDoesNotBecomeAVerticalScrollLater() {
        val gesture = NeteaseScrollGesture(8f)
        gesture.begin(0f, 100f)
        assertNull(gesture.move(30f, 98f))
        assertNull(gesture.move(31f, 20f))
    }

    @Test fun cancelledOrFinishedGestureCannotChangeState() {
        val gesture = NeteaseScrollGesture(8f)
        assertNull(gesture.move(0f, 0f))
        gesture.begin(0f, 100f)
        gesture.cancel()
        assertNull(gesture.move(0f, 0f))
        gesture.begin(0f, 100f)
        assertEquals(false, gesture.move(0f, 118f))
    }

    @Test fun tapJitterDoesNotCollapse() {
        val gesture = NeteaseScrollGesture(8f)
        gesture.begin(100f, 100f)
        assertNull(gesture.move(104f, 96f))
        assertNull(gesture.move(100f, 100f))
    }
}
