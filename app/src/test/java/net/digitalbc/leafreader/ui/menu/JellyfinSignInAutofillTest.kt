package net.digitalbc.leafreader.ui.menu

import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

    @Test fun onboardingJellyfinFormExposesCredentialAutofillHints() {
        show(openJellyfinSetup = true)
        assertAutofillHints()
    }

    @Test fun settingsJellyfinFormExposesCredentialAutofillHints() {
        show(openJellyfinSetup = false)
        compose.onNodeWithTag("settings.jellyfin").performScrollTo().performClick()
        compose.waitForIdle()
        assertAutofillHints()
    }
}
