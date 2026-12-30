package net.digitalbc.leafreader.ui.menu

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import kotlin.math.roundToInt
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import net.digitalbc.leafreader.R
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.digitalbc.leafreader.data.settings.AppSettings
import net.digitalbc.leafreader.data.settings.ThemeMode
import net.digitalbc.leafreader.data.settings.LauncherIcon
import net.digitalbc.leafreader.data.smb.SmbClient
import net.digitalbc.leafreader.data.smb.SmbErrors
import net.digitalbc.leafreader.data.jellyfin.JellyfinServerConfig
import kotlinx.coroutines.CancellationException
import androidx.compose.material3.Surface
import net.digitalbc.leafreader.ui.brand.LeafWordmark
import net.digitalbc.leafreader.ui.brand.comicShadow
import net.digitalbc.leafreader.ui.brand.halftone
import net.digitalbc.leafreader.ui.theme.LeafDisplay
import net.digitalbc.leafreader.ui.theme.LeafText
import net.digitalbc.leafreader.ui.theme.Cream
import net.digitalbc.leafreader.ui.theme.Crimson
import net.digitalbc.leafreader.ui.theme.Ink
import net.digitalbc.leafreader.ui.theme.LeafPrimary
import net.digitalbc.leafreader.ui.theme.LeafSecondary
import net.digitalbc.leafreader.ui.theme.Ochre
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import net.digitalbc.leafreader.data.backup.BackupConflictStrategy
import net.digitalbc.leafreader.data.backup.BackupPreview
import net.digitalbc.leafreader.data.library.LibraryRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SOURCE_URL = "https://github.com/bclark/leaf-reader"
private const val UPSTREAM_URL = "https://github.com/batunii/chika"
private const val PRIVACY_URL = "https://digitalbc.net/leaf/privacy/"
private const val LICENSES_URL = "https://github.com/bclark/leaf-reader/blob/main/THIRD_PARTY_NOTICES.md"
private const val SUPPORT_KOFI_URL = "https://ko-fi.com/bryanclark"

