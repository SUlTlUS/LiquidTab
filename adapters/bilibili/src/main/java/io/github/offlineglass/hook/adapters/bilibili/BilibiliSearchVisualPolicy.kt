package io.github.offlineglass.hook.adapters.bilibili

import kotlin.math.roundToInt

/** Geometry policy used only by Bilibili's standalone search-results activity. */
internal object BilibiliSearchVisualPolicy {
    /**
     * Single switch for the structural underlap.
     *
     * The host's search AppBar uses a ScrollingViewBehavior subclass, so the
     * pager must NOT be reparented or offset by a Material hook. Only three
     * translations are applied once: the content container moves to window y=0,
     * the AppBar (with its strip inside) moves down to the chrome position, and
     * the sampled content is shifted inside the blur. Native layout, ViewPager
     * paging, tab clicks and list scrolling keep their original touch chain.
     */
    const val UNDERLAP_ENABLED = true

    fun rowInset(density: Float): Int = (12f * density).roundToInt()

    /**
     * Home's SECOND row (tabs_layout) is 36dp / 126px on this device, from
     * [42,337] to [1230,463]. The 44dp constant is the FIRST row capsule's
     * 154px hit box, not this row's visual height -- using it made the search
     * category strip taller than home instead of matching it.
     */
    const val HOME_SECOND_ROW_VISUAL_HEIGHT_DP = 36f

    fun categoryStripHeight(density: Float): Int =
        (HOME_SECOND_ROW_VISUAL_HEIGHT_DP * density).roundToInt()

    /** One capsule spans the native input field, its margin gap and the action button. */
    fun mergedFieldWidth(fieldWidth: Int, gapToAction: Int, actionWidth: Int): Int =
        (fieldWidth.coerceAtLeast(0) + gapToAction.coerceAtLeast(0) +
            actionWidth.coerceAtLeast(0)).coerceAtLeast(0)

    /**
     * Total lift for the content container.
     *
     * Lifting by [contentTopInWindow] alone only puts the CONTAINER at y=0.
     * Inside it the host still stacks the AppBar (44dp) and the filter AppBar
     * (40dp) above the opaque SwipeRefreshLayout plate, so that plate -- whose
     * top edge is the visible boundary behind the progressive band -- stays
     * ~294px down the screen. Adding their layout-space height to the lift
     * puts the plate itself at window y = 0, i.e. no boundary inside the band.
     */
    fun underlapLift(contentTopInWindow: Int, plateOffset: Int): Int =
        (contentTopInWindow.coerceAtLeast(0) + plateOffset.coerceAtLeast(0)).coerceAtLeast(0)

    data class CapsuleGeometry(
        val height: Int,
        val top: Int,
        val spans: List<BilibiliVisualPolicy.ToolbarSpan>,
    )

    /** Window-space geometry for the search result page's underlapped chrome. */
    data class UnderlapGeometry(
        /** Pixels the content container has to move up to reach window y = 0. */
        val contentShift: Int,
        /** Window y of the floating category strip. */
        val stripTop: Int,
        /** Window y of the filter-word row, which stays in the pager's subtree. */
        val filterTop: Int,
        /** Height of the progressive band: full strength at the top, clear at the strip bottom. */
        val blurHeight: Int,
        /** Top padding of every result list, keeping the first row below both chrome rows. */
        val listPaddingTop: Int,
    )

