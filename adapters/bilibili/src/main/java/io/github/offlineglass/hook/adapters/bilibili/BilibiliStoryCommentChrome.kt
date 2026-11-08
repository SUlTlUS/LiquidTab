package io.github.offlineglass.hook.adapters.bilibili

import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import de.robv.android.xposed.XposedBridge

/** Native comment3 main/reply strip; keep each layer's own list as its backdrop. */
internal class BilibiliStoryCommentChrome private constructor(
    row: View, private val bar: ViewGroup, private val content: View, val source: ViewGroup,
) {
    private data class Constraint(val params: Any, val field: java.lang.reflect.Field,
        val original: Int, val applied: Int)
    private data class Background(val view: View, val original: android.graphics.drawable.Drawable?)
    private val constraints = mutableListOf<Constraint>()
    private val relativeRules = mutableListOf<Triple<RelativeLayout.LayoutParams, Int, Int>>()
    private val backgrounds = mutableListOf<Background>()
    private val paddingBottom = source.paddingBottom
    private val clipToPadding = source.clipToPadding
    private var appliedPadding = -1
    private val emoji = row.findViewById<View>(row.biliId("emotion"))
    private val emojiParams = emoji?.layoutParams as? ViewGroup.MarginLayoutParams
    private val emojiGeometry = emojiParams?.let { intArrayOf(it.width, it.height, it.leftMargin, it.rightMargin,
        emoji.paddingLeft, emoji.paddingTop, emoji.paddingRight, emoji.paddingBottom) }

    init {
        val relative = content.layoutParams as? RelativeLayout.LayoutParams
        if (relative != null) {
            relativeRules += Triple(relative, RelativeLayout.ABOVE, relative.getRule(RelativeLayout.ABOVE))
            relative.removeRule(RelativeLayout.ABOVE)
        } else {
            change(content.layoutParams, "bottomToTop", -1)
            change(content.layoutParams, "bottomToBottom", 0)
            change(bar.layoutParams, "topToBottom", -1)
        }
        // Preserve the comment page background, clear only the input host chain.
        generateSequence(row as View?) { it.parent as? View }.takeWhile { it !== bar.parent }.forEach {
            backgrounds += Background(it, it.background)
            it.background = null
        }
        emojiGeometry?.let { old ->
            val inset = (5f * row.resources.displayMetrics.density).toInt()
            emojiParams!!.width = old[0] + 2 * inset
            emojiParams.height = old[1] + 2 * inset
            emojiParams.leftMargin = old[2] - inset
            emojiParams.rightMargin = old[3] - inset
            emoji!!.setPadding(old[4] + inset, old[5] + inset, old[6] + inset, old[7] + inset)
            emoji.layoutParams = emojiParams
        }
        content.requestLayout()
        bar.requestLayout()
        update()
        XposedBridge.log("[LiquidTab][CommentInput] native comment3 list/input overlay attached relative=${relative != null}")
    }

    private fun change(params: Any, name: String, value: Int) {
        val field = params.javaClass.getField(name)
        constraints += Constraint(params, field, field.getInt(params), value)
        field.setInt(params, value)
    }

    fun update() {
        val next = paddingBottom + bar.height
        if (appliedPadding != next) {
            source.setPadding(source.paddingLeft, source.paddingTop, source.paddingRight, next)
            source.clipToPadding = false
            appliedPadding = next
        }
    }

    fun restore() {
        constraints.forEach { if (it.field.getInt(it.params) == it.applied) it.field.setInt(it.params, it.original) }
        relativeRules.forEach { (params, rule, original) ->
            if (params.getRule(rule) == 0) params.addRule(rule, original)
        }
        backgrounds.forEach { if (it.view.background == null) it.view.background = it.original }
        if (source.paddingBottom == appliedPadding) source.setPadding(source.paddingLeft, source.paddingTop,
            source.paddingRight, paddingBottom)
        source.clipToPadding = clipToPadding
        emojiGeometry?.let { old ->
            if (emoji?.layoutParams === emojiParams) {
                emojiParams!!.width = old[0]; emojiParams.height = old[1]
                emojiParams.leftMargin = old[2]; emojiParams.rightMargin = old[3]
                emoji.setPadding(old[4], old[5], old[6], old[7])
                emoji.layoutParams = emojiParams
            }
        }
        content.requestLayout()
        bar.requestLayout()
    }

    companion object {
        fun attach(row: View): BilibiliStoryCommentChrome? {
            val bar = generateSequence(row.parent as? View) { it.parent as? View }
                .firstOrNull { it.id == row.biliId("cmt3_fake_input_bar_container") } as? ViewGroup ?: return null
            val page = bar.parent as? ViewGroup ?: return null
            // Reply details use a RelativeLayout with a local SwipeRefreshLayout,
            // whereas Story's main sheet uses comment_main and constraints.
            val content = (0 until page.childCount).map { page.getChildAt(it) }
                .firstOrNull { it.id == row.biliId("comment_main") || it.id == row.biliId("cmt3_swipe_refresh") } ?: return null
            if (content.parent !== page) return null
            val list = content.findViewById<View>(row.biliId("cmt3_recycler")) as? ViewGroup ?: return null
            val contentParams = content.layoutParams
            val barParams = bar.layoutParams
            if (contentParams is RelativeLayout.LayoutParams) {
                if (contentParams.getRule(RelativeLayout.ABOVE) != bar.id ||
                    barParams !is RelativeLayout.LayoutParams ||
                    barParams.getRule(RelativeLayout.ALIGN_PARENT_BOTTOM) == 0) return null
                return BilibiliStoryCommentChrome(row, bar, content, list)
            }
            if (runCatching {
                contentParams.javaClass.getField("bottomToTop").getInt(contentParams) == bar.id &&
                    barParams.javaClass.getField("topToBottom").getInt(barParams) == content.id &&
                    contentParams.javaClass.getField("bottomToBottom") != null
            }.getOrDefault(false).not()) return null
            return BilibiliStoryCommentChrome(row, bar, content, list)
        }
    }
}
