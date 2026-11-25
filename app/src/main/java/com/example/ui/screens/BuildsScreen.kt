package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Schedule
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.model.WorkflowJob
import com.example.data.model.WorkflowRun
import com.example.ui.components.BuildStatusPill
import com.example.ui.components.ForgeSectionCard
import com.example.ui.theme.ForgeAmber
import com.example.ui.theme.ForgeCoral
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.ForgeIndigo
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.viewmodel.ApkForgeViewModel

private enum class BuildFilter(val label: String) {
    ALL("All"),
    RUNNING("Running"),
    SUCCESS("Success"),
    FAILED("Failed")
}

@Composable
fun BuildsScreen(
    activeRepo: String,
    runs: List<WorkflowRun>,
    isLoading: Boolean,
    error: String?,
    autoPoll: Boolean,
    selectedRunJobs: List<WorkflowJob>,
    isLoadingJobs: Boolean,
    viewModel: ApkForgeViewModel,
    onNavigateToReleases: () -> Unit,
    onNavigateToGitHub: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf(BuildFilter.ALL) }
    var inspectedRun by remember { mutableStateOf<WorkflowRun?>(null) }

    val filteredRuns = remember(runs, filter) {
        when (filter) {
            BuildFilter.ALL -> runs
            BuildFilter.RUNNING -> runs.filter { it.status == "in_progress" || it.status == "queued" || it.status == "waiting" }
            BuildFilter.SUCCESS -> runs.filter { it.conclusion == "success" }
            BuildFilter.FAILED -> runs.filter { it.conclusion == "failure" || it.conclusion == "timed_out" }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ForgeSectionCard(
                title = "GitHub Actions Pipeline",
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
                    message = "Connect your GitHub account or select a repository to watch APK compilation runs.",
                    actionLabel = "Configure GitHub",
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

    inspectedRun?.let { run ->
        RunJobsDialog(
            run = run,
            jobs = selectedRunJobs,
            isLoading = isLoadingJobs,
            onDismiss = { inspectedRun = null }
        )
    }
}

@Composable
private fun WorkflowRunCard(
    run: WorkflowRun,
    onInspect: () -> Unit,
    onRerun: () -> Unit,
    onCancel: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenReleases: () -> Unit
) {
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
                        Text("Cancel")
                    }
                } else if (run.conclusion == "success") {
                    Button(
                        onClick = onOpenReleases,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Get APK")
                    }
                } else {
                    OutlinedButton(
                        onClick = onRerun,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Re-run")
                    }
                }

                IconButton(onClick = onOpenBrowser) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open run on GitHub")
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
