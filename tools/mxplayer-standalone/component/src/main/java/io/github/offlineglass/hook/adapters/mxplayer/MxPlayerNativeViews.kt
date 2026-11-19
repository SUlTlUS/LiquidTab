package io.github.offlineglass.hook.adapters.mxplayer

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch

internal object MxPlayerNativeViews {
    fun name(view: View): String? = AdapterNavigationSearch.resourceEntryName(view)

    fun tabs(row: ViewGroup): List<ViewGroup> {
        val visible = (0 until row.childCount).mapNotNull { row.getChildAt(it) as? ViewGroup }
            .filter { it.visibility == View.VISIBLE }
        if (visible.any { name(it) !in tabIds }) return emptyList()
        return visible.sortedBy { it.left }
    }

    fun selected(view: View): Boolean = view.isSelected || view.isActivated ||
        (view is ViewGroup && (0 until view.childCount).any { selected(view.getChildAt(it)) })

    fun label(view: View): String {
        if (view is TextView && view.text.isNotBlank()) return view.text.toString()
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            label(view.getChildAt(index)).takeIf(String::isNotBlank)?.let { return it }
        }
        return view.contentDescription?.toString().orEmpty()
    }

    fun icon(view: View): ImageView? {
        if (view is ImageView && view.visibility == View.VISIBLE) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            icon(view.getChildAt(index))?.let { return it }
        }
        return null
    }

    fun localMonochrome(view: ViewGroup): Boolean = (0 until view.childCount).any {
        view.getChildAt(it).javaClass.name == "com.mxtech.videoplayer.ad.view.NavigationTextView"
    }

    private val tabIds = setOf(
        "local_tab", "download_tab", "transfer_tab", "music_tab", "me_tab", "local", "online",
        "live_tab", "games_tab", "gold_tab", "mxtube_tab", "search_tab", "upcoming_tab",
        "fatafat", "bazaar_tab", "ott_download_tab",
    )
}
