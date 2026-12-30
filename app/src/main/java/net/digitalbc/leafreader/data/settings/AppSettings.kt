package net.digitalbc.leafreader.data.settings

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry
import net.digitalbc.leafreader.data.jellyfin.JellyfinSnapshots

/**
 * Lightweight app-wide preferences backed by [android.content.SharedPreferences].
 *
 * [defaultRightToLeft] is the reading direction applied to newly imported comics; each comic then
 * remembers its own direction once opened (stored per-comic in the database). This is the global
 * half of "remembered per comic + a global default", matching the iOS app's ReadingPrefs.
 */
class AppSettings internal constructor(private val prefs: android.content.SharedPreferences) {
    constructor(context: Context) : this(loadPreferences(context))

    private val _libraryAppearance = MutableStateFlow(LibraryAppearance(
        prefs.getBoolean("library_show_titles", true),
        prefs.getBoolean("library_show_details", false),
        prefs.getBoolean("library_show_reading_indicators", true),
    ))
    val libraryAppearanceFlow = _libraryAppearance.asStateFlow()
    var libraryAppearance: LibraryAppearance
        get() = _libraryAppearance.value
        set(value) {
            prefs.edit {
                putBoolean("library_show_titles", value.showTitles)
                putBoolean("library_show_details", value.showDetails)
                putBoolean("library_show_reading_indicators", value.showReadingIndicators)
            }
            _libraryAppearance.value = value
        }

    var themeMode: ThemeMode
        get() = runCatching {
            ThemeMode.valueOf(prefs.getString("theme_mode", null) ?: if (amoledTheme) "DARK" else "SYSTEM")
        }.getOrDefault(ThemeMode.SYSTEM)
        set(value) { prefs.edit().putString("theme_mode", value.name).apply() }

    var launcherIcon: LauncherIcon
        get() = runCatching {
            LauncherIcon.valueOf(prefs.getString("launcher_icon", "LIGHT") ?: "LIGHT")
        }.getOrDefault(LauncherIcon.LIGHT)
        set(value) { prefs.edit().putString("launcher_icon", value.name).apply() }

    var defaultRightToLeft: Boolean
        get() = prefs.getBoolean(KEY_DEFAULT_RTL, false)
        set(value) { prefs.edit().putBoolean(KEY_DEFAULT_RTL, value).apply() }

    /** When true, the app uses a true-black (AMOLED) theme instead of the default ink dark. */
    var amoledTheme: Boolean
        get() = prefs.getBoolean(KEY_AMOLED, false)
        set(value) { prefs.edit().putBoolean(KEY_AMOLED, value).apply() }

    /** When true, reading mode is Page Flip (full page slide); when false, Panel by Panel (guided reading). */
    var pageSlideEnabled: Boolean
        get() = prefs.getBoolean(KEY_PAGE_SLIDE, true)
        set(value) { prefs.edit().putBoolean(KEY_PAGE_SLIDE, value).apply() }

    /** Preferred whole-page framing: fit-to-page (contain, default) or fit-to-width. */
    var pageFitMode: net.digitalbc.leafreader.ui.reader.PageFitMode
        get() = when (prefs.getString(KEY_PAGE_FIT_MODE, net.digitalbc.leafreader.ui.reader.PageFitMode.FIT_PAGE.name)) {
            net.digitalbc.leafreader.ui.reader.PageFitMode.FIT_WIDTH.name -> net.digitalbc.leafreader.ui.reader.PageFitMode.FIT_WIDTH
            else -> net.digitalbc.leafreader.ui.reader.PageFitMode.FIT_PAGE
        }
        set(value) { prefs.edit().putString(KEY_PAGE_FIT_MODE, value.name).apply() }

    /** Independent portrait choice; existing installations previously always used single pages here. */
    var portraitSpread: Boolean
        get() = prefs.getBoolean(KEY_PORTRAIT_SPREAD, false)
        set(value) { prefs.edit().putBoolean(KEY_PORTRAIT_SPREAD, value).apply() }

    /** Retain the original key so existing landscape preferences migrate without changing behavior. */
    var landscapeSpread: Boolean
        get() = prefs.getBoolean(KEY_LANDSCAPE_SPREAD, false)
        set(value) { prefs.edit().putBoolean(KEY_LANDSCAPE_SPREAD, value).apply() }

    /** Number of comic cover columns on the library screen. */
    var libraryColumns: Int
        get() = prefs.getInt(KEY_LIBRARY_COLUMNS, 2)
        set(value) { prefs.edit().putInt(KEY_LIBRARY_COLUMNS, value).apply() }

    /** Local preference only; removing offline copies never removes source items or history. */
    var confirmDownloadRemoval: Boolean
        get() = prefs.getBoolean("confirm_download_removal", true)
        set(value) { prefs.edit { putBoolean("confirm_download_removal", value) } }

    var smbHost: String
        get() = prefs.getString(KEY_SMB_HOST, "") ?: ""
        set(value) { prefs.edit().putString(KEY_SMB_HOST, value.trim()).apply() }

