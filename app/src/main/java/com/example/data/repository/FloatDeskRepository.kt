package com.example.data.repository

import com.example.data.db.FloatDeskDao
import com.example.data.db.ScratchpadEntity
import com.example.data.db.SnippetEntity
import com.example.data.prefs.FloatDeskPreferences
import com.example.data.prefs.WindowSettings
import com.example.domain.BubbleSize
import com.example.domain.FloatingTool
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class FloatDeskRepository(
    private val dao: FloatDeskDao,
    private val prefs: FloatDeskPreferences
) {
    val scratchpadText: Flow<String> = dao.observeScratchpad().map { it?.content.orEmpty() }
    val scratchpadUpdatedAt: Flow<Long?> = dao.observeScratchpad().map { it?.updatedAt }
    val snippets: Flow<List<SnippetEntity>> = dao.observeSnippets()
    val windowSettings: Flow<WindowSettings> = prefs.settingsFlow

    suspend fun saveScratchpad(text: String) {
        dao.saveScratchpad(
            ScratchpadEntity(
                id = 1,
                content = text,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun addSnippet(title: String, content: String) {
        val cleanContent = content.trim()
        if (cleanContent.isEmpty()) return
        val cleanTitle = title.trim().ifEmpty {
            cleanContent.lineSequence().firstOrNull()?.take(28).orEmpty().ifEmpty { "Quick Clip" }
        }
        dao.insertSnippet(
            SnippetEntity(
                title = cleanTitle,
                content = cleanContent,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteSnippet(id: Long) {
        dao.deleteSnippetById(id)
    }

    suspend fun setOpacity(opacity: Float) = prefs.setOpacity(opacity)
    suspend fun setWindowDimensions(widthDp: Int, heightDp: Int) = prefs.setWindowDimensions(widthDp, heightDp)
    suspend fun setWindowPosition(x: Int, y: Int) = prefs.setWindowPosition(x, y)
    suspend fun setBubblePosition(x: Int, y: Int) = prefs.setBubblePosition(x, y)
    suspend fun setBubbleSize(size: BubbleSize) = prefs.setBubbleSize(size)
    suspend fun setEdgeSnapBubble(enabled: Boolean) = prefs.setEdgeSnapBubble(enabled)
    suspend fun setRememberPosition(enabled: Boolean) = prefs.setRememberPosition(enabled)
    suspend fun setLastTool(tool: FloatingTool) = prefs.setLastTool(tool)
}
