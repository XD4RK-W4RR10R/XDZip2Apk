package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.generator.AndroidProjectGenerator
import com.example.data.generator.LocalApkBuildResult
import com.example.data.generator.RemoteBuildServerKit
import com.example.data.generator.WebBundlePreparer
import com.example.data.local.AppDatabase
import com.example.data.local.BuildNotifier
import com.example.data.local.BuildRecordEntity
import com.example.data.local.LocalAccountProfile
import com.example.data.local.SettingsDataStore
import com.example.data.model.AppBuildConfig
import com.example.data.model.BuildPushProgress
import com.example.data.model.BuildTarget
import com.example.data.model.GitHubRelease
import com.example.data.model.GitHubRepo
import com.example.data.model.GitHubUser
import com.example.data.model.ReleaseAsset
import com.example.data.model.ScreenOrientationMode
import com.example.data.model.SigningMode
import com.example.data.model.SourceType
import com.example.data.model.WorkflowJob
import com.example.data.model.WorkflowRun
import com.example.data.repository.ApkForgeRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ApkForgeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: ApkForgeRepository by lazy {
        val db = AppDatabase.getInstance(application)
        ApkForgeRepository(
            context = application.applicationContext,
            projectDao = db.projectDao(),
            buildRecordDao = db.buildRecordDao(),
            settingsStore = SettingsDataStore(application.applicationContext)
        )
    }

    private val _config = MutableStateFlow(AppBuildConfig())
    val config: StateFlow<AppBuildConfig> = _config.asStateFlow()

    val savedProjects: StateFlow<List<AppBuildConfig>> = repository.savedProjects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val buildRecords: StateFlow<List<BuildRecordEntity>> = repository.buildRecords
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localAccountProfile: StateFlow<LocalAccountProfile> = repository.localAccountProfile
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LocalAccountProfile())

    val isDarkTheme: StateFlow<Boolean> = repository.isDarkTheme
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val customBuildServerUrl: StateFlow<String> = repository.customBuildServerUrl
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val customBuildServerKey: StateFlow<String> = repository.customBuildServerKey
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    private val _githubToken = MutableStateFlow("")
    val githubToken: StateFlow<String> = _githubToken.asStateFlow()

    private val _githubUser = MutableStateFlow<GitHubUser?>(null)
    val githubUser: StateFlow<GitHubUser?> = _githubUser.asStateFlow()

    private val _userRepos = MutableStateFlow<List<GitHubRepo>>(emptyList())
    val userRepos: StateFlow<List<GitHubRepo>> = _userRepos.asStateFlow()

    private val _activeRepo = MutableStateFlow("")
    val activeRepo: StateFlow<String> = _activeRepo.asStateFlow()

    private val _isConnectingGitHub = MutableStateFlow(false)
    val isConnectingGitHub: StateFlow<Boolean> = _isConnectingGitHub.asStateFlow()

    private val _githubError = MutableStateFlow<String?>(null)
    val githubError: StateFlow<String?> = _githubError.asStateFlow()

    private val _pushProgress = MutableStateFlow(BuildPushProgress())
    val pushProgress: StateFlow<BuildPushProgress> = _pushProgress.asStateFlow()

    private val _isBuildingInstantApk = MutableStateFlow(false)
    val isBuildingInstantApk: StateFlow<Boolean> = _isBuildingInstantApk.asStateFlow()

    private val _isCompilingCustomServer = MutableStateFlow(false)
    val isCompilingCustomServer: StateFlow<Boolean> = _isCompilingCustomServer.asStateFlow()

    private val _customServerStatus = MutableStateFlow("")
    val customServerStatus: StateFlow<String> = _customServerStatus.asStateFlow()

    private val _instantApkResult = MutableStateFlow<LocalApkBuildResult?>(null)
    val instantApkResult: StateFlow<LocalApkBuildResult?> = _instantApkResult.asStateFlow()

    private val _workflowRuns = MutableStateFlow<List<WorkflowRun>>(emptyList())
    val workflowRuns: StateFlow<List<WorkflowRun>> = _workflowRuns.asStateFlow()

    private val _isLoadingRuns = MutableStateFlow(false)
    val isLoadingRuns: StateFlow<Boolean> = _isLoadingRuns.asStateFlow()

    private val _runsError = MutableStateFlow<String?>(null)
    val runsError: StateFlow<String?> = _runsError.asStateFlow()

    private val _selectedRunJobs = MutableStateFlow<List<WorkflowJob>>(emptyList())
    val selectedRunJobs: StateFlow<List<WorkflowJob>> = _selectedRunJobs.asStateFlow()

    private val _isLoadingJobs = MutableStateFlow(false)
    val isLoadingJobs: StateFlow<Boolean> = _isLoadingJobs.asStateFlow()

    private val _releases = MutableStateFlow<List<GitHubRelease>>(emptyList())
    val releases: StateFlow<List<GitHubRelease>> = _releases.asStateFlow()

    private val _releasesRepoQuery = MutableStateFlow("")
    val releasesRepoQuery: StateFlow<String> = _releasesRepoQuery.asStateFlow()

    private val _isLoadingReleases = MutableStateFlow(false)
    val isLoadingReleases: StateFlow<Boolean> = _isLoadingReleases.asStateFlow()

    private val _releasesError = MutableStateFlow<String?>(null)
    val releasesError: StateFlow<String?> = _releasesError.asStateFlow()

    private val _autoPollBuilds = MutableStateFlow(false)
    val autoPollBuilds: StateFlow<Boolean> = _autoPollBuilds.asStateFlow()

    private val _uiMessages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val uiMessages: SharedFlow<String> = _uiMessages.asSharedFlow()

    private var pollingJob: Job? = null
    private var draftSaveJob: Job? = null
    private var pendingSaveApkPath: String? = null

    init {
        viewModelScope.launch {
            val storedToken = repository.githubToken.first()
            val storedActiveRepo = repository.activeRepo.first()
            val storedPublicRepo = repository.publicReleaseRepo.first()
            val cachedUser = repository.cachedGithubUser.first()
            val restoredDraft = repository.activeDraftConfig.first()

            _githubToken.value = storedToken
            _githubUser.value = cachedUser
            _activeRepo.value = storedActiveRepo
            _releasesRepoQuery.value = storedPublicRepo.ifBlank { storedActiveRepo }

            if (restoredDraft != null) {
                _config.value = restoredDraft
            } else if (storedActiveRepo.isNotBlank()) {
                _config.update { it.copy(targetRepoFullName = storedActiveRepo) }
            }

            if (storedToken.isNotBlank()) {
                connectWithToken(storedToken, silent = true)
            }
            if (_activeRepo.value.isNotBlank()) {
                refreshWorkflowRuns()
            }
            if (_releasesRepoQuery.value.isNotBlank()) {
                refreshReleases(_releasesRepoQuery.value)
            }
        }
    }

    // --- Theme & Local Account ---

    fun toggleTheme() {
        viewModelScope.launch {
            repository.saveThemeDark(!isDarkTheme.value)
        }
    }

    fun saveLocalAccountProfile(displayName: String, email: String, packagePrefix: String) {
        viewModelScope.launch {
            val profile = LocalAccountProfile(
                displayName = displayName,
                email = email,
                defaultPackagePrefix = packagePrefix
            )
            repository.saveLocalAccountProfile(profile)
            _uiMessages.emit("Account profile saved locally on your phone")
        }
    }

    // --- Builder Config Mutators ---

    fun updateConfig(transform: (AppBuildConfig) -> AppBuildConfig) {
        _config.update { transform(it) }
        scheduleDraftPersistence()
    }

    private fun scheduleDraftPersistence() {
        draftSaveJob?.cancel()
        draftSaveJob = viewModelScope.launch {
            delay(350)
            repository.saveActiveDraft(_config.value)
        }
    }

    fun setSourceType(type: SourceType) = updateConfig { current ->
        if (type == SourceType.HTML_CODE) {
            val detected = WebBundlePreparer.detectPermissionsFromHtml(current.htmlContent)
            current.copy(
                sourceType = type,
                permLocation = detected.location,
                permCamera = detected.camera,
                permMicrophone = detected.microphone,
                permVibrate = detected.vibrate,
                permNotifications = detected.notifications
            )
        } else {
            current.copy(sourceType = type)
        }
    }

    fun updateHtmlContent(html: String) {
        val detected = WebBundlePreparer.detectPermissionsFromHtml(html)
        updateConfig {
            it.copy(
                htmlContent = html,
                permLocation = detected.location,
                permCamera = detected.camera,
                permMicrophone = detected.microphone,
                permVibrate = detected.vibrate,
                permNotifications = detected.notifications
            )
        }
    }

    fun setBuildTarget(target: BuildTarget) = updateConfig { it.copy(buildTarget = target) }
    fun setOrientation(mode: ScreenOrientationMode) = updateConfig { it.copy(orientation = mode) }
    fun setSigningMode(mode: SigningMode) = updateConfig { it.copy(signingMode = mode) }

    fun setKeystoreFile(uri: Uri, fileName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val safeName = fileName.ifBlank { "release-keystore.jks" }
            val cachedUri = WebBundlePreparer.copyUriToWorkspaceFile(app, uri, "keystores", safeName) ?: uri
            updateConfig {
                it.copy(
                    signingMode = SigningMode.CUSTOM_KEYSTORE,
                    keystoreUriString = cachedUri.toString(),
                    keystoreFileName = safeName
                )
            }
            _uiMessages.emit("Attached keystore: $safeName")
        }
    }

    fun loadProjectConfig(project: AppBuildConfig) {
        _config.value = project
        scheduleDraftPersistence()
        viewModelScope.launch {
            _uiMessages.emit("Loaded '${project.appName}'")
        }
    }

    fun loadBuildRecordIntoStudio(record: BuildRecordEntity): Boolean {
        val decoded = if (record.configJson.isNotBlank()) {
            SettingsDataStore.decodeConfigJson(record.configJson)
        } else null
        return if (decoded != null) {
            _config.value = decoded
            scheduleDraftPersistence()
            viewModelScope.launch {
                _uiMessages.emit("Loaded '${decoded.appName}' into Studio")
            }
            true
        } else {
            false
        }
    }

    fun saveCurrentProject() {
        viewModelScope.launch {
            val current = _config.value
            val id = repository.saveProject(current)
            _config.update { it.copy(id = id) }
            repository.saveActiveDraft(_config.value)
            _uiMessages.emit("Saved '${current.appName}' to Studio drafts")
        }
    }

    fun deleteProject(id: Long) {
        viewModelScope.launch {
            repository.deleteProject(id)
            _uiMessages.emit("Draft removed")
        }
    }

    fun deleteBuildRecord(record: BuildRecordEntity) {
        viewModelScope.launch {
            repository.deleteBuildRecord(record)
            _uiMessages.emit("Build removed from history")
        }
    }

    fun resetNewProject() {
        updateConfig {
            AppBuildConfig(targetRepoFullName = _activeRepo.value)
        }
    }

    fun importHtmlFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                    stream.bufferedReader().readText()
                }.orEmpty()
            }.onSuccess { html ->
                if (html.isNotBlank()) {
                    val detected = WebBundlePreparer.detectPermissionsFromHtml(html)
                    val titleMatch = Regex("<title[^>]*>([^<]+)</title>", RegexOption.IGNORE_CASE).find(html)
                    val title = titleMatch?.groupValues?.getOrNull(1)?.trim()
                    val pkgPrefix = localAccountProfile.value.defaultPackagePrefix.ifBlank { "com.xdaistudio" }
                    updateConfig {
                        val nextName = if (!title.isNullOrBlank()) title.take(36) else it.appName
                        val slug = nextName.lowercase().replace(Regex("[^a-z0-9]+"), "").ifBlank { "webapp" }
                        it.copy(
                            sourceType = SourceType.HTML_CODE,
                            htmlContent = html,
                            appName = nextName,
                            packageName = "$pkgPrefix.$slug",
                            permLocation = detected.location,
                            permCamera = detected.camera,
                            permMicrophone = detected.microphone,
                            permVibrate = detected.vibrate,
                            permNotifications = detected.notifications
                        )
                    }
                    _uiMessages.emit("Imported HTML (${html.length} chars) & auto-detected permissions")
                }
            }.onFailure {
                _uiMessages.emit("Could not read HTML file: ${it.localizedMessage}")
            }
        }
    }

    fun importZipFromUri(uri: Uri, displayName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                WebBundlePreparer.inspectAndCacheZip(
                    context = getApplication(),
                    uri = uri,
                    displayName = displayName
                )
            }.onSuccess { analysis ->
                val pkgPrefix = localAccountProfile.value.defaultPackagePrefix.ifBlank { "com.xdaistudio" }
                updateConfig { current ->
                    val resolvedName = analysis.detectedAppName?.takeIf { it.isNotBlank() } ?: current.appName
                    val slug = resolvedName.lowercase().replace(Regex("[^a-z0-9]+"), "").ifBlank { "webapp" }
                    val resolvedPkg = when {
                        !analysis.detectedPackageName.isNullOrBlank() ->
                            AndroidProjectGenerator.sanitizePackageName(analysis.detectedPackageName)
                        analysis.detectedAppName != null ->
                            AndroidProjectGenerator.sanitizePackageName("$pkgPrefix.$slug")
                        else -> current.packageName
                    }
                    current.copy(
                        sourceType = SourceType.PROJECT_ZIP,
                        zipFileName = displayName.ifBlank { "project-bundle.zip" },
                        zipFileUriString = analysis.cachedZipUriString,
                        zipEntryCount = analysis.entryCount,
                        zipIsNodeProject = analysis.isNodeProject,
                        zipIsNativeAndroid = analysis.isNativeAndroid,
                        zipHasPrebuiltApk = analysis.hasPrebuiltApk,
                        appName = resolvedName,
                        packageName = resolvedPkg,
                        iconUriString = analysis.detectedIconUriString ?: current.iconUriString,
                        permLocation = analysis.detectedPermissions.location,
                        permCamera = analysis.detectedPermissions.camera,
                        permMicrophone = analysis.detectedPermissions.microphone,
                        permVibrate = analysis.detectedPermissions.vibrate,
                        permNotifications = analysis.detectedPermissions.notifications
                    )
                }

                val autoFeatures = buildList {
                    if (analysis.isNativeAndroid) add("Native Android Gradle")
                    if (analysis.hasPrebuiltApk) add("Pre-built APK")
                    if (analysis.detectedAppName != null) add("Name")
                    if (analysis.detectedPackageName != null) add("Package ID")
                    if (analysis.detectedIconUriString != null) add("Icon")
                    add("Permissions")
                }.joinToString(", ")
                _uiMessages.emit("ZIP loaded (${analysis.entryCount} files). Auto-set: $autoFeatures")
            }.onFailure {
                _uiMessages.emit("Invalid ZIP file: ${it.localizedMessage}")
            }
        }
    }

    fun setAppIconUri(uri: Uri?) {
        if (uri == null) {
            updateConfig { it.copy(iconUriString = "") }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val cached = WebBundlePreparer.copyUriToWorkspaceFile(app, uri, "icons", "custom_icon.png") ?: uri
            updateConfig { it.copy(iconUriString = cached.toString()) }
        }
    }

    fun exportProjectZip(destinationUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val app = getApplication<Application>()
                app.contentResolver.openOutputStream(destinationUri)?.use { out ->
                    AndroidProjectGenerator.exportProjectAsZip(app, _config.value, out)
                } ?: error("Cannot open output stream")
            }.onSuccess {
                _uiMessages.emit("Exported Android + GitHub Actions ZIP bundle!")
            }.onFailure {
                _uiMessages.emit("Export failed: ${it.localizedMessage}")
            }
        }
    }

    fun getPreviewWorkflowYaml(): String =
        AndroidProjectGenerator.buildWorkflowYaml(_config.value)

    // --- Instant On-Device APK Build (No GitHub Required) ---

    fun buildInstantApk() {
        val currentConfig = _config.value
        viewModelScope.launch {
            _isBuildingInstantApk.value = true
            val savedId = repository.saveProject(currentConfig)
            val updatedConfig = currentConfig.copy(id = savedId)
            _config.value = updatedConfig
            repository.saveActiveDraft(updatedConfig)

            repository.buildInstantApkOnDevice(updatedConfig)
                .onSuccess { result ->
                    repository.recordInstantApkBuildSuccess(updatedConfig, result)
                    pendingSaveApkPath = result.localApkPath
                    _instantApkResult.value = result
                    _uiMessages.emit("Generated ${result.fileName} (${result.savedLocationLabel})")
                }
                .onFailure { err ->
                    val msg = err.localizedMessage ?: "Unknown build error"
                    repository.recordInstantApkBuildFailure(updatedConfig, msg)
                    _uiMessages.emit("Instant APK build failed: $msg")
                }
            _isBuildingInstantApk.value = false
        }
    }

    fun prepareApkSaveBytesFromBuild(record: BuildRecordEntity) {
        // Tie the pending save to this specific build record's file,
        // synchronously, so the picker result can never race an async read.
        pendingSaveApkPath = record.localApkPath
    }

    fun prepareApkSavePath(localApkPath: String) {
        pendingSaveApkPath = localApkPath
    }

    fun saveInstantApkToUri(destinationUri: Uri) {
        // Capture the exact file this save was prepared for, then read it at
        // save time. Never fall back to bytes from a previous build.
        val sourcePath = pendingSaveApkPath ?: _instantApkResult.value?.localApkPath
        pendingSaveApkPath = null
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val sourceFile = sourcePath?.takeIf { it.isNotBlank() }?.let { File(it) }
                    ?: error("No APK file selected to save")
                if (!sourceFile.isFile) {
                    error("APK file no longer exists: ${sourceFile.name}")
                }
                val bytes = sourceFile.readBytes()
                getApplication<Application>().contentResolver.openOutputStream(destinationUri)?.use { out ->
                    out.write(bytes)
                } ?: error("Cannot open output stream")
            }.onSuccess {
                _uiMessages.emit("Saved APK file successfully")
            }.onFailure {
                _uiMessages.emit("Save failed: ${it.localizedMessage}")
            }
        }
    }

    fun dismissInstantApkResult() {
        _instantApkResult.value = null
    }

    // --- Remote Linux Build Server (No GitHub) ---

    fun saveCustomBuildServer(url: String, apiKey: String) {
        viewModelScope.launch {
            repository.saveCustomBuildServer(url, apiKey)
            _customServerStatus.value = if (url.isBlank()) "Cleared server URL" else "Saved server configuration"
            _uiMessages.emit("Build server configuration saved on phone")
        }
    }

    fun testCustomBuildServer(url: String, apiKey: String) {
        viewModelScope.launch {
            _customServerStatus.value = "Checking server health..."
            repository.testRemoteBuildServer(url, apiKey)
                .onSuccess { msg ->
                    _customServerStatus.value = msg
                    _uiMessages.emit(msg)
                }
                .onFailure { err ->
                    val msg = err.localizedMessage ?: "Health check failed"
                    _customServerStatus.value = "Error: $msg"
                    _uiMessages.emit("Server test failed: $msg")
                }
        }
    }

    fun compileOnCustomBuildServer(serverUrlOverride: String? = null, apiKeyOverride: String? = null) {
        val url = (serverUrlOverride ?: customBuildServerUrl.value).trim()
        val key = (apiKeyOverride ?: customBuildServerKey.value).trim()
        if (url.isBlank()) {
            viewModelScope.launch { _uiMessages.emit("Enter your Remote Build Server URL first") }
            return
        }
        val currentConfig = _config.value
        viewModelScope.launch {
            repository.saveCustomBuildServer(url, key)
            _isCompilingCustomServer.value = true
            _customServerStatus.value = "Starting remote Linux build..."
            val savedId = repository.saveProject(currentConfig)
            val updatedConfig = currentConfig.copy(id = savedId)
            _config.value = updatedConfig
            repository.saveActiveDraft(updatedConfig)

            repository.compileOnRemoteBuildServer(url, key, updatedConfig) { status ->
                _customServerStatus.value = status
            }.onSuccess { result ->
                repository.recordRemoteCloudApkSuccess(updatedConfig, result)
                pendingSaveApkPath = result.localApkPath
                _instantApkResult.value = result
                _customServerStatus.value = "Compiled ${result.fileName}!"
                _uiMessages.emit("Cloud Server compiled ${result.fileName}")
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Remote server build failed"
                repository.recordRemoteCloudApkFailure(updatedConfig, msg)
                _customServerStatus.value = "Failed: $msg"
                _uiMessages.emit("Cloud build failed: $msg")
            }
            _isCompilingCustomServer.value = false
        }
    }

    fun exportRemoteBuildServerKit(destinationUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                getApplication<Application>().contentResolver.openOutputStream(destinationUri)?.use { out ->
                    RemoteBuildServerKit.exportServerKitZip(out)
                } ?: error("Cannot open output stream")
            }.onSuccess {
                _uiMessages.emit("Exported Linux Docker + Node Build Server Kit!")
            }.onFailure {
                _uiMessages.emit("Export failed: ${it.localizedMessage}")
            }
        }
    }

    // --- GitHub Auth & Repos ---

    fun connectWithToken(token: String, silent: Boolean = false) {
        val clean = token.trim()
        if (clean.isEmpty()) {
            _githubError.value = "Please enter a GitHub Personal Access Token"
            return
        }
        viewModelScope.launch {
            _isConnectingGitHub.value = true
            _githubError.value = null
            repository.validateAndFetchUser(clean)
                .onSuccess { user ->
                    _githubToken.value = clean
                    _githubUser.value = user
                    repository.saveGithubToken(clean)
                    repository.saveCachedGithubUser(user)
                    val reposResult = repository.fetchUserRepos(clean)
                    reposResult.onSuccess { repos ->
                        _userRepos.value = repos
                        if (_activeRepo.value.isBlank() && repos.isNotEmpty()) {
                            selectActiveRepo(repos.first().fullName)
                        }
                    }
                    if (!silent) {
                        _uiMessages.emit("Connected to GitHub as @${user.login}")
                    }
                }
                .onFailure { err ->
                    // Keep cached user & token intact when silent/offline so account remains available
                    if (!silent) {
                        _githubError.value = err.localizedMessage ?: "Invalid GitHub token"
                        _uiMessages.emit("GitHub auth failed: ${err.localizedMessage}")
                    }
                }
            _isConnectingGitHub.value = false
        }
    }

    fun connectGitHubAndStartBuild(token: String) {
        val clean = token.trim()
        if (clean.isEmpty()) {
            _githubError.value = "Please enter a GitHub Personal Access Token"
            return
        }
        viewModelScope.launch {
            _isConnectingGitHub.value = true
            _githubError.value = null
            repository.validateAndFetchUser(clean)
                .onSuccess { user ->
                    _githubToken.value = clean
                    _githubUser.value = user
                    repository.saveGithubToken(clean)
                    repository.saveCachedGithubUser(user)
                    repository.fetchUserRepos(clean).onSuccess { repos ->
                        _userRepos.value = repos
                        if (_activeRepo.value.isBlank() && repos.isNotEmpty()) {
                            selectActiveRepo(repos.first().fullName)
                        }
                    }
                    _isConnectingGitHub.value = false
                    _uiMessages.emit("Connected as @${user.login}. Starting Cloud Build...")
                    startGitHubApkBuild()
                }
                .onFailure { err ->
                    _isConnectingGitHub.value = false
                    val msg = err.localizedMessage ?: "Invalid GitHub token"
                    _githubError.value = msg
                    _uiMessages.emit("GitHub auth failed: $msg")
                }
        }
    }

    fun disconnectGitHub() {
        viewModelScope.launch {
            repository.clearGithubToken()
            _githubToken.value = ""
            _githubUser.value = null
            _userRepos.value = emptyList()
            _uiMessages.emit("Disconnected GitHub account")
        }
    }

    fun refreshUserRepos() {
        val token = _githubToken.value
        if (token.isBlank()) return
        viewModelScope.launch {
            repository.fetchUserRepos(token)
                .onSuccess { _userRepos.value = it }
                .onFailure { _uiMessages.emit("Failed to load repos: ${it.localizedMessage}") }
        }
    }

    fun createNewRepo(name: String, isPrivate: Boolean) {
        val token = _githubToken.value
        if (token.isBlank()) {
            viewModelScope.launch { _uiMessages.emit("Connect GitHub first") }
            return
        }
        viewModelScope.launch {
            _isConnectingGitHub.value = true
            repository.createBuilderRepo(token, name, isPrivate)
                .onSuccess { repo ->
                    _userRepos.update { listOf(repo) + it }
                    selectActiveRepo(repo.fullName)
                    _uiMessages.emit("Created repository ${repo.fullName}")
                }
                .onFailure { err ->
                    _uiMessages.emit("Create repo failed: ${err.localizedMessage}")
                }
            _isConnectingGitHub.value = false
        }
    }

    fun selectActiveRepo(fullName: String) {
        _activeRepo.value = fullName
        updateConfig { it.copy(targetRepoFullName = fullName) }
        _releasesRepoQuery.value = fullName
        viewModelScope.launch {
            repository.saveActiveRepo(fullName)
            repository.savePublicReleaseRepo(fullName)
        }
        refreshWorkflowRuns()
        refreshReleases(fullName)
    }

    // --- Build Push to GitHub Actions -> GitHub Release ---

    fun startGitHubApkBuild() {
        val token = _githubToken.value
        if (token.isBlank()) {
            viewModelScope.launch {
                _uiMessages.emit("Connect your GitHub Token in the Account tab first")
            }
            return
        }

        val currentConfig = _config.value
        val targetRepo = currentConfig.targetRepoFullName.ifBlank { _activeRepo.value }

        viewModelScope.launch {
            val savedId = repository.saveProject(currentConfig)
            val updated = currentConfig.copy(id = savedId)
            _config.value = updated
            repository.saveActiveDraft(updated)

            repository.pushAndBuildOnGitHub(token, updated, targetRepo)
                .collect { progress ->
                    _pushProgress.value = progress
                    if (progress.isSuccess) {
                        val syncedRepo = repository.activeRepo.first()
                        if (syncedRepo.isNotBlank()) {
                            _activeRepo.value = syncedRepo
                            _releasesRepoQuery.value = syncedRepo
                        }
                        delay(1500)
                        refreshWorkflowRuns()
                    }
                }
        }
    }

    fun dismissPushProgress() {
        if (!_pushProgress.value.isRunning) {
            _pushProgress.value = BuildPushProgress()
        }
    }

    // --- GitHub Actions Workflow Runs ---

    fun refreshWorkflowRuns() {
        val repo = _activeRepo.value
        if (!repo.contains("/")) return
        viewModelScope.launch {
            _isLoadingRuns.value = true
            _runsError.value = null
            repository.fetchWorkflowRuns(_githubToken.value, repo)
                .onSuccess { runs ->
                    _workflowRuns.value = runs
                    // Reconcile local records + notify on completion.
                    // Polling-based only (auto-poll or manual refresh);
                    // no background WorkManager polling.
                    runCatching {
                        repository.reconcileBuildRecords(repo, runs)
                    }.onSuccess { transitions ->
                        val app = getApplication<Application>()
                        transitions.forEach { t ->
                            BuildNotifier.notifyBuildFinished(app, t.appName, t.success)
                            _uiMessages.emit(
                                if (t.success) "${t.appName} build succeeded"
                                else "${t.appName} build failed"
                            )
                        }
                    }
                }
                .onFailure { _runsError.value = it.localizedMessage ?: "Failed to load builds" }
            _isLoadingRuns.value = false
        }
    }

    fun loadJobsForRun(runId: Long) {
        val repo = _activeRepo.value
        if (!repo.contains("/")) return
        viewModelScope.launch {
            _isLoadingJobs.value = true
            _selectedRunJobs.value = emptyList()
            repository.fetchWorkflowJobs(_githubToken.value, repo, runId)
                .onSuccess { _selectedRunJobs.value = it }
                .onFailure { _uiMessages.emit("Could not load job steps: ${it.localizedMessage}") }
            _isLoadingJobs.value = false
        }
    }

    fun rerunWorkflow(runId: Long) {
        val token = _githubToken.value
        val repo = _activeRepo.value
        if (token.isBlank() || !repo.contains("/")) return
        viewModelScope.launch {
            repository.rerunWorkflow(token, repo, runId)
                .onSuccess {
                    _uiMessages.emit("Re-running workflow #$runId")
                    delay(1200)
                    refreshWorkflowRuns()
                }
                .onFailure { _uiMessages.emit("Re-run failed: ${it.localizedMessage}") }
        }
    }

    fun cancelWorkflow(runId: Long) {
        val token = _githubToken.value
        val repo = _activeRepo.value
        if (token.isBlank() || !repo.contains("/")) return
        viewModelScope.launch {
            repository.cancelWorkflow(token, repo, runId)
                .onSuccess {
                    _uiMessages.emit("Cancellation requested")
                    delay(1000)
                    refreshWorkflowRuns()
                }
                .onFailure { _uiMessages.emit("Cancel failed: ${it.localizedMessage}") }
        }
    }

    fun toggleAutoPollBuilds(enabled: Boolean) {
        _autoPollBuilds.value = enabled
        pollingJob?.cancel()
        if (enabled) {
            pollingJob = viewModelScope.launch {
                while (true) {
                    refreshWorkflowRuns()
                    delay(10_000)
                }
            }
        }
    }

    // --- GitHub Releases & APK Downloads ---

    fun updateReleasesRepoQuery(query: String) {
        _releasesRepoQuery.value = query
    }

    fun refreshReleases(repoOverride: String? = null) {
        val target = (repoOverride ?: _releasesRepoQuery.value).trim()
        if (!target.contains("/")) {
            _releasesError.value = "Enter repository as owner/repo (e.g. octocat/hello-world)"
            return
        }
        viewModelScope.launch {
            _isLoadingReleases.value = true
            _releasesError.value = null
            repository.savePublicReleaseRepo(target)
            repository.fetchReleases(_githubToken.value, target)
                .onSuccess { list ->
                    _releases.value = list
                }
                .onFailure { err ->
                    _releasesError.value = err.localizedMessage ?: "Failed to load GitHub Releases"
                }
            _isLoadingReleases.value = false
        }
    }

    fun downloadReleaseAsset(asset: ReleaseAsset) {
        viewModelScope.launch {
            withContext(Dispatchers.Main) {
                repository.enqueueAssetDownload(asset, _githubToken.value)
                    .onSuccess {
                        _uiMessages.emit("Downloading ${asset.name} to Downloads folder")
                    }
                    .onFailure { err ->
                        _uiMessages.emit("Download error: ${err.localizedMessage}")
                    }
            }
        }
    }
}
