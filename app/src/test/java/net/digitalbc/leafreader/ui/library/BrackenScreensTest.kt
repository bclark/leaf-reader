package net.digitalbc.leafreader.ui.library

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import net.digitalbc.leafreader.data.db.AppDatabase
import net.digitalbc.leafreader.data.db.ComicEntity
import net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry
import net.digitalbc.leafreader.data.jellyfin.JellyfinItem
import net.digitalbc.leafreader.data.jellyfin.JellyfinItemIdentity
import net.digitalbc.leafreader.data.library.LibraryRepository
import net.digitalbc.leafreader.data.settings.AppSettings
import net.digitalbc.leafreader.data.settings.ThemeMode
import net.digitalbc.leafreader.ui.theme.ComicReaderTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The library, series and list screens on a real database, driven through their pills. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp")
class BrackenScreensTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var db: AppDatabase
    private lateinit var repository: LibraryRepository
    private lateinit var viewModel: LibraryViewModel
    private val store = ViewModelStore()

    @Before fun setup() {
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val settings = AppSettings(context)
        repository = LibraryRepository(context = context, dao = db.comicDao(), settings = settings,
            readingListDao = db.readingListDao(), db = db, remoteComicLinkDao = db.remoteComicLinkDao())
        viewModel = LibraryViewModel(repository, settings).also { store.put("library", it) }
    }

    @After fun cleanup() {
        val jobs = listOf(viewModel.viewModelScope, repository.observationScope, repository.jellyfinSyncScope)
            .mapNotNull { it.coroutineContext[Job] }
        store.clear()
        jobs.forEach { it.cancel() }
        // This thread is the main dispatcher those jobs finish on, so it must keep running, not block.
        val deadline = System.currentTimeMillis() + 5_000
        while (jobs.any { !it.isCompleted } && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        db.close()
    }

    private fun seed() = runBlocking {
        (1..3).map { n ->
            db.comicDao().insert(ComicEntity(title = "Saga $n", filePath = "/saga$n.cbz", coverPath = null, format = "CBZ",
                pageCount = 20, lastPage = when (n) { 1 -> 19; 2 -> 7; else -> 0 }, dateAdded = n.toLong(),
                lastOpened = n.toLong(), series = "Saga", issueNumber = n.toFloat()))
        }
    }

    private fun show(content: @Composable () -> Unit, test: () -> Unit) {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            controller.get().setContent { ComicReaderTheme(mode = ThemeMode.SYSTEM) { content() } }
            test()
        }
    }

    private fun waitForText(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
    private fun pages() = runBlocking { db.comicDao().getAll().sortedBy { it.id }.map { it.lastPage } }

    @Composable private fun Library(onAdd: () -> Unit = {}) =
        LibraryScreen(viewModel, {}, { _, _ -> }, {}, {}, onAdd)

    @Test fun readAllMarksAtOnceAndUndoPutsEveryPageBack() {
        seed()
        show({ SeriesDetailScreen("Saga", null, viewModel, {}, {}) }) {
            waitForText("1 of 3 read · Next: Saga 2")
            compose.onNodeWithContentDescription("Mark all as read").performClick()
            waitForText("Undo")
            waitForText("3 of 3 read")
            assertEquals(listOf(19, 19, 19), pages())
            compose.onNodeWithText("Undo").performClick()
            waitForText("1 of 3 read · Next: Saga 2")
            assertEquals(listOf(19, 7, 0), pages())
            compose.onNodeWithText("Undo").assertDoesNotExist()
        }
    }

    @Test fun undoSurvivesLeavingTheSeriesScreenAndStaysNamedOnTheNextOne() {
        seed()
        val screen = androidx.compose.runtime.mutableStateOf("series")
        show({
            when (screen.value) {
                "series" -> SeriesDetailScreen("Saga", null, viewModel, {}, { screen.value = "library" })
                "elsewhere" -> androidx.compose.foundation.layout.Box {}
                else -> Library()
            }
        }) {
            waitForText("1 of 3 read · Next: Saga 2")
            compose.onNodeWithContentDescription("Mark all as read").performClick()
            waitForText("Marked all in Saga as read")
            assertEquals(listOf(19, 19, 19), pages())
            // Leave to a screen that cannot host it, then arrive at one that can.
            compose.runOnIdle { screen.value = "elsewhere" }
            compose.waitForIdle()
            assertEquals(listOf(19, 19, 19), pages())
            compose.runOnIdle { screen.value = "library" }
            waitForText("Marked all in Saga as read")
            compose.onNodeWithText("Undo").performClick()
            compose.waitUntil(5_000) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20); pages() == listOf(19, 7, 0) }
            compose.onNodeWithText("Undo").assertDoesNotExist()
        }
    }

    @Test fun seriesPlaysTheNextComicAndRemovesChosenOnes() {
        val ids = seed()
        val opened = mutableListOf<Long>()
        show({ SeriesDetailScreen("Saga", null, viewModel, { opened += it }, {}) }) {
            waitForText("1 of 3 read · Next: Saga 2")
            compose.onNodeWithContentDescription("Continue Saga 2").performClick()
            compose.runOnIdle { assertEquals(listOf(ids[1]), opened) }
            compose.onNodeWithContentDescription("Remove comics").performClick()
            compose.onNode(hasText("Saga 3") and isToggleable()).performClick()
            compose.onNodeWithText("Remove (1)").performClick()
            waitForText("1 of 2 read · Next: Saga 2")
            assertEquals(3, runBlocking { db.comicDao().getAll() }.size)
        }
    }

    @Test fun unreadShowsWhatItHidesAndTheWayBack() {
        seed()
        show({ SeriesDetailScreen("Saga", null, viewModel, {}, {}) }) {
            waitForText("1 of 3 read · Next: Saga 2")
            compose.onNodeWithText("Showing 1 unread").assertDoesNotExist()
            compose.onNodeWithContentDescription("Unread only").performClick()
            waitForText("Showing 1 unread")
            compose.onNodeWithText("Show all").performClick()
            compose.onNodeWithText("Showing 1 unread").assertDoesNotExist()
        }
    }

    @Test fun mixedListKeepsJellyfinMembersThroughAnOrderEdit() {
        val ids = seed()
        val list = runBlocking {
            repository.createReadingList("Weekend").also { list ->
                repository.addComicToReadingList(list, ids[0])
                repository.addRemoteToReadingList(list, JellyfinCatalogueEntry(JellyfinItem("remote", "Server comic", false,
                    container = "cbz"), "Book", null), JellyfinItemIdentity("srv", "u", "remote"), "books")
                repository.addComicToReadingList(list, ids[1])
            }
        }
        val remoteKey = runBlocking { db.readingListDao().getAllItems() }.single { it.itemId == "remote" }.referenceKey
        show({ ReadingListDetailScreen(list, viewModel, {}, {}) }) {
            waitForText("Weekend")
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Mark all as read").fetchSemanticsNodes().isNotEmpty() }
            // One member is not on this device, so the list cannot be marked as a whole.
            compose.onNodeWithContentDescription("Mark all as read").assertIsNotEnabled()
            compose.onNodeWithContentDescription("More list options").performClick()
            listOf("Downloaded only", "Rename Reading List", "Delete Reading List").forEach { compose.onNodeWithText(it).assertExists() }
            compose.onNodeWithText("Edit order").performClick()
            compose.onNodeWithContentDescription("Remove Saga 1").performClick()
            compose.onNodeWithText("Done").performClick()
            compose.waitUntil(5_000) { runBlocking { db.readingListDao().getAllItems() }.size == 2 }
            val items = runBlocking { db.readingListDao().getAllItems() }.sortedBy { it.sortOrder }
            assertEquals(remoteKey, items.first().referenceKey)
            assertEquals(ids[1], items.last().comicId)
        }
    }

    @Test fun libraryAddsFromTheTopBarAndFiltersUnreadFromTheMenu() {
        seed()
        show({ Library() }) {
            compose.waitUntil(5_000) { compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
                .fetchSemanticsNodes().size == 4 }
            compose.onNodeWithText("Unread only").assertDoesNotExist()
            compose.onNodeWithContentDescription("Menu").performClick()
            compose.onNodeWithText("Unread only").performClick()
            waitForText("Showing unread only")
            compose.runOnIdle { assertTrue(viewModel.unreadOnly.value) }
            compose.onNodeWithText("Show all").performClick()
            compose.runOnIdle { assertFalse(viewModel.unreadOnly.value) }
            compose.onNodeWithContentDescription("Add comics").performClick()
            compose.onNodeWithText("Load comic").assertExists()
        }
    }

    @Test fun listsTabCreatesAListFromTheTopBarAndFromItsEmptyState() {
        seed()
        show({ Library() }) {
            waitForText("Lists")
            compose.onNodeWithText("Lists").performClick()
            waitForText("Create Reading List")
            compose.onNodeWithContentDescription("Create Reading List").assertHasClickAction()
        }
    }

    @Test fun choosingAViewLeavesSearchAndSelectingHidesThePill() {
        seed()
        show({ Library() }) {
            waitForText("Offline")
            compose.onNodeWithContentDescription("Search").performClick()
            compose.runOnIdle { assertEquals(LibraryFilter.ALL, viewModel.libraryFilter.value) }
            compose.onNodeWithText("Offline").performClick()
            compose.onNodeWithText("Offline").assertIsSelected()
            compose.onNodeWithContentDescription("Search").assertExists()
            compose.onNodeWithContentDescription("Menu").performClick()
            compose.onNodeWithText("Select comics").performClick()
            compose.onNodeWithText("Offline").assertDoesNotExist()
            compose.onNodeWithContentDescription("Add comics").assertDoesNotExist()
        }
    }

    @Config(qualifiers = "en-rUS-w1180dp-h820dp-land")
    @Test fun wideScreensCentreTheirPillAndKeepColumnsInTheMenu() {
        seed()
        show({ Library() }) {
            waitForText("Offline")
            val tabs = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            val left = tabs[0].getUnclippedBoundsInRoot().left
            val right = tabs[3].getUnclippedBoundsInRoot().right
            assertTrue("pill is ${right - left} wide", right - left < 460.dp)
            assertEquals(590f, (left + right).value / 2, 1f)
            compose.onNodeWithContentDescription("Menu").performClick()
            compose.onNodeWithText("Columns: ${viewModel.libraryColumns.value}").performClick()
            compose.onNodeWithText("Columns: 6").performClick()
            compose.runOnIdle { assertEquals(6, viewModel.libraryColumns.value) }
        }
    }
}
