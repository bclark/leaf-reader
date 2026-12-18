package net.digitalbc.leafreader.ui.menu

import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import net.digitalbc.leafreader.data.settings.AppSettings
import net.digitalbc.leafreader.data.settings.LauncherIcon
import net.digitalbc.leafreader.data.settings.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * LEAF-41: the Jellyfin sign-in fields must expose Android Autofill content types so the
 * system Autofill provider (e.g. 1Password) can offer and fill credentials. Both entry points
 * that show the connection form (first-launch onboarding and Settings) are covered. The server
 * URL field must not be advertised as a login field.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class JellyfinSignInAutofillTest {
    @get:Rule val compose = createComposeRule()

    private val submissions = mutableListOf<Pair<String, String>>()

    private fun show(openJellyfinSetup: Boolean) {
        val settings = AppSettings(RuntimeEnvironment.getApplication())
        compose.setContent {
            MenuScreen(
                themeMode = ThemeMode.SYSTEM,
                onSetThemeMode = {},
                launcherIcon = LauncherIcon.entries.first(),
                onSetLauncherIcon = {},
                amoledTheme = false,
                onSetAmoledTheme = {},
                pageSlideEnabled = false,
                onSetPageSlideEnabled = {},
                settings = settings,
                repository = null,
                openJellyfinSetup = openJellyfinSetup,
                onboardingConnector = { _, _, username, password ->
                    submissions.add(username to password)
                    Result.failure(IllegalStateException("Synthetic connection"))
                },
                onBack = {},
            )
        }
    }

    private fun field(label: String): SemanticsNodeInteraction =
        compose.onNode(hasSetTextAction() and hasText(label, substring = true)).performScrollTo()

    private fun SemanticsNodeInteraction.contentType(): ContentType? =
        fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentType)

    private fun assertAutofillHints() {
        assertEquals(ContentType.Username, field("Username").contentType())
        assertEquals(ContentType.Password, field("Password").contentType())
        assertNull(field("Server URL").contentType())
    }

    private fun fillCredentials() {
        field("Server URL").performTextReplacement("https://example.invalid")
        field("Username").performSemanticsAction(SemanticsActions.OnAutofillText) {
            it(AnnotatedString("test-user"))
        }
        field("Password").performSemanticsAction(SemanticsActions.OnAutofillText) {
            it(AnnotatedString("test-password"))
        }
        compose.runOnIdle { assertEquals(0, submissions.size) }
    }

    private fun assertSubmittedOnce() {
        compose.runOnIdle {
            assertEquals(listOf("test-user" to "test-password"), submissions)
        }
    }

    @Test fun onboardingJellyfinFormExposesCredentialAutofillHints() {
        show(openJellyfinSetup = true)
        assertAutofillHints()
        fillCredentials()
        field("Password").performImeAction()
        assertSubmittedOnce()
    }

    @Test fun settingsJellyfinFormExposesCredentialAutofillHints() {
        show(openJellyfinSetup = false)
        compose.onNodeWithTag("settings.jellyfin").performScrollTo().performClick()
        compose.waitForIdle()
        assertAutofillHints()
        fillCredentials()
        compose.onNode(hasText("CONNECT TO JELLYFIN")).performScrollTo().performClick()
        assertSubmittedOnce()
    }
}
