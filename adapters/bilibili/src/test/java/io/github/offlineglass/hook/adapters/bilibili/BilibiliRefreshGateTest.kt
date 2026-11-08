package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.*
import org.junit.Test

class BilibiliRefreshGateTest {
    @Test fun concurrentPageOwnersShareOneFallbackRead() {
        val gate = BilibiliRefreshGate()
        assertTrue(gate.begin(100))
        repeat(5) { assertFalse(gate.begin(100)) }
        gate.complete()
        assertFalse(gate.begin(2_100))
        assertFalse(gate.begin(15_099))
        assertTrue(gate.begin(15_100))
    }

    @Test fun slowProviderCannotAccumulateMoreReadsAcrossIntervals() {
        val gate = BilibiliRefreshGate()
        assertTrue(gate.begin(0))
        assertFalse(gate.begin(60_000))
        gate.complete()
        assertTrue(gate.begin(60_000))
    }
}
