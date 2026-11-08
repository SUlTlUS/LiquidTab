package io.github.offlineglass.hook.adapters.heybox

import org.junit.Assert.assertEquals
import org.junit.Test

class HeyboxSurfaceColorsTest {
    @Test fun transparentNavigationOnLightPageDoesNotBecomeBlack() {
        assertEquals(0xffffffff.toInt(), HeyboxSurfaceColors.resolve(null, 0x00000000, 0xffffffff.toInt(), false))
    }

    @Test fun contentSurfaceWinsOverDifferentNavigationAndThemeColors() {
        assertEquals(0xfffafafa.toInt(), HeyboxSurfaceColors.resolve(
            0xfffafafa.toInt(), 0xff000000.toInt(), 0xff121212.toInt(), true,
        ))
    }

    @Test fun translucentSourcesCannotLeaveTheWindowBackdropExposed() {
        assertEquals(0xffffffff.toInt(), HeyboxSurfaceColors.resolve(0x40ffffff, 0x00000000, 0x7f000000, false))
    }

    @Test fun opaqueDarkNavigationRemainsDarkWhenSystemIsLight() {
        assertEquals(0xff101010.toInt(), HeyboxSurfaceColors.resolve(null, 0xff101010.toInt(), 0xffffffff.toInt(), false))
    }

    @Test fun missingSurfacesUseAnOpaqueNightFallback() {
        assertEquals(0xff121212.toInt(), HeyboxSurfaceColors.resolve(null, null, null, true))
    }
}
