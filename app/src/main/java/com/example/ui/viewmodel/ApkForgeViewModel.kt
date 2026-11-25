package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.generator.AndroidProjectGenerator
import com.example.data.generator.LocalApkBuildResult
import com.example.data.local.AppDatabase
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

class ApkForgeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: ApkForgeRepository by lazy {
        val db = AppDatabase.getInstance(application)
        ApkForgeRepository(
            context = application.applicationContext,
            projectDao = db.projectDao(),
            settingsStore = SettingsDataStore(application.applicationContext)
        )
    }

    private val _config = MutableStateFlow(AppBuildConfig())
    val config: StateFlow<AppBuildConfig> = _config.asStateFlow()

    val savedProjects: StateFlow<List<AppBuildConfig>> = repository.savedProjects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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

    private val _uiMessages = MutableSharedFlow<String>()
    val uiMessages: SharedFlow<String> = _uiMessages.asSharedFlow()

    private var pollingJob: Job? = null

    init {
        viewModelScope.launch {
            val storedToken = repository.githubToken.first()
            val storedActiveRepo = repository.activeRepo.first()
            val storedPublicRepo = repository.publicReleaseRepo.first()

            _githubToken.value = storedToken
            _activeRepo.value = storedActiveRepo
            _releasesRepoQuery.value = storedPublicRepo.ifBlank { storedActiveRepo }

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

    // --- Builder Config Mutators ---

    fun updateConfig(transform: (AppBuildConfig) -> AppBuildConfig) {
        _config.update { transform(it) }
    }

    fun setSourceType(type: SourceType) = updateConfig { it.copy(sourceType = type) }
    fun setBuildTarget(target: BuildTarget) = updateConfig { it.copy(buildTarget = target) }
    fun setOrientation(mode: ScreenOrientationMode) = updateConfig { it.copy(orientation = mode) }
    fun setSigningMode(mode: SigningMode) = updateConfig { it.copy(signingMode = mode) }

    fun setKeystoreFile(uri: Uri, fileName: String) {
        updateConfig {
            it.copy(
                signingMode = SigningMode.CUSTOM_KEYSTORE,
                keystoreUriString = uri.toString(),
                keystoreFileName = fileName.ifBlank { "release-keystore.jks" }
            )
        }
        viewModelScope.launch {
            _uiMessages.emit("Attached keystore: $fileName")
        }
    }

    fun loadProjectConfig(project: AppBuildConfig) {
        _config.value = project
        viewModelScope.launch {
            _uiMessages.emit("Loaded project '${project.appName}'")
        }
    }

    fun saveCurrentProject() {
        viewModelScope.launch {
            val current = _config.value
            val id = repository.saveProject(current)
            _config.update { it.copy(id = id) }
            _uiMessages.emit("Saved '${current.appName}' to studio projects")
        }
    }

    fun deleteProject(id: Long) {
        viewModelScope.launch {
            repository.deleteProject(id)
            _uiMessages.emit("Project removed")
        }
    }

    fun resetNewProject() {
        _config.value = AppBuildConfig(targetRepoFullName = _activeRepo.value)
    }

    fun importHtmlFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                    stream.bufferedReader().readText()
                }.orEmpty()
            }.onSuccess { html ->
                if (html.isNotBlank()) {
                    _config.update {
                        it.copy(
                            sourceType = SourceType.HTML_CODE,
                            htmlContent = html
                        )
                    }
                    _uiMessages.emit("Imported HTML (${html.length} chars)")
                }
            }.onFailure {
                _uiMessages.emit("Could not read HTML file: ${it.localizedMessage}")
            }
        }
    }

    fun importZipFromUri(uri: Uri, displayName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                AndroidProjectGenerator.inspectZipSummary(getApplication(), uri)
            }.onSuccess { inspection ->
                _config.update {
                    it.copy(
                        sourceType = SourceType.PROJECT_ZIP,
                        zipFileName = displayName.ifBlank { "project-bundle.zip" },
                        zipFileUriString = uri.toString(),
                        zipEntryCount = inspection.entryCount,
                        zipIsNodeProject = inspection.isNodeProject
                    )
                }
                _uiMessages.emit("Loaded ZIP: ${inspection.entryCount} files (${inspection.summaryNote})")
            }.onFailure {
                _uiMessages.emit("Invalid ZIP file: ${it.localizedMessage}")
            }
        }
    }

    fun setAppIconUri(uri: Uri?) {
        _config.update { it.copy(iconUriString = uri?.toString().orEmpty()) }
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
            _config.update { it.copy(id = savedId) }

            repository.buildInstantApkOnDevice(currentConfig)
                .onSuccess { result ->
                    _instantApkResult.value = result
                    _uiMessages.emit("Generated ${result.fileName} (${result.savedLocationLabel})")
                }
                .onFailure { err ->
                    _uiMessages.emit("Instant APK build failed: ${err.localizedMessage}")
                }
            _isBuildingInstantApk.value = false
        }
    }

    fun saveInstantApkToUri(destinationUri: Uri) {
        val result = _instantApkResult.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                getApplication<Application>().contentResolver.openOutputStream(destinationUri)?.use { out ->
                    out.write(result.apkBytes)
                } ?: error("Cannot open output stream")
            }.onSuccess {
                _uiMessages.emit("Saved ${result.fileName}")
            }.onFailure {
                _uiMessages.emit("Save failed: ${it.localizedMessage}")
            }
        }
    }

    fun dismissInstantApkResult() {
        _instantApkResult.value = null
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
                    _githubError.value = err.localizedMessage ?: "Invalid GitHub token"
                    if (!silent) {
                        _uiMessages.emit("GitHub auth failed: ${err.localizedMessage}")
                    }
                }
            _isConnectingGitHub.value = false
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
        _config.update { it.copy(targetRepoFullName = fullName) }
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
                _uiMessages.emit("Connect your GitHub Token in the GitHub tab first")
            }
            return
        }

        val currentConfig = _config.value
        val targetRepo = currentConfig.targetRepoFullName.ifBlank { _activeRepo.value }

        viewModelScope.launch {
            val savedId = repository.saveProject(currentConfig)
            _config.update { it.copy(id = savedId) }

            repository.pushAndBuildOnGitHub(token, currentConfig, targetRepo)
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
                .onSuccess { _workflowRuns.value = it }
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
                repository.enqueueAssetDownload(asset)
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
