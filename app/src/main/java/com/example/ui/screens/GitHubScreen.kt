package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.local.AiProvider
import com.example.data.local.GeminiKeyStore
import com.example.data.remote.GeminiBuildDoctor
import com.example.data.local.LocalAccountProfile
import com.example.data.remote.AppetizeTokenStore
import com.example.data.model.GitHubRepo
import com.example.data.model.GitHubUser
import com.example.ui.components.ForgeSectionCard
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.ForgeEmeraldContainer
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.viewmodel.ApkForgeViewModel
import kotlinx.coroutines.launch
import okhttp3.Request

@Composable
fun GitHubScreen(
    localProfile: LocalAccountProfile,
    savedDraftsCount: Int,
    builtApksCount: Int,
    token: String,
    user: GitHubUser?,
    repos: List<GitHubRepo>,
    activeRepo: String,
    isConnecting: Boolean,
    error: String?,
    viewModel: ApkForgeViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val savedServerUrl by viewModel.customBuildServerUrl.collectAsStateWithLifecycle()
    val savedServerKey by viewModel.customBuildServerKey.collectAsStateWithLifecycle()
    val customServerStatus by viewModel.customServerStatus.collectAsStateWithLifecycle()
    val workflowRuns by viewModel.workflowRuns.collectAsStateWithLifecycle()
    var copiedLinkLabel by remember { mutableStateOf("") }

    var profileName by remember(localProfile.displayName) { mutableStateOf(localProfile.displayName) }
    var profileEmail by remember(localProfile.email) { mutableStateOf(localProfile.email) }
    var pkgPrefix by remember(localProfile.defaultPackagePrefix) { mutableStateOf(localProfile.defaultPackagePrefix) }
    var serverUrlInput by remember(savedServerUrl) { mutableStateOf(savedServerUrl) }
    var serverKeyInput by remember(savedServerKey) { mutableStateOf(savedServerKey) }
    var tokenInput by remember(token) { mutableStateOf(token) }
    var showToken by remember { mutableStateOf(false) }
    var showCreateRepoDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val geminiKeyStore = remember { GeminiKeyStore(context) }
    var aiProvider by remember { mutableStateOf(geminiKeyStore.getProvider()) }
    var savedAiKey by remember {
        mutableStateOf(geminiKeyStore.getApiKey(geminiKeyStore.getProvider()))
    }
    var aiKeyInput by remember { mutableStateOf("") }
    var showAiKey by remember { mutableStateOf(false) }
    var aiTestState by remember { mutableStateOf("") }
    var isTestingAiKey by remember { mutableStateOf(false) }
    val appetizeTokenSaved = remember { AppetizeTokenStore(context).getToken().isNotBlank() }

    val exportServerKitLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            viewModel.exportRemoteBuildServerKit(uri)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {

        // Connection status summary + copy setup links
        item {
            ForgeSectionCard(
                title = "Connection Status",
                subtitle = "Token, builder repo and last cloud build at a glance"
            ) {
                val activeRepoInfo = repos.firstOrNull { it.fullName.equals(activeRepo, ignoreCase = true) }
                val lastRun = workflowRuns.firstOrNull()
                Text(
                    text = when {
                        user != null -> "GitHub: connected as @${user.login}"
                        token.isNotBlank() -> "GitHub: token saved (not verified yet)"
                        else -> "GitHub: not connected"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (user != null) ForgeEmerald else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Required token scopes: repo + workflow (push files, trigger Actions)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (activeRepo.isBlank()) {
                        "Builder repo: none selected (auto-created on first build)"
                    } else {
                        "Builder repo: $activeRepo" +
                            (activeRepoInfo?.let { if (it.private) " (private)" else " (public)" } ?: "")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMonoFamily
                )
                Text(
                    text = if (lastRun == null) {
                        "Last cloud build: no run loaded yet — open Builds to refresh"
                    } else {
                        "Last cloud build: #${lastRun.runNumber} " +
                            (lastRun.conclusion ?: lastRun.status ?: "unknown")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text("Copy setup links", style = MaterialTheme.typography.titleSmall)
                Spacer(modifier = Modifier.height(6.dp))
                listOf(
                    "GitHub token" to "https://github.com/settings/tokens/new?scopes=repo,workflow&description=XDAIStudio",
                    "AI API key (Gemini/Groq/OpenRouter)" to "https://aistudio.google.com/apikey",
                    "Appetize token" to "https://appetize.io"
                ).forEach { (label, url) ->
                    OutlinedButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText(label, url))
                            copiedLinkLabel = label
                        },
                        modifier = Modifier.fillMaxWidth().testTag("copy_setup_link_$label")
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (copiedLinkLabel == label) "Copied: $label link" else "Copy $label link")
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }

        // Local Phone Account & Persistence Card
        item {
            ForgeSectionCard(
                title = "Phone Account & Local Data",
                subtitle = "Stored safely on your device while XD AI Studio stays installed"
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ForgeEmeraldContainer,
                    border = BorderStroke(1.dp, ForgeEmerald.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Rounded.PhoneAndroid,
                            contentDescription = null,
                            tint = ForgeEmerald
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "On-Device Storage Active",
                                style = MaterialTheme.typography.titleSmall,
                                color = ForgeEmerald,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "$builtApksCount built APKs • $savedDraftsCount saved drafts • Active workspace persisted",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = profileName,
                    onValueChange = { profileName = it },
                    label = { Text("Developer / Studio Name") },
                    placeholder = { Text("Your Name") },
                    leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("local_profile_name_input")
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = profileEmail,
                    onValueChange = { profileEmail = it },
                    label = { Text("Developer Email (Optional)") },
                    placeholder = { Text("dev@example.com") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("local_profile_email_input")
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = pkgPrefix,
                    onValueChange = { pkgPrefix = it },
                    label = { Text("Default Package Prefix") },
                    placeholder = { Text("com.xdaistudio") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("local_profile_prefix_input")
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { viewModel.saveLocalAccountProfile(profileName, profileEmail, pkgPrefix) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("save_local_profile_button")
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Account on Phone")
                }
            }
        }

        // Custom Linux Build Server Card (No GitHub Needed)
        item {
            ForgeSectionCard(
                title = "Remote Linux Build Server (No GitHub)",
                subtitle = "Optional — connect your own Docker/Ubuntu Android SDK 36.1 compiler API"
            ) {
                OutlinedTextField(
                    value = serverUrlInput,
                    onValueChange = { serverUrlInput = it },
                    label = { Text("Server URL") },
                    placeholder = { Text("https://your-server.onrender.com") },
                    leadingIcon = { Icon(Icons.Rounded.Dns, contentDescription = null) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("account_server_url_input")
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = serverKeyInput,
                    onValueChange = { serverKeyInput = it },
                    label = { Text("Bearer API Key (Optional)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("account_server_key_input")
                )
                if (customServerStatus.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = customServerStatus,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFamily,
                        color = ForgeEmerald
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.saveCustomBuildServer(serverUrlInput, serverKeyInput) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("account_save_server_btn")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save URL")
                    }
                    OutlinedButton(
                        onClick = { viewModel.testCustomBuildServer(serverUrlInput, serverKeyInput) },
                        enabled = serverUrlInput.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("account_test_server_btn")
                    ) {
                        Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Test")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { exportServerKitLauncher.launch("xdai-linux-build-server.zip") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("account_export_server_kit_btn")
                ) {
                    Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export Self-Hosted Server Kit (.zip)")
                }
            }
        }

        // GitHub Cloud Account Card
        item {
            ForgeSectionCard(
                title = "GitHub Cloud Connection",
                subtitle = "Optional — authenticate with a Personal Access Token (repo + workflow scopes)"
            ) {
                if (user != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        AsyncImage(
                            model = user.avatarUrl,
                            contentDescription = "GitHub avatar for ${user.login}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = user.name ?: user.login,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "@${user.login} • ${user.publicRepos} public repos",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = ForgeEmerald
                            )
                        }
                        IconButton(
                            onClick = { viewModel.disconnectGitHub() },
                            modifier = Modifier.testTag("disconnect_github_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Disconnect GitHub")
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("GitHub Personal Access Token") },
                        placeholder = { Text("ghp_xxxxxxxxxxxxxxxxxxxx") },
                        singleLine = true,
                        visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showToken = !showToken }) {
                                Icon(
                                    if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "Toggle token visibility"
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("github_token_input")
                    )

                    if (!error.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.connectWithToken(tokenInput) },
                            enabled = !isConnecting,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("connect_github_button")
                        ) {
                            if (isConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Connect")
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                val url = "https://github.com/settings/tokens/new?scopes=repo,workflow&description=XDAIStudio"
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("create_github_token_link")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Get Token")
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Tip: Select 'repo' and 'workflow' scopes when generating your GitHub token so XD AI Studio can push project files and trigger GitHub Actions Releases.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }


        // AI Engine Card (Gemini) + 3-step setup checklist
        item {
            ForgeSectionCard(
                title = "AI Engine",
                subtitle = "Powers AI build-error diagnosis and auto-fix"
            ) {
                // Setup checklist
                SetupChecklistRow(
                    step = 1,
                    label = "GitHub token (cloud builds)",
                    done = user != null || token.isNotBlank()
                )
                SetupChecklistRow(
                    step = 2,
                    label = "${aiProvider.displayName} API key (AI error fix)",
                    done = savedAiKey.isNotBlank()
                )
                SetupChecklistRow(
                    step = 3,
                    label = "Appetize token (live preview, optional)",
                    done = appetizeTokenSaved
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Provider choice — Gemini, Groq or OpenRouter (all free)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiProvider.entries.forEach { provider ->
                        val selected = provider == aiProvider
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (selected) {
                                ForgeEmeraldContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            border = BorderStroke(
                                if (selected) 1.5.dp else 1.dp,
                                if (selected) {
                                    ForgeEmerald
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            ),
                            modifier = Modifier
                                .clickable {
                                    aiProvider = provider
                                    geminiKeyStore.saveProvider(provider)
                                    savedAiKey = geminiKeyStore.getApiKey(provider)
                                    aiKeyInput = ""
                                    aiTestState = ""
                                }
                                .testTag("ai_engine_${provider.name.lowercase()}_chip")
                        ) {
                            Row(
                                modifier = Modifier.padding(
                                    horizontal = 12.dp,
                                    vertical = 8.dp
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (selected) {
                                    Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = ForgeEmerald,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Text(
                                    text = provider.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) {
                                        ForgeEmerald
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "The AI Engine reads failed build logs, explains the error, " +
                        "and can apply a fix and rebuild. It uses your own free " +
                        "${aiProvider.displayName} API key — the key stays on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(aiProvider.keyUrl)
                                )
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("get_ai_key_link")
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Get free ${aiProvider.displayName} API key")
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (savedAiKey.isNotBlank() && aiKeyInput.isEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = ForgeEmerald,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "${aiProvider.displayName} key saved on this device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ForgeEmerald,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                geminiKeyStore.clearApiKey(aiProvider)
                                savedAiKey = ""
                                aiTestState = ""
                            },
                            modifier = Modifier.testTag("clear_ai_key_button")
                        ) {
                            Text("Remove")
                        }
                    }
                }

                OutlinedTextField(
                    value = aiKeyInput,
                    onValueChange = { aiKeyInput = it },
                    label = {
                        Text(
                            if (savedAiKey.isNotBlank()) {
                                "Replace ${aiProvider.displayName} API key"
                            } else {
                                "Paste ${aiProvider.displayName} API key"
                            }
                        )
                    },
                    placeholder = { Text(aiProvider.keyHint) },
                    singleLine = true,
                    visualTransformation = if (showAiKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { showAiKey = !showAiKey }) {
                            Icon(
                                if (showAiKey) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = "Toggle API key visibility"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_key_input")
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            geminiKeyStore.saveApiKey(aiProvider, aiKeyInput)
                            savedAiKey = geminiKeyStore.getApiKey(aiProvider)
                            aiKeyInput = ""
                            aiTestState = "Key saved. Tap Test key to verify it."
                        },
                        enabled = aiKeyInput.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_ai_key_button")
                    ) {
                        Icon(
                            Icons.Rounded.Save,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save key")
                    }
                    OutlinedButton(
                        onClick = {
                            val keyToTest = aiKeyInput.trim()
                                .ifBlank { savedAiKey }
                            isTestingAiKey = true
                            aiTestState = "Testing key..."
                            scope.launch {
                                aiTestState = GeminiBuildDoctor.testProviderKey(aiProvider, keyToTest)
                                isTestingAiKey = false
                            }
                        },
                        enabled = !isTestingAiKey &&
                            (aiKeyInput.isNotBlank() || savedAiKey.isNotBlank()),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("test_ai_key_button")
                    ) {
                        if (isTestingAiKey) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                Icons.Rounded.Key,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Test key")
                    }
                }

                if (aiTestState.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = aiTestState,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (aiTestState.startsWith("Success")) {
                            ForgeEmerald
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.testTag("ai_test_result")
                    )
                }
            }
        }

        // Repositories Section
        if (user != null) {
            item {
                ForgeSectionCard(
                    title = "Builder Repositories",
                    subtitle = "Select an existing repo or create a dedicated XD AI Studio repo",
                    trailing = {
                        Row {
                            IconButton(
                                onClick = { viewModel.refreshUserRepos() },
                                modifier = Modifier.testTag("refresh_repos_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh repositories")
                            }
                            IconButton(
                                onClick = { showCreateRepoDialog = true },
                                modifier = Modifier.testTag("create_repo_dialog_button")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Create repository")
                            }
                        }
                    }
                ) {
                    if (activeRepo.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Active: $activeRepo",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "Tap a repository below, or Studio will auto-create one when you start a build.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            items(repos, key = { it.id }) { repo ->
                val isSelected = repo.fullName.equals(activeRepo, ignoreCase = true)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { viewModel.selectActiveRepo(repo.fullName) }
                        .testTag("repo_item_${repo.name}"),
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (repo.private) Icons.Rounded.Lock else Icons.Rounded.Public,
                                contentDescription = if (repo.private) "Private repo" else "Public repo",
                                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = repo.fullName,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!repo.description.isNullOrBlank()) {
                                    Text(
                                        text = repo.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (isSelected) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateRepoDialog) {
        CreateRepoDialog(
            onDismiss = { showCreateRepoDialog = false },
            onCreate = { name, isPrivate ->
                viewModel.createNewRepo(name, isPrivate)
                showCreateRepoDialog = false
            }
        )
    }
}

@Composable
private fun CreateRepoDialog(
    onDismiss: () -> Unit,
    onCreate: (String, Boolean) -> Unit
) {
    var repoName by remember { mutableStateOf("xdai-my-app") }
    var isPrivate by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create GitHub Repository") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = repoName,
                    onValueChange = { repoName = it },
                    label = { Text("Repository Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_repo_name_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Private Repository", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = isPrivate,
                        onCheckedChange = { isPrivate = it },
                        modifier = Modifier.testTag("new_repo_private_switch")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (repoName.isNotBlank()) onCreate(repoName, isPrivate) },
                modifier = Modifier.testTag("confirm_create_repo_button")
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun SetupChecklistRow(step: Int, label: String, done: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (done) {
            Icon(
                Icons.Rounded.CheckCircle,
                contentDescription = "Done",
                tint = ForgeEmerald,
                modifier = Modifier.size(18.dp)
            )
        } else {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.size(18.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = step.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (done) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (done) "Done" else "Pending",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (done) ForgeEmerald else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
