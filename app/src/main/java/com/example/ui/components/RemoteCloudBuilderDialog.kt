package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.example.data.model.AppBuildConfig
import com.example.data.model.SourceType
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.ForgeEmeraldContainer
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private enum class CloudBuilderTab {
    POODTV_WEB,
    CUSTOM_SERVER
}

const val POODTV_BUILDER_URL = "https://apkbuilder.poodtv.com/ai-builder"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RemoteCloudBuilderDialog(
    config: AppBuildConfig,
    savedServerUrl: String,
    savedServerKey: String,
    isCompilingCustomServer: Boolean,
    customServerStatus: String,
    onSaveCustomServer: (String, String) -> Unit,
    onTestCustomServer: (String, String) -> Unit,
    onCompileOnCustomServer: (String, String) -> Unit,
    onExportServerKit: () -> Unit,
    onCaptureCloudWebApk: (url: String, cookies: String?, userAgent: String?, fileName: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeTab by remember {
        mutableStateOf(
            if (savedServerUrl.isNotBlank()) CloudBuilderTab.CUSTOM_SERVER else CloudBuilderTab.POODTV_WEB
        )
    }
    var pageProgress by remember { mutableIntStateOf(0) }
    var currentPageUrl by remember { mutableStateOf(POODTV_BUILDER_URL) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val hasLoadedZip = config.sourceType == SourceType.PROJECT_ZIP && config.zipFileUriString.isNotBlank()
    var autoAttachZip by remember(hasLoadedZip) { mutableStateOf(hasLoadedZip) }
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    var serverUrlInput by remember(savedServerUrl) { mutableStateOf(savedServerUrl) }
    var serverKeyInput by remember(savedServerKey) { mutableStateOf(savedServerKey) }
    var showApiKey by remember { mutableStateOf(false) }

    val manualFileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val cb = pendingFileCallback
        pendingFileCallback = null
        if (cb != null) {
            cb.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Remote Cloud Compiler (No GitHub)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (activeTab == CloudBuilderTab.POODTV_WEB) currentPageUrl else "Custom Linux Gradle Server API",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (activeTab == CloudBuilderTab.POODTV_WEB) {
                        IconButton(
                            onClick = { if (webViewRef?.canGoBack() == true) webViewRef?.goBack() },
                            modifier = Modifier.testTag("cloud_web_back_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                        IconButton(
                            onClick = { webViewRef?.reload() },
                            modifier = Modifier.testTag("cloud_web_reload_btn")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Reload")
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_cloud_builder_btn")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close cloud compiler")
                    }
                }

                // Mode Switcher
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { activeTab = CloudBuilderTab.POODTV_WEB }
                            .testTag("cloud_tab_poodtv"),
                        shape = RoundedCornerShape(12.dp),
                        color = if (activeTab == CloudBuilderTab.POODTV_WEB) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        border = BorderStroke(
                            1.dp,
                            if (activeTab == CloudBuilderTab.POODTV_WEB) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("apkbuilder Cloud", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { activeTab = CloudBuilderTab.CUSTOM_SERVER }
                            .testTag("cloud_tab_custom_server"),
                        shape = RoundedCornerShape(12.dp),
                        color = if (activeTab == CloudBuilderTab.CUSTOM_SERVER) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        border = BorderStroke(
                            1.dp,
                            if (activeTab == CloudBuilderTab.CUSTOM_SERVER) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Rounded.Dns, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Own Linux Server", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                }

                if (activeTab == CloudBuilderTab.POODTV_WEB) {
                    if (hasLoadedZip) {
                        Surface(
                            color = ForgeEmeraldContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        Icons.Rounded.AttachFile,
                                        contentDescription = null,
                                        tint = ForgeEmerald,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Auto-attach ${config.zipFileName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ForgeEmerald,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Switch(
                                    checked = autoAttachZip,
                                    onCheckedChange = { autoAttachZip = it },
                                    modifier = Modifier.testTag("auto_attach_zip_switch")
                                )
                            }
                        }
                    }

                    if (pageProgress in 1..99) {
                        LinearProgressIndicator(
                            progress = { pageProgress / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                        )
                    }

                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        factory = { ctx ->
                            CookieManager.getInstance().apply {
                                setAcceptCookie(true)
                            }
                            WebView(ctx).apply {
                                webViewRef = this
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = true
                                settings.allowContentAccess = true
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                settings.loadWithOverviewMode = true
                                settings.useWideViewPort = true

                                setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
                                    val guessedName = URLUtil.guessFileName(url, contentDisposition, mimetype)
                                    val cookies = CookieManager.getInstance().getCookie(url)
                                    onCaptureCloudWebApk(url, cookies, userAgent, guessedName)
                                }

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        pageProgress = newProgress
                                    }

                                    override fun onShowFileChooser(
                                        webView: WebView?,
                                        filePathCallback: ValueCallback<Array<Uri>>?,
                                        fileChooserParams: FileChooserParams?
                                    ): Boolean {
                                        if (filePathCallback == null) return false
                                        if (autoAttachZip && hasLoadedZip) {
                                            scope.launch {
                                                val contentUri = withContext(Dispatchers.IO) {
                                                    prepareUploadContentUri(ctx, config.zipFileUriString, config.zipFileName)
                                                }
                                                if (contentUri != null) {
                                                    filePathCallback.onReceiveValue(arrayOf(contentUri))
                                                } else {
                                                    pendingFileCallback?.onReceiveValue(null)
                                                    pendingFileCallback = filePathCallback
                                                    manualFileChooserLauncher.launch(arrayOf("*/*"))
                                                }
                                            }
                                        } else {
                                            pendingFileCallback?.onReceiveValue(null)
                                            pendingFileCallback = filePathCallback
                                            manualFileChooserLauncher.launch(arrayOf("application/zip", "*/*"))
                                        }
                                        return true
                                    }
                                }

                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        return false
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        if (!url.isNullOrBlank()) currentPageUrl = url
                                    }
                                }

                                loadUrl(POODTV_BUILDER_URL)
                            }
                        }
                    )

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Sign in once -> upload ${config.zipFileName.ifBlank { "your .zip" }} -> tap Download. XD AI Studio captures the compiled .apk directly into Builds!",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(16.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ForgeEmeraldContainer,
                            border = BorderStroke(1.dp, ForgeEmerald.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = ForgeEmerald)
                                    Text(
                                        text = "Self-Hosted Linux Gradle Compiler API",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = ForgeEmerald,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Connect any Ubuntu/Docker server running OpenJDK 21 + Android SDK 36.1. XD AI Studio uploads ${config.zipFileName.ifBlank { "your project ZIP" }} via POST /api/build and saves the signed APK directly to Downloads.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        OutlinedTextField(
                            value = serverUrlInput,
                            onValueChange = { serverUrlInput = it },
                            label = { Text("Build Server URL") },
                            placeholder = { Text("https://my-apk-builder.onrender.com") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_server_url_input")
                        )

                        OutlinedTextField(
                            value = serverKeyInput,
                            onValueChange = { serverKeyInput = it },
                            label = { Text("Bearer API Key (Optional)") },
                            singleLine = true,
                            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                Text(
                                    text = if (showApiKey) "Hide" else "Show",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clickable { showApiKey = !showApiKey }
                                        .padding(horizontal = 8.dp)
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_server_key_input")
                        )

                        if (customServerStatus.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (isCompilingCustomServer) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = ForgeEmerald, modifier = Modifier.size(16.dp))
                                    }
                                    Text(
                                        text = customServerStatus,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = JetBrainsMonoFamily
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onSaveCustomServer(serverUrlInput, serverKeyInput) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_custom_server_btn")
                            ) {
                                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save")
                            }
                            OutlinedButton(
                                onClick = { onTestCustomServer(serverUrlInput, serverKeyInput) },
                                enabled = serverUrlInput.isNotBlank(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("test_custom_server_btn")
                            ) {
                                Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Test Health")
                            }
                        }

                        Button(
                            onClick = { onCompileOnCustomServer(serverUrlInput, serverKeyInput) },
                            enabled = serverUrlInput.isNotBlank() && !isCompilingCustomServer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("compile_custom_server_btn")
                        ) {
                            if (isCompilingCustomServer) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Compiling APK on Linux Server...")
                            } else {
                                Icon(Icons.Rounded.RocketLaunch, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Build APK on Custom Linux Server")
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.background,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = "Don't have a server yet?",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Export XD AI Studio's ready-to-deploy Linux Docker + Node.js Android SDK 36.1 build server kit (Dockerfile + server.js) and host it on Render, Railway, or any VPS.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = onExportServerKit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("export_server_kit_btn")
                                ) {
                                    Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Export Linux Build Server Kit (.zip)")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun prepareUploadContentUri(context: Context, uriString: String, fileName: String): Uri? {
    return runCatching {
        val parsed = Uri.parse(uriString)
        val workspaceDir = File(context.filesDir, "workspace").apply { mkdirs() }
        val cleanName = fileName.ifBlank { "project.zip" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val outFile = File(workspaceDir, cleanName)
        val inputStream = if (parsed.scheme == "file" && parsed.path != null) {
            File(parsed.path!!).inputStream()
        } else {
            context.contentResolver.openInputStream(parsed)
        }
        inputStream?.use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output)
            }
        } ?: return null
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }.getOrNull()
}
