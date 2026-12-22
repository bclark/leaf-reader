package net.digitalbc.leafreader.ui.library

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinueReadingTopAnchorTest {
    private val top = LibraryGridAnchor("series-first", 0, 0, false)

    @Test fun lateHeroMayReplaceAnUntouchedFirstItemBeforeOrAfterItsIndexShifts() {
        for (index in 0..1) {
            val tracker = ContinueReadingTopAnchor()
            tracker.observeWithoutHero(top)
            assertTrue(tracker.consumeOnInsert(top.copy(index = index)))
            assertFalse(tracker.consumeOnInsert(top.copy(index = index)))
        }
    }

    @Test fun intentionalOrRestoredScrollIsNotReset() {
        for (position in listOf(top.copy(index = 4), top.copy(offset = 9), top.copy(scrolling = true))) {
            val tracker = ContinueReadingTopAnchor()
            tracker.observeWithoutHero(top)
            tracker.observeWithoutHero(position)
            assertFalse(tracker.consumeOnInsert(position))
        }
    }

    @Test fun currentPositionIsRecheckedWhenTheHeroArrives() {
        for (position in listOf(top.copy(index = 3), top.copy(offset = 9), top.copy(scrolling = true),
            top.copy(key = "different-content"), top.copy(key = "continue-reading"))) {
            val tracker = ContinueReadingTopAnchor()
            tracker.observeWithoutHero(top)
            assertFalse(tracker.consumeOnInsert(position))
        }
    }

    @Test fun noPreviousGridLayoutDoesNotScheduleAnOverride() {
        val tracker = ContinueReadingTopAnchor()
        tracker.observeWithoutHero(top.copy(key = null))
        assertFalse(tracker.consumeOnInsert(top))
    }
}