    var smbShare: String
        get() = prefs.getString(KEY_SMB_SHARE, "") ?: ""
        set(value) { prefs.edit().putString(KEY_SMB_SHARE, value.trim().trim('/')).apply() }

    var smbUsername: String
        get() = prefs.getString(KEY_SMB_USER, "") ?: ""
        set(value) { prefs.edit().putString(KEY_SMB_USER, value.trim()).apply() }

    var smbPassword: String
        get() = prefs.getString(KEY_SMB_PASS, "") ?: ""
        set(value) { prefs.edit().putString(KEY_SMB_PASS, value).apply() }

    val hasSmbConfig: Boolean
        get() = smbHost.isNotBlank() && smbShare.isNotBlank()

    var jellyfinServerUrl: String
        get() = prefs.getString(KEY_JELLYFIN_URL, "") ?: ""
        set(value) { prefs.edit().putString(KEY_JELLYFIN_URL, value.trim()).apply() }

    var jellyfinAllowInsecureHttp: Boolean
        get() = prefs.getBoolean(KEY_JELLYFIN_ALLOW_HTTP, false)
        set(value) { prefs.edit().putBoolean(KEY_JELLYFIN_ALLOW_HTTP, value).apply() }

    var jellyfinUsername: String
        get() = prefs.getString(KEY_JELLYFIN_USER, "") ?: ""
        set(value) { prefs.edit().putString(KEY_JELLYFIN_USER, value.trim()).apply() }

    var jellyfinUserId: String
        get() = prefs.getString(KEY_JELLYFIN_USER_ID, "") ?: ""
        set(value) { prefs.edit().putString(KEY_JELLYFIN_USER_ID, value.trim()).apply() }

    var jellyfinServerId: String
        get() = prefs.getString(KEY_JELLYFIN_SERVER_ID, "") ?: ""
        set(value) { prefs.edit().putString(KEY_JELLYFIN_SERVER_ID, value.trim()).apply() }

    var jellyfinServerName: String
        get() = prefs.getString(KEY_JELLYFIN_SERVER_NAME, "") ?: ""
        set(value) { prefs.edit().putString(KEY_JELLYFIN_SERVER_NAME, value.trim()).apply() }

    val jellyfinDeviceId: String
        get() {
            var id = prefs.getString(KEY_JELLYFIN_DEVICE_ID, null)
            if (id.isNullOrBlank()) {
                id = java.util.UUID.randomUUID().toString()
                prefs.edit().putString(KEY_JELLYFIN_DEVICE_ID, id).apply()
            }
            return id
        }

    internal val jellyfinShelfKey: String
        get() = listOf(jellyfinServerUrl, jellyfinServerId, jellyfinUserId)
            .joinToString(":") { "${it.length}:$it" }

    internal val jellyfinShelfChanges = MutableStateFlow(0)

    var onlyAddedJellyfin: Boolean
        get() = hasJellyfinConfig && prefs.getBoolean("jellyfin_curated:$jellyfinShelfKey", false)
        set(value) {
            if (!hasJellyfinConfig) return
            prefs.edit { putBoolean("jellyfin_curated:$jellyfinShelfKey", value) }
            jellyfinShelfChanges.value++
        }

    fun jellyfinShelf(): List<JellyfinCatalogueEntry> {
        if (!hasJellyfinConfig) return emptyList()
        return prefs.getStringSet("jellyfin_shelf:$jellyfinShelfKey", emptySet()).orEmpty()
            .mapNotNull { runCatching { JellyfinSnapshots.decode(it) }.getOrNull() }
    }

    fun toggleJellyfinShelf(entry: JellyfinCatalogueEntry) {
        if (!hasJellyfinConfig || !entry.item.isImportable) return
        val current = jellyfinShelf()
        val next = if (current.any { it.item.id == entry.item.id })
            current.filterNot { it.item.id == entry.item.id } else current + entry
        prefs.edit {
            putStringSet("jellyfin_shelf:$jellyfinShelfKey",
                next.map { JellyfinSnapshots.encode(it) }.toSet())
        }
        jellyfinShelfChanges.value++
    }

    /** Membership only: never removes an archive, modifies progress, or re-adds a missing item. */
    internal fun removeFromJellyfinShelf(expectedScope: String, itemIds: Set<String>) {
        if (!hasJellyfinConfig || expectedScope != jellyfinShelfKey || itemIds.isEmpty()) return
        val key = "jellyfin_shelf:$expectedScope"
        val saved = prefs.getStringSet(key, emptySet()).orEmpty()
        val remaining = saved.filterNot { snapshot ->
            runCatching { JellyfinSnapshots.decode(snapshot).item.id in itemIds }.getOrDefault(false)
        }
        if (remaining.size == saved.size) return
        prefs.edit { putStringSet(key, remaining.toSet()) }
        jellyfinShelfChanges.value++
    }

