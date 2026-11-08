package io.github.offlineglass.rendering

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BloomTiltStateTest {
    @Test fun accelerationCanMoveTheLightBeforeRotationFusionProducesAnything() {
        val state = BloomTiltState()
        assertTrue(state.acceleration(0f, 9.81f, 0f))
        assertEquals(-1f, state.gravityY, 0.00001f)
        assertTrue(state.hasSample)
        assertFalse(state.hasRotation)
    }

    @Test fun firstSamplePublishesEvenWhenTheDirectionMatchesThePreviousSession() {
        val state = BloomTiltState()
        assertTrue(state.rotation(0f, -1f))
        assertFalse(state.rotation(0f, -1f))
        state.beginSession()
        assertEquals(-1f, state.gravityY, 0f)
        assertTrue(state.rotation(0f, -1f))
    }

    @Test fun rotationHandoverStopsAccelerometerMotionWithoutAnAbruptJump() {
        val state = BloomTiltState()
        state.acceleration(0f, 9.81f, 0f)
        assertTrue(state.rotation(0.6f, -0.8f))
        assertTrue(state.hasRotation)
        assertEquals(0.09f, state.gravityX, 0.00001f)
        assertFalse(state.acceleration(9.81f, 0f, 0f))
        assertEquals(0.09f, state.gravityX, 0.00001f)
    }

    @Test fun resumeStartsFromTheNewPhysicalPoseInsteadOfSmoothingOldSamples() {
        val state = BloomTiltState()
        state.rotation(0f, -1f)
        state.beginSession()
        assertTrue(state.acceleration(9.81f, 0f, 0f))
        assertEquals(-1f, state.gravityX, 0.00001f)
        assertEquals(0f, state.gravityY, 0.00001f)
    }

    @Test fun invalidRotationDoesNotPreventTheStartupFallback() {
        val state = BloomTiltState()
        assertFalse(state.rotation(Float.NaN, 0f))
        assertFalse(state.rotation(2f, 2f))
        assertFalse(state.hasRotation)
        assertFalse(state.acceleration(0f, 0f, 0f))
        assertTrue(state.acceleration(0f, 9.81f, 0f))
    }

    @Test fun restDoesNotContinuouslyRepaintButTiltDoes() {
        val state = BloomTiltState()
        state.acceleration(0f, 9.81f, 0f)
        repeat(20) { assertFalse(state.acceleration(0f, 9.81f, 0f)) }
        assertTrue(state.acceleration(9.81f, 0f, 0f))
    }
}
