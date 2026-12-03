package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.AppDatabase
import com.example.data.local.BuildRecordEntity
import com.example.data.local.AiProvider
import com.example.data.local.GeminiKeyStore
import com.example.data.local.SettingsDataStore
import com.example.data.model.AppBuildConfig
import com.example.data.model.WorkflowJob
import com.example.data.model.WorkflowRun
import com.example.data.remote.GeminiBuildDoctor
import com.example.data.remote.GitHubClientProvider
import com.example.data.repository.ApkForgeRepository
import com.example.ui.components.AppetizePreviewDialog
import com.example.ui.components.BuildStatusPill
import com.example.ui.components.ForgeSectionCard
import com.example.ui.components.formatFileSize
import com.example.ui.theme.ForgeAmber
import com.example.ui.theme.ForgeAmberContainer
import com.example.ui.theme.ForgeCoral
import com.example.ui.theme.ForgeCoralContainer
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.ForgeEmeraldContainer
import com.example.ui.theme.ForgeIndigo
import com.example.ui.theme.ForgeIndigoContainer
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.appStrings
import com.example.ui.viewmodel.ApkForgeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class BuildsSectionTab {
    BUILT_APPS,
    GITHUB_PIPELINE
}

private enum class BuildFilter(val label: String) {
    ALL("All"),
    RUNNING("Running"),
    SUCCESS("Success"),
    FAILED("Failed")
}

