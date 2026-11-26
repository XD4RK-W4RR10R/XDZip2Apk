package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FloatDeskDao {

    @Query("SELECT * FROM scratchpad_note WHERE id = 1")
    fun observeScratchpad(): Flow<ScratchpadEntity?>

    @Query("SELECT * FROM scratchpad_note WHERE id = 1")
    suspend fun getScratchpadOnce(): ScratchpadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveScratchpad(note: ScratchpadEntity)

    @Query("SELECT * FROM clipboard_snippets ORDER BY createdAt DESC")
    fun observeSnippets(): Flow<List<SnippetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSnippet(snippet: SnippetEntity): Long

    @Query("DELETE FROM clipboard_snippets WHERE id = :id")
    suspend fun deleteSnippetById(id: Long)
}
