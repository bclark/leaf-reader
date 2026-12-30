package net.digitalbc.leafreader.ui.library

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import net.digitalbc.leafreader.data.settings.ThemeMode
import net.digitalbc.leafreader.ui.theme.ComicReaderTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp")
class WrenDeliveryTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val calls = mutableListOf<String>()

    private fun show(delivery: Delivery?, test: () -> Unit) {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            controller.get().setContent { ComicReaderTheme(mode = ThemeMode.SYSTEM) {
                DeliveryCard(delivery, { calls += "cancel" }, { calls += "show" }, { calls += "retry" }, { calls += "dismiss" })
            } }
            test()
        }
    }

    @Test fun aFlightNamesTheComicAndReportsItsOwnProgress() = show(
        Delivery(total = 3, number = 2, title = "Harbour Lights", fraction = 0.5f, detail = "21 MB / 42 MB", delivered = 1)) {
        compose.onNodeWithText("Bringing Harbour Lights").assertIsDisplayed()
        compose.onNodeWithText("Comic 2 of 3 · 21 MB / 42 MB").assertIsDisplayed()
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo(0.5f, 0f..1f))).assertExists()
        compose.onNodeWithText("Cancel").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(listOf("cancel"), calls) }
    }

    @Test fun aLandedDeliveryOffersShow() = show(Delivery(total = 2, delivered = 2, landed = true)) {
        compose.onNodeWithText("2 comics delivered").assertIsDisplayed()
        compose.onNodeWithText("Show").performClick()
        compose.runOnIdle { assertEquals("show", calls.first()) }
    }

    @Test fun aLostComicIsNamedAndStaysUntilItIsRetriedOrDismissed() = show(
        Delivery(total = 3, delivered = 2, failed = listOf("The Broom Race"), landed = true)) {
        compose.mainClock.advanceTimeBy(60_000)
        compose.onNodeWithText("Couldn’t import The Broom Race").assertIsDisplayed()
        compose.onNodeWithText("The other 2 comics arrived safely.").assertIsDisplayed()
        compose.runOnIdle { assertEquals(emptyList<String>(), calls) }
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithContentDescription("Dismiss").performClick()
        compose.runOnIdle { assertEquals(listOf("retry", "dismiss"), calls) }
    }

    @Test fun nothingShowsWithoutADelivery() = show(null) {
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }
}