@Composable
fun BuildsScreen(
    buildRecords: List<BuildRecordEntity>,
    activeRepo: String,
    runs: List<WorkflowRun>,
    isLoading: Boolean,
    error: String?,
    autoPoll: Boolean,
    selectedRunJobs: List<WorkflowJob>,
    isLoadingJobs: Boolean,
    viewModel: ApkForgeViewModel,
    onNavigateToStudio: () -> Unit,
    onNavigateToReleases: () -> Unit,
    onNavigateToGitHub: () -> Unit,
    onSaveBuildApkAs: (BuildRecordEntity) -> Unit,
    onShareBuildApk: (BuildRecordEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = appStrings()
    val context = LocalContext.current
    var selectedTab by remember {
        mutableStateOf(
            if (buildRecords.isNotEmpty() || activeRepo.isBlank()) {
                BuildsSectionTab.BUILT_APPS
            } else {
                BuildsSectionTab.GITHUB_PIPELINE
            }
        )
    }
    var filter by remember { mutableStateOf(BuildFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var sortNewestFirst by remember { mutableStateOf(true) }
    var inspectedRun by remember { mutableStateOf<WorkflowRun?>(null) }
    var aiFixRun by remember { mutableStateOf<WorkflowRun?>(null) }
    var showApkTools by remember { mutableStateOf(false) }
    var showZipCreator by remember { mutableStateOf(false) }
    var showPlayListing by remember { mutableStateOf(false) }
    // AI source-patch attempts per failed run, capped in the dialog.
    val aiPatchAttempts = remember { mutableStateMapOf<Long, Int>() }
    // Per-run AI attempt history + last diagnosis, kept while the screen lives
    // so reopening the dialog does not lose them.
    val aiAttemptHistory = remember { mutableStateMapOf<Long, List<String>>() }
    val aiDiagnoses = remember { mutableStateMapOf<Long, String>() }
    val githubToken by viewModel.githubToken.collectAsState()
    val currentConfig by viewModel.config.collectAsState()

    val filteredRuns = remember(runs, filter, searchQuery, sortNewestFirst) {
        val byStatus = when (filter) {
            BuildFilter.ALL -> runs
            BuildFilter.RUNNING -> runs.filter { it.status == "in_progress" || it.status == "queued" || it.status == "waiting" }
            BuildFilter.SUCCESS -> runs.filter { it.conclusion == "success" }
            BuildFilter.FAILED -> runs.filter { it.conclusion == "failure" || it.conclusion == "timed_out" }
        }
        val query = searchQuery.trim().lowercase()
        val bySearch = if (query.isBlank()) byStatus else byStatus.filter { run ->
            listOf(run.displayTitle, run.name, run.headBranch, run.event)
                .any { it?.lowercase()?.contains(query) == true } ||
                run.runNumber.toString().contains(query)
        }
        // GitHub returns newest first.
        if (sortNewestFirst) bySearch else bySearch.reversed()
    }

    val filteredRecords = remember(buildRecords, filter, searchQuery, sortNewestFirst) {
        val byStatus = when (filter) {
            BuildFilter.ALL -> buildRecords
            BuildFilter.RUNNING -> buildRecords.filter { it.status == "TRIGGERED" }
            BuildFilter.SUCCESS -> buildRecords.filter { it.status == "SUCCESS" }
            BuildFilter.FAILED -> buildRecords.filter { it.status == "FAILED" }
        }
        val query = searchQuery.trim().lowercase()
        val bySearch = if (query.isBlank()) byStatus else byStatus.filter { record ->
            record.appName.lowercase().contains(query) ||
                record.packageName.lowercase().contains(query) ||
                record.sourceLabel.lowercase().contains(query) ||
                record.versionName.lowercase().contains(query)
        }
        if (sortNewestFirst) {
            bySearch.sortedByDescending { it.createdAt }
        } else {
            bySearch.sortedBy { it.createdAt }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Section Mode Switcher: Built Apps vs GitHub Pipeline
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { selectedTab = BuildsSectionTab.BUILT_APPS }
                        .testTag("tab_built_apps"),
                    shape = RoundedCornerShape(14.dp),
                    color = if (selectedTab == BuildsSectionTab.BUILT_APPS) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (selectedTab == BuildsSectionTab.BUILT_APPS) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Rounded.Android,
                            contentDescription = null,
                            tint = if (selectedTab == BuildsSectionTab.BUILT_APPS) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${s.builtApps} (${buildRecords.size})",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { selectedTab = BuildsSectionTab.GITHUB_PIPELINE }
                        .testTag("tab_github_pipeline"),
                    shape = RoundedCornerShape(14.dp),
                    color = if (selectedTab == BuildsSectionTab.GITHUB_PIPELINE) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (selectedTab == BuildsSectionTab.GITHUB_PIPELINE) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Rounded.CloudQueue,
                            contentDescription = null,
                            tint = if (selectedTab == BuildsSectionTab.GITHUB_PIPELINE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "GitHub (${runs.size})",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

                        item {
            Column {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text(s.searchBuilds) },
                    placeholder = { Text("App name, package, branch, run #…") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("builds_search_field")
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BuildFilter.entries.forEach { item ->
                        FilterChip(
                            selected = filter == item,
                            onClick = { filter = item },
                            label = { Text(item.label) },
                            modifier = Modifier.testTag("builds_status_filter_${item.name.lowercase()}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (selectedTab == BuildsSectionTab.BUILT_APPS) {
                            "${filteredRecords.size} of ${buildRecords.size} builds"
                        } else {
                            "${filteredRuns.size} of ${runs.size} runs"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { sortNewestFirst = !sortNewestFirst },
                        modifier = Modifier.testTag("builds_sort_toggle")
                    ) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (sortNewestFirst) "Newest first" else "Oldest first")
                    }
                }
            }
        }

        // APK / AAB inspector (read-only tools)
        item {
            OutlinedButton(
                onClick = { showApkTools = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("apk_tools_button")
            ) {
                Icon(Icons.Rounded.Android, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(s.apkInspector)
            }
        }

        // Creator / store tools: package a project ZIP, draft a Play listing
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showZipCreator = true },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("zip_creator_button")
                ) {
                    Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(s.zipCreator, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { showPlayListing = true },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("play_listing_button")
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(s.playListing, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (selectedTab == BuildsSectionTab.BUILT_APPS) {
            if (buildRecords.isEmpty()) {
                item {
                    EmptyBuildsCard(
                        title = s.noBuiltAppsYet,
                        message = "Generate an Instant APK or push a GitHub Release build from Studio. All your built APKs stay saved right here on your device.",
                        actionLabel = "Go to Studio",
                        onAction = onNavigateToStudio
                    )
                }
            } else if (filteredRecords.isEmpty()) {
                item {
                    EmptyBuildsCard(
                        title = s.noBuildsMatch,
                        message = "No built app matches the current search and status filter.",
                        actionLabel = "Clear Search",
                        onAction = {
                            searchQuery = ""
                            filter = BuildFilter.ALL
                        }
                    )
                }
            } else {
                items(filteredRecords, key = { it.id }) { record ->
                    BuildRecordCard(
                        record = record,
                        onShareApk = { onShareBuildApk(record) },
                        onSaveApkAs = { onSaveBuildApkAs(record) },
                        onLoadInStudio = {
                            if (viewModel.loadBuildRecordIntoStudio(record)) {
                                onNavigateToStudio()
                            }
                        },
                        onViewReleases = onNavigateToReleases,
                        onDelete = { viewModel.deleteBuildRecord(record) }
                    )
                }
            }
        } else {
            item {
                ForgeSectionCard(
                    title = s.githubActionsPipeline,
                    subtitle = if (activeRepo.isNotBlank()) activeRepo else "No repository selected",
                    trailing = {
                        IconButton(
                            onClick = { viewModel.refreshWorkflowRuns() },
                            modifier = Modifier.testTag("refresh_builds_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh workflow runs")
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Live Auto-Refresh (10s)",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Switch(
                            checked = autoPoll,
                            onCheckedChange = { viewModel.toggleAutoPollBuilds(it) },
                            modifier = Modifier.testTag("auto_poll_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BuildFilter.entries.forEach { item ->
                            FilterChip(
                                selected = filter == item,
                                onClick = { filter = item },
                                label = { Text(item.label) },
                                modifier = Modifier.testTag("build_filter_${item.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            if (isLoading) {
                item {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(50))
                    )
                }
            }

            if (!error.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            if (activeRepo.isBlank()) {
                item {
                    EmptyBuildsCard(
                        title = "No GitHub Repository Selected",
                        message = "Connect your GitHub account or select a repository to watch cloud APK compilation runs.",
                        actionLabel = "Configure Account",
                        onAction = onNavigateToGitHub
                    )
                }
            } else if (filteredRuns.isEmpty() && !isLoading) {
                item {
                    EmptyBuildsCard(
                        title = "No Workflow Runs Found",
                        message = "Push a build from Studio to trigger GitHub Actions and generate a Release APK.",
                        actionLabel = "Check Releases",
                        onAction = onNavigateToReleases
                    )
                }
            } else {
                items(filteredRuns, key = { it.id }) { run ->
                    WorkflowRunCard(
                        run = run,
                        onInspect = {
                            inspectedRun = run
                            viewModel.loadJobsForRun(run.id)
                        },
                        onRerun = { viewModel.rerunWorkflow(run.id) },
                        onAiFix = { aiFixRun = run },
                        onCancel = { viewModel.cancelWorkflow(run.id) },
                        onOpenBrowser = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(run.htmlUrl)))
                            }
                        },
                        onOpenReleases = onNavigateToReleases
                    )
                }
            }
        }
    }

    inspectedRun?.let { run ->
        RunJobsDialog(
            run = run,
            jobs = selectedRunJobs,
            isLoading = isLoadingJobs,
            onDismiss = { inspectedRun = null }
        )
    }

    aiFixRun?.let { run ->
        AiFixDialog(
            run = run,
            activeRepo = activeRepo,
            githubToken = githubToken,
            config = currentConfig,
            onRerun = { viewModel.rerunWorkflow(run.id) },
            onApplyAutoFix = { action ->
                viewModel.updateConfig(action.transform)
                viewModel.startGitHubApkBuild()
                Toast.makeText(
                    context,
                    "Fix applied: ${action.title}. Rebuilding on GitHub…",
                    Toast.LENGTH_LONG
                ).show()
                aiFixRun = null
            },
            patchAttempts = aiPatchAttempts[run.id] ?: 0,
            onPatchAttempt = {
                aiPatchAttempts[run.id] = (aiPatchAttempts[run.id] ?: 0) + 1
            },
            attemptHistory = aiAttemptHistory[run.id].orEmpty(),
            onAttemptEvent = { event ->
                aiAttemptHistory[run.id] =
                    (aiAttemptHistory[run.id].orEmpty() + event).takeLast(12)
            },
            rememberedDiagnosis = aiDiagnoses[run.id],
            onDiagnosis = { text -> aiDiagnoses[run.id] = text },
            onDismiss = { aiFixRun = null }
        )
    }

    if (showApkTools) {
        ApkToolsDialog(onDismiss = { showApkTools = false })
    }

    if (showZipCreator) {
        ZipCreatorDialog(onDismiss = { showZipCreator = false })
    }

    if (showPlayListing) {
        PlayListingDialog(onDismiss = { showPlayListing = false })
    }
}

private fun relativeTimeText(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    val diffMs = System.currentTimeMillis() - epochMs
    val minutes = diffMs / 60_000L
    return when {
        diffMs < 60_000L -> "just now"
        minutes < 60L -> "${minutes}m ago"
        minutes < 24L * 60L -> "${minutes / 60L}h ago"
        minutes < 7L * 24L * 60L -> "${minutes / (24L * 60L)}d ago"
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(epochMs))
    }
}

private fun parseIsoEpochMs(value: String?): Long? {
    if (value.isNullOrBlank()) return null
    val patterns = listOf("yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
    for (pattern in patterns) {
        val parsed = runCatching {
            val format = SimpleDateFormat(pattern, Locale.US)
            format.timeZone = java.util.TimeZone.getTimeZone("UTC")
            format.parse(value)?.time
        }.getOrNull()
        if (parsed != null) return parsed
    }
    return null
}

private fun durationText(startMs: Long?, endMs: Long?): String? {
    if (startMs == null || endMs == null || endMs < startMs) return null
    val totalSeconds = (endMs - startMs) / 1000L
    return when {
        totalSeconds < 60L -> "${totalSeconds}s"
        totalSeconds < 3600L -> "${totalSeconds / 60L}m ${totalSeconds % 60L}s"
        else -> "${totalSeconds / 3600L}h ${(totalSeconds % 3600L) / 60L}m"
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
}

private fun sharePlainText(context: Context, subject: String, text: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, subject))
    }
}

@Composable
private fun BuildRecordCard(
    record: BuildRecordEntity,
    onShareApk: () -> Unit,
    onSaveApkAs: () -> Unit,
    onLoadInStudio: () -> Unit,
    onViewReleases: () -> Unit,
    onDelete: () -> Unit
) {
    val s = appStrings()
    val hasLocalApkFile = remember(record.localApkPath) {
        record.localApkPath.isNotBlank() && File(record.localApkPath).exists()
    }
    var showLivePreview by remember(record.id) { mutableStateOf(false) }
    val dateText = remember(record.createdAt) {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(record.createdAt))
    }

    val (statusLabel, statusBg, statusFg) = when (record.status) {
        "SUCCESS" -> Triple("Built", ForgeEmeraldContainer, ForgeEmerald)
        "TRIGGERED" -> Triple("Cloud Triggered", ForgeIndigoContainer, ForgeIndigo)
        else -> Triple("Failed", ForgeCoralContainer, ForgeCoral)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("build_record_card_${record.id}"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (record.iconUriString.isNotBlank()) {
                        val uri = Uri.parse(record.iconUriString)
                        val model: Any = if (uri.scheme == "file" && uri.path != null) File(uri.path!!) else uri
                        AsyncImage(
                            model = model,
                            contentDescription = "${record.appName} icon",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            Icons.Rounded.Android,
                            contentDescription = null,
                            tint = ForgeEmerald,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.appName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = record.packageName,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "v${record.versionName} (${record.versionCode}) • $dateText" +
                            " • ${relativeTimeText(record.createdAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_build_${record.id}")
                ) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = "Delete build record",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = statusBg,
                    border = BorderStroke(1.dp, statusFg.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusFg,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = when (record.buildMode) {
                            "INSTANT_LOCAL" -> "Instant APK"
                            "REMOTE_CLOUD" -> "Cloud Server"
                            else -> "GitHub Cloud"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                if (record.fileSizeBytes > 0L) {
                    Text(
                        text = formatFileSize(record.fileSizeBytes),
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = ForgeEmerald
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Source: ${record.sourceLabel} • Perms: ${record.permissionsSummary}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (record.savedLocationLabel.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "File: ${record.savedLocationLabel}",
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!record.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ForgeAmberContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = record.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = ForgeAmber,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val cardContext = LocalContext.current
                if (!record.errorMessage.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = {
                            copyToClipboard(
                                cardContext,
                                "${record.appName} build error",
                                record.errorMessage
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("copy_error_${record.id}")
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(s.copyError)
                    }
                }
                OutlinedButton(
                    onClick = {
                        sharePlainText(
                            cardContext,
                            "${record.appName} build summary",
                            buildString {
                                appendLine("${record.appName} v${record.versionName} (${record.versionCode})")
                                appendLine("Package: ${record.packageName}")
                                appendLine("Status: $statusLabel")
                                appendLine("Mode: ${record.buildMode}")
                                appendLine("Source: ${record.sourceLabel}")
                                if (record.fileSizeBytes > 0L) {
                                    appendLine("Size: ${formatFileSize(record.fileSizeBytes)}")
                                }
                                appendLine("Built: $dateText (${relativeTimeText(record.createdAt)})")
                                if (!record.errorMessage.isNullOrBlank()) {
                                    appendLine("Error: ${record.errorMessage}")
                                }
                            }.trim()
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("share_summary_${record.id}")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(s.shareSummary)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hasLocalApkFile) {
                    Button(
                        onClick = onShareApk,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("share_build_${record.id}")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(s.shareApk)
                    }
                    OutlinedButton(
                        onClick = onSaveApkAs,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_build_${record.id}")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(s.saveAs)
                    }
                } else if (record.buildMode == "GITHUB_CLOUD") {
                    Button(
                        onClick = onViewReleases,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Releases")
                    }
                }

                if (record.configJson.isNotBlank()) {
                    OutlinedButton(
                        onClick = onLoadInStudio,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("edit_build_${record.id}")
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Studio")
                    }
                }
            }

            if (hasLocalApkFile) {
                val installContext = LocalContext.current
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            runCatching {
                                val apkFile = File(record.localApkPath)
                                val apkUri = FileProvider.getUriForFile(
                                    installContext,
                                    "${installContext.packageName}.fileprovider",
                                    apkFile
                                )
                                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(
                                        apkUri,
                                        "application/vnd.android.package-archive"
                                    )
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                installContext.startActivity(installIntent)
                            }.onFailure { error ->
                                Toast.makeText(
                                    installContext,
                                    "Could not open installer: " +
                                        (error.localizedMessage ?: "unknown error"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("install_build_${record.id}")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(s.install)
                    }
                    OutlinedButton(
                        onClick = { showLivePreview = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("live_preview_build_${record.id}")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(s.livePreview)
                    }
                }
            }
        }
    }

    if (showLivePreview && hasLocalApkFile) {
        AppetizePreviewDialog(
            apkFile = File(record.localApkPath),
            appName = record.appName,
            onDismiss = { showLivePreview = false }
        )
    }
}

@Composable
private fun WorkflowRunCard(
    run: WorkflowRun,
    onInspect: () -> Unit,
    onRerun: () -> Unit,
    onAiFix: () -> Unit,
    onCancel: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenReleases: () -> Unit
) {
    val s = appStrings()
    val isActive = run.status == "in_progress" || run.status == "queued" || run.status == "waiting"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onInspect() }
            .testTag("workflow_run_${run.id}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = run.displayTitle ?: run.name ?: "Build #${run.runNumber}",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "#${run.runNumber} • ${run.headBranch ?: "main"} • ${run.event ?: "push"}",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val runStartMs = parseIsoEpochMs(run.createdAt)
                    val runEndMs = parseIsoEpochMs(run.updatedAt)
                    val runDuration = durationText(runStartMs, runEndMs)
                    val runRelative = runStartMs?.let { relativeTimeText(it) }.orEmpty()
                    if (runRelative.isNotBlank() || runDuration != null) {
                        Text(
                            text = listOfNotNull(
                                runRelative.ifBlank { null },
                                runDuration?.let { "took $it" }
                            ).joinToString(" • "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                BuildStatusPill(status = run.status, conclusion = run.conclusion)
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onInspect,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Job Steps")
                }

                if (isActive) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(s.cancel)
                    }
                } else if (run.conclusion == "success") {
                    Button(
                        onClick = onOpenReleases,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(s.getApk)
                    }
                } else {
                    OutlinedButton(
                        onClick = onRerun,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(s.rerun)
                    }
                }

                IconButton(onClick = onOpenBrowser) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open run on GitHub")
                }
            }

            if (run.conclusion == "failure" || run.conclusion == "timed_out") {
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onAiFix,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_fix_${run.id}")
                ) {
                    Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(s.aiFixDiagnose)
                }
            }
        }
    }
}

@Composable
private fun RunJobsDialog(
    run: WorkflowRun,
    jobs: List<WorkflowJob>,
    isLoading: Boolean,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Build #${run.runNumber} Steps",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = run.name ?: "GitHub Actions",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close steps")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (jobs.isEmpty()) {
                    Text(
                        text = "No job details available yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        jobs.forEach { job ->
                            item {
                                Text(
                                    text = job.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            items(job.steps) { step ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.background)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val (icon, tint) = when {
                                        step.status == "in_progress" -> Icons.Rounded.Sync to ForgeIndigo
                                        step.conclusion == "success" -> Icons.Rounded.CheckCircle to ForgeEmerald
                                        step.conclusion == "failure" -> Icons.Rounded.Error to ForgeCoral
                                        else -> Icons.Rounded.Schedule to ForgeAmber
                                    }
                                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "${step.number}. ${step.name}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * AI Build Doctor dialog for a failed workflow run.
 *
 * Fetches the failed job logs through the GitHub API (using the token the
 * ViewModel already holds), shows instant offline fix hints, and can ask
 * Gemini — with the user's own free API key — for the root cause and exact
 * fix steps.
 */
@Composable
private fun AiFixDialog(
    run: WorkflowRun,
    activeRepo: String,
    githubToken: String,
    config: AppBuildConfig,
    onRerun: () -> Unit,
    onApplyAutoFix: (GeminiBuildDoctor.AutoFixAction) -> Unit,
    patchAttempts: Int,
    onPatchAttempt: () -> Unit,
    attemptHistory: List<String> = emptyList(),
    onAttemptEvent: (String) -> Unit = {},
    rememberedDiagnosis: String? = null,
    onDiagnosis: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val s = appStrings()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyStore = remember { GeminiKeyStore(context) }
    val repository = remember {
        val db = AppDatabase.getInstance(context)
        ApkForgeRepository(
            context = context.applicationContext,
            projectDao = db.projectDao(),
            buildRecordDao = db.buildRecordDao(),
            settingsStore = SettingsDataStore(context.applicationContext)
        )
    }

    val aiProvider = remember { keyStore.getProvider() }
    var geminiKey by remember { mutableStateOf(keyStore.getApiKey(aiProvider)) }
    var buildLog by remember { mutableStateOf("") }
    var hints by remember { mutableStateOf<List<String>>(emptyList()) }
    var autoFixes by remember { mutableStateOf<List<GeminiBuildDoctor.AutoFixAction>>(emptyList()) }
    var diagnosis by remember(run.id) { mutableStateOf(rememberedDiagnosis) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isLoadingLog by remember { mutableStateOf(true) }
    var isAskingGemini by remember { mutableStateOf(false) }
    var isPatching by remember { mutableStateOf(false) }
    var pendingPatches by remember {
        mutableStateOf<List<GeminiBuildDoctor.SourcePatch>>(emptyList())
    }
    var pendingPatchOriginals by remember {
        mutableStateOf<Map<String, String>>(emptyMap())
    }
    var patchStatus by remember { mutableStateOf<String?>(null) }
    // Full-auto AI fix: when ON (default), Gemini's proposed patches are
    // pushed and the rebuild triggered immediately, no confirm tap needed.
    val autoFixPrefs = remember {
        context.getSharedPreferences("gemini_build_doctor", Context.MODE_PRIVATE)
    }
    var autoFixEnabled by remember {
        mutableStateOf(autoFixPrefs.getBoolean("ai_auto_fix_enabled", true))
    }
    var isPushingFix by remember { mutableStateOf(false) }

    suspend fun pushPatches(patches: List<GeminiBuildDoctor.SourcePatch>) {
        if (patches.isEmpty() || isPushingFix) return
        isPushingFix = true
        isPatching = true
        repository.applySourcePatchesAndRetrigger(
            token = githubToken,
            repoFullName = activeRepo,
            patches = patches
        ).onSuccess { sha ->
            onAttemptEvent("Fix pushed (${sha.take(7)}), rebuild triggered")
            pendingPatches = emptyList()
            pendingPatchOriginals = emptyMap()
            patchStatus = "Fix pushed " +
                "(${sha.take(7)}). A new build was " +
                "triggered on GitHub Actions."
            Toast.makeText(
                context,
                "AI fix pushed — rebuilding on GitHub…",
                Toast.LENGTH_LONG
            ).show()
        }.onFailure { error ->
            patchStatus = "Push failed: " +
                (error.localizedMessage
                    ?: "unknown error")
        }
        isPushingFix = false
        isPatching = false
    }

    LaunchedEffect(run.id) {
        isLoadingLog = true
        statusMessage = null
        val parts = activeRepo.split("/", limit = 2)
        if (parts.size != 2 || parts.any { it.isBlank() }) {
            statusMessage = "No GitHub repository selected, so the build log cannot be fetched."
            isLoadingLog = false
            return@LaunchedEffect
        }
        val (owner, repo) = parts
        val fetchedLog = withContext(Dispatchers.IO) {
            runCatching {
                val service = GitHubClientProvider.createService(githubToken)
                val jobs = service.getWorkflowJobs(owner, repo, run.id).jobs
                val failedJobs = jobs.filter {
                    it.conclusion == "failure" || it.conclusion == "timed_out"
                }.ifEmpty { jobs }
                buildString {
                    failedJobs.forEach { job ->
                        val response = service.getWorkflowJobLogs(owner, repo, job.id)
                        val logText = response.body()?.use { it.string() }.orEmpty()
                        if (logText.isNotBlank()) {
                            appendLine("===== Job: ${job.name} =====")
                            appendLine(logText)
                        } else if (!response.isSuccessful) {
                            appendLine("===== Job: ${job.name} (log unavailable, HTTP ${response.code()}) =====")
                        }
                    }
                }
            }
        }
        fetchedLog
            .onSuccess { log ->
                buildLog = log
                hints = GeminiBuildDoctor.deterministicHints(log)
                autoFixes = GeminiBuildDoctor.detectAutoFixes(log, config)
                if (log.isBlank()) {
                    statusMessage = "GitHub returned an empty log for this run."
                }
            }
            .onFailure { error ->
                statusMessage = "Could not fetch the build log: " +
                    (error.localizedMessage ?: error.javaClass.simpleName)
            }
        isLoadingLog = false
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "AI Build Doctor",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Build #${run.runNumber} • ${run.name ?: "GitHub Actions"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close AI Fix")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                LazyColumn(
                    modifier = Modifier.heightIn(max = 430.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                      Column {
                        OutlinedTextField(
                            value = geminiKey,
                            onValueChange = { geminiKey = it },
                            label = { Text("${aiProvider.displayName} API key (free)") },
                            placeholder = { Text("Paste key from ${aiProvider.keyUrl}") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("gemini_key_field")
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Saved only on this device. Instant hints below work without a key.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                      }
                    }

                    if (isLoadingLog) {
                        item {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp))
                                Text(
                                    text = "Fetching failed job log…",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }

                    statusMessage?.let { message ->
                        item {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ForgeAmberContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ForgeAmber,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }

                    if (!isLoadingLog && buildLog.isNotBlank()) {
                        item {
                            Column {
                                Text(
                                    text = "Diagnosis confidence: " +
                                        GeminiBuildDoctor.diagnosisConfidence(
                                            buildLog, hints, autoFixes
                                        ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = {
                                        copyToClipboard(
                                            context,
                                            "Build #${run.runNumber} error log",
                                            GeminiBuildDoctor.extractErrorLines(buildLog)
                                                .joinToString("\n")
                                                .ifBlank { buildLog.takeLast(8000) }
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("ai_fix_copy_log_button")
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Copy Error Log")
                                }
                            }
                        }
                    }

                    if (attemptHistory.isNotEmpty()) {
                        item {
                            Column {
                                Text(
                                    text = "Attempt history",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = ForgeIndigo,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                attemptHistory.forEach { event ->
                                    Text(
                                        text = "• $event",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (hints.isNotEmpty()) {
                        item {
                            Text(
                                text = "Instant fix hints",
                                style = MaterialTheme.typography.titleSmall,
                                color = ForgeEmerald,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        hints.forEach { hint ->
                            item {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = ForgeEmeraldContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = hint,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }
                    } else if (!isLoadingLog && buildLog.isNotBlank()) {
                        item {
                            Text(
                                text = "No known error pattern matched. Ask ${aiProvider.displayName} for a diagnosis.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (autoFixes.isNotEmpty()) {
                        item {
                            Text(
                                text = "One-tap auto-fixes",
                                style = MaterialTheme.typography.titleSmall,
                                color = ForgeEmerald,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        autoFixes.forEach { action ->
                            item {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = ForgeEmeraldContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = action.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = action.description,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Button(
                                            onClick = { onApplyAutoFix(action) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("auto_fix_apply_${action.id}")
                                        ) {
                                            Icon(
                                                Icons.Rounded.Build,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Apply Fix & Rebuild")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    diagnosis?.let { text ->
                        item {
                          Column {
                            Text(
                                text = "${aiProvider.displayName} diagnosis",
                                style = MaterialTheme.typography.titleSmall,
                                color = ForgeIndigo,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ForgeIndigoContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = text,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                          }
                        }
                    }

                    item {
                      Column {
                        Text(
                            text = "AI source auto-fix",
                            style = MaterialTheme.typography.titleSmall,
                            color = ForgeIndigo,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${aiProvider.displayName} reads the error and the implicated files, " +
                                "proposes corrected files, and " +
                                (if (autoFixEnabled) {
                                    "pushes them automatically (auto fix is on) "
                                } else {
                                    "— only after you confirm — pushes them "
                                }) +
                                "to $activeRepo, which triggers a new build. " +
                                "Attempt ${patchAttempts.coerceAtMost(GeminiBuildDoctor.MAX_PATCH_ATTEMPTS)}" +
                                "/${GeminiBuildDoctor.MAX_PATCH_ATTEMPTS} for this run.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto fix",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (autoFixEnabled) {
                                        "Fix is pushed and rebuilt automatically — no confirmation needed."
                                    } else {
                                        "You review and confirm each fix before it is pushed."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = autoFixEnabled,
                                onCheckedChange = { enabled ->
                                    autoFixEnabled = enabled
                                    autoFixPrefs.edit()
                                        .putBoolean("ai_auto_fix_enabled", enabled)
                                        .apply()
                                },
                                modifier = Modifier.testTag("ai_auto_fix_toggle")
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                keyStore.saveApiKey(aiProvider, geminiKey)
                                isPatching = true
                                patchStatus = null
                                pendingPatches = emptyList()
                                scope.launch {
                                    val paths = GeminiBuildDoctor
                                        .extractImplicatedPaths(buildLog)
                                    if (paths.isEmpty()) {
                                        patchStatus = "No source file could be identified " +
                                            "from this log, so there is nothing safe to patch. " +
                                            "Use Ask ${aiProvider.displayName} for a diagnosis instead."
                                        isPatching = false
                                        return@launch
                                    }
                                    val files = linkedMapOf<String, String>()
                                    for (path in paths) {
                                        if (files.size >= GeminiBuildDoctor.MAX_PATCH_FILES) break
                                        repository.fetchRepoTextFile(
                                            githubToken, activeRepo, path
                                        ).onSuccess { content -> files[path] = content }
                                    }
                                    if (files.isEmpty()) {
                                        patchStatus = "The implicated files could not be " +
                                            "fetched from $activeRepo (missing or too large), " +
                                            "so no patch was requested."
                                        isPatching = false
                                        return@launch
                                    }
                                    onPatchAttempt()
                                    onAttemptEvent(
                                        "Attempt ${patchAttempts + 1}: asked ${aiProvider.displayName} to patch " +
                                            files.keys.joinToString(", ")
                                    )
                                    val patchResult = GeminiBuildDoctor.requestSourcePatches(
                                        apiKey = geminiKey,
                                        log = buildLog,
                                        files = files,
                                        context = "Repository $activeRepo, workflow " +
                                            "${run.name ?: "GitHub Actions"}, run " +
                                            "#${run.runNumber}, branch " +
                                            "${run.headBranch ?: "main"}.",
                                        provider = aiProvider
                                    )
                                    val patches = patchResult.getOrNull()
                                    if (patches == null) {
                                        val error = patchResult.exceptionOrNull()
                                        onAttemptEvent(
                                            "Attempt ${patchAttempts + 1} failed: " +
                                                (error?.localizedMessage ?: "unknown error")
                                        )
                                        patchStatus = error?.localizedMessage
                                            ?: "AI auto-fix failed."
                                    } else if (patches.isEmpty()) {
                                        onAttemptEvent("Attempt ${patchAttempts + 1}: no valid patch returned")
                                        patchStatus = "${aiProvider.displayName} returned no valid patch " +
                                            "for this failure. Nothing was changed. " +
                                            "Try Ask ${aiProvider.displayName}, or fix the files manually."
                                    } else {
                                        pendingPatches = patches
                                        pendingPatchOriginals = files
                                        onAttemptEvent(
                                            "Attempt ${patchAttempts + 1}: patch proposed for " +
                                                patches.joinToString(", ") { it.path }
                                        )
                                        if (autoFixEnabled) {
                                            onAttemptEvent(
                                                "Auto fix on: pushing fix without confirmation"
                                            )
                                            patchStatus = "Auto fix is on — pushing " +
                                                "${aiProvider.displayName}'s fix for ${patches.size} file(s) " +
                                                "and rebuilding…"
                                            pushPatches(patches)
                                        } else {
                                            patchStatus = "${aiProvider.displayName} proposes changing " +
                                                "${patches.size} file(s). Review below, " +
                                                "then confirm to push and rebuild."
                                        }
                                    }
                                    isPatching = false
                                }
                            },
                            enabled = !isLoadingLog && !isPatching && !isAskingGemini &&
                                geminiKey.isNotBlank() && buildLog.isNotBlank() &&
                                githubToken.isNotBlank() &&
                                patchAttempts < GeminiBuildDoctor.MAX_PATCH_ATTEMPTS,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_auto_fix_retry_button")
                        ) {
                            if (isPatching) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Analyzing & patching…")
                            } else {
                                Icon(
                                    Icons.Rounded.Build,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("AI Auto-Fix & Retry")
                            }
                        }
                        if (patchAttempts >= GeminiBuildDoctor.MAX_PATCH_ATTEMPTS) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Auto-fix attempt limit reached for this run. " +
                                    "Fix the remaining error manually or start a new build.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ForgeAmber
                            )
                        }
                      }
                    }

                    patchStatus?.let { message ->
                        item {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ForgeIndigoContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = message,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }

                    if (pendingPatches.isNotEmpty()) {
                        item {
                          Column {
                            Text(
                                text = "Files that will change",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            pendingPatches.forEach { patch ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 6.dp)
                                ) {
                                    val diff = GeminiBuildDoctor.patchDiffSummary(
                                        pendingPatchOriginals[patch.path].orEmpty(),
                                        patch.newContent
                                    )
                                    Text(
                                        text = "${patch.path}\n" +
                                            "+${diff.linesAdded} / -${diff.linesRemoved} lines • " +
                                            "${patch.newContent.length} chars",
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        if (!isPatching) {
                                            isPatching = true
                                            scope.launch { pushPatches(pendingPatches) }
                                        }
                                    },
                                    enabled = !isPatching,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("ai_patch_confirm_button")
                                ) {
                                    Text("Push Fix & Rebuild")
                                }
                                OutlinedButton(
                                    onClick = {
                                        onAttemptEvent("Proposed patch discarded by user")
                                        pendingPatches = emptyList()
                                        pendingPatchOriginals = emptyMap()
                                        patchStatus = "Patch discarded. Nothing was changed."
                                    },
                                    enabled = !isPatching,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Discard")
                                }
                            }
                          }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            keyStore.saveApiKey(aiProvider, geminiKey)
                            isAskingGemini = true
                            diagnosis = null
                            scope.launch {
                                GeminiBuildDoctor.diagnoseWithGemini(
                                    apiKey = geminiKey,
                                    buildLog = buildLog,
                                    context = "Repository $activeRepo, workflow " +
                                        "${run.name ?: "GitHub Actions"}, run #${run.runNumber}, " +
                                        "branch ${run.headBranch ?: "main"}. The app converts " +
                                        "AI Studio ZIP / HTML / URL projects into signed APK/AAB.",
                                    provider = aiProvider
                                )
                                    .onSuccess {
                                        diagnosis = it
                                        onDiagnosis(it)
                                        onAttemptEvent("${aiProvider.displayName} diagnosis received")
                                    }
                                    .onFailure { error ->
                                        statusMessage = error.localizedMessage
                                            ?: "${aiProvider.displayName} diagnosis failed."
                                    }
                                isAskingGemini = false
                            }
                        },
                        enabled = !isLoadingLog && !isAskingGemini &&
                            geminiKey.isNotBlank() && buildLog.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ask_gemini_button")
                    ) {
                        if (isAskingGemini) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Asking…")
                        } else {
                            Text("Ask ${aiProvider.displayName}")
                        }
                    }

                    OutlinedButton(
                        onClick = onRerun,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ai_fix_rerun_button")
                    ) {
                        Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(s.rerun)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyBuildsCard(
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    ForgeSectionCard {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_empty_releases),
                contentDescription = "No builds yet",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(14.dp))
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(14.dp))
            Button(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
