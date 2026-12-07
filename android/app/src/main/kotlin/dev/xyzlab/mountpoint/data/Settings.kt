package dev.xyzlab.mountpoint.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.xyzlab.mountpoint.ui.theme.Accent
import dev.xyzlab.mountpoint.ui.theme.Appearance
import dev.xyzlab.mountpoint.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore("settings")

data class Settings(
    val appearance: Appearance = Appearance(),
    val showHidden: Boolean = false,
    val sort: SortOrder = SortOrder.Name,
    val descending: Boolean = false,
    val view: ViewMode = ViewMode.List,
    val lyricsOnline: Boolean = true,
)

class SettingsStore(private val context: Context) {
    private object K {
        val mode = stringPreferencesKey("mode")
        val accent = stringPreferencesKey("accent")
        val dynamic = booleanPreferencesKey("dynamic")
        val fileColors = booleanPreferencesKey("fileColors")
        val matchIcon = booleanPreferencesKey("matchIcon")
        val hidden = booleanPreferencesKey("hidden")
        val sort = stringPreferencesKey("sort")
        val descending = booleanPreferencesKey("descending")
        val view = stringPreferencesKey("view")
        val lyricsOnline = booleanPreferencesKey("lyricsOnline")
    }

    val settings: Flow<Settings> = context.store.data.map { p -> read(p) }

    private fun read(p: Preferences) = Settings(
        appearance = Appearance(
            mode = ThemeMode.of(p[K.mode]),
            accent = Accent.of(p[K.accent]),
            dynamicColor = p[K.dynamic] ?: false,
            fileColors = p[K.fileColors] ?: true,
            matchIcon = p[K.matchIcon] ?: true,
        ),
        showHidden = p[K.hidden] ?: false,
        sort = SortOrder.entries.firstOrNull { it.name == p[K.sort] } ?: SortOrder.Name,
        descending = p[K.descending] ?: false,
        view = ViewMode.entries.firstOrNull { it.name == p[K.view] } ?: ViewMode.List,
        lyricsOnline = p[K.lyricsOnline] ?: true,
    )

    suspend fun update(change: (Settings) -> Settings) {
        context.store.edit { p ->
            val s = change(read(p))
            p[K.mode] = s.appearance.mode.name
            p[K.accent] = s.appearance.accent.name
            p[K.dynamic] = s.appearance.dynamicColor
            p[K.fileColors] = s.appearance.fileColors
            p[K.matchIcon] = s.appearance.matchIcon
            p[K.hidden] = s.showHidden
            p[K.sort] = s.sort.name
            p[K.descending] = s.descending
            p[K.view] = s.view.name
            p[K.lyricsOnline] = s.lyricsOnline
        }
    }
}
