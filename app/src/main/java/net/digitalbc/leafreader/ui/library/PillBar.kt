package net.digitalbc.leafreader.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.digitalbc.leafreader.R
import net.digitalbc.leafreader.ui.theme.*

/** Space a scrolling screen leaves under its last row so that the floating pill never covers it. */
internal val PillClearance = 112.dp
/** Where a snackbar sits so that it clears the pill. */
internal val PillSnackbarClearance = 104.dp
private val PillWideWidth = 460.dp

/** The floating bar shared by the library views and the series and reading-list actions. */
@Composable
internal fun PillBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    // The bar holds up to five actions in a fixed width, so its labels stop growing at 1.3x. TalkBack reads full names.
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f))) {
        Row(modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
            .then(if (wide) Modifier.width(PillWideWidth) else Modifier.fillMaxWidth())
            .shadow(10.dp, RoundedCornerShape(32.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/** Fill for the chosen item: forest on light grounds, the lighter sage where forest would disappear. */
@Composable
internal fun pillSelectedColor(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) LeafSecondary else LeafPrimary

@Composable
internal fun PillLabel(icon: ImageVector, label: String, selected: Boolean, enabled: Boolean = true) {
    val color = (if (selected) PaperWhite else MaterialTheme.colorScheme.onSurface).copy(alpha = if (enabled) 1f else 0.38f)
    Icon(icon, null, Modifier.size(23.dp), tint = color)
    Text(label, color = color, fontFamily = LeafText, fontSize = 12.sp, lineHeight = 14.sp, letterSpacing = 0.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold, textAlign = TextAlign.Center,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun LibraryTabPill(selected: LibraryFilter, onSelect: (LibraryFilter) -> Unit, modifier: Modifier = Modifier) {
    PillBar(modifier.selectableGroup()) {
        listOf(
            Triple(LibraryFilter.SERIES, Icons.Outlined.Layers, R.string.library_view_series),
            Triple(LibraryFilter.READING_LISTS, Icons.AutoMirrored.Filled.FormatListBulleted, R.string.library_view_lists),
            Triple(LibraryFilter.ALL, Icons.AutoMirrored.Filled.MenuBook, R.string.library_view_all),
            Triple(LibraryFilter.OFFLINE, Icons.Outlined.FileDownload, R.string.library_view_offline),
        ).forEach { (filter, icon, label) ->
            val chosen = filter == selected
            Column(Modifier.weight(1f).clip(RoundedCornerShape(28.dp))
                .background(if (chosen) pillSelectedColor() else Color.Transparent)
                .selectable(selected = chosen, role = Role.Tab, onClick = { onSelect(filter) })
                .heightIn(min = 54.dp).padding(horizontal = 2.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                PillLabel(icon, stringResource(label), chosen)
            }
        }
    }
}

/** Says that a filter hides comics, with the way back. */
@Composable
internal fun ShowingLine(text: String, onShowAll: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = LeafText,
            fontSize = 14.sp, fontWeight = FontWeight.Medium)
        TextButton(onClick = onShowAll, modifier = Modifier.heightIn(min = 48.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.tertiary)) {
            Text(stringResource(R.string.show_all), fontFamily = LeafText, fontWeight = FontWeight.Bold)
        }
    }
}

/** Snackbars on screens with a pill: above it, and no wider than it on large screens. */
@Composable
internal fun PillSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier, abovePill: Boolean = true) {
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    SnackbarHost(state, modifier.navigationBarsPadding().padding(bottom = if (abovePill) PillSnackbarClearance - 12.dp else 0.dp)
        .then(if (wide) Modifier.widthIn(max = PillWideWidth + 24.dp) else Modifier)) { data ->
        Snackbar(data, shape = RoundedCornerShape(4.dp),
            containerColor = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface,
            // The snackbar inverts the theme, so its gold does too.
            actionColor = if (dark) Color(0xFF795C00) else LeafAccent)
    }
}
