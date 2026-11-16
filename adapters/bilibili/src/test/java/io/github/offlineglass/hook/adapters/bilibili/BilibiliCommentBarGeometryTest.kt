package io.github.offlineglass.hook.adapters.bilibili

import androidx.compose.ui.geometry.Rect
import io.github.offlineglass.rendering.NativeGlassFusionBody
import io.github.offlineglass.rendering.nativeFusionPairs
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.roundToInt

/** Off-device contract for the collapsed playback comment bar. */
class BilibiliCommentBarGeometryTest {

    @Test fun bothSurfacesUseTheStandardCapsuleHeight() {
        assertEquals(44, BilibiliCommentBarGlass.standardHeightPx(1f))
        assertEquals(88, BilibiliCommentBarGlass.standardHeightPx(2f))
        // Real device: 1272px wide at 2.75 density, 44dp = 121px.
        assertEquals(121, BilibiliCommentBarGlass.standardHeightPx(2.75f))
        assertEquals(154, BilibiliCommentBarGlass.standardHeightPx(3.5f))
        assertEquals(BilibiliVisualPolicy.HOME_SECOND_ROW_CAPSULE_HEIGHT_DP * 2.75f,
            BilibiliCommentBarGlass.standardHeightPx(2.75f).toFloat(), 0.5f)
    }

    @Test fun shortNativeCapsuleKeepsItsSpanAndCentre() {
        // 30dp input capsule at 2.75 density = 82px, centred at y=141.
        val field = checkNotNull(BilibiliCommentBarGlass.standardCapsule(30, 100, 800, 182, 121))
        assertEquals(30, field[0])
        assertEquals(800, field[2])
        assertEquals(121, field[3] - field[1])
        assertEquals(141, (field[1] + field[3]) / 2)
        // The 44dp emoji control is already at the standard height.
        val emoji = checkNotNull(BilibiliCommentBarGlass.standardCapsule(830, 81, 951, 202, 121))
        assertArrayEquals(intArrayOf(830, 81, 951, 202), emoji)
        assertEquals(field[1], emoji[1])
        assertEquals(field[3], emoji[3])
    }

    @Test fun oddHeightAndNegativeGeometryCannotProduceAGlassSurface() {
        val odd = checkNotNull(BilibiliCommentBarGlass.standardCapsule(10, 20, 110, 81, 121))
        assertEquals(121, odd[3] - odd[1])
        assertEquals(50, (odd[1] + odd[3]) / 2)
        assertNull(BilibiliCommentBarGlass.standardCapsule(10, 20, 10, 81, 121))
        assertNull(BilibiliCommentBarGlass.standardCapsule(10, 81, 110, 20, 121))
        assertNull(BilibiliCommentBarGlass.standardCapsule(10, 20, 110, 81, 0))
    }

    @Test fun emojiBecomesASquareAlignedWithTheInputInsteadOfASquashedCapsule() {
        val density = 2.75f
        val height = BilibiliCommentBarGlass.standardHeightPx(density)
        val field = checkNotNull(BilibiliCommentBarGlass.standardCapsule(0, 0, 1076, 120, height))
        val rowCentre = (field[1] + field[3]) / 2
        // Native Icon scope is just the 24dp glyph inside the 44dp button.
        val square = checkNotNull(
            BilibiliCommentBarGlass.standardSquare(980, 38, 1046, 104, rowCentre, height))
        assertEquals(height, square[2] - square[0])
        assertEquals(height, square[3] - square[1])
        assertEquals((980 + 1046) / 2, (square[0] + square[2]) / 2)
        assertEquals(rowCentre, (square[1] + square[3]) / 2)
        // Without a row the glyph's own centre is used; degenerate inputs vanish.
        val standalone = checkNotNull(
            BilibiliCommentBarGlass.standardSquare(980, 38, 1046, 104, null, height))
        assertEquals((38 + 104) / 2, (standalone[1] + standalone[3]) / 2)
        assertNull(BilibiliCommentBarGlass.standardSquare(0, 0, 0, 0, rowCentre, height))
        assertNull(BilibiliCommentBarGlass.standardSquare(980, 38, 1046, 104, rowCentre, 0))
    }

