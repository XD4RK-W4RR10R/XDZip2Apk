package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppBuildConfig
import com.example.data.model.BuildTarget
import com.example.data.model.GitHubUser
import com.example.data.model.ScreenOrientationMode
import com.example.data.model.SigningMode
import com.example.data.model.SourceType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "apk_forge_prefs")

data class LocalAccountProfile(
    val displayName: String = "",
    val email: String = "",
    val defaultPackagePrefix: String = "com.xdaistudio"
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val GITHUB_TOKEN = stringPreferencesKey("github_token")
        val ACTIVE_REPO = stringPreferencesKey("active_repo")
        val PUBLIC_RELEASE_REPO = stringPreferencesKey("public_release_repo")
        val CACHED_GITHUB_USER = stringPreferencesKey("cached_github_user")
        val LOCAL_ACCOUNT_NAME = stringPreferencesKey("local_account_name")
        val LOCAL_ACCOUNT_EMAIL = stringPreferencesKey("local_account_email")
        val LOCAL_PKG_PREFIX = stringPreferencesKey("local_pkg_prefix")
        val ACTIVE_DRAFT_JSON = stringPreferencesKey("active_draft_json")
        val IS_DARK_THEME = booleanPreferencesKey("is_dark_theme")
        val CUSTOM_BUILD_SERVER_URL = stringPreferencesKey("custom_build_server_url")
        val CUSTOM_BUILD_SERVER_KEY = stringPreferencesKey("custom_build_server_key")
    }

    val githubToken: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.GITHUB_TOKEN].orEmpty()
    }

    val activeRepo: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.ACTIVE_REPO].orEmpty()
    }

    val publicReleaseRepo: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.PUBLIC_RELEASE_REPO].orEmpty()
    }

    val isDarkTheme: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.IS_DARK_THEME] ?: true
    }

    val customBuildServerUrl: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.CUSTOM_BUILD_SERVER_URL].orEmpty()
    }

    val customBuildServerKey: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.CUSTOM_BUILD_SERVER_KEY].orEmpty()
    }

    val cachedGithubUser: Flow<GitHubUser?> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.CACHED_GITHUB_USER].orEmpty()
        if (raw.isBlank()) null else decodeGitHubUser(raw)
    }

    val localAccountProfile: Flow<LocalAccountProfile> = context.dataStore.data.map { prefs ->
        LocalAccountProfile(
            displayName = prefs[Keys.LOCAL_ACCOUNT_NAME].orEmpty(),
            email = prefs[Keys.LOCAL_ACCOUNT_EMAIL].orEmpty(),
            defaultPackagePrefix = prefs[Keys.LOCAL_PKG_PREFIX]?.ifBlank { "com.xdaistudio" } ?: "com.xdaistudio"
        )
    }

    val activeDraftConfig: Flow<AppBuildConfig?> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.ACTIVE_DRAFT_JSON].orEmpty()
        if (raw.isBlank()) null else decodeConfigJson(raw)
    }

    suspend fun saveGithubToken(token: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.GITHUB_TOKEN] = token.trim()
        }
    }

    suspend fun saveCachedGithubUser(user: GitHubUser) {
        val json = JSONObject().apply {
            put("login", user.login)
            put("id", user.id)
            put("avatar_url", user.avatarUrl ?: "")
            put("name", user.name ?: "")
            put("bio", user.bio ?: "")
            put("html_url", user.htmlUrl)
            put("public_repos", user.publicRepos)
        }.toString()
        context.dataStore.edit { prefs ->
            prefs[Keys.CACHED_GITHUB_USER] = json
        }
    }

    suspend fun clearGithubToken() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.GITHUB_TOKEN)
            prefs.remove(Keys.CACHED_GITHUB_USER)
        }
    }

    suspend fun saveActiveRepo(fullName: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_REPO] = fullName.trim()
        }
    }

    suspend fun savePublicReleaseRepo(fullName: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.PUBLIC_RELEASE_REPO] = fullName.trim()
        }
    }

    suspend fun saveLocalAccountProfile(profile: LocalAccountProfile) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LOCAL_ACCOUNT_NAME] = profile.displayName.trim()
            prefs[Keys.LOCAL_ACCOUNT_EMAIL] = profile.email.trim()
            prefs[Keys.LOCAL_PKG_PREFIX] = profile.defaultPackagePrefix.trim().ifBlank { "com.xdaistudio" }
        }
    }

    suspend fun saveThemeDark(dark: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.IS_DARK_THEME] = dark
        }
    }

    suspend fun saveCustomBuildServer(url: String, apiKey: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.CUSTOM_BUILD_SERVER_URL] = url.trim().trimEnd('/')
            prefs[Keys.CUSTOM_BUILD_SERVER_KEY] = apiKey.trim()
        }
    }

    suspend fun saveActiveDraft(config: AppBuildConfig) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_DRAFT_JSON] = encodeConfigJson(config)
        }
    }

    companion object {
        private fun decodeGitHubUser(raw: String): GitHubUser? = runCatching {
            val obj = JSONObject(raw)
            GitHubUser(
                login = obj.getString("login"),
                id = obj.optLong("id", 0L),
                avatarUrl = obj.optString("avatar_url", "").ifBlank { null },
                name = obj.optString("name", "").ifBlank { null },
                bio = obj.optString("bio", "").ifBlank { null },
                publicRepos = obj.optInt("public_repos", 0),
                htmlUrl = obj.optString("html_url", "")
            )
        }.getOrNull()

        fun encodeConfigJson(c: AppBuildConfig): String = JSONObject().apply {
            put("id", c.id)
            put("appName", c.appName)
            put("packageName", c.packageName)
            put("versionName", c.versionName)
            put("versionCode", c.versionCode)
            put("sourceType", c.sourceType.name)
            put("websiteUrl", c.websiteUrl)
            put("htmlContent", c.htmlContent)
            put("zipFileName", c.zipFileName)
            put("zipFileUriString", c.zipFileUriString)
            put("zipEntryCount", c.zipEntryCount)
            put("zipIsNodeProject", c.zipIsNodeProject)
            put("zipIsNativeAndroid", c.zipIsNativeAndroid)
            put("zipHasPrebuiltApk", c.zipHasPrebuiltApk)
            put("accentHex", c.accentHex)
            put("orientation", c.orientation.name)
            put("jsEnabled", c.jsEnabled)
            put("domStorageEnabled", c.domStorageEnabled)
            put("zoomEnabled", c.zoomEnabled)
            put("pullToRefresh", c.pullToRefresh)
            put("allowFileAccess", c.allowFileAccess)
            put("openExternalInBrowser", c.openExternalInBrowser)
            put("fullscreenMode", c.fullscreenMode)
            put("showProgressBar", c.showProgressBar)
            put("customUserAgent", c.customUserAgent)
            put("customJsInjection", c.customJsInjection)
            put("deepLinkScheme", c.deepLinkScheme)
            put("enableShareTarget", c.enableShareTarget)
            put("enableSplashScreen", c.enableSplashScreen)
            put("splashBgHex", c.splashBgHex)
            put("splashTagline", c.splashTagline)
            put("splashDurationMs", c.splashDurationMs)
            put("enableOfflinePage", c.enableOfflinePage)
            put("offlineMessage", c.offlineMessage)
            put("permLocation", c.permLocation)
            put("permCamera", c.permCamera)
            put("permMicrophone", c.permMicrophone)
            put("permVibrate", c.permVibrate)
            put("permNotifications", c.permNotifications)
            put("admobAppId", c.admobAppId)
            put("admobBannerId", c.admobBannerId)
            put("admobInterstitialId", c.admobInterstitialId)
            put("signingMode", c.signingMode.name)
            put("keystoreUriString", c.keystoreUriString)
            put("keystoreFileName", c.keystoreFileName)
            put("keystoreAlias", c.keystoreAlias)
            put("keystoreStorePass", c.keystoreStorePass)
            put("keystoreKeyPass", c.keystoreKeyPass)
            put("buildTarget", c.buildTarget.name)
            put("releaseTag", c.releaseTag)
            put("targetRepoFullName", c.targetRepoFullName)
            put("iconUriString", c.iconUriString)
        }.toString()

        fun decodeConfigJson(raw: String): AppBuildConfig? = runCatching {
            val obj = JSONObject(raw)
            AppBuildConfig(
                id = obj.optLong("id", 0L),
                appName = obj.optString("appName", "My Web App"),
                packageName = obj.optString("packageName", "com.xdaistudio.webapp"),
                versionName = obj.optString("versionName", "1.0.0"),
                versionCode = obj.optInt("versionCode", 1),
                sourceType = runCatching { SourceType.valueOf(obj.optString("sourceType")) }.getOrDefault(SourceType.WEB_URL),
                websiteUrl = obj.optString("websiteUrl", "https://example.com"),
                htmlContent = obj.optString("htmlContent", AppBuildConfig.DEFAULT_HTML_TEMPLATE),
                zipFileName = obj.optString("zipFileName", ""),
                zipFileUriString = obj.optString("zipFileUriString", ""),
                zipEntryCount = obj.optInt("zipEntryCount", 0),
                zipIsNodeProject = obj.optBoolean("zipIsNodeProject", false),
                zipIsNativeAndroid = obj.optBoolean("zipIsNativeAndroid", false),
                zipHasPrebuiltApk = obj.optBoolean("zipHasPrebuiltApk", false),
                accentHex = obj.optString("accentHex", "#00D084"),
                orientation = runCatching { ScreenOrientationMode.valueOf(obj.optString("orientation")) }.getOrDefault(ScreenOrientationMode.AUTO),
                jsEnabled = obj.optBoolean("jsEnabled", true),
                domStorageEnabled = obj.optBoolean("domStorageEnabled", true),
                zoomEnabled = obj.optBoolean("zoomEnabled", false),
                pullToRefresh = obj.optBoolean("pullToRefresh", true),
                allowFileAccess = obj.optBoolean("allowFileAccess", true),
                openExternalInBrowser = obj.optBoolean("openExternalInBrowser", true),
                fullscreenMode = obj.optBoolean("fullscreenMode", false),
                showProgressBar = obj.optBoolean("showProgressBar", true),
                customUserAgent = obj.optString("customUserAgent", ""),
                customJsInjection = obj.optString("customJsInjection", ""),
                deepLinkScheme = obj.optString("deepLinkScheme", ""),
                enableShareTarget = obj.optBoolean("enableShareTarget", false),
                enableSplashScreen = obj.optBoolean("enableSplashScreen", true),
                splashBgHex = obj.optString("splashBgHex", "#0B111E"),
                splashTagline = obj.optString("splashTagline", "Powered by XD AI Studio"),
                splashDurationMs = obj.optInt("splashDurationMs", 1200),
                enableOfflinePage = obj.optBoolean("enableOfflinePage", true),
                offlineMessage = obj.optString("offlineMessage", "No internet connection. Pull down to retry."),
                permLocation = obj.optBoolean("permLocation", false),
                permCamera = obj.optBoolean("permCamera", false),
                permMicrophone = obj.optBoolean("permMicrophone", false),
                permVibrate = obj.optBoolean("permVibrate", false),
                permNotifications = obj.optBoolean("permNotifications", false),
                admobAppId = obj.optString("admobAppId", ""),
                admobBannerId = obj.optString("admobBannerId", ""),
                admobInterstitialId = obj.optString("admobInterstitialId", ""),
                signingMode = runCatching { SigningMode.valueOf(obj.optString("signingMode")) }.getOrDefault(SigningMode.AUTO_KEYSTORE),
                keystoreUriString = obj.optString("keystoreUriString", ""),
                keystoreFileName = obj.optString("keystoreFileName", ""),
                keystoreAlias = obj.optString("keystoreAlias", "apkforge"),
                keystoreStorePass = obj.optString("keystoreStorePass", "android"),
                keystoreKeyPass = obj.optString("keystoreKeyPass", "android"),
                buildTarget = runCatching { BuildTarget.valueOf(obj.optString("buildTarget")) }.getOrDefault(BuildTarget.RELEASE_APK),
                releaseTag = obj.optString("releaseTag", "v1.0.0"),
                targetRepoFullName = obj.optString("targetRepoFullName", ""),
                iconUriString = obj.optString("iconUriString", "")
            )
        }.getOrNull()
    }
}