@Composable
fun MenuScreen(
    themeMode: ThemeMode,
    onSetThemeMode: (ThemeMode) -> Unit,
    launcherIcon: LauncherIcon,
    onSetLauncherIcon: (LauncherIcon) -> Unit,
    amoledTheme: Boolean,
    onSetAmoledTheme: (Boolean) -> Unit,
    pageSlideEnabled: Boolean,
    onSetPageSlideEnabled: (Boolean) -> Unit,
    pageFitMode: net.digitalbc.leafreader.ui.reader.PageFitMode = net.digitalbc.leafreader.ui.reader.PageFitMode.FIT_PAGE,
    onSetPageFitMode: (net.digitalbc.leafreader.ui.reader.PageFitMode) -> Unit = {},
    portraitSpread: Boolean = false,
    onSetPortraitSpread: (Boolean) -> Unit = {},
    landscapeSpread: Boolean = false,
    onSetLandscapeSpread: (Boolean) -> Unit = {},
    settings: AppSettings,
    repository: LibraryRepository? = null,
    openJellyfinSetup: Boolean = false,
    catalogueRefreshAt: () -> Long = { 0L },
    onboardingConnector: (suspend (String, Boolean, String, String) -> Result<net.digitalbc.leafreader.data.jellyfin.JellyfinAuth>)? = null,
    onboardingConnecting: Boolean? = null,
    onboardingFailure: Boolean = false,
    onFinishJellyfinSetup: (() -> Unit)? = null,
    onShowSetup: (() -> Unit)? = null,
    onBack: () -> Unit,
) {
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val menuScroll = rememberScrollState()
    var jellyfinOffset by remember { mutableStateOf<Int?>(null) }
    var scrolledToJellyfin by rememberSaveable(openJellyfinSetup) { mutableStateOf(false) }
    LaunchedEffect(openJellyfinSetup, jellyfinOffset) {
        if (openJellyfinSetup && !scrolledToJellyfin) jellyfinOffset?.let {
            menuScroll.scrollTo(it)
            scrolledToJellyfin = true
        }
    }
    var smbHost by remember { mutableStateOf(settings.smbHost) }
    var smbShare by remember { mutableStateOf(settings.smbShare) }
    var smbUsername by remember { mutableStateOf(settings.smbUsername) }
    var smbPassword by remember { mutableStateOf(settings.smbPassword) }
    var smbTesting by remember { mutableStateOf(false) }
    var smbValid by remember { mutableStateOf<Boolean?>(null) }
    var smbStatusMessage by remember { mutableStateOf<StatusLine?>(null) }

    val jellyfinUsernameFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val jellyfinPasswordFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var jellyfinUrl by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(settings.jellyfinServerUrl) }
    var jellyfinAllowHttp by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(settings.jellyfinAllowInsecureHttp) }
    var jellyfinUsername by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(settings.jellyfinUsername) }
    var jellyfinPassword by remember { mutableStateOf("") }
    var jellyfinConnecting by remember { mutableStateOf(false) }
    val connecting = onboardingConnecting ?: jellyfinConnecting
    var jellyfinConnected by remember { mutableStateOf(settings.hasJellyfinConfig && repository?.getJellyfinAuth() != null) }
    var jellyfinStatusMessage by remember { mutableStateOf<StatusLine?>(null) }
    var showJellyfinHttpConfirmDialog by remember { mutableStateOf(false) }
    LaunchedEffect(onboardingConnecting) {
        // Authentication survives the settings UI being recreated while a request is in flight.
        if (onboardingConnecting == false && settings.hasJellyfinConfig &&
            repository?.getJellyfinAuth() != null
        ) {
            jellyfinPassword = ""
            jellyfinConnected = true
        }
    }

    var jellyfinJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun leaveMenu() {
        scope.launch {
            jellyfinJob?.let { it.cancel(); it.join() }
            onBack()
        }
    }
    androidx.activity.compose.BackHandler(enabled = openJellyfinSetup) { leaveMenu() }

    fun connectToJellyfin(allowHttp: Boolean) {
        jellyfinConnecting = true
        jellyfinStatusMessage = StatusLine("Connecting to Jellyfin…")
        jellyfinJob = scope.launch {
            val result = if (onboardingConnector != null)
                onboardingConnector(jellyfinUrl, allowHttp, jellyfinUsername, jellyfinPassword)
            else repository?.connectJellyfin(
                serverUrl = jellyfinUrl,
                allowInsecureHttp = allowHttp,
                username = jellyfinUsername,
                password = jellyfinPassword,
            )
            jellyfinConnecting = false
            if (result?.isSuccess == true) {
                jellyfinPassword = ""
                jellyfinConnected = true
                val auth = result.getOrNull()
                jellyfinStatusMessage = StatusLine("Connected to ${auth?.serverName ?: "Jellyfin"}", StatusTone.Success)
            } else {
                val err = result?.exceptionOrNull()
                jellyfinStatusMessage = StatusLine(err?.message ?: "Connection failed", StatusTone.Failure)
            }
        }
    }

    val isJellyfinHttp = jellyfinUrl.trim().startsWith("http://", ignoreCase = true)
    val validJellyfinAddress = remember(jellyfinUrl) {
        jellyfinUrl.isNotBlank() && runCatching {
            val config = JellyfinServerConfig(jellyfinUrl, allowInsecureHttp = true)
            val uri = java.net.URI(config.baseUrl)
            require(!uri.host.isNullOrBlank() && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null)
        }.isSuccess
    }
    val canConnect = !connecting && validJellyfinAddress && jellyfinUsername.isNotBlank() && jellyfinPassword.isNotEmpty()
    fun requestConnection() {
        if (!canConnect) return
        keyboard?.hide()
        focusManager.clearFocus()
        if (isJellyfinHttp && !jellyfinAllowHttp) showJellyfinHttpConfirmDialog = true
        else connectToJellyfin(jellyfinAllowHttp)
    }

    var showLicensesDialog by remember { mutableStateOf(false) }
    var confirmDownloadRemoval by remember { mutableStateOf(settings.confirmDownloadRemoval) }

    var isExporting by remember { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    var pendingBackupJson by remember { mutableStateOf<String?>(null) }
    var restorePreview by remember { mutableStateOf<BackupPreview?>(null) }
    var selectedStrategy by remember { mutableStateOf(BackupConflictStrategy.MOST_RECENT) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null || repository == null) return@rememberLauncherForActivityResult
        isExporting = true
        scope.launch {
            try {
                val appVer = runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull() ?: "0.3.4"
                val json = repository.exportBackup(appVer)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                }
                Toast.makeText(context, "Backup exported", Toast.LENGTH_SHORT).show()
            } catch (t: Throwable) {
                Toast.makeText(context, "Export failed: ${t.message}", Toast.LENGTH_LONG).show()
            } finally {
                isExporting = false
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null || repository == null) return@rememberLauncherForActivityResult
        isImporting = true
        scope.launch {
            try {
                val json = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.bufferedReader(Charsets.UTF_8).readText()
                    }
                } ?: throw IllegalArgumentException("Could not read backup file")
                val previewResult = repository.previewBackup(json)
                if (previewResult.isSuccess) {
                    pendingBackupJson = json
                    restorePreview = previewResult.getOrThrow()
                } else {
                    val err = previewResult.exceptionOrNull()?.message ?: "Unknown error"
                    Toast.makeText(context, "Invalid backup: $err", Toast.LENGTH_LONG).show()
                }
            } catch (t: Throwable) {
                Toast.makeText(context, "Couldn’t open backup: ${t.message}", Toast.LENGTH_LONG).show()
            } finally {
                isImporting = false
            }
        }
    }

    val version = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "—"
    }
    val openSource = {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)))
    }
    val openUpstream = {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(UPSTREAM_URL)))
    }
    val openKofi = {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SUPPORT_KOFI_URL)))
        }.onFailure {
            Toast.makeText(context, "No web browser found to open link.", Toast.LENGTH_SHORT).show()
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // App Bar: leaf_primary (#1C3A27) anchors the brand at the top of the screen
        Surface(
            color = LeafPrimary,
            modifier = Modifier.fillMaxWidth(),
            shadowElevation = 3.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Cream.copy(alpha = 0.14f))
                        .clickable(onClick = ::leaveMenu),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack, "Back",
                        tint = Cream, modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.size(14.dp))
                Text(stringResource(R.string.jellyfin_browse_settings), fontFamily = LeafText,
                    fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Cream)
            }
        }

        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.matchParentSize().halftone(LeafSecondary, alpha = 0.05f))

            Column(
                Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxSize()
                    .verticalScroll(menuScroll)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp)
                    .padding(top = 16.dp, bottom = 28.dp),
            ) {

                if (booleanResource(R.bool.enable_external_tips)) {
                    Text(
                        stringResource(R.string.support_leaf_description),
                        fontFamily = LeafText,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.size(12.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .comicShadow(offset = 4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Crimson)
                            .clickable(
                                onClickLabel = stringResource(R.string.support_leaf_kofi_cd),
                                onClick = { openKofi() },
                            )
                            .padding(vertical = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Favorite, contentDescription = null, tint = Cream, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(10.dp))
                        Text(
                            stringResource(R.string.support_leaf_kofi_button).uppercase(),
                            fontFamily = LeafText, fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            letterSpacing = 0.5.sp,
                            color = Cream,
                        )
                    }
                    Spacer(Modifier.size(6.dp))
                    Text(
                        "ko-fi.com/bryanclark",
                        fontFamily = LeafText,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .clickable(
                                onClickLabel = stringResource(R.string.support_leaf_kofi_cd),
                                onClick = { openKofi() },
                            )
                            .padding(top = 2.dp),
                    )
                }
            if (booleanResource(R.bool.enable_external_tips)) Spacer(Modifier.size(28.dp))

            Text(stringResource(R.string.settings_reading), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.size(10.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (!net.digitalbc.leafreader.ComicReaderApp.EXPERIMENT_DISABLE_PANEL_READING) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Reading Mode",
                            fontFamily = LeafText,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            if (pageSlideEnabled) {
                                "Turn full pages with a smooth slide transition."
                            } else {
                                "Guided reading that automatically zooms and steps through each detected panel."
                            },
                            fontFamily = LeafText,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(2.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (pageSlideEnabled) Ochre else Color.Transparent)
                                    .clickable { onSetPageSlideEnabled(true) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "PAGE FLIP",
                                    fontFamily = LeafText,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = if (pageSlideEnabled) Ink else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (!pageSlideEnabled) Ochre else Color.Transparent)
                                    .clickable { onSetPageSlideEnabled(false) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "PANEL BY PANEL",
                                    fontFamily = LeafText,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = if (!pageSlideEnabled) Ink else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Page Fit",
                        fontFamily = LeafText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        if (pageFitMode == net.digitalbc.leafreader.ui.reader.PageFitMode.FIT_WIDTH) {
                            "Fit page to screen width for easier reading of small text and speech bubbles."
                        } else {
                            "Fit the entire page on screen."
                        },
                        fontFamily = LeafText,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (pageFitMode == net.digitalbc.leafreader.ui.reader.PageFitMode.FIT_PAGE) Ochre else Color.Transparent)
                                .clickable { onSetPageFitMode(net.digitalbc.leafreader.ui.reader.PageFitMode.FIT_PAGE) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "FIT TO PAGE",
                                fontFamily = LeafText,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = if (pageFitMode == net.digitalbc.leafreader.ui.reader.PageFitMode.FIT_PAGE) Ink else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (pageFitMode == net.digitalbc.leafreader.ui.reader.PageFitMode.FIT_WIDTH) Ochre else Color.Transparent)
                                .clickable { onSetPageFitMode(net.digitalbc.leafreader.ui.reader.PageFitMode.FIT_WIDTH) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "FIT TO WIDTH",
                                fontFamily = LeafText,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = if (pageFitMode == net.digitalbc.leafreader.ui.reader.PageFitMode.FIT_WIDTH) Ink else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

            SettingsDisclosure("layouts", stringResource(R.string.settings_page_layouts), stringResource(R.string.settings_layouts_summary)) {
                LayoutChoice("Portrait layout", portraitSpread, onSetPortraitSpread)
                LayoutChoice("Landscape layout", landscapeSpread, onSetLandscapeSpread)
                Text(
                    "The cover and wide pages stay single in either layout.",
                    fontFamily = LeafText, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                var rightToLeft by remember { mutableStateOf(settings.defaultRightToLeft) }
                val directionLabel = stringResource(R.string.library_default_rtl)
                Text(directionLabel, modifier = Modifier.weight(1f),
                    fontFamily = LeafText, color = MaterialTheme.colorScheme.onSurface)
                Switch(checked = rightToLeft,
                    modifier = Modifier.semantics { contentDescription = directionLabel },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ink,
                        checkedTrackColor = MaterialTheme.colorScheme.tertiary,
                        checkedBorderColor = MaterialTheme.colorScheme.tertiary,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = Ink,
                        uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ), onCheckedChange = {
                    settings.defaultRightToLeft = it
                    rightToLeft = it
                })
            }
            Spacer(Modifier.size(32.dp))
            if (onShowSetup != null) TextButton(onClick = onShowSetup, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.settings_show_setup), color = MaterialTheme.colorScheme.tertiary)
            }
            Text(stringResource(R.string.settings_connections), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.size(8.dp))
            Box(Modifier.onGloballyPositioned { jellyfinOffset = it.positionInParent().y.roundToInt() }) {
                SettingsDisclosure("jellyfin", "Jellyfin",
                    jellyfinStatusMessage?.text ?: if (onboardingFailure) stringResource(R.string.onboarding_connection_error)
                    else if (jellyfinConnected) listOf(settings.jellyfinServerName.ifBlank { settings.jellyfinServerUrl }, settings.jellyfinUsername)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    else stringResource(R.string.settings_jellyfin_summary),
                    forceOpen = openJellyfinSetup || onboardingFailure,
                    error = onboardingFailure || jellyfinStatusMessage?.tone == StatusTone.Failure) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        (jellyfinStatusMessage ?: if (onboardingFailure)
                            StatusLine(stringResource(R.string.onboarding_connection_error), StatusTone.Failure) else null)?.let { status ->
                            StatusMessage(
                                status = if (connecting) status.copy(tone = StatusTone.Neutral) else status,
                                modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
                            )
                            if (!jellyfinConnected && !connecting && (onboardingFailure || status.tone == StatusTone.Failure)) {
                                TextButton(onClick = { requestConnection() }, enabled = canConnect) {
                                    Text(stringResource(R.string.jellyfin_retry), color = MaterialTheme.colorScheme.tertiary)
                                }
                            }
                        }
                        if (jellyfinConnected) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    val serverDisplay = settings.jellyfinServerName.ifBlank { settings.jellyfinServerUrl }
                                    Text(
                                        serverDisplay,
                                        fontFamily = LeafText,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        stringResource(R.string.jellyfin_connected_as, settings.jellyfinUsername),
                                        fontFamily = LeafText,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            var onlyAdded by remember(jellyfinConnected) { mutableStateOf(settings.onlyAddedJellyfin) }
                            Text(stringResource(R.string.jellyfin_visibility), style = MaterialTheme.typography.titleSmall)
                            listOf(false to R.string.jellyfin_show_all, true to R.string.jellyfin_show_only_added).forEach { (curated, label) ->
                                Row(
                                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                        .selectable(selected = onlyAdded == curated, role = Role.RadioButton) {
                                            settings.onlyAddedJellyfin = curated
                                            onlyAdded = curated
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    androidx.compose.material3.RadioButton(selected = onlyAdded == curated, onClick = null)
                                    Text(stringResource(label), modifier = Modifier.padding(start = 12.dp))
                                }
                            }
                            if (onFinishJellyfinSetup != null) {
                                androidx.compose.material3.Button(
                                    onClick = onFinishJellyfinSetup,
                                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                                    enabled = !connecting,
                                ) {
                                    Text(stringResource(R.string.onboarding_open_library))
                                }
                            }
                            val refreshedAt = catalogueRefreshAt()
                            if (refreshedAt > 0L) {
                                Text(
                                    stringResource(R.string.jellyfin_last_catalogue_refresh,
                                        java.text.DateFormat.getDateTimeInstance(
                                            java.text.DateFormat.SHORT, java.text.DateFormat.SHORT
                                        ).format(java.util.Date(refreshedAt))),
                                    fontFamily = LeafText,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .padding(top = 8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.15f))
                                    .border(1.dp, MaterialTheme.colorScheme.error, RoundedCornerShape(4.dp))
                                    .clickable(role = Role.Button) {
                                        scope.launch {
                                            repository?.disconnectJellyfin()
                                            jellyfinConnected = false
                                            jellyfinStatusMessage = StatusLine("Disconnected from Jellyfin")
                                        }
                                    }
                                    .padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.jellyfin_disconnect),
                                    fontFamily = LeafText, fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    letterSpacing = 0.5.sp,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        } else {
                            SmbField(
                                label = stringResource(R.string.jellyfin_server_url_label),
                                value = jellyfinUrl,
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, imeAction = androidx.compose.ui.text.input.ImeAction.Next),
                                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onNext = { jellyfinUsernameFocus.requestFocus() }),
                                onValueChange = {
                                    // A password typed or autofilled for one server must never be sent to another.
                                    if (jellyfinDestinationChanged(jellyfinUrl, it)) jellyfinPassword = ""
                                    jellyfinUrl = it
                                    jellyfinStatusMessage = null
                                },
                            )

                            Text(stringResource(if (jellyfinUrl.isNotBlank() && !validJellyfinAddress) R.string.jellyfin_setup_invalid_url else R.string.jellyfin_setup_url_example),
                                color = if (jellyfinUrl.isNotBlank() && !validJellyfinAddress) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall)
                            val isHttp = remember(jellyfinUrl) {
                                val trimmed = jellyfinUrl.trim()
                                if (trimmed.isEmpty()) {
                                    false
                                } else {
                                    runCatching {
                                        JellyfinServerConfig.normalizeUrl(trimmed).startsWith("http://", ignoreCase = true)
                                    }.getOrDefault(trimmed.startsWith("http://", ignoreCase = true))
                                }
                            }
                            if (isHttp) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.08f))
                                        .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            stringResource(R.string.jellyfin_allow_insecure_title),
                                            fontFamily = LeafText,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.5.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            stringResource(R.string.jellyfin_allow_insecure_summary),
                                            fontFamily = LeafText,
                                            fontSize = 10.5.sp,
                                            color = MaterialTheme.colorScheme.error,
                                            lineHeight = 14.sp,
                                        )
                                    }
                                    Switch(
                                        checked = jellyfinAllowHttp,
                                        onCheckedChange = { jellyfinAllowHttp = it },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Ochre,
                                            checkedTrackColor = LeafPrimary,
                                        ),
                                    )
                                }
                            }

                            SmbField(
                                label = stringResource(R.string.jellyfin_username_label),
                                value = jellyfinUsername,
                                modifier = Modifier.focusRequester(jellyfinUsernameFocus),
                                autofillContentType = ContentType.Username,
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Next),
                                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onNext = { jellyfinPasswordFocus.requestFocus() }),
                                onValueChange = {
                                    jellyfinUsername = it
                                    jellyfinStatusMessage = null
                                },
                            )

                            SmbField(
                                label = stringResource(R.string.jellyfin_password_label),
                                value = jellyfinPassword,
                                modifier = Modifier.focusRequester(jellyfinPasswordFocus),
                                password = true,
                                autofillContentType = ContentType.Password,
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { requestConnection() }),
                                onValueChange = {
                                    jellyfinPassword = it
                                    jellyfinStatusMessage = null
                                },
                            )

                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .padding(top = 4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (canConnect || connecting) Ochre else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                                    .clickable(
                                        role = Role.Button,
                                        enabled = canConnect,
                                    ) {
                                        requestConnection()
                                    }
                                    .padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (connecting) {
                                    CircularProgressIndicator(
                                        color = Ink,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.size(8.dp))
                                }
                                Text(
                                    if (connecting) stringResource(R.string.jellyfin_connecting) else stringResource(R.string.jellyfin_connect),
                                    fontFamily = LeafText, fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    letterSpacing = 0.5.sp,
                                    color = Ink,
                                )
                            }
                        }


                    }
                    if (repository != null) {
                        ToggleRow(
                            title = stringResource(R.string.compact_confirm_removal),
                            subtitle = stringResource(R.string.compact_confirm_removal_body),
                            checked = confirmDownloadRemoval,
                            onCheckedChange = { confirmDownloadRemoval = it; settings.confirmDownloadRemoval = it },
                        )
                    }
                }
            }
            SettingsDisclosure("smb", stringResource(R.string.settings_smb), smbStatusMessage?.text ?: smbHost.ifBlank { stringResource(R.string.settings_smb_summary) }, error = smbValid == false) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SmbField(
                        label = "Host / IP (e.g. 192.168.1.50)",
                        value = smbHost,
                        onValueChange = { smbHost = it; smbValid = null; smbStatusMessage = null },
                    )
                    SmbField(
                        label = "Share (e.g. comics or media/comics)",
                        value = smbShare,
                        onValueChange = { smbShare = it; smbValid = null; smbStatusMessage = null },
                    )
                    SmbField(
                        label = "Username (optional)",
                        value = smbUsername,
                        onValueChange = { smbUsername = it; smbValid = null; smbStatusMessage = null },
                    )
                    SmbField(
                        label = "Password (optional)",
                        value = smbPassword,
                        password = true,
                        onValueChange = { smbPassword = it; smbValid = null; smbStatusMessage = null },
                    )

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Ochre)
                            .clickable(enabled = !smbTesting) {
                                settings.smbHost = smbHost
                                settings.smbShare = smbShare
                                settings.smbUsername = smbUsername
                                settings.smbPassword = smbPassword
                                smbTesting = true
                                smbValid = null
                                smbStatusMessage = StatusLine("Testing connection…")
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        try { Result.success(SmbClient.testConnection(settings)) }
                                        catch (error: CancellationException) { throw error }
                                        catch (error: Exception) { Result.failure(error) }
                                    }
                                    smbTesting = false
                                    res.onSuccess {
                                        smbValid = true
                                        smbStatusMessage = StatusLine("Connected. Settings saved.", StatusTone.Success)
                                    }.onFailure { err ->
                                        smbValid = false
                                        smbStatusMessage = StatusLine(SmbErrors.message(err), StatusTone.Failure)
                                    }
                                }
                            }
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (smbTesting) {
                            CircularProgressIndicator(
                                color = Ink,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.size(8.dp))
                        }
                        Text(
                            if (smbTesting) "TESTING…" else "SAVE & TEST CONNECTION",
                            fontFamily = LeafText, fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            letterSpacing = 0.5.sp,
                            color = Ink,
                        )
                    }

                    smbStatusMessage?.let { status -> StatusMessage(status) }
                }
            }
            Spacer(Modifier.size(24.dp))
            SettingsDisclosure("appearance", stringResource(R.string.settings_appearance), stringResource(R.string.settings_appearance_summary)) {
                AppearanceChoice(
                    title = "App theme",
                    options = listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark"),
                    selected = themeMode,
                    onSelect = onSetThemeMode,
                )
                Spacer(Modifier.size(12.dp))
                if (themeMode != ThemeMode.LIGHT) {
                    ToggleRow(
                        title = "AMOLED Black",
                        subtitle = "Use a true-black background when the app is in dark mode.",
                        checked = amoledTheme,
                        onCheckedChange = onSetAmoledTheme,
                    )
                    Spacer(Modifier.size(12.dp))
                }
                AppearanceChoice(
                    title = "App icon",
                    options = listOf(LauncherIcon.LIGHT to "Light", LauncherIcon.DARK to "Dark"),
                    selected = launcherIcon,
                    onSelect = { icon ->
                        runCatching { onSetLauncherIcon(icon) }.onFailure {
                            Toast.makeText(context, "Could not change app icon. Please try again.", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
                Text(
                    "Your launcher controls themed icons and may take a moment to refresh the illustration.",
                    fontFamily = LeafText,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            SettingsDisclosure("library", stringResource(R.string.settings_library_display), stringResource(R.string.settings_library_summary)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Grid Columns",
                        fontFamily = LeafText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "Choose how many comic covers appear per row on the library screen.",
                        fontFamily = LeafText,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        var selectedColumns by remember { mutableIntStateOf(settings.libraryColumns) }
                        listOf(2, 3, 4, 6).forEach { count ->
                            val isSelected = selectedColumns == count
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (isSelected) Ochre else Color.Transparent)
                                    .clickable {
                                        settings.libraryColumns = count
                                        selectedColumns = count
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$count COL",
                                    fontFamily = LeafText,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = if (isSelected) Ink else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Text(stringResource(R.string.library_appearance), style = MaterialTheme.typography.titleMedium)
                    net.digitalbc.leafreader.ui.library.LibraryAppearanceControls(settings)
                }
            }
            if (repository != null) {
            SettingsDisclosure("backup", stringResource(R.string.settings_backup), stringResource(R.string.settings_backup_summary)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "Export or restore reading progress, reading lists, and app preferences. Secrets (such as SMB passwords) and internal file paths are strictly excluded.",
                        fontFamily = LeafText,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (isExporting) MaterialTheme.colorScheme.surface else Ochre)
                                .clickable(enabled = !isExporting && !isImporting) {
                                    val fileName = "leaf_backup_${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.json"
                                    exportLauncher.launch(fileName)
                                }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (isExporting) "EXPORTING…" else "EXPORT BACKUP",
                                fontFamily = LeafText, fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                letterSpacing = 0.5.sp,
                                color = if (isExporting) MaterialTheme.colorScheme.onSurfaceVariant else Ink,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.5.dp, Ochre, RoundedCornerShape(4.dp))
                                .clickable(enabled = !isExporting && !isImporting) {
                                    importLauncher.launch(arrayOf("application/json", "*/*"))
                                }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (isImporting) "READING…" else "RESTORE…",
                                fontFamily = LeafText, fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                letterSpacing = 0.5.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
            }
            SettingsDisclosure("support", stringResource(R.string.settings_support), stringResource(R.string.settings_support_summary)) {
                Text(
                    "Support the upstream creator of Chika:",
                    fontFamily = LeafText,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(12.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .comicShadow(offset = 4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.5.dp, Ochre, RoundedCornerShape(4.dp))
                        .clickable(onClick = openUpstream)
                        .padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Favorite, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(10.dp))
                    Text(
                        "SUPPORT ORIGINAL PROJECT",
                        fontFamily = LeafText, fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        letterSpacing = 0.5.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(Modifier.size(6.dp))
                Text(
                    "github.com/batunii/chika",
                    fontFamily = LeafText,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.clickable(onClick = openUpstream).padding(top = 2.dp),
                )
            }
            SettingsDisclosure("about", stringResource(R.string.settings_about), stringResource(R.string.settings_about_summary)) {
                LeafWordmark()
                Spacer(Modifier.size(12.dp))
                Text(
                    stringResource(R.string.settings_version, version),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(14.dp))
                Text(
                    "A comic reader for Android",
                    fontFamily = LeafText,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.size(14.dp))
                Text(
                    "Leaf is an offline comic reader with whole-page reading, interactive 3D page curl, optional SMB and Jellyfin sources, and multi-format support.",
                    fontFamily = LeafText,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.size(14.dp))
                Text(
                    "Source: github.com/bclark/leaf-reader",
                    fontFamily = LeafText,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.clickable(onClick = openSource).padding(top = 2.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    "Forked with appreciation from Chika by Chakra.",
                    fontFamily = LeafText,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(4.dp))
                Text(
                    "Upstream: github.com/batunii/chika",
                    fontFamily = LeafText,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable(onClick = openUpstream).padding(top = 2.dp),
                )

                Spacer(Modifier.size(14.dp))
                Text(
                    "Screenshot comics: Pepper&Carrot by David Revoy, licensed under CC BY 4.0. Comics are not included with Leaf.",
                    fontFamily = LeafText,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.peppercarrot.com/"))) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Read Pepper&Carrot", fontFamily = LeafText)
                }
                TextButton(
                    onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.davidrevoy.com/"))) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("David Revoy’s website", fontFamily = LeafText)
                }
                TextButton(
                    onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://creativecommons.org/licenses/by/4.0/"))) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("CC BY 4.0 license", fontFamily = LeafText)
                }

                Spacer(Modifier.size(18.dp))
                LinkRow(stringResource(R.string.privacy_policy)) {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL)))
                }
                Spacer(Modifier.size(8.dp))
                LinkRow("Open-source licenses & notices.") {
                    showLicensesDialog = true
                }
            }
        }
    }

    if (showLicensesDialog) {
        val loadingNotices = stringResource(R.string.loading)
        val failedNotices = stringResource(R.string.notices_load_failed)
        val licensesText by androidx.compose.runtime.produceState(loadingNotices, context, failedNotices) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val files = listOf("THIRD_PARTY_NOTICES.md") +
                        context.assets.list("THIRD_PARTY_LICENSES").orEmpty().sorted().map { "THIRD_PARTY_LICENSES/$it" }
                    files.joinToString("\n\n") { path ->
                        context.assets.open(path).bufferedReader().use { it.readText() }
                    }
                }.getOrDefault(failedNotices)
            }
        }
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            title = {
                Text(
                    text = "Third-party notices",
                    fontFamily = LeafDisplay,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = licensesText,
                        fontFamily = LeafText,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showLicensesDialog = false
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(LICENSES_URL)))
                    }
                }) {
                    Text("VIEW ON GITHUB", color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLicensesDialog = false }) {
                    Text("CLOSE", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }

    if (showJellyfinHttpConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showJellyfinHttpConfirmDialog = false },
            title = {
                Text(
                    text = "Allow unencrypted HTTP?",
                    fontFamily = LeafDisplay,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Text(
                    text = "Connecting to this Jellyfin server over plain HTTP transmits your credentials and session tokens unencrypted across your local network.\n\nDo you want to enable unencrypted HTTP and connect?",
                    fontFamily = LeafText,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    lineHeight = 18.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showJellyfinHttpConfirmDialog = false
                        jellyfinAllowHttp = true
                        connectToJellyfin(allowHttp = true)
                    }
                ) {
                    Text(
                        "ALLOW & CONNECT",
                        fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                        color = Ochre,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showJellyfinHttpConfirmDialog = false }
                ) {
                    Text(
                        "CANCEL",
                        fontFamily = LeafText, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }

    restorePreview?.let { preview ->
        AlertDialog(
            onDismissRequest = {
                restorePreview = null
                pendingBackupJson = null
            },
            title = {
                Text(
                    text = "Restore backup (v${preview.version})",
                    fontFamily = LeafDisplay,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Exported: ${SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault()).format(Date(preview.exportedAt))} (Leaf v${preview.appVersion})",
                        fontFamily = LeafText,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "• ${preview.totalComicsInBackup} comics in backup (${preview.matchingComicsCount} safely match existing library)\n" +
                                "• ${preview.readingListsCount} reading lists\n" +
                                "• App settings: ${if (preview.hasSettings) "Included" else "None"}\n" +
                                "• Skipping ${preview.totalComicsInBackup - preview.matchingComicsCount} comics and " +
                                "${preview.skippedReadingListItemsCount} list items with missing or ambiguous matches. " +
                                "Their local progress and list membership will be kept.",
                        fontFamily = LeafText,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        text = "Progress Conflict Strategy:",
                        fontFamily = LeafText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                    Column(
                        Modifier.selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            BackupConflictStrategy.MOST_RECENT to "Most Recent (Recommended: updates if backup is newer)",
                            BackupConflictStrategy.OVERWRITE to "Overwrite (Always replace local progress with backup)",
                            BackupConflictStrategy.KEEP_LOCAL to "Keep Local (Retain local progress; restore lists & settings)",
                        ).forEach { (strat, label) ->
                            val isSelected = selectedStrategy == strat
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent)
                                    .selectable(
                                        selected = isSelected,
                                        onClick = { selectedStrategy = strat },
                                    )
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .border(2.dp, if (isSelected) Ochre else MaterialTheme.colorScheme.onSurfaceVariant, CircleShape)
                                        .background(if (isSelected) Ochre else Color.Transparent)
                                )
                                Spacer(Modifier.size(8.dp))
                                Text(
                                    text = label,
                                    fontFamily = LeafText,
                                    fontSize = 12.sp,
                                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val json = pendingBackupJson
                        if (json != null && repository != null) {
                            scope.launch {
                                val result = repository.applyBackup(json, selectedStrategy)
                                result.onSuccess { count ->
                                    Toast.makeText(context, "Restored progress for $count comic(s)", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, "Restore failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                                restorePreview = null
                                pendingBackupJson = null
                            }
                        }
                    }
                ) {
                    Text("APPLY RESTORE", color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    restorePreview = null
                    pendingBackupJson = null
                }) {
                    Text("CANCEL", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
}
}

@Composable
private fun SettingsDisclosure(
    key: String,
    title: String,
    summary: String,
    forceOpen: Boolean = false,
    error: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable(key) { mutableStateOf(forceOpen) }
    LaunchedEffect(forceOpen) { if (forceOpen) expanded = true }
    val expandedLabel = stringResource(if (expanded) R.string.jellyfin_detail_expanded else R.string.jellyfin_detail_collapsed)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("settings.$key")
            .semantics { stateDescription = expandedLabel }
            .clickable(role = Role.Button) { expanded = !expanded }
            .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(summary, style = MaterialTheme.typography.bodySmall,
                    color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Default.ExpandMore, null, Modifier.rotate(if (expanded) 180f else 0f))
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
        }
        androidx.compose.material3.HorizontalDivider()
    }
}

@Composable
private fun <T> AppearanceChoice(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, fontFamily = LeafText, fontWeight = FontWeight.Bold,
            fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (value, label) ->
                val active = value == selected
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(4.dp))
                        .background(if (active) LeafPrimary else MaterialTheme.colorScheme.surface)
                        .selectable(selected = active, role = androidx.compose.ui.semantics.Role.RadioButton,
                            onClick = { onSelect(value) })
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, fontFamily = LeafText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                        color = if (active) Color.White else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
private fun LinkRow(text: String, onClick: () -> Unit) {
    Text(
        text,
        fontFamily = LeafText,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.tertiary,
        modifier = Modifier.clickable(onClick = onClick).padding(vertical = 2.dp),
    )
}

/**
 * LEAF-41: true when an edit to the Jellyfin server URL points the form at a different server,
 * so the entered or autofilled password must be cleared. Whitespace and letter case in the host
 * are not a different destination; scheme, host, port and path are.
 */
internal fun jellyfinDestinationChanged(previous: String, next: String): Boolean {
    fun destination(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching { JellyfinServerConfig.normalizeUrl(trimmed) }.getOrDefault(trimmed.lowercase())
    }
    return destination(previous) != destination(next)
}

@Composable
private fun SmbField(
    label: String,
    value: String,
    password: Boolean = false,
    onValueChange: (String) -> Unit,
    keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default,
    keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default,
    modifier: Modifier = Modifier,
    // Android Autofill hint (e.g. 1Password). Only set on sign-in credentials; leave null for
    // server addresses and other fields so providers don't treat them as login fields.
    autofillContentType: ContentType? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        label = { Text(label, fontFamily = LeafText, fontSize = 11.sp) },
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
            focusedBorderColor = MaterialTheme.colorScheme.tertiary,
            unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
            focusedLabelColor = MaterialTheme.colorScheme.tertiary,
            unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            cursorColor = MaterialTheme.colorScheme.tertiary,
        ),
        modifier = modifier
            .fillMaxWidth()
            .then(if (autofillContentType != null) Modifier.semantics { contentType = autofillContentType } else Modifier),
    )
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { onCheckedChange(!checked) }
            .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                fontFamily = LeafText,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                subtitle,
                fontFamily = LeafText,
                fontWeight = FontWeight.Medium,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { contentDescription = title },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Ink,
                checkedTrackColor = MaterialTheme.colorScheme.tertiary,
                checkedBorderColor = MaterialTheme.colorScheme.tertiary,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = Ink,
                uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
    }
}


@Composable
private fun LayoutChoice(title: String, spread: Boolean, onChange: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontFamily = LeafText, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surface).padding(2.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (option in listOf(false, true)) {
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(3.dp))
                        .background(if (spread == option) Ochre else Color.Transparent)
                        .selectable(selected = spread == option, role = androidx.compose.ui.semantics.Role.RadioButton,
                            onClick = { onChange(option) })
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (option) "Two-page spread" else "Single page",
                        fontFamily = LeafText, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                        color = if (spread == option) Ink else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** How a settings status line reads: in progress or informational, succeeded, or failed. */
internal enum class StatusTone { Neutral, Success, Failure }

internal data class StatusLine(val text: String, val tone: StatusTone = StatusTone.Neutral)

/** A status line whose icon and colour come from [StatusLine.tone], not from glyphs in the text. */
@Composable
private fun StatusMessage(status: StatusLine, modifier: Modifier = Modifier) {
    val color = when (status.tone) {
        StatusTone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
        StatusTone.Success -> MaterialTheme.colorScheme.tertiary
        StatusTone.Failure -> MaterialTheme.colorScheme.error
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        when (status.tone) {
            StatusTone.Success -> Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
            StatusTone.Failure -> Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
            StatusTone.Neutral -> Unit
        }
        Text(status.text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}
