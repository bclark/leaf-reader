package net.digitalbc.leafreader.ui.menu

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import net.digitalbc.leafreader.R
import net.digitalbc.leafreader.data.jellyfin.DiscoveredJellyfinServer
import net.digitalbc.leafreader.data.jellyfin.JellyfinDiscovery
import net.digitalbc.leafreader.data.jellyfin.JellyfinServerConfig
import net.digitalbc.leafreader.ui.theme.Archivo

/** UI state of one LEAF-40 discovery attempt. */
internal sealed interface JellyfinDiscoveryState {
    data object Searching : JellyfinDiscoveryState
    data class Found(val servers: List<DiscoveredJellyfinServer>) : JellyfinDiscoveryState
    data object NoneFound : JellyfinDiscoveryState
    data object Unavailable : JellyfinDiscoveryState
}

/** Runs one bounded search and maps the outcome; cancellation is passed through, never swallowed. */
internal suspend fun runJellyfinDiscovery(search: suspend () -> List<DiscoveredJellyfinServer>): JellyfinDiscoveryState =
    try {
        val servers = search()
        if (servers.isEmpty()) JellyfinDiscoveryState.NoneFound else JellyfinDiscoveryState.Found(servers)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        JellyfinDiscoveryState.Unavailable
    }

/** True when [address] is the server the URL field already points at. */
internal fun isSelectedJellyfinServer(address: String, currentUrl: String): Boolean {
    fun normal(url: String) = runCatching { JellyfinServerConfig.normalizeUrl(url.trim()) }.getOrDefault(url.trim().lowercase())
    return currentUrl.isNotBlank() && normal(address) == normal(currentUrl)
}

/**
 * LEAF-40: lists Jellyfin servers that answer local discovery while the setup form is shown.
 *
 * One search starts when this enters composition and stops when it leaves (the setup section
 * closes, the user connects, or the screen is left). Tapping a result only reports it through
 * [onSelect]; the caller fills the URL field and nothing is sent to the server until the user
 * signs in through the existing flow, including its plain-HTTP confirmation.
 */
@Composable
internal fun JellyfinDiscoverySection(
    currentUrl: String,
    onSelect: (DiscoveredJellyfinServer) -> Unit,
    enabled: Boolean = true,
    discovery: JellyfinDiscovery = remember { JellyfinDiscovery() },
) {
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<JellyfinDiscoveryState>(JellyfinDiscoveryState.Searching) }
    LaunchedEffect(attempt) {
        state = JellyfinDiscoveryState.Searching
        state = runJellyfinDiscovery { discovery.search() }
    }

    Column(Modifier.fillMaxWidth().testTag("jellyfin.discovery"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.jellyfin_discovery_title), style = MaterialTheme.typography.titleSmall)
        val status = when (state) {
            JellyfinDiscoveryState.Searching -> stringResource(R.string.jellyfin_discovery_searching)
            JellyfinDiscoveryState.NoneFound -> stringResource(R.string.jellyfin_discovery_none)
            JellyfinDiscoveryState.Unavailable -> stringResource(R.string.jellyfin_discovery_unavailable)
            is JellyfinDiscoveryState.Found -> null
        }
        if (status != null) {
            Text(
                status,
                fontFamily = Archivo,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        (state as? JellyfinDiscoveryState.Found)?.servers?.forEach { server ->
            val selected = isSelectedJellyfinServer(server.address, currentUrl)
            Row(
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .border(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                        RoundedCornerShape(4.dp),
                    )
                    .semantics { this.selected = selected }
                    .clickable(enabled = enabled, role = Role.Button) { onSelect(server) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(server.name, fontFamily = Archivo, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface)
                    Text(server.address, fontFamily = Archivo, fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (state != JellyfinDiscoveryState.Searching) {
            TextButton(onClick = { attempt++ }, enabled = enabled) {
                Text(stringResource(R.string.jellyfin_discovery_search_again), color = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}