    /**
     * The native AppBar reserves the whole first screen for chrome, so the
     * progressive band has only a flat plate to sample. Lift the content to
     * the window top, pin the category strip just below the search row, and
     * reserve the same height inside the scrolling lists so the first result
     * stays visible while later rows can scroll behind the glass.
     */
    fun underlapGeometry(
        rowBottomInWindow: Int,
        contentTopInWindow: Int,
        stripHeight: Int,
        density: Float,
        /** 0 when the current result page has no filter-word row. */
        filterHeight: Int = 0,
    ): UnderlapGeometry? {
        if (rowBottomInWindow < 0 || contentTopInWindow <= 0 || stripHeight <= 0 ||
            filterHeight < 0 || density <= 0f) return null
        val gap = (4f * density).roundToInt()
        val tail = (8f * density).roundToInt()
        // A dedicated gap in front of the first row. The band fades out at
        // bandBottom, but a card starting exactly there still reads as blurred;
        // reserve real empty space so the first result is crisp at rest.
        val firstItemGap = (16f * density).roundToInt()
        val stripTop = rowBottomInWindow + gap
        // The band ends below the category strip. The filter words sit directly
        // under it: they live in the pager subtree, so drawing the band over
        // them would blur the words themselves.
        val bandBottom = stripTop + stripHeight + gap
        val filterBottom = bandBottom + filterHeight
        return UnderlapGeometry(
            contentShift = contentTopInWindow,
            stripTop = stripTop,
            filterTop = bandBottom,
            blurHeight = bandBottom,
            listPaddingTop = filterBottom + tail + firstItemGap,
        )
    }

    /** Match the home toolbar's 44dp capsules, 10dp gaps and 12dp screen edges. */
    fun capsuleGeometry(
        rowWidth: Int,
        density: Float,
        centerY: Int,
        minimumActionWidth: Int = 0,
    ): CapsuleGeometry? {
        if (rowWidth <= 0 || density <= 0f) return null
        val height = (BilibiliVisualPolicy.HOME_SECOND_ROW_CAPSULE_HEIGHT_DP * density).roundToInt()
        val gap = (10f * density).roundToInt()
        val edge = rowInset(density)
        val back = BilibiliVisualPolicy.ToolbarSpan(edge, edge + height)
        val actionWidth = maxOf(height, minimumActionWidth)
        val action = BilibiliVisualPolicy.ToolbarSpan(rowWidth - edge - actionWidth, rowWidth - edge)
        val search = BilibiliVisualPolicy.ToolbarSpan(back.right + gap, action.left - gap)
        if (search.width < height) return null
        return CapsuleGeometry(height, centerY - height / 2, listOf(back, search, action))
    }

    data class HeaderCapsuleBounds(
        val backLeft: Int,
        val backTop: Int,
        val backRight: Int,
        val backBottom: Int,
        val fieldLeft: Int,
        val fieldTop: Int,
        val fieldRight: Int,
        val fieldBottom: Int,
    )

    fun areHeaderControlsPadded(
        rowWidth: Int,
        expectedInset: Int,
        rowPaddingStart: Int,
        rowPaddingEnd: Int,
        backLeft: Int,
        backRight: Int,
        fieldLeft: Int,
        fieldRight: Int,
        actionLeft: Int,
        actionRight: Int,
    ): Boolean {
        if (rowWidth <= 0) return false
        val inset = expectedInset.coerceAtLeast(0)
        return rowPaddingStart >= inset &&
            rowPaddingEnd >= inset &&
            backLeft >= inset &&
            backRight > backLeft &&
            fieldLeft > backRight &&
            fieldRight > fieldLeft &&
            actionLeft > fieldRight &&
            actionRight > actionLeft &&
            actionRight <= rowWidth - inset
    }

    fun fallbackHeaderBounds(geometry: CapsuleGeometry): HeaderCapsuleBounds? {
        if (geometry.spans.size < 3 || geometry.height <= 0) return null
        val back = geometry.spans[0]
        val field = geometry.spans[1]
        val action = geometry.spans[2]
        val top = geometry.top
        val bottom = top + geometry.height
        val fieldRight = field.left + mergedFieldWidth(
            field.width,
            action.left - field.right,
            action.width,
        )
        return HeaderCapsuleBounds(
            backLeft = back.left,
            backTop = top,
            backRight = back.right,
            backBottom = bottom,
            fieldLeft = field.left,
            fieldTop = top,
            fieldRight = fieldRight,
            fieldBottom = bottom,
        )
    }
}
