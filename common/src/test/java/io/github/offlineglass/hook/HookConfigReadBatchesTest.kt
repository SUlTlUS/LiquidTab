package io.github.offlineglass.hook

import org.junit.Assert.*
import org.junit.Test

class HookConfigReadBatchesTest {
    @Test fun simultaneousOwnersReceiveTheSameLatestResultFromOneRead() {
        val batches = HookConfigReadBatches<Int>()
        val values = mutableListOf<Int>()
        assertTrue(batches.enqueue("app") { values += it })
        repeat(9) { assertFalse(batches.enqueue("app") { values += it }) }
        batches.take("app").forEach { it(7) }
        assertEquals(List(10) { 7 }, values)
        assertTrue(batches.take("app").isEmpty())
    }

    @Test fun laterPollsAreNeverSuppressedAndPackagesRemainIndependent() {
        val batches = HookConfigReadBatches<Int>()
        assertTrue(batches.enqueue("one") {})
        assertTrue(batches.enqueue("two") {})
        assertEquals(1, batches.take("one").size)
        assertTrue(batches.enqueue("one") {})
        assertFalse(batches.enqueue("two") {})
        assertEquals(2, batches.take("two").size)
    }

    @Test fun callbackCanQueueANewReadAfterTheCompletedBatchWasRemoved() {
        val batches = HookConfigReadBatches<Int>()
        var queued = false
        batches.enqueue("app") { queued = batches.enqueue("app") {} }
        batches.take("app").forEach { it(1) }
        assertTrue(queued)
        assertEquals(1, batches.take("app").size)
    }
}
