package net.digitalbc.leafreader.ui.library

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import net.digitalbc.leafreader.R
import net.digitalbc.leafreader.data.jellyfin.*
import net.digitalbc.leafreader.data.settings.ThemeMode
import net.digitalbc.leafreader.ui.theme.ComicReaderTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w390dp-h844dp")
class JellyfinCreatorSemanticsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun creatorHasOneNameAndActivatesOnceByClickAndEnter() {
        val writer = JellyfinPerson("Alexandra Longname Example de la Biblioteca Nacional", "Writer")
        val item = JellyfinItem("synthetic", "The Paper Forest", false, container = "cbz")
        val id = JellyfinItemIdentity("fixture", "fixture", item.id)
        val details = JellyfinItemDetails(id, item, people = listOf(writer))
        val calls = mutableListOf<JellyfinPerson>()
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val role = activity.getString(R.string.creator_role_writer)
            val label = activity.getString(R.string.creator_find_accessibility, writer.name, role)
            activity.setContent {
                ComicReaderTheme(mode = ThemeMode.SYSTEM) {
                    JellyfinDetailScreen(
                        JellyfinDetailState(item, id, loading = false, details = details),
                        {}, false, null, null, {}, {}, {}, {},
                        cover = { _, _ -> }, onCreator = { calls.add(it) },
                    )
                }
            }
            compose.onNode(hasScrollToIndexAction()).performScrollToKey("creators")
            // The merged button must not also announce the two visible Text children.
            val button = compose.onNodeWithContentDescription(label)
            button.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(label)))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Text))
                .assertIsEnabled().assertHasClickAction()
            compose.onAllNodes(hasText(role) or hasText(writer.name)).assertCountEquals(0)

            button.performSemanticsAction(SemanticsActions.OnClick)
            compose.runOnIdle { assertEquals(listOf(writer), calls) }
            button.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            button.performKeyInput { keyDown(Key.Enter); keyUp(Key.Enter) }
            compose.runOnIdle { assertEquals(listOf(writer, writer), calls) }
        }
    }
}
