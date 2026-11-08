package io.github.offlineglass.rendering

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ViewportGlassStyleTest {
    @Test fun samplingCoversTheBlurKernelAtEveryDispersedLensPosition() {
        for (density in listOf(1f, 2.75f, 3.5f)) {
            for (blurDp in listOf(0f, 2f, 16f)) {
                for (dispersion in listOf(false, true)) {
                    val style = ViewportGlassStyle(dispersion = dispersion)
                    val blur = blurDp * density
                    val padding = style.samplePadding(blur, density, true)
                    // Trace the outermost ray for every position on a normalized lens.
                    // The spectral endpoints can travel twice as far as the central ray.
                    for (step in 0..100) {
                        val t = step / 100f
                        val displacement = (1f - kotlin.math.sqrt(1f - t * t)) * 24f * density
                        for (spectral in listOf(-1f, -2f / 3f, -1f / 3f, 0f, 1f / 3f, 2f / 3f, 1f)) {
                            val ray = displacement * (1f + if (dispersion) spectral else 0f)
                            assertTrue("clipped ray: d=$density blur=$blur spectral=$spectral", padding >= abs(ray) + 3f * blur)
                        }
                    }
                }
            }
        }
    }

    @Test fun disablingLiquidRemovesTheLensFootprintButRetainsBlurPadding() {
        assertEquals(0, ViewportGlassStyle().samplePadding(0f, 3f, false))
        assertEquals(17, ViewportGlassStyle().samplePadding(5.5f, 3f, false))
    }
}
