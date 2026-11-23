package io.github.offlineglass.hook.adapters.bilibili

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliThemeAnimationTest {
    @Test fun detectsHorizontalLoadingFrameSpriteStrip() {
        val strip = BilibiliThemeAnimation.detectSpriteStrip(widthPx = 960, heightPx = 120)
        assertNotNull(strip)
        assertEquals(8, strip?.frameCount)
        assertEquals(120, strip?.frameWidthPx)
        assertEquals(120, strip?.frameHeightPx)
        assertEquals(true, strip?.horizontal)
    }

    @Test fun detectsVerticalLoadingFrameSpriteStrip() {
        val strip = BilibiliThemeAnimation.detectSpriteStrip(widthPx = 96, heightPx = 576)
        assertNotNull(strip)
        assertEquals(6, strip?.frameCount)
        assertEquals(96, strip?.frameWidthPx)
        assertEquals(96, strip?.frameHeightPx)
        assertEquals(false, strip?.horizontal)
    }

    @Test fun ignoresSingleFrameAndInvalidSizes() {
        assertNull(BilibiliThemeAnimation.detectSpriteStrip(widthPx = 120, heightPx = 120))
        assertNull(BilibiliThemeAnimation.detectSpriteStrip(widthPx = 180, heightPx = 120))
        assertNull(BilibiliThemeAnimation.detectSpriteStrip(widthPx = 0, heightPx = 120))
        assertNull(BilibiliThemeAnimation.detectSpriteStrip(widthPx = 240, heightPx = 0))
    }

    @Test fun onlyLoadingAndProfileBackgroundCategoriesExpandByDefault() {
        assertTrue(isMaterialCategoryExpandedByDefault("加载动画"))
        assertTrue(isMaterialCategoryExpandedByDefault("个人主页背景"))
        assertFalse(isMaterialCategoryExpandedByDefault("顶部皮肤"))
        assertFalse(isMaterialCategoryExpandedByDefault("底部导航皮肤"))
        assertFalse(isMaterialCategoryExpandedByDefault("播放器装扮"))
        assertFalse(isMaterialCategoryExpandedByDefault("扩展素材包"))
        assertFalse(isMaterialCategoryExpandedByDefault("其他素材"))
    }
}
