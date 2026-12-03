package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.example.data.remote.AppetizePreview
import com.example.data.remote.AppetizeTokenStore
import kotlinx.coroutines.launch
import java.io.File

private data class PreviewDevice(val id: String, val label: String)

private val PREVIEW_DEVICES = listOf(
    PreviewDevice("pixel7", "Pixel 7"),
    PreviewDevice("pixel8", "Pixel 8"),
    PreviewDevice("galaxyS23", "Galaxy S23")
)

/**
 * Live cloud-emulator preview of a built APK, embedded in-app.
 *
 * Optional feature: needs the user's own free appetize.io API token.
 * The APK is uploaded to appetize.io and runs in their cloud emulator;
 * the preview can also be shared as a link anyone can open.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AppetizePreviewDialog(
    apkFile: File,
    appName: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokenStore = remember { AppetizeTokenStore(context) }

    var savedToken by remember { mutableStateOf(tokenStore.getToken()) }
    var tokenInput by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var editingToken by remember { mutableStateOf(savedToken.isBlank()) }
    var isUploading by remember { mutableStateOf(false) }
    var publicKey by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf("") }
    var selectedDevice by remember { mutableStateOf(PREVIEW_DEVICES.first().id) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadedEmbedUrl by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                loadUrl("about:blank")
                removeAllViews()
                destroy()
            }
            webViewRef = null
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
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Live Preview",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$appName • cloud Android emulator",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_live_preview_btn")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close live preview")
                    }
                }

                if (publicKey.isBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "OPTIONAL: This token is only for live preview. " +
                                    "Every other feature of the app works without it.",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }

                        Text(
                            text = "Run this APK in a real cloud Android emulator, " +
                                "right here in the app — no install needed. " +
                                "This optional feature uses your own free appetize.io " +
                                "account: create one at appetize.io, copy the API token " +
                                "from your account settings, and paste it below. " +
                                "The APK is uploaded to appetize.io for the preview.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://appetize.io")
                                        )
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("get_appetize_token_link")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Get free token")
                        }

                        if (editingToken) {
                            OutlinedTextField(
                                value = tokenInput,
                                onValueChange = { tokenInput = it },
                                label = { Text("appetize.io API token (optional)") },
                                singleLine = true,
                                visualTransformation = if (showToken) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("appetize_token_input")
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { showToken = !showToken },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (showToken) "Hide token" else "Show token")
                                }
                                Button(
                                    onClick = {
                                        tokenStore.saveToken(tokenInput)
                                        savedToken = tokenStore.getToken()
                                        tokenInput = ""
                                        editingToken = false
                                        errorMessage = ""
                                    },
                                    enabled = tokenInput.isNotBlank(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("save_appetize_token_btn")
                                ) {
                                    Text("Save token")
                                }
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Token saved on this device.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = {
                                        tokenStore.clearToken()
                                        savedToken = ""
                                        editingToken = true
                                    },
                                    modifier = Modifier.testTag("change_appetize_token_btn")
                                ) {
                                    Text("Change")
                                }
                            }
                        }

                        if (errorMessage.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        if (isUploading) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = "Uploading ${apkFile.name} " +
                                        "(${formatFileSize(apkFile.length())}) to the " +
                                        "cloud emulator…",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        Button(
                            onClick = {
                                isUploading = true
                                errorMessage = ""
                                scope.launch {
                                    AppetizePreview.uploadApk(savedToken, apkFile)
                                        .onSuccess { key -> publicKey = key }
                                        .onFailure { err ->
                                            errorMessage = err.localizedMessage
                                                ?: "Upload failed. Check your connection and token."
                                        }
                                    isUploading = false
                                }
                            },
                            enabled = savedToken.isNotBlank() && !isUploading,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("upload_live_preview_btn")
                        ) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Upload & Start Live Preview")
                        }
                    }
                } else {
                    // Device selector
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PREVIEW_DEVICES.forEach { device ->
                            FilterChip(
                                selected = selectedDevice == device.id,
                                onClick = { selectedDevice = device.id },
                                label = { Text(device.label) },
                                modifier = Modifier.testTag("preview_device_${device.id}")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    val embedUrl = AppetizePreview.embedUrl(publicKey, selectedDevice)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    webViewRef = this
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.loadWithOverviewMode = true
                                    settings.useWideViewPort = true
                                    settings.mediaPlaybackRequiresUserGesture = false
                                    webViewClient = WebViewClient()
                                    webChromeClient = WebChromeClient()
                                    loadedEmbedUrl = embedUrl
                                    loadUrl(embedUrl)
                                }
                            },
                            update = { webView ->
                                if (loadedEmbedUrl != embedUrl) {
                                    loadedEmbedUrl = embedUrl
                                    webView.loadUrl(embedUrl)
                                }
                            }
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(
                                        Intent.EXTRA_SUBJECT,
                                        "$appName — live preview"
                                    )
                                    putExtra(
                                        Intent.EXTRA_TEXT,
                                        "Try $appName in your browser: " +
                                            AppetizePreview.appUrl(publicKey)
                                    )
                                }
                                context.startActivity(
                                    Intent.createChooser(shareIntent, "Share preview link")
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("share_live_preview_btn")
                        ) {
                            Icon(
                                Icons.Rounded.Share,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Share link")
                        }
                        Button(
                            onClick = {
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse(AppetizePreview.appUrl(publicKey))
                                    )
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_live_preview_browser_btn")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open in browser")
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Tap the emulator to interact with your app.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
