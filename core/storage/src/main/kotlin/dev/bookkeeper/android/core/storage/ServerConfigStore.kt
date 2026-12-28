package dev.bookkeeper.android.core.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.configDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bookkeeper_config",
)

enum class PdfLayoutMode {
    CONTINUOUS,
    PAGINATED,
}

enum class LibrarySortOption {
    TITLE,
    AUTHOR_LAST_NAME,
    RECENTLY_ADDED,
}

data class ReaderPreferences(
    val pdfLayoutMode: PdfLayoutMode = PdfLayoutMode.CONTINUOUS,
    val pdfInvertInDarkMode: Boolean = false,
    val epubFontScale: Float = 1.0f,
)

data class SessionMetadata(
    val serverUrl: String = "",
    val username: String = "",
    val userRole: String = "",
) {
    val isConfigured: Boolean get() = serverUrl.isNotBlank()
}

@Singleton
class ServerConfigStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val SERVER_URL = stringPreferencesKey("server_url")
        val USERNAME = stringPreferencesKey("username")
        val USER_ROLE = stringPreferencesKey("user_role")
        val PDF_LAYOUT_MODE = stringPreferencesKey("pdf_layout_mode")
        val PDF_INVERT_DARK = booleanPreferencesKey("pdf_invert_dark")
        val EPUB_FONT_SCALE = floatPreferencesKey("epub_font_scale")
        val LIBRARY_SORT_OPTION = stringPreferencesKey("library_sort_option")
    }

    val sessionMetadata: Flow<SessionMetadata> = context.configDataStore.data.map { prefs ->
        SessionMetadata(
            serverUrl = prefs[Keys.SERVER_URL].orEmpty(),
            username = prefs[Keys.USERNAME].orEmpty(),
            userRole = prefs[Keys.USER_ROLE].orEmpty(),
        )
    }

    val readerPreferences: Flow<ReaderPreferences> = context.configDataStore.data.map { prefs ->
        val mode = prefs[Keys.PDF_LAYOUT_MODE]
            ?.let { runCatching { PdfLayoutMode.valueOf(it) }.getOrNull() }
            ?: PdfLayoutMode.CONTINUOUS
        ReaderPreferences(
            pdfLayoutMode = mode,
            pdfInvertInDarkMode = prefs[Keys.PDF_INVERT_DARK] ?: false,
            epubFontScale = prefs[Keys.EPUB_FONT_SCALE] ?: 1.0f,
        )
    }

    val librarySortOption: Flow<LibrarySortOption> = context.configDataStore.data.map { prefs ->
        prefs[Keys.LIBRARY_SORT_OPTION]
            ?.let { runCatching { LibrarySortOption.valueOf(it) }.getOrNull() }
            ?: LibrarySortOption.TITLE
    }

    suspend fun getServerUrl(): String =
        context.configDataStore.data.first()[Keys.SERVER_URL].orEmpty()

    suspend fun setServerUrl(url: String) {
        val normalized = normalizeServerUrl(url)
        context.configDataStore.edit { prefs ->
            prefs[Keys.SERVER_URL] = normalized
        }
    }

    suspend fun setUserSession(username: String, role: String) {
        context.configDataStore.edit { prefs ->
            prefs[Keys.USERNAME] = username
            prefs[Keys.USER_ROLE] = role
        }
    }

    suspend fun clearUserSession() {
        context.configDataStore.edit { prefs ->
            prefs.remove(Keys.USERNAME)
            prefs.remove(Keys.USER_ROLE)
        }
    }

    suspend fun setPdfLayoutMode(mode: PdfLayoutMode) {
        context.configDataStore.edit { prefs ->
            prefs[Keys.PDF_LAYOUT_MODE] = mode.name
        }
    }

    suspend fun setPdfInvertInDarkMode(invert: Boolean) {
        context.configDataStore.edit { prefs ->
            prefs[Keys.PDF_INVERT_DARK] = invert
        }
    }

    suspend fun setEpubFontScale(scale: Float) {
        context.configDataStore.edit { prefs ->
            prefs[Keys.EPUB_FONT_SCALE] = scale.coerceIn(0.75f, 2.5f)
        }
    }

    suspend fun setLibrarySortOption(option: LibrarySortOption) {
        context.configDataStore.edit { prefs ->
            prefs[Keys.LIBRARY_SORT_OPTION] = option.name
        }
    }

    companion object {
        fun normalizeServerUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }
    }
}
