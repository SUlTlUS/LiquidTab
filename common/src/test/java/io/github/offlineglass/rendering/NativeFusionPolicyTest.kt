package io.github.offlineglass.rendering

import androidx.compose.ui.geometry.Rect
import dev.liquidglass.GlassStandard
import io.github.offlineglass.config.BottomBarStyle
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.TopBarStyle
import io.github.offlineglass.config.TopGlassConfig
import org.junit.Assert.*
import org.junit.Test

class NativeFusionPolicyTest {
    @Test fun fusionUsesTheTopSelectionIndependentlyOfTheBottomBar() {
        for (top in TopBarStyle.entries) for (bottom in BottomBarStyle.entries) {
            val config = GlassConfig(topGlass = TopGlassConfig(top), bottomBarStyle = bottom)
            assertEquals(if (top == TopBarStyle.IOS26) GlassStandard.Ios26 else GlassStandard.Ios27,
                nativeFusionStandard(config))
            assertTrue(nativeFusionEnabled(config, true, 3))
        }
    }

    @Test fun pureAndFrostedSurfacesOrAnUnsafeSourceCannotLeaveAGhostConnection() {
        val config = GlassConfig()
        assertFalse(nativeFusionEnabled(config.copy(enabled = false), true, 3))
        assertFalse(nativeFusionEnabled(config.copy(liquidGlassEnabled = false), true, 3))
        assertFalse(nativeFusionEnabled(config.copy(solidBarEnabled = true), true, 3))
        assertFalse(nativeFusionEnabled(config.copy(backdropCapture = false), true, 3))
        assertFalse(nativeFusionEnabled(config, false, 3))
        assertFalse(nativeFusionEnabled(config, true, 1))
    }

    @Test fun liveNativeScaleAndDisplacementPreserveTheRestingContourDimensions() {
        val rest = Rect(10f, 20f, 110f, 60f)
        val frame = nativeFusionBody(rest, 1.2f, .8f, 7f, -3f, .7f, -1)
        assertEquals(7f, frame.bounds.left, .0001f)
        assertEquals(21f, frame.bounds.top, .0001f)
        assertEquals(127f, frame.bounds.right, .0001f)
        assertEquals(53f, frame.bounds.bottom, .0001f)
        assertEquals(100f, frame.restWidth, 0f)
        assertEquals(40f, frame.restHeight, 0f)
        assertEquals(.7f, frame.press, 0f)
    }

    @Test fun connectionUsesTheBodyMaterialIncluding26DepthAndSpectralSampling() {
        for (top in TopBarStyle.entries) {
            val config = GlassConfig(topGlass = TopGlassConfig(top))
            val body = ViewportGlassStyle.from(config.topGlass)
            val neck = nativeFusionOptics(config)
            assertEquals(config.topGlass.blurRadius, neck.blurRadiusDp, 0f)
            assertEquals(body.saturation, neck.saturation, 0f)
            assertEquals(body.lensHeightDp, neck.refractionHeightDp, 0f)
            assertEquals(body.lensAmountDp, neck.refractionAmountDp, 0f)
            assertEquals(top == TopBarStyle.IOS26, neck.depth)
            assertEquals(top == TopBarStyle.IOS26, neck.dispersion)
        }
    }

    @Test fun pairSelectionSortsPhysicalPositionsAndExcludesOtherRowsOrDistantControls() {
        fun body(x: Float, y: Float = 0f) = nativeFusionBody(Rect(x, y, x + 40f, y + 40f), 1f, 1f, 0f, 0f, 0f, -1)
        val a = body(0f); val b = body(42f); val c = body(100f)
        assertEquals(listOf(a to b), nativeFusionPairs(listOf(c, b, a), 1f))
        assertTrue(nativeFusionPairs(listOf(a, body(42f, 50f)), 1f).isEmpty())
    }

    @Test fun fusionTracksStandardSpecificContoursAndPressReach() {
        val a = nativeFusionBody(Rect(0f, 0f, 40f, 40f), 1.2f, .8f, 0f, 0f, 1f, -1)
        assertEquals(1.2f, nativeFusionScale(a, GlassStandard.Ios26).first, .0001f)
        assertEquals(.8f, nativeFusionScale(a, GlassStandard.Ios26).second, .0001f)
        assertEquals(1f to 1f, nativeFusionScale(a, GlassStandard.Ios27))
        val b = nativeFusionBody(Rect(54f, 0f, 94f, 40f), 1f, 1f, 0f, 0f, 0f, -1)
        assertEquals(1, nativeFusionPairs(listOf(a, b), 1f).size)
        assertTrue(nativeFusionPairs(listOf(a.copy(press = 0f), b), 1f).isEmpty())
    }

    @Test fun threeAdjacentSurfacesShareOneMaterialInsteadOfRepaintingTheMiddleTwice() {
        fun body(x: Float) = nativeFusionBody(Rect(x, 0f, x + 40f, 40f), 1f, 1f, 0f, 0f, 0f, -1)
        val a = body(0f); val b = body(42f); val c = body(84f)
        assertEquals(listOf(listOf(a, b, c)), nativeFusionGroups(listOf(c, a, b), 1f))
    }

    @Test fun isolatedButtonsStayOutsideTheSharedMaterial() {
        fun body(x: Float) = nativeFusionBody(Rect(x, 0f, x + 40f, 40f), 1f, 1f, 0f, 0f, 0f, -1)
        val a = body(0f); val b = body(60f); val c = body(102f)
        assertEquals(listOf(listOf(b, c)), nativeFusionGroups(listOf(a, b, c), 1f))
        assertTrue(nativeFusionGroups(listOf(a), 1f).isEmpty())
    }
}
