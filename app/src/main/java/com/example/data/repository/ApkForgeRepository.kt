package com.example.data.repository

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Base64
import com.example.data.generator.AndroidProjectGenerator
import com.example.data.generator.LocalApkBuildResult
import com.example.data.generator.OnDeviceApkBuilder
import com.example.data.local.BuildRecordDao
import com.example.data.local.BuildRecordEntity
import com.example.data.local.LocalAccountProfile
import com.example.data.local.ProjectDao
import com.example.data.local.ProjectEntity
import com.example.data.local.SettingsDataStore
import com.example.data.model.AppBuildConfig
import com.example.data.model.BuildPushProgress
import com.example.data.model.CreateBlobRequest
import com.example.data.model.CreateCommitRequest
import com.example.data.model.CreateRepoRequest
import com.example.data.model.CreateTreeRequest
import com.example.data.model.GitHubRelease
import com.example.data.model.GitHubRepo
import com.example.data.model.GitHubUser
import com.example.data.model.GitTreeEntry
import com.example.data.model.PutFileRequest
import com.example.data.model.ReleaseAsset
import com.example.data.model.SourceType
import com.example.data.model.UpdateRefRequest
import com.example.data.model.WorkflowJob
import com.example.data.model.WorkflowRun
import com.example.data.remote.GitHubClientProvider
import com.example.data.remote.RemoteBuildServerClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

