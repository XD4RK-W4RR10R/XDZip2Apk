package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "build_records")
data class BuildRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectId: Long = 0L,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val sourceTypeName: String,
    val sourceLabel: String,
    val buildMode: String, // "INSTANT_LOCAL" or "GITHUB_CLOUD"
    val status: String, // "SUCCESS", "TRIGGERED", "FAILED"
    val apkFileName: String = "",
    val localApkPath: String = "",
    val savedLocationLabel: String = "",
    val fileSizeBytes: Long = 0L,
    val iconUriString: String = "",
    val permissionsSummary: String = "Internet",
    val targetRepoFullName: String = "",
    val releaseTag: String = "",
    val errorMessage: String? = null,
    val configJson: String = "",
    val githubRunId: Long = 0L,
    val buildTarget: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
