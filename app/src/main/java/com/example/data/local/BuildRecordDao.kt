package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BuildRecordDao {
    @Query("SELECT * FROM build_records ORDER BY createdAt DESC")
    fun observeAllBuilds(): Flow<List<BuildRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBuild(record: BuildRecordEntity): Long

    @Query("SELECT * FROM build_records WHERE status = 'TRIGGERED' AND buildMode = 'GITHUB_CLOUD'")
    suspend fun triggeredCloudBuilds(): List<BuildRecordEntity>

    @Query("UPDATE build_records SET status = :status, githubRunId = :runId, errorMessage = :errorMessage WHERE id = :id")
    suspend fun updateBuildStatus(id: Long, status: String, runId: Long, errorMessage: String?)

    @Query("DELETE FROM build_records WHERE id = :id")
    suspend fun deleteBuildById(id: Long)
}