    @Test fun bottomPaddingScalesWithDensity() {
        assertEquals(8f, BilibiliCommentBarGlass.BOTTOM_PADDING_DP, 0f)
        assertEquals(8, BilibiliCommentBarGlass.bottomPaddingPx(1f))
        assertEquals(22, BilibiliCommentBarGlass.bottomPaddingPx(2.75f))
        assertEquals(28, BilibiliCommentBarGlass.bottomPaddingPx(3.5f))
    }

    @Test fun horizontalLayoutReservesRightMarginAndRestingGap() {
        val density = 3.5f
        val size = BilibiliCommentBarGlass.standardHeightPx(density)   // 154px (44dp)
        val rightPad = BilibiliCommentBarGlass.sidePaddingPx(density)  // 42px (12dp)
        val gap = BilibiliCommentBarGlass.gapPx(density)               // 28px (8dp)
        assertEquals(42, rightPad)
        assertEquals(28, gap)
        val width = 1076                       // native input capsule width
        val emojiCentre = width + size / 2     // round button flush with the right edge
        val box = BilibiliCommentBarGlass.barLayout(width, emojiCentre, size, rightPad, gap)
        assertEquals(1006, box[0])             // input shortened by 70px (20dp)
        assertEquals(1034, box[1])
        assertEquals(1188, box[2])
        assertEquals(-42, box[3])
        assertEquals(gap, box[1] - box[0])     // resting gap between the two capsules
        assertEquals(rightPad, (width + size) - box[2]) // right margin
        assertTrue(box[0] < width)
        // Zero padding keeps the native geometry exactly.
        val native = BilibiliCommentBarGlass.barLayout(width, emojiCentre, size, 0, 0)
        assertEquals(width, native[0])
        assertEquals(width, native[1])
        assertEquals(0, native[3])
        // The gap is still inside the 16dp pressed blend, so fusion stays reachable.
        assertTrue(gap < 16f * density)
    }

    @Test fun wideHostGapStillReachesThePressedBlend() {
        val density = 2.75f
        val pressed = 16f * density
        // Normal 30px gap: no geometry change, still separates at rest.
        assertEquals(0, BilibiliCommentBarGlass.fusionBridge(800, 830, density))
        // 60px gap is wider than the 44px pressed blend; bridge closes it.
        val bridge = BilibiliCommentBarGlass.fusionBridge(800, 860, density)
        assertEquals(9, bridge)
        assertTrue(860 - bridge - (800 + bridge) <= pressed)
        // Absurd gaps are capped, and overlapping controls are never widened.
        assertTrue(BilibiliCommentBarGlass.fusionBridge(0, 2000, density) <= (6f * density).roundToInt())
        assertEquals(0, BilibiliCommentBarGlass.fusionBridge(900, 830, density))
    }

    @Test fun restingBarStaysSeparatedButAPressDragFusesTheTwoSurfaces() {
        val density = 2.75f
        val field = checkNotNull(BilibiliCommentBarGlass.standardCapsule(30, 100, 800, 182, 121))
        val emoji = checkNotNull(BilibiliCommentBarGlass.standardCapsule(830, 81, 951, 202, 121))
        // Same row, 30px (~11dp) gap: wider than the 8dp resting blend,
        // narrower than the 16dp pressed blend.
        fun bodies(press: Float) = listOf(field, emoji).map { box ->
            NativeGlassFusionBody(Rect(box[0].toFloat(), box[1].toFloat(), box[2].toFloat(), box[3].toFloat()),
                770f, 121f, press, -1)
        }
        assertTrue(nativeFusionPairs(bodies(0f), density).isEmpty())
        assertEquals(1, nativeFusionPairs(bodies(1f), density).size)
        // A taller/shorter neighbour on another row can never fuse.
        val offRow = bodies(1f).toMutableList()
        offRow[1] = offRow[1].copy(bounds = Rect(830f, 400f, 951f, 521f))
        assertTrue(nativeFusionPairs(offRow, density).isEmpty())
    }
}
