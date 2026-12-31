package net.digitalbc.leafreader.ui.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import net.digitalbc.leafreader.BuildConfig
import org.json.JSONArray
import org.json.JSONObject

private val issues = listOf(
    "missed_panel" to "Missed a panel",
    "extra_stop" to "Extra or duplicate stop",
    "wrong_order" to "Wrong reading order",
    "clipped_content" to "Cut off art or dialogue",
    "navigation" to "Tap or page turn didn’t work",
    "other" to "Something else",
)
private val layouts = listOf(
    "irregular" to "Angled or unusual panel",
    "inset" to "Panel inside another panel",
    "borderless" to "No visible border",
)

@Composable
internal fun GuidedIssueReport(
    pageNumber: Int,
    rtl: Boolean,
    offeredStops: Int,
    rawCandidates: Int?,
    reason: String?,
    mode: String,
    currentStop: Int?,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var actualCount by remember { mutableStateOf<Int?>(null) }
    var flags by remember { mutableStateOf(emptySet<String>()) }
    var shapes by remember { mutableStateOf(emptySet<String>()) }
    val count = actualCount ?: offeredStops
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Report a Guided View issue") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Page $pageNumber · Leaf offered $offeredStops stops")
                Spacer(Modifier.height(12.dp))
                Text("How many panels did you expect?", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { actualCount = count - 1 }, enabled = count > 0) { Text("− 1") }
                    Text(actualCount?.toString() ?: "Not set", style = MaterialTheme.typography.bodyLarge)
                    TextButton(onClick = { actualCount = count + 1 }) { Text("+ 1") }
                    TextButton(onClick = { actualCount = offeredStops }) { Text("Same") }
                }
                Spacer(Modifier.height(8.dp))
                Text("What went wrong?", style = MaterialTheme.typography.titleSmall)
                issues.forEach { (key, label) ->
                    ReportCheck(label, key in flags) { flags = if (key in flags) flags - key else flags + key }
                }
                Text("Unusual layout? (optional)", style = MaterialTheme.typography.titleSmall)
                layouts.forEach { (key, label) ->
                    ReportCheck(label, key in shapes) { shapes = if (key in shapes) shapes - key else shapes + key }
                }
                Spacer(Modifier.height(8.dp))
                Text("Copies page details and your answers. No artwork or title. Nothing is sent.", style = MaterialTheme.typography.bodyMedium)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
        confirmButton = {
            Button(onClick = {
                val report = JSONObject()
                    .put("schema", 1)
                    .put("build", BuildConfig.VERSION_CODE)
                    .put("page", pageNumber)
                    .put("direction", if (rtl) "rtl" else "ltr")
                    .put("mode", mode)
                    .put("offered_stops", offeredStops)
                    .put("raw_candidates", rawCandidates ?: JSONObject.NULL)
                    .put("detector_reason", reason ?: JSONObject.NULL)
                    .put("current_stop", currentStop ?: JSONObject.NULL)
                    .put("expected_panels", actualCount ?: JSONObject.NULL)
                    .put("issues", JSONArray(flags.toList()))
                    .put("layout", JSONArray(shapes.toList()))
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Leaf Guided View report", report.toString()))
                if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Report copied", Toast.LENGTH_SHORT).show()
                onClose()
            }) { Text("Copy JSON") }
        },
    )
}

@Composable
private fun ReportCheck(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
