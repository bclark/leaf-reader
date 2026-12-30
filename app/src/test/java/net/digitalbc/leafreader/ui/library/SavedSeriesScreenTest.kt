package net.digitalbc.leafreader.ui.library

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import net.digitalbc.leafreader.data.db.AppDatabase
import net.digitalbc.leafreader.data.db.ComicEntity
import net.digitalbc.leafreader.data.db.RemoteComicLinkEntity
import net.digitalbc.leafreader.data.jellyfin.*
import net.digitalbc.leafreader.data.library.LibraryRepository
import net.digitalbc.leafreader.data.settings.AppSettings
import net.digitalbc.leafreader.data.settings.ThemeMode
import net.digitalbc.leafreader.ui.theme.ComicReaderTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** A series saved from Jellyfin, opened from the library: #1 read and #2 started on this device, #3 server only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w412dp-h915dp")
class SavedSeriesScreenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var db: AppDatabase
    private lateinit var settings: AppSettings
    private lateinit var repository: LibraryRepository
    private lateinit var viewModel: LibraryViewModel
    private val store = ViewModelStore()
    private val key = javax.crypto.spec.SecretKeySpec(ByteArray(32) { 7 }, "AES")
    private val opened = mutableListOf<Long>()
    private val browsed = mutableListOf<String>()
    private var ids = emptyList<Long>()
    private var activity: ComponentActivity? = null

    private val entries = (1..3).map { n ->
        JellyfinCatalogueEntry(JellyfinItem("j$n", "Saga #$n", false, container = "cbz", seriesName = "Saga"),
            "Book", false, seriesId = "saga", issueNumber = n.toDouble())
    }

    @Before fun setup() {
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        settings = AppSettings(context).apply {
            jellyfinServerUrl = "http://127.0.0.1:9"
            jellyfinServerId = "server"
            jellyfinUserId = "user"
            onlyAddedJellyfin = true
        }
        entries.forEach(settings::toggleJellyfinShelf)
        val credentials = JellyfinCredentialStore(context, keyProvider = { key }).apply {
            saveAuth(JellyfinAuth("synthetic", "user", "server", "Reader"))
        }
        repository = LibraryRepository(context = context, dao = db.comicDao(), settings = settings,
            readingListDao = db.readingListDao(), db = db, remoteComicLinkDao = db.remoteComicLinkDao(),
            jellyfinCredentialStore = credentials)
        ids = runBlocking {
            (1..2).map { n ->
                val file = File(context.cacheDir, "saga$n.cbz").apply {
                    java.util.zip.ZipOutputStream(outputStream()).use { zip ->
                        repeat(20) { zip.putNextEntry(java.util.zip.ZipEntry("%02d.jpg".format(it))); zip.write(1) }
                    }
                }
                db.comicDao().insert(ComicEntity(title = "Saga #$n", filePath = file.path, coverPath = null, format = "cbz",
                    pageCount = 20, lastPage = if (n == 1) 19 else 7, dateAdded = n.toLong(), lastOpened = n.toLong(),
                    source = "jellyfin")).also {
                    db.remoteComicLinkDao().insert(RemoteComicLinkEntity(comicId = it, provider = "jellyfin",
                        serverId = "server", userId = "user", itemId = "j$n", downloadedAt = 1L))
                }
            }
        }
        // Details never arrive, so a download that starts from here stays in progress.
        viewModel = LibraryViewModel(repository, settings, loadJellyfinDetails = { awaitCancellation() })
            .also { store.put("library", it) }
        viewModel.setLibraryFilter(LibraryFilter.SERIES)
    }

    @After fun cleanup() {
        val jobs = listOf(viewModel.viewModelScope, repository.observationScope, repository.jellyfinSyncScope)
            .mapNotNull { it.coroutineContext[Job] }
        store.clear()
        jobs.forEach { it.cancel() }
        val deadline = System.currentTimeMillis() + 5_000
        while (jobs.any { !it.isCompleted } && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        db.close()
    }

    private fun waitForText(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun series(header: String = "1 of 3 read · 2 offline", test: () -> Unit) =
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            activity = controller.get()
            controller.get().setContent {
                ComicReaderTheme(mode = ThemeMode.SYSTEM) {
                    LibraryScreen(viewModel, { opened += it }, { _, _ -> }, {}, {}, {},
                        onOpenJellyfin = { browsed += it }, settings = settings)
                }
            }
            val stack = hasContentDescription("saved issues", substring = true) and hasClickAction()
            compose.waitUntil(5_000) { compose.onAllNodes(stack).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodes(stack).onFirst().performClick()
            waitForText(header)
            test()
        }

    /** Leaves only the server comic unread, so play has to download it. */
    private fun seriesWithOnlyTheServerComicLeft(test: () -> Unit) {
        runBlocking { db.comicDao().updateCompletion(ids[1], true) }
        series("2 of 3 read · 2 offline", test)
    }

    /** The system Back gesture, delivered through the activity's real dispatcher rather than the header arrow. */
    private fun systemBack() {
        compose.runOnUiThread { activity!!.onBackPressedDispatcher.onBackPressed() }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun comic(n: Int) = compose.onNode(hasContentDescription("Saga #$n.", substring = true))

    @Test fun pillReplacesTheLibraryTabsAndCoversCarryNoButtons() = series {
        listOf("Unread only", "Offline only", "Continue Saga #2", "Add comics", "Remove comics").forEach {
            compose.onNodeWithContentDescription(it).assertHasClickAction()
        }
        compose.onNodeWithText("Lists").assertDoesNotExist()
        compose.onNodeWithText("Back to library").assertDoesNotExist()
        compose.onAllNodesWithContentDescription("Shelf actions", substring = true).assertCountEquals(0)
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Lists")
    }

    @Test fun playOpensTheNextUnreadComicOnThisDevice() = series {
        compose.onNodeWithContentDescription("Continue Saga #2").performClick()
        compose.waitUntil(5_000) { opened.isNotEmpty() }
        assertEquals(listOf(ids[1]), opened)
        assertNull(viewModel.jellyfinDetail.value)
    }

    @Test fun playDownloadsAServerComicInPlaceAndCanBeCancelled() = seriesWithOnlyTheServerComicLeft {
        compose.onNodeWithContentDescription("Download and read Saga #3").performClick()
        waitForText("Downloading Saga #3…")
        compose.onNodeWithText("Comic details").assertDoesNotExist()
        compose.onNodeWithContentDescription("Cancel download").performClick()
        waitForText("2 of 3 read · 2 offline")
        assertNull(viewModel.jellyfinDetail.value)
        assertEquals(emptyList<Long>(), opened)
    }

    @Test fun leavingTheSeriesDropsThePendingRead() = seriesWithOnlyTheServerComicLeft {
        compose.onNodeWithContentDescription("Download and read Saga #3").performClick()
        waitForText("Downloading Saga #3…")
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Lists")
        assertNull(viewModel.jellyfinDetail.value)
    }

    @Test fun systemBackWhileDownloadAndReadLeavesLikeTheHeaderAndDropsThePendingRead() = seriesWithOnlyTheServerComicLeft {
        compose.onNodeWithContentDescription("Download and read Saga #3").performClick()
        waitForText("Downloading Saga #3…")
        // Details are hidden while the download is pending, so nothing but the series may own Back.
        assertEquals("j3", viewModel.jellyfinDetail.value?.item?.id)
        systemBack()
        waitForText("Lists")
        assertNull(viewModel.jellyfinDetail.value)
        assertEquals(emptyList<Long>(), opened)
        assertEquals(false, activity!!.isFinishing)
        // The pending read is gone, so reopening the series shows Play afresh rather than a stale download.
        compose.onNode(hasContentDescription("saved issues", substring = true) and hasClickAction()).performClick()
        waitForText("2 of 3 read · 2 offline")
        compose.onNodeWithContentDescription("Download and read Saga #3").assertExists()
    }

    @Test fun systemBackStillClosesTheSeriesWhenNothingIsPending() = series {
        systemBack()
        waitForText("Lists")
        assertEquals(false, activity!!.isFinishing)
    }

    @Test fun playSaysSoWhenTheCopyOnThisDeviceIsDamaged() {
        File(RuntimeEnvironment.getApplication().cacheDir, "saga2.cbz").writeText("")
        series("1 of 3 read · 1 offline") {
            compose.onNodeWithContentDescription("Download and read Saga #2").performClick()
            waitForText(RuntimeEnvironment.getApplication().getString(net.digitalbc.leafreader.R.string.jellyfin_copy_unavailable))
            assertNull(viewModel.jellyfinDetail.value)
            assertEquals(emptyList<Long>(), opened)
        }
    }

    @Test fun offlineOnlyPlayUsesADownloadedCopyAndNeverTheServerOnlyComic() = seriesWithOnlyTheServerComicLeft {
        compose.onNodeWithContentDescription("Offline only").performClick()
        waitForText("Showing 2 offline")
        compose.onNodeWithContentDescription("Download and read Saga #3").assertDoesNotExist()
        compose.onNodeWithContentDescription("Read Saga #1 again").performClick()
        compose.waitUntil(5_000) { opened.isNotEmpty() }
        assertEquals(listOf(ids[0]), opened)
        assertNull(viewModel.jellyfinDetail.value)
        compose.onNodeWithText("Downloading Saga #3…").assertDoesNotExist()
    }

    @Test fun offlineOnlyPlayPrefersTheNextUnreadDownloadedCopy() = series {
        compose.onNodeWithContentDescription("Offline only").performClick()
        waitForText("Showing 2 offline")
        compose.onNodeWithContentDescription("Continue Saga #2").performClick()
        compose.waitUntil(5_000) { opened.isNotEmpty() }
        assertEquals(listOf(ids[1]), opened)
        assertNull(viewModel.jellyfinDetail.value)
    }

    @Test fun offlineOnlyWithNoDownloadedCopyOffersNoPlayAndRequestsNothing() {
        runBlocking { ids.forEach { db.comicDao().delete(it) } }
        series("0 of 3 read · 0 offline") {
            compose.onNodeWithContentDescription("Download and read Saga #1").assertExists()
            compose.onNodeWithContentDescription("Offline only").performClick()
            waitForText("Showing 0 offline")
            listOf("Download and read", "Start", "Continue", "Read").forEach {
                compose.onAllNodes(hasContentDescription(it, substring = true) and hasClickAction() and
                    hasContentDescription("Saga #", substring = true)).assertCountEquals(0)
            }
            compose.onAllNodesWithContentDescription("Cancel download").assertCountEquals(0)
            assertNull(viewModel.jellyfinDetail.value)
            assertEquals(emptyList<Long>(), opened)
            compose.onNodeWithText("Show all").performClick()
            compose.onNodeWithContentDescription("Download and read Saga #1").assertExists()
        }
    }

    @Test fun filtersSayWhatTheyHideAndShowAllClearsBoth() = series {
        compose.onNodeWithContentDescription("Offline only").performClick()
        waitForText("Showing 2 offline")
        comic(3).assertDoesNotExist()
        compose.onNodeWithContentDescription("Unread only").performClick()
        waitForText("Showing 0 unread and offline")
        compose.onNodeWithText("Show all").performClick()
        comic(3).assertExists()
        compose.onNodeWithText("Show all").assertDoesNotExist()
    }

    @Test fun offlineFilterEndsWhenTheSeriesIsLeft() = series {
        compose.onNodeWithContentDescription("Offline only").performClick()
        waitForText("Showing 2 offline")
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Lists")
        compose.onNode(hasContentDescription("saved issues", substring = true) and hasClickAction()).performClick()
        waitForText("1 of 3 read · 2 offline")
        compose.onNodeWithText("Show all").assertDoesNotExist()
        comic(3).assertExists()
    }

    @Test fun removingChosenComicsCanBeUndone() = series {
        compose.onNodeWithContentDescription("Remove comics").performClick()
        compose.onNode(hasText("Saga #3") and isToggleable()).performClick()
        compose.onNodeWithText("Remove (1)").performClick()
        waitForText("1 of 2 read · 2 offline")
        compose.onNodeWithText("Undo").performClick()
        waitForText("1 of 3 read · 2 offline")
        assertEquals(entries.toSet(), settings.jellyfinShelf().toSet())
        assertEquals(2, runBlocking { db.comicDao().getAll() }.size)
    }

    @Test fun removingEverythingReturnsToTheLibraryAndUndoStillWorks() = series {
        compose.onNodeWithContentDescription("Remove comics").performClick()
        compose.onNodeWithText("Select all").performClick()
        compose.onNodeWithText("Remove (3)").performClick()
        waitForText("Lists")
        assertEquals(0, settings.jellyfinShelf().size)
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(5_000) { settings.jellyfinShelf().size == 3 }
    }

    @Test fun holdingACoverOffersItsActions() = series {
        comic(2).performTouchInput { longClick() }
        listOf("Comic details", "Add to Reading List", "Remove download", "Remove from Leaf").forEach {
            compose.onNodeWithText(it).assertExists()
        }
        compose.onNodeWithText("Comic details").performClick()
        compose.waitUntil(5_000) { viewModel.jellyfinDetail.value?.item?.id == "j2" }
    }

    @Test fun addOpensJellyfinAtThisSeries() = series {
        compose.onNodeWithContentDescription("Add comics").performClick()
        compose.runOnIdle { assertEquals(listOf("Saga"), browsed) }
    }

    @Test fun restoringShelfEntriesNeverDuplicatesOrCrossesAccounts() {
        val scope = settings.jellyfinShelfKey
        settings.removeFromJellyfinShelf(scope, setOf("j1", "j2"))
        settings.toggleJellyfinShelf(entries[0])
        settings.restoreToJellyfinShelf(scope, entries)
        assertEquals(3, settings.jellyfinShelf().size)
        settings.removeFromJellyfinShelf(scope, setOf("j1"))
        settings.jellyfinUserId = "someone-else"
        settings.restoreToJellyfinShelf(scope, entries)
        assertEquals(0, settings.jellyfinShelf().size)
    }
}
