package net.digitalbc.leafreader.ui.theme

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.ui.graphics.Color
import net.digitalbc.leafreader.data.settings.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Popups that name no colour must use the app's own surface, not Material's default lilac. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemeSurfaceTest {
    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    private fun check(mode: ThemeMode, amoled: Boolean) =
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            var expected = Color.Unspecified
            var popups = emptyList<Color>()
            controller.get().setContent {
                ComicReaderTheme(amoled = amoled, mode = mode) {
                    expected = MaterialTheme.colorScheme.surfaceVariant
                    popups = listOf(AlertDialogDefaults.containerColor, MenuDefaults.containerColor,
                        BottomSheetDefaults.ContainerColor)
                }
            }
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(List(3) { expected }, popups)
        }

    @Test fun lightPopupsUseTheAppSurface() { check(ThemeMode.LIGHT, amoled = false) }
    @Test fun darkPopupsUseTheAppSurface() { check(ThemeMode.DARK, amoled = false) }
    @Test fun amoledPopupsUseTheAppSurface() { check(ThemeMode.DARK, amoled = true) }
}
