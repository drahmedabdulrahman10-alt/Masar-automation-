package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.masarPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "masar_preferences"
)

data class MasarUserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = true,
    val engineEnabled: Boolean = true,
    val quickTileFlowId: String? = null
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val ENGINE_ENABLED = booleanPreferencesKey("engine_enabled")
        val QUICK_TILE_FLOW_ID = stringPreferencesKey("quick_tile_flow_id")
    }

    val preferencesFlow: Flow<MasarUserPreferences> = context.masarPreferencesDataStore.data.map { prefs ->
        val themeName = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        MasarUserPreferences(
            themeMode = runCatching { ThemeMode.valueOf(themeName) }.getOrDefault(ThemeMode.SYSTEM),
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: true,
            engineEnabled = prefs[Keys.ENGINE_ENABLED] ?: true,
            quickTileFlowId = prefs[Keys.QUICK_TILE_FLOW_ID]?.takeIf { it.isNotBlank() }
        )
    }

    suspend fun getPreferencesOnce(): MasarUserPreferences = preferencesFlow.first()

    suspend fun setThemeMode(mode: ThemeMode) {
        context.masarPreferencesDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        context.masarPreferencesDataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setEngineEnabled(enabled: Boolean) {
        context.masarPreferencesDataStore.edit { it[Keys.ENGINE_ENABLED] = enabled }
    }

    suspend fun setQuickTileFlowId(flowId: String?) {
        context.masarPreferencesDataStore.edit {
            if (flowId.isNullOrBlank()) {
                it.remove(Keys.QUICK_TILE_FLOW_ID)
            } else {
                it[Keys.QUICK_TILE_FLOW_ID] = flowId
            }
        }
    }
}
