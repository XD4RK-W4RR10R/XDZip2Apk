package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.AppBuildConfig
import com.example.data.model.BuildTarget
import com.example.data.model.GitHubUser
import com.example.data.model.ScreenOrientationMode
import com.example.data.model.SigningMode
import com.example.data.model.SourceType
import com.example.ui.components.ForgeSectionCard
import com.example.ui.components.HtmlTemplatePickerDialog
import com.example.ui.components.IconGeneratorDialog
import com.example.ui.components.RemoteCloudBuilderDialog
import com.example.ui.components.WebPreviewDialog
import com.example.ui.components.WorkflowYamlDialog
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.ForgeEmeraldContainer
import com.example.ui.theme.ForgeIndigo
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.viewmodel.ApkForgeViewModel
import java.io.File
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioScreen(
    config: AppBuildConfig,
    githubUser: GitHubUser?,
    activeRepo: String,
    isBuildingInstantApk: Boolean,
    viewModel: ApkForgeViewModel,
    onNavigateToGitHub: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isNativeProject = config.sourceType == SourceType.PROJECT_ZIP && config.zipIsNativeAndroid
    val isConnectingGitHub by viewModel.isConnectingGitHub.collectAsStateWithLifecycle()
    val githubError by viewModel.githubError.collectAsStateWithLifecycle()
    val customBuildServerUrl by viewModel.customBuildServerUrl.collectAsStateWithLifecycle()
    val customBuildServerKey by viewModel.customBuildServerKey.collectAsStateWithLifecycle()
    val isCompilingCustomServer by viewModel.isCompilingCustomServer.collectAsStateWithLifecycle()
    val customServerStatus by viewModel.customServerStatus.collectAsStateWithLifecycle()
    val savedProjects by viewModel.savedProjects.collectAsStateWithLifecycle()

    var showPreview by remember { mutableStateOf(false) }
    var showYaml by remember { mutableStateOf(false) }
    var showQuickConnectDialog by remember { mutableStateOf(false) }
    var showNativeInstantDialog by remember { mutableStateOf(false) }
    var showRemoteCloudBuilder by remember { mutableStateOf(false) }
    var showSplashSettings by remember { mutableStateOf(false) }
    var showAdvancedWebView by remember { mutableStateOf(false) }
    var showPermissionOverrides by remember { mutableStateOf(false) }
    var showSigningSettings by remember { mutableStateOf(false) }
    var showMonetization by remember { mutableStateOf(false) }
    var showTemplatePicker by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var isFetchingSiteInfo by remember { mutableStateOf(false) }
    var siteInfoMessage by remember { mutableStateOf("") }
    var fetchedIconFile by remember { mutableStateOf<File?>(null) }
    var showIconGenerator by remember { mutableStateOf(false) }

    val iconPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.setAppIconUri(uri)
        }
    }

    val htmlPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importHtmlFromUri(uri)
        }
    }

    val zipPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var displayName = "project.zip"
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    displayName = cursor.getString(idx) ?: displayName
                }
            }
            viewModel.importZipFromUri(uri, displayName)
        }
    }

    val keystorePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var displayName = "release-keystore.jks"
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    displayName = cursor.getString(idx) ?: displayName
                }
            }
            viewModel.setKeystoreFile(uri, displayName)
        }
    }

    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            viewModel.exportProjectZip(uri)
        }
    }

    val exportServerKitLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            viewModel.exportRemoteBuildServerKit(uri)
        }
    }

    val accentSwatches = listOf("#00D084", "#6366F1", "#F59E0B", "#EC4899", "#06B6D4", "#EF4444")

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Banner Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(24.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_forge_banner),
                    contentDescription = "XD AI Studio Banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0x66090E1A),
                                    Color(0xEE090E1A)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                        .align(Alignment.BottomStart)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = ForgeEmerald.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, ForgeEmerald.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Android,
                                    contentDescription = null,
                                    tint = ForgeEmerald,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "INSTANT + CLOUD APK ENGINE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ForgeEmerald
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .testTag("hero_github_chip")
                                .clickable { onNavigateToGitHub() }
                        ) {
                            Text(
                                text = if (githubUser != null) "@${githubUser.login}" else "Account",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (githubUser != null) ForgeEmerald else MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "XD AI Studio",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Preview and convert AI Studio ZIPs, HTML, or Websites into signed Android APKs instantly or via GitHub Releases.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFCBD5E1)
                    )
                }
            }
        }


        // Config completeness meter + recent projects
        item {
            val packageError = validatePackageName(config.packageName)
            val sourceReady = when (config.sourceType) {
                SourceType.WEB_URL -> validateWebsiteUrl(config.websiteUrl) == null
                SourceType.HTML_CODE -> config.htmlContent.isNotBlank()
                SourceType.PROJECT_ZIP -> config.zipFileName.isNotBlank()
            }
            val signingReady = when (config.signingMode) {
                SigningMode.CUSTOM_KEYSTORE -> config.keystoreUriString.isNotBlank()
                else -> true
            }
            val checks = listOf(
                "Source" to sourceReady,
                "App name" to config.appName.isNotBlank(),
                "Package" to (packageError == null),
                "Icon" to config.iconUriString.isNotBlank(),
                "Signing" to signingReady,
                "Version" to (config.versionName.isNotBlank() && config.versionCode >= 1)
            )
            val doneCount = checks.count { it.second }
            val percent = doneCount * 100 / checks.size
            ForgeSectionCard(
                title = "Build Readiness — $percent%",
                subtitle = if (percent == 100) "Everything is set. Ready to build." else "Complete the missing items for a clean build"
            ) {
                LinearProgressIndicator(
                    progress = { doneCount.toFloat() / checks.size },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50))
                )
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    checks.forEach { (label, ok) ->
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (ok) ForgeEmerald.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, if (ok) ForgeEmerald.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = if (ok) ForgeEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(label, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                val recent = savedProjects.sortedByDescending { it.updatedAt }.take(5)
                if (recent.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Recent projects — tap to load", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        recent.forEach { project ->
                            FilterChip(
                                selected = project.id != 0L && project.id == config.id,
                                onClick = { viewModel.loadProjectConfig(project) },
                                label = { Text(project.appName.ifBlank { "Untitled" }, maxLines = 1) },
                                modifier = Modifier.testTag("recent_project_${project.id}")
                            )
                        }
                    }
                }
            }
        }

        // 1. Source Mode Section
        item {
            ForgeSectionCard(
                title = "1. App Source",
                subtitle = "Choose how your Android APK loads content"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SourceType.entries.forEach { type ->
                        val selected = config.sourceType == type
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .testTag("source_type_${type.name.lowercase()}")
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { viewModel.setSourceType(type) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = when (type) {
                                        SourceType.WEB_URL -> Icons.Rounded.Language
                                        SourceType.HTML_CODE -> Icons.Rounded.Code
                                        SourceType.PROJECT_ZIP -> Icons.Rounded.FolderZip
                                    },
                                    contentDescription = type.label,
                                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = when (type) {
                                        SourceType.WEB_URL -> "Web URL"
                                        SourceType.HTML_CODE -> "HTML"
                                        SourceType.PROJECT_ZIP -> "ZIP"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                when (config.sourceType) {
                    SourceType.WEB_URL -> {
                        val urlError = validateWebsiteUrl(config.websiteUrl)
                        OutlinedTextField(
                            value = config.websiteUrl,
                            onValueChange = { v ->
                                siteInfoMessage = ""
                                fetchedIconFile = null
                                viewModel.updateConfig { it.copy(websiteUrl = v) }
                            },
                            label = { Text("Target Website URL") },
                            placeholder = { Text("https://yourdomain.com") },
                            singleLine = true,
                            isError = urlError != null,
                            supportingText = {
                                if (urlError != null) {
                                    Text(urlError)
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("website_url_input")
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                isFetchingSiteInfo = true
                                siteInfoMessage = "Fetching site info..."
                                fetchedIconFile = null
                                scope.launch {
                                    val info = fetchSiteInfo(context, config.websiteUrl)
                                    isFetchingSiteInfo = false
                                    if (info == null) {
                                        siteInfoMessage =
                                            "Could not fetch site info. Check the URL " +
                                                "and your internet connection — you can " +
                                                "still build with the URL as-is."
                                    } else {
                                        val currentName = config.appName.trim()
                                        val nameApplied = info.title.isNotBlank() &&
                                            (currentName.isBlank() ||
                                                currentName == "My Web App")
                                        if (nameApplied) {
                                            viewModel.updateConfig {
                                                it.copy(appName = info.title.take(50))
                                            }
                                        }
                                        fetchedIconFile = info.iconFile
                                        siteInfoMessage = buildString {
                                            append("Site found")
                                            if (info.title.isNotBlank()) {
                                                append(": ${info.title}")
                                            }
                                            append(".")
                                            if (nameApplied) {
                                                append(" App name filled in.")
                                            } else if (info.title.isNotBlank()) {
                                                append(" Your app name was kept.")
                                            }
                                            if (info.iconFile != null) {
                                                append(" Site icon found below.")
                                            }
                                        }
                                    }
                                }
                            },
                            enabled = urlError == null && !isFetchingSiteInfo,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("fetch_site_info_button")
                        ) {
                            if (isFetchingSiteInfo) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.Language,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Fetch site info")
                        }
                        if (siteInfoMessage.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = siteInfoMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("site_info_message")
                            )
                        }
                        val iconFile = fetchedIconFile
                        if (iconFile != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                AsyncImage(
                                    model = iconFile,
                                    contentDescription = "Website icon",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            MaterialTheme.colorScheme.surfaceVariant
                                        )
                                )
                                Text(
                                    text = "Use this site icon as the app icon?",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        viewModel.setAppIconUri(Uri.fromFile(iconFile))
                                        siteInfoMessage =
                                            "Site icon set as the app icon."
                                        fetchedIconFile = null
                                    },
                                    modifier = Modifier.testTag("use_site_icon_button")
                                ) {
                                    Text("Use icon")
                                }
                            }
                        }
                    }
                    SourceType.HTML_CODE -> {
                        OutlinedButton(
                            onClick = { htmlPickerLauncher.launch(arrayOf("text/html", "text/plain")) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pick_html_button")
                        ) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Import .html File")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { showTemplatePicker = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("use_html_template_button")
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Use a Template")
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = config.htmlContent,
                            onValueChange = { v -> viewModel.updateHtmlContent(v) },
                            label = { Text("index.html Source") },
                            minLines = 5,
                            maxLines = 9,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("html_code_input")
                        )
                    }
                    SourceType.PROJECT_ZIP -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    Icons.Rounded.Archive,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(32.dp)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (config.zipFileName.isNotBlank()) {
                                        "${config.zipFileName} (${config.zipEntryCount} files)"
                                    } else {
                                        "Select AI Studio or Web Project .zip"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (config.zipIsNativeAndroid) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = ForgeEmeraldContainer,
                                        border = BorderStroke(1.dp, ForgeEmerald.copy(alpha = 0.4f))
                                    ) {
                                        Text(
                                            text = if (config.zipHasPrebuiltApk) {
                                                "Pre-built APK + Native Android Archive"
                                            } else {
                                                "Native Android Gradle Project (Cloud Build)"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ForgeEmerald,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                } else if (config.zipIsNodeProject) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = ForgeEmeraldContainer
                                    ) {
                                        Text(
                                            text = "AI Studio / Vite Node Build Enabled",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ForgeEmerald,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Button(
                                    onClick = { zipPickerLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) },
                                    modifier = Modifier.testTag("pick_zip_button")
                                ) {
                                    Icon(Icons.Rounded.FolderZip, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Choose Project ZIP")
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showPreview = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("preview_webview_button")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Live Preview")
                    }
                    OutlinedButton(
                        onClick = { viewModel.saveCurrentProject() },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_project_button")
                    ) {
                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save Draft")
                    }
                }
            }
        }

        // 2. App Identity, Icon & Splash Screen
        item {
            ForgeSectionCard(
                title = if (isNativeProject) "2. Native App Identity & Icon" else "2. Identity, Icon & Splash",
                subtitle = if (isNativeProject) {
                    "Auto-detected from your Android project (edit App Name or Signing)"
                } else {
                    "Configure launcher name, package ID, splash & offline fallback"
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                            .clickable {
                                iconPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                            .testTag("pick_app_icon_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (config.iconUriString.isNotBlank()) {
                            val parsed = remember(config.iconUriString) { Uri.parse(config.iconUriString) }
                            val modelData: Any = if (parsed.scheme == "file" && parsed.path != null) {
                                File(parsed.path!!)
                            } else {
                                parsed
                            }
                            AsyncImage(
                                model = modelData,
                                contentDescription = "Selected app icon",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Rounded.AddPhotoAlternate,
                                    contentDescription = "Pick app icon",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Icon",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        OutlinedTextField(
                            value = config.appName,
                            onValueChange = { v -> viewModel.updateConfig { it.copy(appName = v) } },
                            label = { Text("App Name") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("app_name_input")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (config.iconUriString.isNotBlank()) "Tap icon to change" else "Auto-set from ZIP or tap",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { showIconGenerator = true },
                                    modifier = Modifier.testTag("generate_app_icon_button")
                                ) {
                                    Text("Generate Icon", style = MaterialTheme.typography.labelSmall)
                                }
                                if (config.iconUriString.isNotBlank()) {
                                    TextButton(
                                        onClick = { viewModel.setAppIconUri(null) },
                                        modifier = Modifier.testTag("reset_app_icon_button")
                                    ) {
                                        Text("Reset", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                val packageNameError = validatePackageName(config.packageName)
                OutlinedTextField(
                    value = config.packageName,
                    onValueChange = { v -> viewModel.updateConfig { it.copy(packageName = v) } },
                    label = { Text("Package Name (Application ID)") },
                    placeholder = { Text("com.example.myapp") },
                    singleLine = true,
                    isError = packageNameError != null,
                    supportingText = {
                        Text(packageNameError ?: "Lowercase letters, digits and dots — at least two parts")
                    },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("package_name_input")
                )

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = config.versionName,
                        onValueChange = { v -> viewModel.updateConfig { it.copy(versionName = v) } },
                        label = { Text("Version Name") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("version_name_input")
                    )
                    OutlinedTextField(
                        value = config.versionCode.toString(),
                        onValueChange = { v ->
                            val parsed = v.filter { it.isDigit() }.toIntOrNull() ?: 1
                            viewModel.updateConfig { it.copy(versionCode = parsed.coerceAtLeast(1)) }
                        },
                        label = { Text("Version Code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("version_code_input")
                    )
                }


                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.updateConfig { it.copy(versionCode = it.versionCode + 1) } },
                        modifier = Modifier.testTag("version_code_plus_one")
                    ) { Text("+1 Version Code", style = MaterialTheme.typography.labelSmall) }
                    OutlinedButton(
                        onClick = {
                            viewModel.updateConfig {
                                it.copy(
                                    versionName = bumpPatchVersion(it.versionName),
                                    versionCode = it.versionCode + 1
                                )
                            }
                        },
                        modifier = Modifier.testTag("version_bump_patch")
                    ) { Text("Bump Patch + Code", style = MaterialTheme.typography.labelSmall) }
                }

                if (!isNativeProject) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Text("Screen Orientation", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ScreenOrientationMode.entries.forEach { mode ->
                            FilterChip(
                                selected = config.orientation == mode,
                                onClick = { viewModel.setOrientation(mode) },
                                label = { Text(mode.label) },
                                modifier = Modifier.testTag("orientation_${mode.name.lowercase()}")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Brand Accent Color", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        accentSwatches.forEach { hex ->
                            val color = Color(android.graphics.Color.parseColor(hex))
                            val isSelected = config.accentHex.equals(hex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(color)
                                    .border(
                                        width = if (isSelected) 3.dp else 1.dp,
                                        color = if (isSelected) Color.White else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .clickable { viewModel.updateConfig { it.copy(accentHex = hex) } }
                                    .testTag("accent_$hex")
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                    ExpandableHeaderRow(
                        title = "Splash Screen & Offline Fallback",
                        expanded = showSplashSettings,
                        onClick = { showSplashSettings = !showSplashSettings },
                        tag = "toggle_splash_section"
                    )

                    AnimatedVisibility(visible = showSplashSettings) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            EngineSwitchRow(
                                title = "Startup Splash Screen",
                                subtitle = "Show branded launch overlay on cold start",
                                checked = config.enableSplashScreen,
                                tag = "switch_splash",
                                onCheckedChange = { c -> viewModel.updateConfig { it.copy(enableSplashScreen = c) } }
                            )
                            if (config.enableSplashScreen) {
                                OutlinedTextField(
                                    value = config.splashTagline,
                                    onValueChange = { v -> viewModel.updateConfig { it.copy(splashTagline = v) } },
                                    label = { Text("Splash Tagline") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(800 to "0.8s", 1200 to "1.2s", 2000 to "2.0s").forEach { (ms, label) ->
                                        FilterChip(
                                            selected = config.splashDurationMs == ms,
                                            onClick = { viewModel.updateConfig { it.copy(splashDurationMs = ms) } },
                                            label = { Text(label) }
                                        )
                                    }
                                }
                            }
                            EngineSwitchRow(
                                title = "Custom Offline Fallback",
                                subtitle = "Show clean retry screen if internet is unavailable",
                                checked = config.enableOfflinePage,
                                tag = "switch_offline",
                                onCheckedChange = { c -> viewModel.updateConfig { it.copy(enableOfflinePage = c) } }
                            )
                            if (config.enableOfflinePage) {
                                OutlinedTextField(
                                    value = config.offlineMessage,
                                    onValueChange = { v -> viewModel.updateConfig { it.copy(offlineMessage = v) } },
                                    label = { Text("Offline Screen Message") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Engine / Native Project & Permissions
        item {
            ForgeSectionCard(
                title = if (isNativeProject) "3. Native Android Project & Permissions" else "3. WebView Engine & Permissions",
                subtitle = if (isNativeProject) {
                    "Native Kotlin/Compose Gradle project preserved intact with detected permissions"
                } else {
                    "Runtime controls and permissions compiled into your APK"
                }
            ) {
                if (isNativeProject) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "Kotlin / Compose Gradle",
                            "Auto-Signed Release APK",
                            "SDK 36.1 Cloud Compiler"
                        ).forEach { badge ->
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                border = BorderStroke(1.dp, ForgeIndigo.copy(alpha = 0.4f))
                            ) {
                                Text(
                                    text = badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Your native Activities, Jetpack Compose UI, Gradle dependencies, and AndroidManifest.xml inside the ZIP are compiled directly—no WebView wrapper is added.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                } else {
                    EngineSwitchRow(
                        title = "JavaScript Engine",
                        subtitle = "Enable interactive scripts & modern web apps",
                        checked = config.jsEnabled,
                        tag = "switch_js",
                        onCheckedChange = { c -> viewModel.updateConfig { it.copy(jsEnabled = c) } }
                    )
                    EngineSwitchRow(
                        title = "DOM & LocalStorage",
                        subtitle = "Persist web app state & offline cache",
                        checked = config.domStorageEnabled,
                        tag = "switch_dom",
                        onCheckedChange = { c -> viewModel.updateConfig { it.copy(domStorageEnabled = c) } }
                    )
                    EngineSwitchRow(
                        title = "Top Loading Progress Bar",
                        subtitle = "Show slim page loading indicator",
                        checked = config.showProgressBar,
                        tag = "switch_progress_bar",
                        onCheckedChange = { c -> viewModel.updateConfig { it.copy(showProgressBar = c) } }
                    )
                    EngineSwitchRow(
                        title = "Pull-to-Refresh",
                        subtitle = "Swipe down to reload page",
                        checked = config.pullToRefresh,
                        tag = "switch_refresh",
                        onCheckedChange = { c -> viewModel.updateConfig { it.copy(pullToRefresh = c) } }
                    )
                    EngineSwitchRow(
                        title = "Pinch-to-Zoom",
                        subtitle = "Allow zoom controls inside WebView",
                        checked = config.zoomEnabled,
                        tag = "switch_zoom",
                        onCheckedChange = { c -> viewModel.updateConfig { it.copy(zoomEnabled = c) } }
                    )
                    EngineSwitchRow(
                        title = "File Upload & Downloads",
                        subtitle = "WebChromeClient file picker & DownloadManager",
                        checked = config.allowFileAccess,
                        tag = "switch_files",
                        onCheckedChange = { c -> viewModel.updateConfig { it.copy(allowFileAccess = c) } }
                    )
                    EngineSwitchRow(
                        title = "Open External Links in Browser",
                        subtitle = "Route third-party domains outside the app",
                        checked = config.openExternalInBrowser,
                        tag = "switch_external",
                        onCheckedChange = { c -> viewModel.updateConfig { it.copy(openExternalInBrowser = c) } }
                    )
                    EngineSwitchRow(
                        title = "Fullscreen Immersive Mode",
                        subtitle = "Hide system status and navigation bars",
                        checked = config.fullscreenMode,
                        tag = "switch_fullscreen",
                        onCheckedChange = { c -> viewModel.updateConfig { it.copy(fullscreenMode = c) } }
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = ForgeEmerald,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Auto-Detected Permissions", style = MaterialTheme.typography.titleSmall)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Automatically detected from your project files. No manual selection required.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    config.activePermissionLabels.forEach { label ->
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = ForgeEmeraldContainer,
                            border = BorderStroke(1.dp, ForgeEmerald.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Security,
                                    contentDescription = null,
                                    tint = ForgeEmerald,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ForgeEmerald,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                if (!isNativeProject) {
                    Spacer(modifier = Modifier.height(6.dp))
                    ExpandableHeaderRow(
                        title = "Manual Permission Override (Optional)",
                        expanded = showPermissionOverrides,
                        onClick = { showPermissionOverrides = !showPermissionOverrides },
                        tag = "toggle_permission_overrides"
                    )
                    AnimatedVisibility(visible = showPermissionOverrides) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = config.permLocation,
                                onClick = { viewModel.updateConfig { it.copy(permLocation = !it.permLocation) } },
                                label = { Text("Location") },
                                modifier = Modifier.testTag("perm_location_chip")
                            )
                            FilterChip(
                                selected = config.permCamera,
                                onClick = { viewModel.updateConfig { it.copy(permCamera = !it.permCamera) } },
                                label = { Text("Camera") },
                                modifier = Modifier.testTag("perm_camera_chip")
                            )
                            FilterChip(
                                selected = config.permMicrophone,
                                onClick = { viewModel.updateConfig { it.copy(permMicrophone = !it.permMicrophone) } },
                                label = { Text("Microphone") },
                                modifier = Modifier.testTag("perm_mic_chip")
                            )
                            FilterChip(
                                selected = config.permVibrate,
                                onClick = { viewModel.updateConfig { it.copy(permVibrate = !it.permVibrate) } },
                                label = { Text("Vibrate") },
                                modifier = Modifier.testTag("perm_vibrate_chip")
                            )
                            FilterChip(
                                selected = config.permNotifications,
                                onClick = { viewModel.updateConfig { it.copy(permNotifications = !it.permNotifications) } },
                                label = { Text("Notifications") },
                                modifier = Modifier.testTag("perm_notifications_chip")
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    ExpandableHeaderRow(
                        title = "User-Agent & Custom JS Injection",
                        expanded = showAdvancedWebView,
                        onClick = { showAdvancedWebView = !showAdvancedWebView },
                        tag = "toggle_advanced_webview"
                    )
                    AnimatedVisibility(visible = showAdvancedWebView) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = config.customUserAgent,
                                onValueChange = { v -> viewModel.updateConfig { it.copy(customUserAgent = v) } },
                                label = { Text("Custom User-Agent (Optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = config.customJsInjection,
                                onValueChange = { v -> viewModel.updateConfig { it.copy(customJsInjection = v) } },
                                label = { Text("Inject JavaScript on Page Finish (Optional)") },
                                minLines = 2,
                                maxLines = 5,
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = config.deepLinkScheme,
                                onValueChange = { v -> viewModel.updateConfig { it.copy(deepLinkScheme = v) } },
                                label = { Text("Deep link scheme (optional, e.g. myapp)") },
                                supportingText = { Text("Opens your app from links like myapp://open?url=https://example.com") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("deep_link_scheme_input")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Receive shared text/links (share target)", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "Your app appears in the Android share sheet",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = config.enableShareTarget,
                                    onCheckedChange = { v -> viewModel.updateConfig { it.copy(enableShareTarget = v) } },
                                    modifier = Modifier.testTag("share_target_switch")
                                )
                            }
                            Text(
                                "Deep link & share target apply to generated shell apps (URL/HTML/web ZIP), not native ZIP projects.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // 4. Signing, AdMob & GitHub Release Build
        item {
            ForgeSectionCard(
                title = if (isNativeProject) "4. Signing & Native Release Build" else "4. Signing, AdMob & Release Build",
                subtitle = "Compiles via GitHub Actions and publishes to GitHub Releases"
            ) {
                ExpandableHeaderRow(
                    title = "Keystore & App Signing (${config.signingMode.label})",
                    icon = Icons.Rounded.Key,
                    expanded = showSigningSettings,
                    onClick = { showSigningSettings = !showSigningSettings },
                    tag = "toggle_signing_section"
                )

                AnimatedVisibility(visible = showSigningSettings) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SigningMode.entries.forEach { mode ->
                            val selected = config.signingMode == mode
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { viewModel.setSigningMode(mode) }
                                    .testTag("signing_${mode.name.lowercase()}"),
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(mode.label, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        mode.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (config.signingMode == SigningMode.CUSTOM_KEYSTORE) {
                            OutlinedButton(
                                onClick = { keystorePickerLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pick_keystore_button")
                            ) {
                                Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    if (config.keystoreFileName.isNotBlank()) {
                                        "Keystore: ${config.keystoreFileName}"
                                    } else {
                                        "Select .jks / .keystore File"
                                    }
                                )
                            }
                        }

                        if (config.signingMode != SigningMode.GITHUB_SECRETS) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = config.keystoreAlias,
                                    onValueChange = { v -> viewModel.updateConfig { it.copy(keystoreAlias = v) } },
                                    label = { Text("Key Alias") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = config.keystoreStorePass,
                                    onValueChange = { v -> viewModel.updateConfig { it.copy(keystoreStorePass = v, keystoreKeyPass = v) } },
                                    label = { Text("Password") },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                if (!isNativeProject) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    ExpandableHeaderRow(
                        title = "AdMob Monetization (Optional)",
                        icon = Icons.Rounded.Settings,
                        expanded = showMonetization,
                        onClick = { showMonetization = !showMonetization },
                        tag = "toggle_admob_section"
                    )

                    AnimatedVisibility(visible = showMonetization) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = config.admobAppId,
                                onValueChange = { v -> viewModel.updateConfig { it.copy(admobAppId = v) } },
                                label = { Text("AdMob App ID") },
                                placeholder = { Text("ca-app-pub-xxxxxxxxxxxxxxxx~yyyyyyyyyy") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("admob_app_id_input")
                            )
                            OutlinedTextField(
                                value = config.admobBannerId,
                                onValueChange = { v -> viewModel.updateConfig { it.copy(admobBannerId = v) } },
                                label = { Text("Banner Ad Unit ID") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("admob_banner_id_input")
                            )
                            OutlinedTextField(
                                value = config.admobInterstitialId,
                                onValueChange = { v -> viewModel.updateConfig { it.copy(admobInterstitialId = v) } },
                                label = { Text("Interstitial Ad Unit ID") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("admob_interstitial_id_input")
                            )
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                BuildTarget.entries.forEach { target ->
                    val selected = config.buildTarget == target
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { viewModel.setBuildTarget(target) }
                            .testTag("build_target_${target.name.lowercase()}"),
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (selected) ForgeIndigo else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = target.label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = target.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = config.releaseTag,
                    onValueChange = { v -> viewModel.updateConfig { it.copy(releaseTag = v) } },
                    label = { Text("Release Tag Prefix") },
                    placeholder = { Text("v1.0.0") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("release_tag_input")
                )

                Spacer(modifier = Modifier.height(8.dp))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (githubUser == null) {
                                showQuickConnectDialog = true
                            } else {
                                onNavigateToGitHub()
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Target GitHub Repository",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = activeRepo.ifBlank {
                                    if (githubUser != null) {
                                        "Auto-create ${githubUser.login}/xdai-${config.safeSlug}"
                                    } else {
                                        "Tap to connect GitHub account"
                                    }
                                },
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        TextButton(
                            onClick = {
                                if (githubUser == null) {
                                    showQuickConnectDialog = true
                                } else {
                                    onNavigateToGitHub()
                                }
                            }
                        ) {
                            Text(if (githubUser == null) "Connect" else "Change")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                if (isNativeProject) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ForgeEmeraldContainer,
                        border = BorderStroke(1.dp, ForgeEmerald.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (config.zipHasPrebuiltApk) {
                                "Pre-built APK found inside archive! Tap Instant Auto-Sign below for an offline signed APK, or compile full native source via GitHub Cloud Release."
                            } else {
                                "Native Kotlin/Compose Gradle source ready. Tap below to compile your native Android project with SDK 36.1 & auto-signing directly into a downloadable Release APK & AAB."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = ForgeEmerald,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                Button(
                    onClick = {
                        if (isNativeProject && !config.zipHasPrebuiltApk) {
                            if (customBuildServerUrl.isNotBlank()) {
                                viewModel.compileOnCustomBuildServer()
                            } else {
                                showNativeInstantDialog = true
                            }
                        } else {
                            viewModel.buildInstantApk()
                        }
                    },
                    enabled = !isBuildingInstantApk && !isCompilingCustomServer,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isNativeProject && !config.zipHasPrebuiltApk && customBuildServerUrl.isBlank()) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        contentColor = if (isNativeProject && !config.zipHasPrebuiltApk && customBuildServerUrl.isBlank()) {
                            MaterialTheme.colorScheme.onSecondary
                        } else {
                            MaterialTheme.colorScheme.onPrimary
                        }
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("build_instant_apk_button")
                ) {
                    if (isBuildingInstantApk || isCompilingCustomServer) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (isCompilingCustomServer) {
                                customServerStatus.ifBlank { "Compiling on Linux Server..." }
                            } else {
                                "Generating Signed APK..."
                            },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Icon(Icons.Rounded.Android, contentDescription = null)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = when {
                                isNativeProject && config.zipHasPrebuiltApk ->
                                    "Instant Auto-Sign Prebuilt APK (No GitHub)"
                                isNativeProject && customBuildServerUrl.isNotBlank() ->
                                    "Build Native APK on Linux Server (No GitHub)"
                                else ->
                                    "Generate Instant APK (No GitHub)"
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                if (isNativeProject) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { showRemoteCloudBuilder = true },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("open_remote_cloud_builder_button")
                    ) {
                        Icon(Icons.Rounded.Dns, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Own Linux Build Server (No GitHub)")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = {
                        if (githubUser == null) {
                            showQuickConnectDialog = true
                        } else {
                            viewModel.startGitHubApkBuild()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isNativeProject && !config.zipHasPrebuiltApk) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                        contentColor = if (isNativeProject && !config.zipHasPrebuiltApk) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSecondary
                        }
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("build_apk_on_github_button")
                ) {
                    Icon(Icons.Rounded.RocketLaunch, contentDescription = null)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = when {
                            githubUser == null && isNativeProject ->
                                "Connect GitHub & Build Native APK"
                            githubUser == null ->
                                "Connect GitHub for Cloud Release"
                            isNativeProject ->
                                "Build Native Auto-Signed APK (GitHub Release)"
                            else ->
                                "Build APK & Publish GitHub Release"
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { showYaml = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("view_workflow_yaml_button")
                    ) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Workflow YAML")
                    }
                    OutlinedButton(
                        onClick = { exportZipLauncher.launch("${config.safeSlug}-android.zip") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_zip_button")
                    ) {
                        Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Export ZIP")
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }

    if (showPreview) {
        WebPreviewDialog(
            config = config,
            onDismiss = { showPreview = false }
        )
    }

    if (showYaml) {
        WorkflowYamlDialog(
            yaml = viewModel.getPreviewWorkflowYaml(),
            onDismiss = { showYaml = false }
        )
    }

    if (showQuickConnectDialog) {
        QuickConnectGitHubDialog(
            isConnecting = isConnectingGitHub,
            error = githubError,
            onOpenTokenPage = {
                val url = "https://github.com/settings/tokens/new?scopes=repo,workflow&description=XDAIStudio"
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            },
            onConnectAndBuild = { token ->
                showQuickConnectDialog = false
                viewModel.connectGitHubAndStartBuild(token)
            },
            onOpenAccountTab = {
                showQuickConnectDialog = false
                onNavigateToGitHub()
            },
            onDismiss = { showQuickConnectDialog = false }
        )
    }

    if (showNativeInstantDialog) {
        NativeSourceInstantGuideDialog(
            zipFileName = config.zipFileName.ifBlank { "project.zip" },
            isGitHubConnected = githubUser != null,
            onOpenRemoteCloudBuilder = {
                showNativeInstantDialog = false
                showRemoteCloudBuilder = true
            },
            onBuildViaCloud = {
                showNativeInstantDialog = false
                if (githubUser == null) {
                    showQuickConnectDialog = true
                } else {
                    viewModel.startGitHubApkBuild()
                }
            },
            onExportGradleZip = {
                showNativeInstantDialog = false
                exportZipLauncher.launch("${config.safeSlug}-android.zip")
            },
            onDismiss = { showNativeInstantDialog = false }
        )
    }

    if (showTemplatePicker) {
        HtmlTemplatePickerDialog(
            onPick = { template ->
                viewModel.updateHtmlContent(template)
                showTemplatePicker = false
            },
            onDismiss = { showTemplatePicker = false }
        )
    }

    if (showIconGenerator) {
        IconGeneratorDialog(
            initialLetter = config.appName.trim().take(1),
            onIconReady = { uri ->
                viewModel.setAppIconUri(uri)
                showIconGenerator = false
            },
            onDismiss = { showIconGenerator = false }
        )
    }

    if (showRemoteCloudBuilder) {
        RemoteCloudBuilderDialog(
            config = config,
            savedServerUrl = customBuildServerUrl,
            savedServerKey = customBuildServerKey,
            isCompilingCustomServer = isCompilingCustomServer,
            customServerStatus = customServerStatus,
            onSaveCustomServer = { url, key -> viewModel.saveCustomBuildServer(url, key) },
            onTestCustomServer = { url, key -> viewModel.testCustomBuildServer(url, key) },
            onCompileOnCustomServer = { url, key -> viewModel.compileOnCustomBuildServer(url, key) },
            onExportServerKit = { exportServerKitLauncher.launch("xdai-linux-build-server.zip") },
            onDismiss = { showRemoteCloudBuilder = false }
        )
    }
}

@Composable
private fun NativeSourceInstantGuideDialog(
    zipFileName: String,
    isGitHubConnected: Boolean,
    onOpenRemoteCloudBuilder: () -> Unit,
    onBuildViaCloud: () -> Unit,
    onExportGradleZip: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compile Native Kotlin Source") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "$zipFileName is a Kotlin/Jetpack Compose Gradle project. Choose how you want to compile it into a signed APK:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Button(
                    onClick = onOpenRemoteCloudBuilder,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("native_dialog_remote_cloud_btn")
                ) {
                    Icon(Icons.Rounded.Dns, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Own Linux Build Server (No GitHub)")
                }
                Text(
                    text = "Connect your own Linux Docker build server to compile $zipFileName into a signed native APK, or export the ready Gradle ZIP.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = onExportGradleZip,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export Ready Gradle ZIP (Offline)")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onBuildViaCloud,
                modifier = Modifier.testTag("native_dialog_cloud_build_button")
            ) {
                Icon(Icons.Rounded.RocketLaunch, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isGitHubConnected) "Build on GitHub" else "Connect GitHub")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun QuickConnectGitHubDialog(
    isConnecting: Boolean,
    error: String?,
    onOpenTokenPage: () -> Unit,
    onConnectAndBuild: (String) -> Unit,
    onOpenAccountTab: () -> Unit,
    onDismiss: () -> Unit
) {
    var tokenInput by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connect GitHub Cloud Compiler") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Paste a GitHub Personal Access Token (repo + workflow scopes) to compile and publish your signed APK to GitHub Releases.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text("GitHub PAT (ghp_...)") },
                    singleLine = true,
                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showToken = !showToken }) {
                            Icon(
                                imageVector = if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Toggle token visibility"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_github_token_input")
                )
                if (!error.isNullOrBlank()) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenTokenPage,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Get Token")
                    }
                    TextButton(
                        onClick = onOpenAccountTab,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Account Tab")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = tokenInput.trim().isNotEmpty() && !isConnecting,
                onClick = { onConnectAndBuild(tokenInput) },
                modifier = Modifier.testTag("quick_connect_build_button")
            ) {
                if (isConnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Connect & Build APK")
                }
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
private fun ExpandableHeaderRow(
    title: String,
    expanded: Boolean,
    onClick: () -> Unit,
    tag: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall
            )
        }
        Icon(
            if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = "Toggle $title"
        )
    }
}

@Composable
private fun EngineSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}


/** Returns an inline error message for an invalid website URL, or null if OK. */
private fun validatePackageName(raw: String): String? {
    val value = raw.trim()
    if (value.isBlank()) return "Package name is required"
    if (value != raw) return "Remove spaces at the start or end"
    val parts = value.split(".")
    if (parts.size < 2) return "Use at least two parts, e.g. com.example.myapp"
    val segment = Regex("[a-z][a-z0-9_]*")
    if (parts.any { !segment.matches(it) }) {
        return "Each part must start with a lowercase letter (a-z, 0-9, _ only)"
    }
    return null
}

private fun bumpPatchVersion(raw: String): String {
    val parts = raw.trim().split(".").map { it.filter { c -> c.isDigit() }.toIntOrNull() }
    return if (parts.size >= 3 && parts.all { it != null }) {
        "${parts[0]}.${parts[1]}.${(parts[2] ?: 0) + 1}"
    } else if (parts.size == 2 && parts.all { it != null }) {
        "${parts[0]}.${parts[1]}.1"
    } else {
        "1.0.1"
    }
}

private fun validateWebsiteUrl(raw: String): String? {
    val url = raw.trim()
    if (url.isBlank()) return "Enter your website URL, e.g. https://yourdomain.com"
    if (url.any { it.isWhitespace() }) return "URL cannot contain spaces."
    val parsed = runCatching { URL(url) }.getOrNull()
        ?: return "Invalid URL. Start with https:// — e.g. https://yourdomain.com"
    if (parsed.protocol != "http" && parsed.protocol != "https") {
        return "URL must start with http:// or https://"
    }
    val host = parsed.host.orEmpty()
    if (host.isBlank()) return "Invalid URL — no website address found."
    if (host != "localhost" && !host.contains('.')) {
        return "Invalid website address — e.g. https://yourdomain.com"
    }
    if (host.startsWith(".") || host.endsWith(".") || host.contains("..")) {
        return "Invalid website address."
    }
    return null
}

private data class SiteInfo(val title: String, val iconFile: File?)

/**
 * Downloads the page (size-capped) and extracts its <title> plus a usable
 * favicon / apple-touch-icon / PWA manifest icon. Returns null on any
 * network/parse failure so the UI can fail gracefully offline.
 */
private suspend fun fetchSiteInfo(
    context: android.content.Context,
    rawUrl: String
): SiteInfo? = withContext(Dispatchers.IO) {
    runCatching {
        val pageUrl = rawUrl.trim()
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        fun getText(url: String, maxBytes: Int): Pair<String, String>? {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Android) XD-AI-Studio")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body ?: return null
                val bytes = body.byteStream().use { input ->
                    val buffer = ByteArray(maxBytes)
                    var total = 0
                    while (total < maxBytes) {
                        val read = input.read(buffer, total, maxBytes - total)
                        if (read < 0) break
                        total += read
                    }
                    buffer.copyOf(total)
                }
                val finalUrl = response.request.url.toString()
                return finalUrl to bytes.toString(Charsets.UTF_8)
            }
        }

        val (finalUrl, html) = getText(pageUrl, 512 * 1024) ?: return@runCatching null
        val base = URL(finalUrl)

        val title = Regex(
            "(?is)<title[^>]*>(.*?)</title>"
        ).find(html)?.groupValues?.get(1)
            ?.replace(Regex("<[^>]+>"), " ")
            ?.let { decodeHtmlEntities(it) }
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            .orEmpty()

        // Candidate icon URLs, best first: apple-touch-icon, PNG favicons,
        // PWA manifest icons, then /favicon.ico as a last resort.
        val iconCandidates = mutableListOf<String>()
        val linkTags = Regex("(?is)<link\\b[^>]*>").findAll(html).map { it.value }
        var manifestUrl: String? = null
        for (tag in linkTags) {
            val rel = Regex("(?i)rel\\s*=\\s*[\"']([^\"']*)[\"']")
                .find(tag)?.groupValues?.get(1)?.lowercase().orEmpty()
            val href = Regex("(?i)href\\s*=\\s*[\"']([^\"']*)[\"']")
                .find(tag)?.groupValues?.get(1)?.trim().orEmpty()
            if (href.isBlank()) continue
            val resolved = runCatching { URL(base, href).toString() }.getOrNull()
                ?: continue
            when {
                rel.contains("apple-touch-icon") -> iconCandidates.add(0, resolved)
                rel.contains("manifest") -> manifestUrl = resolved
                rel.contains("icon") -> {
                    if (resolved.lowercase().endsWith(".png")) {
                        iconCandidates.add(resolved)
                    }
                }
            }
        }
        if (manifestUrl != null) {
            val manifestJson = getText(manifestUrl, 128 * 1024)?.second
            if (manifestJson != null) {
                runCatching {
                    val icons = JSONObject(manifestJson).optJSONArray("icons")
                    var bestSrc: String? = null
                    var bestSize = 0
                    if (icons != null) {
                        for (i in 0 until icons.length()) {
                            val icon = icons.optJSONObject(i) ?: continue
                            val src = icon.optString("src").trim()
                            if (src.isBlank()) continue
                            val type = icon.optString("type").lowercase()
                            if (type.isNotBlank() && !type.contains("png")) continue
                            val size = icon.optString("sizes")
                                .substringBefore('x').trim().toIntOrNull() ?: 0
                            if (size >= bestSize) {
                                bestSize = size
                                bestSrc = src
                            }
                        }
                    }
                    if (bestSrc != null) {
                        runCatching { URL(URL(manifestUrl), bestSrc).toString() }
                            .getOrNull()?.let { iconCandidates.add(0, it) }
                    }
                }
            }
        }
        iconCandidates.add(URL(base, "/favicon.ico").toString())

        var iconFile: File? = null
        for (candidate in iconCandidates.distinct()) {
            val downloaded = runCatching {
                val request = Request.Builder()
                    .url(candidate)
                    .header("User-Agent", "Mozilla/5.0 (Android) XD-AI-Studio")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val body = response.body ?: return@use null
                    if (body.contentLength() > 2 * 1024 * 1024) return@use null
                    val bytes = body.bytes()
                    if (bytes.isEmpty() || bytes.size > 2 * 1024 * 1024) {
                        return@use null
                    }
                    // Only offer icons Android can actually decode (PNG/JPEG/WebP).
                    val options = android.graphics.BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                    }
                    android.graphics.BitmapFactory.decodeByteArray(
                        bytes, 0, bytes.size, options
                    )
                    if (options.outWidth <= 0 || options.outHeight <= 0) {
                        return@use null
                    }
                    val dir = File(context.filesDir, "workspace/site-icons")
                    dir.mkdirs()
                    val file = File(
                        dir,
                        "site_icon_${System.currentTimeMillis()}.png"
                    )
                    file.writeBytes(bytes)
                    file
                }
            }.getOrNull()
            if (downloaded != null) {
                iconFile = downloaded
                break
            }
        }

        SiteInfo(title = title, iconFile = iconFile)
    }.getOrNull()
}

private fun decodeHtmlEntities(text: String): String {
    var result = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
    result = Regex("&#(\\d+);").replace(result) { match ->
        val code = match.groupValues[1].toIntOrNull()
        if (code != null && code in 32..0x10FFFF) {
            String(Character.toChars(code))
        } else {
            match.value
        }
    }
    return result
}
