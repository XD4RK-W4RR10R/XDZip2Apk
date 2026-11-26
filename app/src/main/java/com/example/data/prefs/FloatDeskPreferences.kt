package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.BubbleSize
import com.example.domain.FloatingTool
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "floatdesk_prefs")

data class WindowSettings(
    val opacity: Float = 0.94f,
    val windowWidthDp: Int = 310,
    val windowHeightDp: Int = 390,
    val windowX: Int = 24,
    val windowY: Int = 140,
    val bubbleX: Int = 0,
    val bubbleY: Int = 240,
    val bubbleSize: BubbleSize = BubbleSize.STANDARD,
    val edgeSnapBubble: Boolean = true,
    val rememberPosition: Boolean = true,
    val lastTool: FloatingTool = FloatingTool.NOTES
)

class FloatDeskPreferences(private val context: Context) {

    private object Keys {
        val OPACITY = floatPreferencesKey("window_opacity")
        val WINDOW_WIDTH_DP = intPreferencesKey("window_width_dp")
        val WINDOW_HEIGHT_DP = intPreferencesKey("window_height_dp")
        val WINDOW_X = intPreferencesKey("window_x")
        val WINDOW_Y = intPreferencesKey("window_y")
        val BUBBLE_X = intPreferencesKey("bubble_x")
        val BUBBLE_Y = intPreferencesKey("bubble_y")
        val BUBBLE_SIZE = stringPreferencesKey("bubble_size")
        val EDGE_SNAP_BUBBLE = booleanPreferencesKey("edge_snap_bubble")
        val REMEMBER_POSITION = booleanPreferencesKey("remember_position")
        val LAST_TOOL = stringPreferencesKey("last_tool")
    }

    val settingsFlow: Flow<WindowSettings> = context.dataStore.data.map { prefs ->
        val bubbleSizeName = prefs[Keys.BUBBLE_SIZE] ?: BubbleSize.STANDARD.name
        val lastToolName = prefs[Keys.LAST_TOOL] ?: FloatingTool.NOTES.name
        WindowSettings(
            opacity = (prefs[Keys.OPACITY] ?: 0.94f).coerceIn(0.45f, 1.0f),
            windowWidthDp = (prefs[Keys.WINDOW_WIDTH_DP] ?: 310).coerceIn(240, 440),
            windowHeightDp = (prefs[Keys.WINDOW_HEIGHT_DP] ?: 390).coerceIn(260, 620),
            windowX = prefs[Keys.WINDOW_X] ?: 24,
            windowY = prefs[Keys.WINDOW_Y] ?: 140,
            bubbleX = prefs[Keys.BUBBLE_X] ?: 0,
            bubbleY = prefs[Keys.BUBBLE_Y] ?: 240,
            bubbleSize = BubbleSize.entries.firstOrNull { it.name == bubbleSizeName } ?: BubbleSize.STANDARD,
            edgeSnapBubble = prefs[Keys.EDGE_SNAP_BUBBLE] ?: true,
            rememberPosition = prefs[Keys.REMEMBER_POSITION] ?: true,
            lastTool = FloatingTool.entries.firstOrNull { it.name == lastToolName } ?: FloatingTool.NOTES
        )
    }

    suspend fun setOpacity(opacity: Float) {
        context.dataStore.edit { it[Keys.OPACITY] = opacity.coerceIn(0.45f, 1.0f) }
    }

    suspend fun setWindowDimensions(widthDp: Int, heightDp: Int) {
        context.dataStore.edit {
            it[Keys.WINDOW_WIDTH_DP] = widthDp.coerceIn(240, 440)
            it[Keys.WINDOW_HEIGHT_DP] = heightDp.coerceIn(260, 620)
        }
    }

    suspend fun setWindowPosition(x: Int, y: Int) {
        context.dataStore.edit {
            it[Keys.WINDOW_X] = x
            it[Keys.WINDOW_Y] = y
        }
    }

    suspend fun setBubblePosition(x: Int, y: Int) {
        context.dataStore.edit {
            it[Keys.BUBBLE_X] = x
            it[Keys.BUBBLE_Y] = y
        }
    }

    suspend fun setBubbleSize(size: BubbleSize) {
        context.dataStore.edit { it[Keys.BUBBLE_SIZE] = size.name }
    }

    suspend fun setEdgeSnapBubble(enabled: Boolean) {
        context.dataStore.edit { it[Keys.EDGE_SNAP_BUBBLE] = enabled }
    }

    suspend fun setRememberPosition(enabled: Boolean) {
        context.dataStore.edit { it[Keys.REMEMBER_POSITION] = enabled }
    }

    suspend fun setLastTool(tool: FloatingTool) {
        context.dataStore.edit { it[Keys.LAST_TOOL] = tool.name }
    }
}