class ApkForgeRepository(
    private val context: Context,
    private val projectDao: ProjectDao,
    private val buildRecordDao: BuildRecordDao,
    private val settingsStore: SettingsDataStore
) {

    val savedProjects: Flow<List<AppBuildConfig>> =
        projectDao.observeAllProjects().map { list -> list.map { it.toDomain() } }

    val buildRecords: Flow<List<BuildRecordEntity>> =
        buildRecordDao.observeAllBuilds()

    val githubToken: Flow<String> = settingsStore.githubToken
    val activeRepo: Flow<String> = settingsStore.activeRepo
    val publicReleaseRepo: Flow<String> = settingsStore.publicReleaseRepo
    val cachedGithubUser: Flow<GitHubUser?> = settingsStore.cachedGithubUser
    val localAccountProfile: Flow<LocalAccountProfile> = settingsStore.localAccountProfile
    val activeDraftConfig: Flow<AppBuildConfig?> = settingsStore.activeDraftConfig
    val isDarkTheme: Flow<Boolean> = settingsStore.isDarkTheme
    val customBuildServerUrl: Flow<String> = settingsStore.customBuildServerUrl
    val customBuildServerKey: Flow<String> = settingsStore.customBuildServerKey

    suspend fun saveProject(config: AppBuildConfig): Long {
        return projectDao.upsertProject(ProjectEntity.fromDomain(config))
    }

    suspend fun deleteProject(id: Long) {
        projectDao.deleteProjectById(id)
    }

    suspend fun recordInstantApkBuildSuccess(config: AppBuildConfig, result: LocalApkBuildResult): Long {
        val sourceLabel = when (config.sourceType) {
            SourceType.WEB_URL -> config.websiteUrl.ifBlank { "Web URL" }
            SourceType.HTML_CODE -> "HTML Bundle"
            SourceType.PROJECT_ZIP -> config.zipFileName.ifBlank { "Project ZIP" }
        }
        return buildRecordDao.insertBuild(
            BuildRecordEntity(
                projectId = config.id,
                appName = config.appName.ifBlank { "XD AI App" },
                packageName = result.packageName,
                versionName = config.versionName.ifBlank { "1.0.0" },
                versionCode = config.versionCode,
                sourceTypeName = config.sourceType.name,
                sourceLabel = sourceLabel,
                buildMode = "INSTANT_LOCAL",
                status = "SUCCESS",
                apkFileName = result.fileName,
                localApkPath = result.localApkPath,
                savedLocationLabel = result.savedLocationLabel,
                fileSizeBytes = result.fileSizeBytes,
                iconUriString = config.iconUriString,
                permissionsSummary = config.activePermissionLabels.joinToString(", "),
                configJson = SettingsDataStore.encodeConfigJson(config)
            )
        )
    }

    suspend fun recordInstantApkBuildFailure(config: AppBuildConfig, errorMsg: String): Long {
        val sourceLabel = when (config.sourceType) {
            SourceType.WEB_URL -> config.websiteUrl.ifBlank { "Web URL" }
            SourceType.HTML_CODE -> "HTML Bundle"
            SourceType.PROJECT_ZIP -> config.zipFileName.ifBlank { "Project ZIP" }
        }
        return buildRecordDao.insertBuild(
            BuildRecordEntity(
                projectId = config.id,
                appName = config.appName.ifBlank { "XD AI App" },
                packageName = config.packageName,
                versionName = config.versionName,
                versionCode = config.versionCode,
                sourceTypeName = config.sourceType.name,
                sourceLabel = sourceLabel,
                buildMode = "INSTANT_LOCAL",
                status = "FAILED",
                iconUriString = config.iconUriString,
                permissionsSummary = config.activePermissionLabels.joinToString(", "),
                errorMessage = errorMsg,
                configJson = SettingsDataStore.encodeConfigJson(config)
            )
        )
    }

    suspend fun recordGitHubBuildTriggered(config: AppBuildConfig, repoFullName: String): Long {
        val sourceLabel = when (config.sourceType) {
            SourceType.WEB_URL -> config.websiteUrl.ifBlank { "Web URL" }
            SourceType.HTML_CODE -> "HTML Bundle"
            SourceType.PROJECT_ZIP -> config.zipFileName.ifBlank { "Project ZIP" }
        }
        return buildRecordDao.insertBuild(
            BuildRecordEntity(
                projectId = config.id,
                appName = config.appName.ifBlank { "XD AI App" },
                packageName = config.packageName,
                versionName = config.versionName,
                versionCode = config.versionCode,
                sourceTypeName = config.sourceType.name,
                sourceLabel = sourceLabel,
                buildMode = "GITHUB_CLOUD",
                status = "TRIGGERED",
                iconUriString = config.iconUriString,
                permissionsSummary = config.activePermissionLabels.joinToString(", "),
                targetRepoFullName = repoFullName,
                releaseTag = config.releaseTag,
                configJson = SettingsDataStore.encodeConfigJson(config)
            )
        )
    }

    suspend fun deleteBuildRecord(record: BuildRecordEntity) {
        buildRecordDao.deleteBuildById(record.id)
        if (record.localApkPath.isNotBlank()) {
            runCatching { File(record.localApkPath).delete() }
        }
    }

    suspend fun saveGithubToken(token: String) = settingsStore.saveGithubToken(token)
    suspend fun saveCachedGithubUser(user: GitHubUser) = settingsStore.saveCachedGithubUser(user)
    suspend fun clearGithubToken() = settingsStore.clearGithubToken()
    suspend fun saveActiveRepo(fullName: String) = settingsStore.saveActiveRepo(fullName)
    suspend fun savePublicReleaseRepo(fullName: String) = settingsStore.savePublicReleaseRepo(fullName)
    suspend fun saveLocalAccountProfile(profile: LocalAccountProfile) = settingsStore.saveLocalAccountProfile(profile)
    suspend fun saveActiveDraft(config: AppBuildConfig) = settingsStore.saveActiveDraft(config)
    suspend fun saveThemeDark(dark: Boolean) = settingsStore.saveThemeDark(dark)
    suspend fun saveCustomBuildServer(url: String, apiKey: String) =
        settingsStore.saveCustomBuildServer(url, apiKey)

    suspend fun buildInstantApkOnDevice(config: AppBuildConfig): Result<LocalApkBuildResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                OnDeviceApkBuilder.buildInstantApk(context, config)
            }
        }

    suspend fun testRemoteBuildServer(url: String, apiKey: String): Result<String> =
        RemoteBuildServerClient.checkServerHealth(url, apiKey)

    suspend fun compileOnRemoteBuildServer(
        url: String,
        apiKey: String,
        config: AppBuildConfig,
        onStatus: (String) -> Unit
    ): Result<LocalApkBuildResult> =
        RemoteBuildServerClient.compileProjectOnRemoteServer(context, url, apiKey, config, onStatus)

    suspend fun captureRemoteWebApk(
        downloadUrl: String,
        cookieHeader: String?,
        userAgent: String?,
        suggestedFileName: String,
        config: AppBuildConfig
    ): Result<LocalApkBuildResult> =
        RemoteBuildServerClient.downloadRemoteWebApkWithCookies(
            context = context,
            downloadUrl = downloadUrl,
            cookieHeader = cookieHeader,
            userAgent = userAgent,
            suggestedFileName = suggestedFileName,
            config = config
        )

    suspend fun recordRemoteCloudApkSuccess(config: AppBuildConfig, result: LocalApkBuildResult): Long {
        val sourceLabel = when (config.sourceType) {
            SourceType.WEB_URL -> config.websiteUrl.ifBlank { "Web URL" }
            SourceType.HTML_CODE -> "HTML Bundle"
            SourceType.PROJECT_ZIP -> config.zipFileName.ifBlank { "Project ZIP" }
        }
        return buildRecordDao.insertBuild(
            BuildRecordEntity(
                projectId = config.id,
                appName = config.appName.ifBlank { "XD AI App" },
                packageName = result.packageName,
                versionName = config.versionName.ifBlank { "1.0.0" },
                versionCode = config.versionCode,
                sourceTypeName = config.sourceType.name,
                sourceLabel = sourceLabel,
                buildMode = "REMOTE_CLOUD",
                status = "SUCCESS",
                apkFileName = result.fileName,
                localApkPath = result.localApkPath,
                savedLocationLabel = result.savedLocationLabel,
                fileSizeBytes = result.fileSizeBytes,
                iconUriString = config.iconUriString,
                permissionsSummary = config.activePermissionLabels.joinToString(", "),
                configJson = SettingsDataStore.encodeConfigJson(config)
            )
        )
    }

    suspend fun recordRemoteCloudApkFailure(config: AppBuildConfig, errorMsg: String): Long {
        val sourceLabel = when (config.sourceType) {
            SourceType.WEB_URL -> config.websiteUrl.ifBlank { "Web URL" }
            SourceType.HTML_CODE -> "HTML Bundle"
            SourceType.PROJECT_ZIP -> config.zipFileName.ifBlank { "Project ZIP" }
        }
        return buildRecordDao.insertBuild(
            BuildRecordEntity(
                projectId = config.id,
                appName = config.appName.ifBlank { "XD AI App" },
                packageName = config.packageName,
                versionName = config.versionName,
                versionCode = config.versionCode,
                sourceTypeName = config.sourceType.name,
                sourceLabel = sourceLabel,
                buildMode = "REMOTE_CLOUD",
                status = "FAILED",
                iconUriString = config.iconUriString,
                permissionsSummary = config.activePermissionLabels.joinToString(", "),
                errorMessage = errorMsg,
                configJson = SettingsDataStore.encodeConfigJson(config)
            )
        )
    }

    suspend fun validateAndFetchUser(token: String): Result<GitHubUser> = withContext(Dispatchers.IO) {
        runCatching {
            val api = GitHubClientProvider.createService(token)
            api.getAuthenticatedUser()
        }
    }

    suspend fun fetchUserRepos(token: String): Result<List<GitHubRepo>> = withContext(Dispatchers.IO) {
        runCatching {
            val api = GitHubClientProvider.createService(token)
            api.getUserRepos()
        }
    }

    suspend fun createBuilderRepo(
        token: String,
        repoName: String,
        isPrivate: Boolean
    ): Result<GitHubRepo> = withContext(Dispatchers.IO) {
        runCatching {
            val api = GitHubClientProvider.createService(token)
            api.createRepo(
                CreateRepoRequest(
                    name = repoName.trim().replace(Regex("[^a-zA-Z0-9._-]"), "-"),
                    description = "Android APK built with XD AI Studio via GitHub Actions Releases",
                    private = isPrivate,
                    autoInit = true
                )
            )
        }
    }

    suspend fun fetchWorkflowRuns(
        token: String,
        repoFullName: String
    ): Result<List<WorkflowRun>> = withContext(Dispatchers.IO) {
        runCatching {
            val (owner, repo) = splitRepo(repoFullName)
            val api = GitHubClientProvider.createService(token.ifBlank { null })
            api.getWorkflowRuns(owner, repo).workflowRuns
        }
    }

    suspend fun fetchWorkflowJobs(
        token: String,
        repoFullName: String,
        runId: Long
    ): Result<List<WorkflowJob>> = withContext(Dispatchers.IO) {
        runCatching {
            val (owner, repo) = splitRepo(repoFullName)
            val api = GitHubClientProvider.createService(token.ifBlank { null })
            api.getWorkflowJobs(owner, repo, runId).jobs
        }
    }

    suspend fun rerunWorkflow(
        token: String,
        repoFullName: String,
        runId: Long
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val (owner, repo) = splitRepo(repoFullName)
            val api = GitHubClientProvider.createService(token)
            val response = api.rerunWorkflow(owner, repo, runId)
            if (!response.isSuccessful) {
                error("Re-run failed with HTTP ${response.code()}")
            }
        }
    }

    suspend fun cancelWorkflow(
        token: String,
        repoFullName: String,
        runId: Long
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val (owner, repo) = splitRepo(repoFullName)
            val api = GitHubClientProvider.createService(token)
            val response = api.cancelWorkflow(owner, repo, runId)
            if (!response.isSuccessful) {
                error("Cancel failed with HTTP ${response.code()}")
            }
        }
    }

    suspend fun fetchReleases(
        token: String?,
        repoFullName: String
    ): Result<List<GitHubRelease>> = withContext(Dispatchers.IO) {
        runCatching {
            val (owner, repo) = splitRepo(repoFullName)
            val api = GitHubClientProvider.createService(token?.ifBlank { null })
            api.getReleases(owner, repo)
        }
    }

    fun pushAndBuildOnGitHub(
        token: String,
        config: AppBuildConfig,
        selectedRepoFullName: String
    ): Flow<BuildPushProgress> = flow {
        val logs = mutableListOf<String>()
        emit(
            BuildPushProgress(
                isRunning = true,
                currentStep = 0,
                totalSteps = 1,
                statusMessage = "Connecting to GitHub...",
                logs = listOf("Authenticating with GitHub REST API...")
            )
        )

        try {
            val api = GitHubClientProvider.createService(token)
            val user = api.getAuthenticatedUser()
            logs += "Authenticated as @${user.login}"

            val targetRepo: GitHubRepo = if (selectedRepoFullName.contains("/")) {
                val (owner, repo) = splitRepo(selectedRepoFullName)
                logs += "Using repository $owner/$repo"
                api.getRepo(owner, repo)
            } else {
                val newRepoName = "xdai-${config.safeSlug}"
                logs += "Provisioning repository ${user.login}/$newRepoName..."
                runCatching {
                    api.getRepo(user.login, newRepoName)
                }.getOrElse {
                    val created = api.createRepo(
                        CreateRepoRequest(
                            name = newRepoName,
                            description = "Android APK (${config.appName}) generated by XD AI Studio",
                            private = true,
                            autoInit = true
                        )
                    )
                    delay(1500)
                    created
                }
            }

            settingsStore.saveActiveRepo(targetRepo.fullName)
            val (owner, repo) = splitRepo(targetRepo.fullName)
            val branch = targetRepo.defaultBranch

            var branchRefResp = api.getBranchRef(owner, repo, branch)
            if (!branchRefResp.isSuccessful) {
                logs += "Initializing branch '$branch'..."
                api.putFileContent(
                    owner = owner,
                    repo = repo,
                    path = "README.md",
                    request = PutFileRequest(
                        message = "Initialize repository",
                        content = Base64.encodeToString("# ${config.appName}\n".toByteArray(), Base64.NO_WRAP)
                    )
                )
                delay(1000)
                branchRefResp = api.getBranchRef(owner, repo, branch)
            }

            val headCommitSha = branchRefResp.body()?.refObject?.sha
                ?: error("Could not resolve branch '$branch' HEAD SHA")
            val headCommit = api.getGitCommit(owner, repo, headCommitSha)

            // Deduplicate by path (last generated file wins) so the tree never
            // contains two entries for the same path.
            val generatedFiles = AndroidProjectGenerator.generateProjectFiles(context, config)
                .associateBy { it.path }
                .values
                .toList()
            val total = generatedFiles.size
            logs += "Generated $total Android & GitHub Actions files."
            logs += "Creating Git blobs for single atomic commit..."

            val treeEntries = mutableListOf<GitTreeEntry>()
            generatedFiles.forEachIndexed { index, file ->
                emit(
                    BuildPushProgress(
                        isRunning = true,
                        currentStep = index + 1,
                        totalSteps = total,
                        currentFile = file.path,
                        statusMessage = "Staging ${file.path} (${index + 1}/$total)",
                        logs = logs.toList(),
                        repoHtmlUrl = targetRepo.htmlUrl
                    )
                )

                val blob = api.createBlob(
                    owner = owner,
                    repo = repo,
                    request = CreateBlobRequest(content = file.toBase64(), encoding = "base64")
                )
                treeEntries += GitTreeEntry(path = file.path, sha = blob.sha)
                logs += "✓ ${file.path}"
            }

            emit(
                BuildPushProgress(
                    isRunning = true,
                    currentStep = total,
                    totalSteps = total,
                    statusMessage = "Creating atomic commit & triggering GitHub Actions...",
                    logs = logs.toList(),
                    repoHtmlUrl = targetRepo.htmlUrl
                )
            )

            // Auto-provisioned builder repos (xdai-*) get a clean tree with no
            // base_tree, so files from previous builds that are no longer
            // generated are removed instead of lingering in the repo.
            val isAutoBuilderRepo = repo.startsWith("xdai-")
            if (!isAutoBuilderRepo) {
                logs += "Warning: pushing onto existing repository tree; stale files from previous builds may remain."
            }
            val tree = api.createTree(
                owner = owner,
                repo = repo,
                request = CreateTreeRequest(
                    baseTree = if (isAutoBuilderRepo) null else headCommit.tree.sha,
                    tree = treeEntries
                )
            )
            val commit = api.createCommit(
                owner = owner,
                repo = repo,
                request = CreateCommitRequest(
                    message = "XD AI Studio: build ${config.appName} (${config.releaseTag})",
                    tree = tree.sha,
                    parents = listOf(headCommitSha)
                )
            )
            api.updateBranchRef(
                owner = owner,
                repo = repo,
                branch = branch,
                request = UpdateRefRequest(sha = commit.sha, force = false)
            )

            recordGitHubBuildTriggered(config, targetRepo.fullName)

            logs += "Atomic commit ${commit.sha.take(7)} pushed to '$branch'!"
            logs += "1 GitHub Actions build triggered -> Release '${config.releaseTag}-b*'."

            emit(
                BuildPushProgress(
                    isRunning = false,
                    currentStep = total,
                    totalSteps = total,
                    statusMessage = "Build triggered on GitHub Actions!",
                    logs = logs.toList(),
                    isSuccess = true,
                    repoHtmlUrl = targetRepo.htmlUrl,
                    actionsUrl = "${targetRepo.htmlUrl}/actions",
                    releaseTag = config.releaseTag
                )
            )
        } catch (e: Exception) {
            val message = e.localizedMessage ?: "Failed to push project to GitHub"
            logs += "✗ Error: $message"
            emit(
                BuildPushProgress(
                    isRunning = false,
                    statusMessage = "Build push failed",
                    logs = logs.toList(),
                    isSuccess = false,
                    errorMessage = message
                )
            )
        }
    }.flowOn(Dispatchers.IO)

    suspend fun enqueueAssetDownload(asset: ReleaseAsset, token: String? = null): Result<Long> = runCatching {
        // Private-repo release assets need authentication; fall back to the
        // stored GitHub token when the caller did not pass one.
        val authToken = token?.trim()?.ifBlank { null }
            ?: settingsStore.githubToken.first().trim().ifBlank { null }
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val request = DownloadManager.Request(Uri.parse(asset.browserDownloadUrl)).apply {
            if (authToken != null) {
                addRequestHeader("Authorization", "Bearer $authToken")
            }
            setTitle(asset.name)
            setDescription("Downloading release asset from GitHub")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, asset.name)
            setAllowedOverMetered(true)
            setAllowedOverRoaming(true)
        }
        dm.enqueue(request)
    }

    private fun splitRepo(fullName: String): Pair<String, String> {
        val cleaned = fullName.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .trim('/')
        val parts = cleaned.split('/')
        require(parts.size >= 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            "Repository must be in 'owner/repo' format"
        }
        return parts[0] to parts[1]
    }
}
