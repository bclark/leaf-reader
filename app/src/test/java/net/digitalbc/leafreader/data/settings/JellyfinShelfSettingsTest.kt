package net.digitalbc.leafreader.data.settings

import android.content.Context
import net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry
import net.digitalbc.leafreader.data.jellyfin.JellyfinItem
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class JellyfinShelfSettingsTest {
    private val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("shelf", Context.MODE_PRIVATE)
    private val settings = AppSettings(prefs).apply {
        jellyfinServerUrl = "https://jellyfin.example"
        jellyfinServerId = "server"
        jellyfinUserId = "one"
    }
    private val issue = JellyfinCatalogueEntry(
        JellyfinItem("same", "Example #1", false, "cbz", path = "/private/example.cbz"), "Book", false,
    )

    @Test fun defaultShowsEverythingAndSwitchDoesNotClearShelf() {
        assertFalse(settings.onlyAddedJellyfin)
        assertTrue(settings.jellyfinShelf().isEmpty())
        settings.onlyAddedJellyfin = true
        settings.toggleJellyfinShelf(issue)
        settings.onlyAddedJellyfin = false
        settings.onlyAddedJellyfin = true
        val reopened = AppSettings(prefs)
        assertTrue(reopened.onlyAddedJellyfin)
        assertEquals("same", reopened.jellyfinShelf().single().item.id)
        assertNull(reopened.jellyfinShelf().single().item.path)
        reopened.toggleJellyfinShelf(issue)
        assertTrue(reopened.jellyfinShelf().isEmpty())
        assertTrue(reopened.onlyAddedJellyfin)
    }

    @Test fun scopeIsolatedAndUnsupportedItemsNeverAdded() {
        settings.onlyAddedJellyfin = true
        settings.toggleJellyfinShelf(issue)
        settings.jellyfinUserId = "two"
        assertFalse(settings.onlyAddedJellyfin)
        assertTrue(settings.jellyfinShelf().isEmpty())
        settings.toggleJellyfinShelf(issue.copy(item = issue.item.copy(container = "epub")))
        assertTrue(settings.jellyfinShelf().isEmpty())
        settings.jellyfinUserId = "one"
        assertTrue(settings.onlyAddedJellyfin)
        assertEquals("same", settings.jellyfinShelf().single().item.id)
        settings.jellyfinServerId = "other"
        assertTrue(settings.jellyfinShelf().isEmpty())
    }
}