    /** Undo for a removal: puts back only what is still missing, and only for the account it left. */
    internal fun restoreToJellyfinShelf(expectedScope: String, entries: List<JellyfinCatalogueEntry>) {
        if (!hasJellyfinConfig || expectedScope != jellyfinShelfKey) return
        val current = jellyfinShelf()
        val missing = entries.filter { entry -> current.none { it.item.id == entry.item.id } }
        if (missing.isEmpty()) return
        val key = "jellyfin_shelf:$expectedScope"
        val saved = prefs.getStringSet(key, emptySet()).orEmpty()
        prefs.edit { putStringSet(key, saved + missing.map { JellyfinSnapshots.encode(it) }) }
        jellyfinShelfChanges.value++
    }

    val hasJellyfinConfig: Boolean
        get() = jellyfinServerUrl.isNotBlank() && jellyfinUserId.isNotBlank()

    fun clearJellyfinConfig() {
        prefs.edit()
            .remove(KEY_JELLYFIN_URL)
            .remove(KEY_JELLYFIN_ALLOW_HTTP)
            .remove(KEY_JELLYFIN_USER)
            .remove(KEY_JELLYFIN_USER_ID)
            .remove(KEY_JELLYFIN_SERVER_ID)
            .remove(KEY_JELLYFIN_SERVER_NAME)
            .apply()
    }

    /** Called off the main thread, only after the library restore transaction succeeds. */
    internal fun restoreBackupPreferences(backup: net.digitalbc.leafreader.data.backup.BackupSettings) {
        val fitMode = runCatching {
            net.digitalbc.leafreader.ui.reader.PageFitMode.valueOf(backup.pageFitMode)
        }.getOrDefault(net.digitalbc.leafreader.ui.reader.PageFitMode.FIT_PAGE)
        val saved = prefs.edit()
            .putBoolean(KEY_DEFAULT_RTL, backup.defaultRightToLeft)
            .putBoolean(KEY_AMOLED, backup.amoledTheme)
            .putBoolean(KEY_PAGE_SLIDE, backup.pageSlideEnabled)
            .putString(KEY_PAGE_FIT_MODE, fitMode.name)
            .putBoolean(KEY_PORTRAIT_SPREAD, backup.portraitSpread)
            .putBoolean(KEY_LANDSCAPE_SPREAD, backup.landscapeSpread)
            .putInt(KEY_LIBRARY_COLUMNS, backup.libraryColumns)
            .putBoolean("library_show_titles", backup.libraryShowTitles)
            .putBoolean("library_show_details", backup.libraryShowDetails)
            .putBoolean("library_show_reading_indicators", backup.libraryShowReadingIndicators)
            .commit()
        if (!saved) throw java.io.IOException(
            "Library restored, but preferences could not be saved. Retry the restore."
        )
        _libraryAppearance.value = LibraryAppearance(backup.libraryShowTitles, backup.libraryShowDetails,
            backup.libraryShowReadingIndicators)
    }

    private companion object {
        fun loadPreferences(context: Context): android.content.SharedPreferences {
            val leafPrefs = context.getSharedPreferences("leaf.settings", Context.MODE_PRIVATE)
            val chikaPrefs = context.getSharedPreferences("chika.settings", Context.MODE_PRIVATE)
            if (leafPrefs.all.isEmpty() && chikaPrefs.all.isNotEmpty()) {
                val editor = leafPrefs.edit()
                for ((key, value) in chikaPrefs.all) {
                    when (value) {
                        is Boolean -> editor.putBoolean(key, value)
                        is Int -> editor.putInt(key, value)
                        is Long -> editor.putLong(key, value)
                        is Float -> editor.putFloat(key, value)
                        is String -> editor.putString(key, value)
                    }
                }
                editor.apply()
            }
            return leafPrefs
        }

        const val KEY_DEFAULT_RTL = "default_rtl"
        const val KEY_AMOLED = "amoled_theme"
        const val KEY_PAGE_SLIDE = "page_slide_enabled"
        const val KEY_PAGE_FIT_MODE = "page_fit_mode"
        const val KEY_PORTRAIT_SPREAD = "portrait_spread"
        const val KEY_LANDSCAPE_SPREAD = "landscape_spread"
        const val KEY_LIBRARY_COLUMNS = "library_columns"
        const val KEY_SMB_HOST = "smb_host"
        const val KEY_SMB_SHARE = "smb_share"
        const val KEY_SMB_USER = "smb_user"
        const val KEY_SMB_PASS = "smb_pass"
        const val KEY_JELLYFIN_URL = "jellyfin_url"
        const val KEY_JELLYFIN_ALLOW_HTTP = "jellyfin_allow_http"
        const val KEY_JELLYFIN_USER = "jellyfin_user"
        const val KEY_JELLYFIN_USER_ID = "jellyfin_user_id"
        const val KEY_JELLYFIN_SERVER_ID = "jellyfin_server_id"
        const val KEY_JELLYFIN_SERVER_NAME = "jellyfin_server_name"
        const val KEY_JELLYFIN_DEVICE_ID = "jellyfin_device_id"
    }
}
