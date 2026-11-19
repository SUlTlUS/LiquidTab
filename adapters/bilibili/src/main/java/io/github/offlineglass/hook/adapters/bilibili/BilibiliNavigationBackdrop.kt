package io.github.offlineglass.hook.adapters.bilibili

/**
 * Pure policy for stripping Bilibili bottom-navigation solid/skin backgrounds
 * while keeping tab icons, labels, unread badges and the publish button intact.
 */
internal object BilibiliNavigationBackdrop {
    enum class Action { KEEP, STRIP_CHROME, HIDE_VIEW }

    const val SKIN_STRIP_NAME = "tab_background"
    const val PUBLISH_ICON_NAME = "home_publish_icon"
    val ICON_NAMES = setOf("tab_icon", "tab_image", "tab_svg", "bubble_icon", "tab_icon_cover", PUBLISH_ICON_NAME)
    val LABEL_NAMES = setOf("tab_text", "tab_comment")
    private val TAB_HOST_IDS = setOf("bottom_navigation", "tab_host")
    private val BADGE_HINTS = listOf("badge", "dot", "red", "count", "num", "unread", "tip", "notice", "msg")
    private val BACKGROUND_HINTS = listOf("background", "divider", "shadow")

    fun isTabHostIdentity(className: String?, resourceName: String?): Boolean =
        className?.endsWith(".TabHost") == true ||
            className == "TabHost" ||
            resourceName?.lowercase()?.trim() in TAB_HOST_IDS

    fun isPublishIdentity(className: String?, resourceName: String?): Boolean =
        className?.endsWith("HomeTabPublishView") == true ||
            resourceName?.lowercase()?.trim() == PUBLISH_ICON_NAME

    fun isBadgeName(name: String?): Boolean {
        val value = name?.lowercase()?.trim().orEmpty()
        if (value.isEmpty() || value in ICON_NAMES || value in LABEL_NAMES || value == SKIN_STRIP_NAME) return false
        return value == "bubble" || value == "bubble_text" || BADGE_HINTS.any(value::contains)
    }

    fun isBackgroundName(name: String?): Boolean {
        val value = name?.lowercase()?.trim().orEmpty()
        if (value.isEmpty() || value in ICON_NAMES || value in LABEL_NAMES || isBadgeName(value)) return false
        return value == SKIN_STRIP_NAME || value.endsWith("_bg") || BACKGROUND_HINTS.any(value::contains)
    }

    fun classifyView(
        isSourceRoot: Boolean,
        isSlot: Boolean,
        isPublishSlot: Boolean,
        isContainer: Boolean,
        isTextView: Boolean,
        isImageView: Boolean,
        hasFlatSolidDrawable: Boolean,
        resourceName: String?,
        className: String? = null,
        widthPx: Int,
        heightPx: Int,
        slotWidthPx: Int,
        slotHeightPx: Int,
        density: Float,
    ): Action {
        val entryName = resourceName?.lowercase()?.trim()
        if (entryName == SKIN_STRIP_NAME) return Action.HIDE_VIEW
        if (isSourceRoot) return Action.STRIP_CHROME
        if (isPublishSlot || isPublishIdentity(className, entryName)) return Action.KEEP
        if (entryName in ICON_NAMES) {
            return if (isImageView && hasFlatSolidDrawable) Action.HIDE_VIEW else Action.STRIP_CHROME
        }
        if (entryName in LABEL_NAMES) return Action.STRIP_CHROME
        if (isBadgeName(entryName) || (isTextView && entryName !in LABEL_NAMES)) return Action.KEEP
        if (isBackgroundName(entryName)) return Action.HIDE_VIEW
        if (isSlot || isContainer) return Action.STRIP_CHROME

        val smallBadge = density > 0f && widthPx > 0 && heightPx > 0 && (
            (widthPx <= (20f * density) && heightPx <= (20f * density)) ||
                (slotWidthPx > 0 && slotHeightPx > 0 &&
                    widthPx <= slotWidthPx * 0.35f && heightPx <= slotHeightPx * 0.35f)
            )
        if (smallBadge) return Action.KEEP
        if (isImageView && hasFlatSolidDrawable) return Action.HIDE_VIEW
        if (slotWidthPx > 0 && slotHeightPx > 0 &&
            widthPx >= slotWidthPx * 0.55f && heightPx >= slotHeightPx * 0.45f) {
            return Action.STRIP_CHROME
        }
        return Action.KEEP
    }
}
