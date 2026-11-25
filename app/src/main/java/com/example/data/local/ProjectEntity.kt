package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.AppBuildConfig
import com.example.data.model.BuildTarget
import com.example.data.model.ScreenOrientationMode
import com.example.data.model.SourceType

@Entity(tableName = "builder_projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val sourceTypeName: String,
    val websiteUrl: String,
    val htmlContent: String,
    val zipFileName: String,
    val zipFileUriString: String,
    val zipEntryCount: Int,
    val accentHex: String,
    val orientationName: String,
    val jsEnabled: Boolean,
    val domStorageEnabled: Boolean,
    val zoomEnabled: Boolean,
    val pullToRefresh: Boolean,
    val allowFileAccess: Boolean,
    val openExternalInBrowser: Boolean,
    val fullscreenMode: Boolean,
    val admobAppId: String,
    val admobBannerId: String,
    val buildTargetName: String,
    val releaseTag: String,
    val targetRepoFullName: String,
    val iconUriString: String,
    val updatedAt: Long
) {
    fun toDomain(): AppBuildConfig = AppBuildConfig(
        id = id,
        appName = appName,
        packageName = packageName,
        versionName = versionName,
        versionCode = versionCode,
        sourceType = runCatching { SourceType.valueOf(sourceTypeName) }.getOrDefault(SourceType.WEB_URL),
        websiteUrl = websiteUrl,
        htmlContent = htmlContent,
        zipFileName = zipFileName,
        zipFileUriString = zipFileUriString,
        zipEntryCount = zipEntryCount,
        accentHex = accentHex,
        orientation = runCatching { ScreenOrientationMode.valueOf(orientationName) }.getOrDefault(ScreenOrientationMode.AUTO),
        jsEnabled = jsEnabled,
        domStorageEnabled = domStorageEnabled,
        zoomEnabled = zoomEnabled,
        pullToRefresh = pullToRefresh,
        allowFileAccess = allowFileAccess,
        openExternalInBrowser = openExternalInBrowser,
        fullscreenMode = fullscreenMode,
        admobAppId = admobAppId,
        admobBannerId = admobBannerId,
        buildTarget = runCatching { BuildTarget.valueOf(buildTargetName) }.getOrDefault(BuildTarget.RELEASE_APK),
        releaseTag = releaseTag,
        targetRepoFullName = targetRepoFullName,
        iconUriString = iconUriString,
        updatedAt = updatedAt
    )

    companion object {
        fun fromDomain(config: AppBuildConfig): ProjectEntity = ProjectEntity(
            id = config.id,
            appName = config.appName,
            packageName = config.packageName,
            versionName = config.versionName,
            versionCode = config.versionCode,
            sourceTypeName = config.sourceType.name,
            websiteUrl = config.websiteUrl,
            htmlContent = config.htmlContent,
            zipFileName = config.zipFileName,
            zipFileUriString = config.zipFileUriString,
            zipEntryCount = config.zipEntryCount,
            accentHex = config.accentHex,
            orientationName = config.orientation.name,
            jsEnabled = config.jsEnabled,
            domStorageEnabled = config.domStorageEnabled,
            zoomEnabled = config.zoomEnabled,
            pullToRefresh = config.pullToRefresh,
            allowFileAccess = config.allowFileAccess,
            openExternalInBrowser = config.openExternalInBrowser,
            fullscreenMode = config.fullscreenMode,
            admobAppId = config.admobAppId,
            admobBannerId = config.admobBannerId,
            buildTargetName = config.buildTarget.name,
            releaseTag = config.releaseTag,
            targetRepoFullName = config.targetRepoFullName,
            iconUriString = config.iconUriString,
            updatedAt = System.currentTimeMillis()
        )
    }
}
