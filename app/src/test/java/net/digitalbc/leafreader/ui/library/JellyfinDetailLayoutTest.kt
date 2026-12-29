package net.digitalbc.leafreader.ui.library

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import net.digitalbc.leafreader.data.db.ComicEntity
import net.digitalbc.leafreader.data.jellyfin.*
import net.digitalbc.leafreader.data.settings.ThemeMode
import net.digitalbc.leafreader.ui.theme.ComicReaderTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w412dp-h915dp")
class JellyfinDetailLayoutTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val calls = mutableListOf<String>()
    private val item = JellyfinItem("i", "The Dragon's Tooth", false, container = "cbz", seriesName = "Komona", productionYear = 2015)
    private val identity = JellyfinItemIdentity("s", "u", "i")
    private val people = listOf(JellyfinPerson("Ana Writer", "Writer")) +
        (1..3).map { JellyfinPerson("Cover Person $it", "CoverArtist") }
    private val copy = ComicEntity(id = 4, title = item.name, filePath = "/x.cbz", coverPath = null, format = "cbz",
        pageCount = 9, lastPage = 3, dateAdded = 0, lastOpened = 1, source = "jellyfin")

    private fun details(local: ComicEntity? = copy, inShelf: Boolean = true, importing: Boolean = false, test: () -> Unit) =
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            controller.get().setContent {
                ComicReaderTheme(mode = ThemeMode.SYSTEM) {
                    JellyfinDetailScreen(
                        JellyfinDetailState(item, identity, loading = false, localComic = local,
                            details = JellyfinItemDetails(identity, item, overview = "A quest.", people = people,
                                genres = listOf("Fantasy", "Humor"), indexNumber = 14)),
                        onRead = { calls += "read" }, importing = importing, importProgress = null, importDetail = null,
                        onBack = {}, onRetry = {}, onDownload = { calls += "download" }, onCancel = { calls += "cancel" },
                        cover = { _, modifier -> Box(modifier.testTag("cover")) },
                        onCreator = { calls += it.name },
                        onSync = if (local != null) ({ calls += "sync" }) else null,
                        onRemoveDownload = if (local != null) ({ calls += "removeDownload" }) else null,
                        confirmRemovalRequired = false,
                        inShelf = inShelf, onToggleShelf = { calls += "shelf" }, onAddToList = { calls += "list" })
                }
            }
            test()
        }

    private fun bounds(matcher: SemanticsMatcher) = compose.onNode(matcher).fetchSemanticsNode().boundsInRoot

    @Test fun phoneKeepsProgressBesideTheCoverAndReadUnderIt() = details {
        compose.onNodeWithText("Komona · Issue 14 · 2015").assertExists()
        compose.onNodeWithText("Saved on this device. In your library.").assertExists()
        val cover = bounds(hasTestTag("cover"))
        assertTrue(bounds(hasText("Page 4 of 9")).left > cover.right)
        assertTrue(bounds(hasText("Continue") and hasClickAction()).top >= cover.bottom)
        compose.onNodeWithText("Continue").performClick()
        assertEquals(listOf("read"), calls)
    }

    @Config(qualifiers = "en-rUS-w760dp-h840dp")
    @Test fun wideScreensPutReadBesideTheCover() = details {
        val cover = bounds(hasTestTag("cover"))
        val read = bounds(hasText("Continue") and hasClickAction())
        assertTrue(read.left > cover.right && read.bottom < cover.bottom)
    }

    @Test fun manageActionsLiveInTheTopMenu() = details {
        listOf("Manage comic", "Remove download", "Sync reading position", "Remove from Leaf").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
        for ((label, call) in listOf("Add to Reading List" to "list", "Remove download" to "removeDownload",
            "Sync reading position" to "sync", "Remove from Leaf" to "shelf")) {
            compose.onNodeWithContentDescription("Manage comic").performClick()
            compose.onNodeWithText(label).performClick()
            compose.runOnIdle { assertEquals(call, calls.last()) }
        }
    }

    @Test fun serverComicOffersReadAddAndDownload() = details(local = null, inShelf = false) {
        compose.onNodeWithText("Downloads first, then stays on this device.").assertExists()
        compose.onNodeWithText("Read").performClick()
        compose.onNodeWithText("Add to Leaf").performClick()
        compose.onNodeWithContentDescription("Manage comic").performClick()
        compose.onNodeWithText("Sync reading position").assertDoesNotExist()
        compose.onNodeWithText("Download for offline reading").performClick()
        compose.runOnIdle { assertEquals(listOf("read", "shelf", "download"), calls) }
    }

    @Test fun finishedComicSaysSoAndReadsAgain() = details(local = copy.copy(lastPage = 8)) {
        compose.onNodeWithText("Page 9 of 9").assertDoesNotExist()
        compose.onNodeWithText("Read again").assertHasClickAction()
    }

    @Test fun coverArtistsOpenAsCompactNames() = details {
        compose.onNode(hasScrollToIndexAction()).performScrollToKey("creators")
        compose.onNodeWithContentDescription("Cover Person 2", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Cover artists (3)").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Cover Person 2", substring = true).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("Cover Person 2"), calls) }
    }

    @Test fun downloadingCanBeCancelled() = details(local = null, importing = true) {
        compose.onNodeWithText("Cancel download").performClick()
        compose.runOnIdle { assertEquals(listOf("cancel"), calls) }
    }
}
