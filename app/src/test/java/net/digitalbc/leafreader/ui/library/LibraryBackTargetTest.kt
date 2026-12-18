package net.digitalbc.leafreader.ui.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** LEAF-23: Back while Recently Added is shown must not close the hidden server navigation. */
class LibraryBackTargetTest {
    private fun target(
        detail: Boolean = false, search: Boolean = false, recent: Boolean = false,
        shelf: Boolean = false, series: Boolean = false, collection: Boolean = false,
    ) = libraryBackTarget(detail, search, recent, shelf, series, collection)

    @Test fun recentlyAddedIsLeftBeforeAnyHiddenServerNavigation() {
        assertEquals(LibraryBackTarget.RECENTLY_ADDED, target(recent = true, series = true, collection = true))
        assertEquals(LibraryBackTarget.RECENTLY_ADDED, target(recent = true, shelf = true))
        assertEquals(LibraryBackTarget.RECENTLY_ADDED, target(recent = true))
    }

    @Test fun serverNavigationClosesInnermostFirstWhenVisible() {
        assertEquals(LibraryBackTarget.SHELF_SERIES, target(shelf = true, series = true, collection = true))
        assertEquals(LibraryBackTarget.REMOTE_SERIES, target(series = true, collection = true))
        assertEquals(LibraryBackTarget.REMOTE_COLLECTION, target(collection = true))
        assertNull(target())
    }

    @Test fun detailAndSearchKeepTheirOwnBackHandling() {
        assertNull(target(detail = true, recent = true, series = true))
        assertNull(target(search = true, recent = true, collection = true))
    }
}
