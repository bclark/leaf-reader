package net.digitalbc.leafreader.ui.onboarding

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import net.digitalbc.leafreader.data.settings.FirstLaunchState
import net.digitalbc.leafreader.data.settings.ThemeMode
import net.digitalbc.leafreader.ui.theme.ComicReaderTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp")
class WelcomeCoversTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun covers(step: FirstLaunchState, expected: Int) {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            controller.get().setContent {
                ComicReaderTheme(mode = ThemeMode.SYSTEM) {
                    FirstLaunchScreen(FirstLaunchUi(step, busy = false), 0f, {}, {}, {}, {}, {}, {})
                }
            }
            compose.onAllNodesWithTag("welcome-cover", useUnmergedTree = true).assertCountEquals(expected)
        }
    }

    @Test fun welcomeFansThreeCovers() = covers(FirstLaunchState.WELCOME, 3)

    @Test fun jellyfinStepKeepsItsOwnMark() = covers(FirstLaunchState.OPTIONAL_JELLYFIN, 0)
}
