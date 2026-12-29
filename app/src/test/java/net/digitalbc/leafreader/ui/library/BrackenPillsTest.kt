package net.digitalbc.leafreader.ui.library

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import net.digitalbc.leafreader.data.db.ComicEntity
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
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp")
class BrackenPillsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun show(content: @Composable () -> Unit, test: () -> Unit) {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            controller.get().setContent { ComicReaderTheme(mode = ThemeMode.SYSTEM) { content() } }
            test()
        }
    }

    private fun comic(id: Long, title: String) = ComicEntity(id = id, title = title, filePath = "/$id.cbz",
        coverPath = null, format = "CBZ", pageCount = 20, dateAdded = id, lastOpened = id)

    @Test fun libraryPillHasFourTabsAndReportsTheOneTapped() {
        val taps = mutableListOf<LibraryFilter>()
        show({ LibraryTabPill(LibraryFilter.SERIES, { taps += it }) }) {
            val tabs = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            tabs.assertCountEquals(4)
            listOf("Series", "Lists", "All", "Offline").forEachIndexed { i, name -> tabs[i].assertTextEquals(name) }
            compose.onNodeWithText("Series").assertIsSelected()
            compose.onNodeWithText("Offline").assertIsNotSelected().assertHeightIsAtLeast(48.dp).performClick()
            compose.runOnIdle { assertEquals(listOf(LibraryFilter.OFFLINE), taps) }
        }
    }

    @Composable private fun Pill(hasComics: Boolean = true, unread: Boolean = false, allRead: Boolean = false,
        canMarkAll: Boolean = true, play: PlayTarget? = PlayTarget("Saga 2", PlayKind.CONTINUE), calls: MutableList<String>,
        remove: Boolean = true) = CollectionPill(hasComics, unread, { calls += "unread $it" }, allRead, canMarkAll,
            { calls += "mark $it" }, play, { calls += "play" }, { calls += "add" },
            if (remove) ({ calls += "remove" }) else null)

    @Test fun seriesPillPutsPlayInTheMiddleAndRunsEachAction() {
        val calls = mutableListOf<String>()
        show({ Pill(calls = calls) }) {
            val names = listOf("Unread only", "Mark all as read", "Continue Saga 2", "Add comics", "Remove comics")
            val lefts = names.map { compose.onNodeWithContentDescription(it).getUnclippedBoundsInRoot().left }
            assertEquals(lefts.sorted(), lefts)
            val play = compose.onNodeWithContentDescription("Continue Saga 2").getUnclippedBoundsInRoot()
            val root = compose.onRoot().getUnclippedBoundsInRoot()
            assertEquals((root.left + root.right).value / 2, (play.left + play.right).value / 2, 1f)
            names.forEach { compose.onNodeWithContentDescription(it).performClick() }
            compose.runOnIdle { assertEquals(listOf("unread true", "mark true", "play", "add", "remove"), calls) }
        }
    }

    @Test fun finishedSeriesOffersUnreadAllAndReadingAgain() {
        val calls = mutableListOf<String>()
        show({ Pill(allRead = true, unread = true, play = PlayTarget("Saga 1", PlayKind.AGAIN), calls = calls) }) {
            compose.onNodeWithText("Unread all").performClick()
            compose.onNodeWithContentDescription("Read Saga 1 again").assertExists()
            compose.onNodeWithContentDescription("Unread only").assertIsOn()
            compose.runOnIdle { assertEquals(listOf("mark false"), calls) }
        }
    }

    @Test fun emptySeriesOnlyOffersAdd() {
        show({ Pill(hasComics = false, play = null, calls = mutableListOf()) }) {
            compose.onNodeWithContentDescription("Add comics").assertExists()
            compose.onAllNodes(hasClickAction()).assertCountEquals(1)
        }
    }

    @Test fun mixedListCannotMarkAllButStillPlays() {
        show({ Pill(canMarkAll = false, calls = mutableListOf()) }) {
            compose.onNodeWithContentDescription("Mark all as read").assertIsNotEnabled()
            compose.onNodeWithContentDescription("Continue Saga 2").assertIsEnabled()
        }
    }

    @Test fun removeDialogWaitsForAChoiceThenReportsIt() {
        val removed = mutableListOf<Set<Long>>()
        show({ RemoveComicsDialog(listOf(comic(1, "Saga 1"), comic(2, "Saga 2")), { removed += it }, {}) }) {
            compose.onNodeWithText("Remove (0)").assertIsNotEnabled()
            compose.onNodeWithText("Saga 2").performClick().assertIsOn()
            compose.onNodeWithText("Remove (1)").performClick()
            compose.runOnIdle { assertEquals(listOf(setOf(2L)), removed) }
        }
    }

    private val rows = listOf(OrderRow("a", "Alpha"), OrderRow("b", "Beta"), OrderRow("c", "Gamma"))

    private fun customAction(row: String, label: String) {
        val node = compose.onNodeWithContentDescription("Reorder $row").fetchSemanticsNode()
        val action = node.config[SemanticsActions.CustomActions].single { it.label == label }
        compose.runOnIdle { action.action() }
    }

    @Test fun editOrderMovesAndRemovesWithoutDraggingAndSavesOnDone() {
        var saved: Pair<List<String>, Set<String>>? = null
        show({ EditOrderScreen(rows, { order, removed -> saved = order to removed }, {}) }) {
            customAction("Gamma", "Move up")
            customAction("Alpha", "Move down")
            compose.onNodeWithContentDescription("Remove Beta").performClick()
            compose.onNodeWithText("Beta").assertDoesNotExist()
            compose.runOnIdle { assertEquals(null, saved) }
            compose.onNodeWithText("Done").performClick()
            compose.runOnIdle { assertEquals(listOf("c", "a") to setOf("b"), saved) }
        }
    }

    @Test fun editOrderDragsARowPastTheNextOne() {
        var saved: List<String>? = null
        show({ EditOrderScreen(rows, { order, _ -> saved = order }, {}) }) {
            compose.onNodeWithContentDescription("Reorder Alpha").performTouchInput {
                down(center); repeat(20) { moveBy(androidx.compose.ui.geometry.Offset(0f, 5.dp.toPx())) }; up()
            }
            compose.onNodeWithText("Done").performClick()
            compose.runOnIdle { assertEquals(listOf("b", "a", "c"), saved) }
        }
    }

    @Test fun cancellingEditOrderSavesNothing() {
        var cancelled = false
        show({ EditOrderScreen(rows, { _, _ -> error("saved") }, { cancelled = true }) }) {
            compose.onNodeWithContentDescription("Remove Beta").performClick()
            compose.onNodeWithText("Cancel").performClick()
            compose.runOnIdle { assertTrue(cancelled) }
        }
    }
}
