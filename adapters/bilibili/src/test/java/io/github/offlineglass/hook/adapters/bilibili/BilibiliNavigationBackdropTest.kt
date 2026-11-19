package io.github.offlineglass.hook.adapters.bilibili

import io.github.offlineglass.hook.adapters.bilibili.BilibiliNavigationBackdrop.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliNavigationBackdropTest {
    @Test fun stripsRootSlotsContainersIconsAndLabels() {
        assertEquals(Action.STRIP_CHROME, classify(isSourceRoot = true, isContainer = true, resourceName = "tab_host"))
        assertEquals(Action.STRIP_CHROME, classify(isSlot = true, isContainer = true))
        assertEquals(Action.STRIP_CHROME, classify(isContainer = true))
        assertEquals(Action.STRIP_CHROME, classify(isImageView = true, resourceName = "tab_icon"))
        assertEquals(Action.STRIP_CHROME, classify(isImageView = true, resourceName = "tab_svg"))
        assertEquals(Action.STRIP_CHROME, classify(isImageView = true, resourceName = "tab_image"))
        assertEquals(Action.STRIP_CHROME, classify(isImageView = true, resourceName = "bubble_icon"))
        assertEquals(Action.STRIP_CHROME, classify(isImageView = true, resourceName = "tab_icon_cover"))
        assertEquals(Action.STRIP_CHROME, classify(isTextView = true, resourceName = "tab_text"))
        assertEquals(Action.STRIP_CHROME, classify(isTextView = true, resourceName = "tab_comment"))
    }

    @Test fun hidesSkinStripAndFlatSolidImageOverlays() {
        assertEquals(Action.HIDE_VIEW, classify(isImageView = true, resourceName = "tab_background"))
        assertEquals(Action.HIDE_VIEW, classify(isImageView = true, resourceName = "bottom_bar_bg"))
        assertEquals(Action.HIDE_VIEW, classify(isImageView = true, resourceName = "tab_icon_background"))
        assertEquals(Action.HIDE_VIEW, classify(isImageView = true, hasFlatSolidDrawable = true, resourceName = "tab_icon_cover"))
        assertEquals(Action.HIDE_VIEW, classify(isImageView = true, hasFlatSolidDrawable = true, widthPx = 120, heightPx = 120))
    }

    @Test fun publishControlAndDescendantsAreKeptIntact() {
        assertEquals(Action.KEEP, classify(isSlot = true, isPublishSlot = true, isContainer = true))
        assertEquals(Action.KEEP, classify(isPublishSlot = true, isImageView = true, hasFlatSolidDrawable = true, resourceName = "home_publish_icon"))
        assertEquals(Action.KEEP, classify(isPublishSlot = true, isImageView = true, hasFlatSolidDrawable = true, resourceName = "publish_bg"))
        assertEquals(Action.KEEP, classify(isContainer = true, className = "com.bilibili.lib.homepage.widget.HomeTabPublishView"))
        assertEquals(Action.KEEP, classify(isImageView = true, hasFlatSolidDrawable = true, resourceName = "home_publish_icon"))
    }

    @Test fun preservesUnreadBadgesAndSmallDots() {
        assertTrue(BilibiliNavigationBackdrop.isBadgeName("tab_badge"))
        assertTrue(BilibiliNavigationBackdrop.isBadgeName("red_dot"))
        assertTrue(BilibiliNavigationBackdrop.isBadgeName("unread_count"))
        assertTrue(BilibiliNavigationBackdrop.isBadgeName("bubble_text"))
        assertFalse(BilibiliNavigationBackdrop.isBadgeName("bubble_icon"))
        assertFalse(BilibiliNavigationBackdrop.isBadgeName("tab_background"))

        assertEquals(Action.KEEP, classify(isTextView = true, resourceName = "tab_badge", widthPx = 42, heightPx = 42))
        assertEquals(Action.KEEP, classify(isTextView = true, widthPx = 36, heightPx = 36))
        assertEquals(Action.KEEP, classify(isImageView = true, hasFlatSolidDrawable = true, widthPx = 24, heightPx = 24))
        assertEquals(Action.KEEP, classify(widthPx = 18, heightPx = 18))
    }

    @Test fun stripsLargeUnnamedLeafBackgroundInsideSlot() {
        assertEquals(
            Action.STRIP_CHROME,
            classify(widthPx = 180, heightPx = 120, slotWidthPx = 216, slotHeightPx = 150),
        )
    }

    @Test fun identifiesBilibiliTabHostByClassOrResourceId() {
        assertTrue(BilibiliNavigationBackdrop.isTabHostIdentity("com.bilibili.lib.homepage.widget.TabHost", null))
        assertTrue(BilibiliNavigationBackdrop.isTabHostIdentity(null, "tab_host"))
        assertTrue(BilibiliNavigationBackdrop.isTabHostIdentity(null, "bottom_navigation"))
        assertFalse(BilibiliNavigationBackdrop.isTabHostIdentity("android.widget.FrameLayout", "tab_icon"))
    }

    private fun classify(
        isSourceRoot: Boolean = false,
        isSlot: Boolean = false,
        isPublishSlot: Boolean = false,
        isContainer: Boolean = false,
        isTextView: Boolean = false,
        isImageView: Boolean = false,
        hasFlatSolidDrawable: Boolean = false,
        resourceName: String? = null,
        className: String? = null,
        widthPx: Int = 96,
        heightPx: Int = 96,
        slotWidthPx: Int = 216,
        slotHeightPx: Int = 150,
        density: Float = 3f,
    ): Action = BilibiliNavigationBackdrop.classifyView(
        isSourceRoot = isSourceRoot,
        isSlot = isSlot,
        isPublishSlot = isPublishSlot,
        isContainer = isContainer,
        isTextView = isTextView,
        isImageView = isImageView,
        hasFlatSolidDrawable = hasFlatSolidDrawable,
        resourceName = resourceName,
        className = className,
        widthPx = widthPx,
        heightPx = heightPx,
        slotWidthPx = slotWidthPx,
        slotHeightPx = slotHeightPx,
        density = density,
    )
}
