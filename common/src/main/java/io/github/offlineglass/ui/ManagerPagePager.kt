package io.github.offlineglass.ui

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier

internal class ManagerPagerSyncState(initialPage: ManagerPage) {
    private var lastSelectedPage: ManagerPage = initialPage
    var isUserDragging by mutableStateOf(false)
        private set
    var awaitingUserSwipeSettle by mutableStateOf(false)
        private set

    fun onSelectedPageChanged(page: ManagerPage) {
        if (page != lastSelectedPage) {
            lastSelectedPage = page
            awaitingUserSwipeSettle = false
        }
    }

    fun onUserDragStart() {
        isUserDragging = true
        awaitingUserSwipeSettle = true
    }

    fun onUserDragEnd() {
        isUserDragging = false
    }

    fun consumeSettledPageIfUserSwipe(
        settledPage: ManagerPage,
        currentSelectedPage: ManagerPage,
        isScrollInProgress: Boolean,
    ): ManagerPage? {
        if (!awaitingUserSwipeSettle || isUserDragging || isScrollInProgress) return null
        awaitingUserSwipeSettle = false
        if (settledPage == currentSelectedPage) return null
        lastSelectedPage = settledPage
        return settledPage
    }
}

private data class PagerSettleSnapshot(
    val awaitingUserSwipe: Boolean,
    val dragging: Boolean,
    val scrolling: Boolean,
    val settledPage: ManagerPage,
)

/**
 * Hosts the manager's root pages and their predictive-back navigation state.
 * Bottom-bar clicks animate the pager, while a direct horizontal swipe updates
 * the selected bottom-bar item after the page settles.
 */
@Composable
internal fun BoxScope.ManagerPagePager(
    selectedPage: ManagerPage,
    onSelectedPage: (ManagerPage) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (ManagerPage) -> Unit,
) {
    val pages = ManagerPage.entries
    val pagerState = rememberPagerState(
        initialPage = pages.indexOf(selectedPage).coerceAtLeast(0),
        pageCount = { pages.size },
    )
    val sync = remember { ManagerPagerSyncState(selectedPage) }
    val currentSelectedPage by rememberUpdatedState(selectedPage)
    val currentOnSelectedPage by rememberUpdatedState(onSelectedPage)

    SideEffect { sync.onSelectedPageChanged(selectedPage) }

    LaunchedEffect(selectedPage) {
        val target = pages.indexOf(selectedPage).coerceAtLeast(0)
        if (pagerState.currentPage != target || pagerState.currentPageOffsetFraction != 0f) {
            pagerState.animateScrollToPage(target)
        }
    }
    LaunchedEffect(pagerState.interactionSource) {
        pagerState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> sync.onUserDragStart()
                is DragInteraction.Stop, is DragInteraction.Cancel -> sync.onUserDragEnd()
            }
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow {
            PagerSettleSnapshot(
                awaitingUserSwipe = sync.awaitingUserSwipeSettle,
                dragging = sync.isUserDragging,
                scrolling = pagerState.isScrollInProgress,
                settledPage = pages[pagerState.settledPage],
            )
        }.collect { snapshot ->
            val settled = sync.consumeSettledPageIfUserSwipe(
                settledPage = snapshot.settledPage,
                currentSelectedPage = currentSelectedPage,
                isScrollInProgress = snapshot.scrolling,
            )
            if (settled != null) currentOnSelectedPage(settled)
        }
    }

    HorizontalPager(
        state = pagerState,
        modifier = modifier,
        beyondViewportPageCount = pages.lastIndex,
        key = { pages[it].name },
    ) { page ->
        content(pages[page])
    }
}
