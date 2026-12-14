package io.github.offlineglass.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ManagerPagePagerTest {
    @Test fun programmaticRapidTabSwitchesNeverBounceBackToFirstClick() {
        val sync = ManagerPagerSyncState(ManagerPage.HOME)
        sync.onSelectedPageChanged(ManagerPage.APPS)
        sync.onSelectedPageChanged(ManagerPage.SETTINGS)

        assertNull(
            sync.consumeSettledPageIfUserSwipe(
                settledPage = ManagerPage.APPS,
                currentSelectedPage = ManagerPage.SETTINGS,
                isScrollInProgress = false,
            ),
        )

        val roundTrip = ManagerPagerSyncState(ManagerPage.HOME)
        roundTrip.onSelectedPageChanged(ManagerPage.APPS)
        roundTrip.onSelectedPageChanged(ManagerPage.HOME)

        assertNull(
            roundTrip.consumeSettledPageIfUserSwipe(
                settledPage = ManagerPage.APPS,
                currentSelectedPage = ManagerPage.HOME,
                isScrollInProgress = false,
            ),
        )
    }

    @Test fun userSwipeSyncsBottomBarOnlyAfterDragAndScrollSettle() {
        val sync = ManagerPagerSyncState(ManagerPage.HOME)
        sync.onUserDragStart()

        assertNull(
            sync.consumeSettledPageIfUserSwipe(
                settledPage = ManagerPage.APPS,
                currentSelectedPage = ManagerPage.HOME,
                isScrollInProgress = true,
            ),
        )
        assertNull(
            sync.consumeSettledPageIfUserSwipe(
                settledPage = ManagerPage.APPS,
                currentSelectedPage = ManagerPage.HOME,
                isScrollInProgress = false,
            ),
        )

        sync.onUserDragEnd()
        assertNull(
            sync.consumeSettledPageIfUserSwipe(
                settledPage = ManagerPage.APPS,
                currentSelectedPage = ManagerPage.HOME,
                isScrollInProgress = true,
            ),
        )

        assertEquals(
            ManagerPage.APPS,
            sync.consumeSettledPageIfUserSwipe(
                settledPage = ManagerPage.APPS,
                currentSelectedPage = ManagerPage.HOME,
                isScrollInProgress = false,
            ),
        )
        assertNull(
            sync.consumeSettledPageIfUserSwipe(
                settledPage = ManagerPage.SETTINGS,
                currentSelectedPage = ManagerPage.APPS,
                isScrollInProgress = false,
            ),
        )
    }

    @Test fun abortedUserDragClearsPendingStateAndDoesNotAffectLaterProgrammaticScroll() {
        val sync = ManagerPagerSyncState(ManagerPage.HOME)
        sync.onUserDragStart()
        sync.onUserDragEnd()

        assertNull(
            sync.consumeSettledPageIfUserSwipe(
                settledPage = ManagerPage.HOME,
                currentSelectedPage = ManagerPage.HOME,
                isScrollInProgress = false,
            ),
        )

        sync.onSelectedPageChanged(ManagerPage.APPS)
        sync.onSelectedPageChanged(ManagerPage.SETTINGS)
        assertNull(
            sync.consumeSettledPageIfUserSwipe(
                settledPage = ManagerPage.APPS,
                currentSelectedPage = ManagerPage.SETTINGS,
                isScrollInProgress = false,
            ),
        )
    }

    @Test fun bottomBarTapInterruptingUserSwipeFlingWins() {
        val sync = ManagerPagerSyncState(ManagerPage.HOME)
        sync.onUserDragStart()
        sync.onUserDragEnd()

        sync.onSelectedPageChanged(ManagerPage.SETTINGS)
        assertNull(
            sync.consumeSettledPageIfUserSwipe(
                settledPage = ManagerPage.APPS,
                currentSelectedPage = ManagerPage.SETTINGS,
                isScrollInProgress = false,
            ),
        )
    }

    @Test fun userSwipeInterruptingProgrammaticScrollSyncsSettledPage() {
        val sync = ManagerPagerSyncState(ManagerPage.HOME)
        sync.onSelectedPageChanged(ManagerPage.SETTINGS)

        sync.onUserDragStart()
        sync.onUserDragEnd()
        assertEquals(
            ManagerPage.HOME,
            sync.consumeSettledPageIfUserSwipe(
                settledPage = ManagerPage.HOME,
                currentSelectedPage = ManagerPage.SETTINGS,
                isScrollInProgress = false,
            ),
        )
    }
}
