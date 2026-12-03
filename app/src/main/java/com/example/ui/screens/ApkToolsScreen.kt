package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.generator.ApkSigner
import com.example.data.generator.OnDeviceApkBuilder
import com.example.data.local.SettingsDataStore
import com.example.data.remote.RemoteBuildServerClient
import com.example.ui.components.formatFileSize
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** A launcher-icon PNG entry found inside an APK, with its pixel size. */
data class LauncherIconEntry(
    val entryName: String,
    val widthPx: Int,
    val heightPx: Int
)

/**
 * Result of inspecting a picked .apk / .aab file.
 * Only facts read from the file itself.
 */
data class ApkInspection(
    val fileName: String,
    val fileSizeBytes: Long,
    val fileType: String,
    val appLabel: String? = null,
    val packageName: String? = null,
    val versionName: String? = null,
    val versionCode: Long? = null,
    val minSdk: Int? = null,
    val targetSdk: Int? = null,
    val permissions: List<String> = emptyList(),
    val signerSha256: String? = null,
    val zipSummary: List<String> = emptyList(),
    val sizeBreakdown: List<String> = emptyList(),
    val largestEntries: List<String> = emptyList(),
    val assetEntryCount: Int = 0,
    val launcherIcons: List<LauncherIconEntry> = emptyList(),
    val adaptiveIconXmlCount: Int = 0,
    val errorMessage: String? = null
)

private data class SigningIdentityInfo(
    val subject: String,
    val sha256Fingerprint: String,
    val certificatePem: String
)

/**
 * APK / AAB tools dialog.
 *
 * Inspect a file (package, version, SDK levels, permissions, signer, size
 * breakdown), extract its assets, re-sign it with the persistent XD AI Studio
 * signing identity, replace its launcher-icon PNGs, or rename its app label
 * (when the label lives in the manifest string pool) and re-sign — all
 * on-device. AAB to APK conversion runs on the user's own Linux build
 * server when one is configured in Studio; otherwise a ready bundletool
 * GitHub Actions workflow can be shared as a fallback.
 */
@Composable
fun ApkToolsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var inspection by remember { mutableStateOf<ApkInspection?>(null) }
    var compareInspection by remember { mutableStateOf<ApkInspection?>(null) }
    var isComparing by remember { mutableStateOf(false) }
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var pickedIconUri by remember { mutableStateOf<Uri?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var isWorking by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var signingIdentity by remember { mutableStateOf<SigningIdentityInfo?>(null) }
    var renameLabel by remember { mutableStateOf("") }
    var pendingRenameOldLabel by remember { mutableStateOf<String?>(null) }
    var pendingRenameNewLabel by remember { mutableStateOf<String?>(null) }
    val settingsStore = remember { SettingsDataStore(context) }
    val githubToken by settingsStore.githubToken.collectAsState(initial = "")
    val activeRepo by settingsStore.activeRepo.collectAsState(initial = "")
    val buildServerUrl by settingsStore.customBuildServerUrl.collectAsState(initial = "")
    val buildServerKey by settingsStore.customBuildServerKey.collectAsState(initial = "")

    LaunchedEffect(Unit) {
        signingIdentity = withContext(Dispatchers.IO) {
            runCatching { loadSigningIdentity(context) }.getOrNull()
        }
    }

    fun runTool(work: suspend () -> String) {
        if (isWorking) return
        isWorking = true
        statusMessage = null
        scope.launch {
            statusMessage = try {
                withContext(Dispatchers.IO) { work() }
            } catch (e: Exception) {
                "Failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
            }
            isWorking = false
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pickedUri = uri
            isLoading = true
            inspection = null
            compareInspection = null
            statusMessage = null
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    inspectApkOrAab(context, uri)
                }
                inspection = result
                renameLabel = result.appLabel ?: ""
                isLoading = false
            }
        }
    }

    val comparePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isComparing = true
            scope.launch {
                compareInspection = withContext(Dispatchers.IO) {
                    inspectApkOrAab(context, uri)
                }
                isComparing = false
            }
        }
    }

    val extractAssetsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val source = pickedUri
        if (uri != null && source != null) {
            runTool {
                val count = extractAssetsToZip(context, source, uri)
                "Extracted $count asset file(s) to the ZIP you chose."
            }
        }
    }

    val resignLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        val source = pickedUri
        if (uri != null && source != null) {
            runTool {
                val raw = readAllBytes(context, source)
                val resigned = OnDeviceApkBuilder.resignApkWithPersistentKey(context, raw)
                writeAllBytes(context, uri, resigned)
                "Re-signed APK saved (${formatFileSize(resigned.size.toLong())}). " +
                    "It now has the XD AI Studio signer, so it will not update an install signed with the original key."
            }
        }
    }

    val iconSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        val source = pickedUri
        val iconUri = pickedIconUri
        val icons = inspection?.launcherIcons.orEmpty()
        if (uri != null && source != null && iconUri != null) {
            runTool {
                val replaced = replaceLauncherIconAndResign(context, source, iconUri, icons)
                writeAllBytes(context, uri, replaced)
                "Launcher icon replaced in ${icons.size} entr${if (icons.size == 1) "y" else "ies"} and APK re-signed " +
                    "(${formatFileSize(replaced.size.toLong())})."
            }
        }
    }

    val iconPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pickedIconUri = uri
            val base = inspection?.fileName?.substringBeforeLast('.') ?: "app"
            iconSaveLauncher.launch("$base-new-icon.apk")
        }
    }

    val renameLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        val source = pickedUri
        val oldLabel = pendingRenameOldLabel
        val newLabel = pendingRenameNewLabel
        if (uri != null && source != null && oldLabel != null && newLabel != null) {
            runTool {
                val raw = readAllBytes(context, source)
                val renamed = OnDeviceApkBuilder.renameApkLabelAndResign(
                    context, raw, oldLabel, newLabel
                )
                writeAllBytes(context, uri, renamed)
                "Renamed to \"$newLabel\" and re-signed (${formatFileSize(renamed.size.toLong())}). " +
                    "It now has the XD AI Studio signer, so it will not update an install signed with the original key."
            }
        }
    }

    var pendingConvertedApk by remember { mutableStateOf<ByteArray?>(null) }
    val convertedSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        val bytes = pendingConvertedApk
        if (uri != null && bytes != null) {
            runTool {
                writeAllBytes(context, uri, bytes)
                pendingConvertedApk = null
                "Converted universal APK saved (${formatFileSize(bytes.size.toLong())}). " +
                    "It is signed with the debug key by bundletool, so it will not update " +
                    "an install signed with your release key."
            }
        }
    }

    val certExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val identity = signingIdentity
        if (uri != null && identity != null) {
            runTool {
                writeAllBytes(context, uri, identity.certificatePem.toByteArray(Charsets.UTF_8))
                "Signing certificate (PEM) exported. This is the public certificate only — the private key never leaves the app."
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "APK / AAB Tools",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Inspect, extract assets, re-sign, re-icon and rename — on-device",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close APK tools")
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = { pickerLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("apk_tools_pick_button")
                ) {
                    Icon(Icons.Rounded.Android, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pick .apk / .aab File")
                }

                Spacer(modifier = Modifier.height(12.dp))

                when {
                    isLoading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    inspection == null -> {
                        Text(
                            text = "No file picked yet. Pick an APK to inspect it, see its size " +
                                "breakdown, extract assets, re-sign it, or replace its launcher icon.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    else -> {
                        val result = inspection!!
                        InspectionRow("File", result.fileName)
                        InspectionRow("Type", result.fileType)
                        if (result.fileSizeBytes > 0L) {
                            InspectionRow("Size", formatFileSize(result.fileSizeBytes))
                        }
                        result.appLabel?.let { InspectionRow("App label", it) }
                        result.packageName?.let { InspectionRow("Package", it, mono = true) }
                        result.versionName?.let { InspectionRow("Version name", it) }
                        result.versionCode?.let { InspectionRow("Version code", it.toString()) }
                        result.minSdk?.let { InspectionRow("Min SDK", it.toString()) }
                        result.targetSdk?.let { InspectionRow("Target SDK", it.toString()) }
                        result.signerSha256?.let { InspectionRow("Signer SHA-256", it, mono = true) }

                        if (result.sizeBreakdown.isNotEmpty()) {
                            SectionTitle("Size breakdown (compressed)")
                            result.sizeBreakdown.forEach { line -> MonoLine(line) }
                        }
                        if (result.largestEntries.isNotEmpty()) {
                            SectionTitle("Largest entries")
                            result.largestEntries.forEach { line -> MonoLine(line) }
                        }
                        if (result.zipSummary.isNotEmpty()) {
                            SectionTitle("Bundle contents")
                            result.zipSummary.forEach { line -> MonoLine("• $line") }
                        }
                        if (result.permissions.isNotEmpty()) {
                            val dangerous = result.permissions.filter { isDangerousPermission(it) }
                            val normal = result.permissions.filterNot { isDangerousPermission(it) }
                            SectionTitle(
                                "Permissions (${result.permissions.size}) — " +
                                    "${dangerous.size} dangerous, ${normal.size} normal/other"
                            )
                            if (dangerous.isNotEmpty()) {
                                Text(
                                    text = "Dangerous (runtime) permissions",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.SemiBold
                                )
                                dangerous.forEach { permission -> MonoLine("• $permission") }
                            }
                            if (normal.isNotEmpty()) {
                                Text(
                                    text = "Normal / other permissions",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ForgeEmerald,
                                    fontWeight = FontWeight.SemiBold
                                )
                                normal.forEach { permission -> MonoLine("• $permission") }
                            }
                        }

                        SectionTitle("Compare & report")
                        OutlinedButton(
                            onClick = { comparePickerLauncher.launch(arrayOf("*/*")) },
                            enabled = !isWorking && !isComparing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("apk_tools_compare_pick_button")
                        ) {
                            Text(
                                if (isComparing) "Inspecting second file…"
                                else "Compare with another APK / AAB"
                            )
                        }
                        compareInspection?.let { other ->
                            Spacer(modifier = Modifier.height(8.dp))
                            buildComparisonLines(result, other).forEach { line ->
                                MonoLine(line)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                val report = buildInspectionReport(result, compareInspection)
                                runCatching {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(
                                            Intent.EXTRA_SUBJECT,
                                            "${result.fileName} inspection report"
                                        )
                                        putExtra(Intent.EXTRA_TEXT, report)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(intent, "Share inspection report")
                                    )
                                }
                            },
                            enabled = !isWorking,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("apk_tools_share_report_button")
                        ) {
                            Text("Share inspection report (text)")
                        }
                        result.errorMessage?.let { message ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        if (result.fileType == "APK" && result.errorMessage == null) {
                            SectionTitle("Tools")
                            OutlinedButton(
                                onClick = {
                                    val base = result.fileName.substringBeforeLast('.')
                                    extractAssetsLauncher.launch("$base-assets.zip")
                                },
                                enabled = !isWorking && result.assetEntryCount > 0,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("apk_tools_extract_assets_button")
                            ) {
                                Text(
                                    if (result.assetEntryCount > 0) {
                                        "Extract assets/ to ZIP (${result.assetEntryCount} files)"
                                    } else {
                                        "Extract assets/ to ZIP (no assets in this APK)"
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    val base = result.fileName.substringBeforeLast('.')
                                    resignLauncher.launch("$base-resigned.apk")
                                },
                                enabled = !isWorking,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("apk_tools_resign_button")
                            ) {
                                Text("Re-sign with XD AI Studio key")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { iconPickerLauncher.launch(arrayOf("image/*")) },
                                enabled = !isWorking && result.launcherIcons.isNotEmpty(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("apk_tools_replace_icon_button")
                            ) {
                                Text(
                                    if (result.launcherIcons.isNotEmpty()) {
                                        "Replace launcher icon + re-sign (${result.launcherIcons.size} PNG entries)"
                                    } else {
                                        "Replace launcher icon (no ic_launcher PNG entries)"
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedTextField(
                                value = renameLabel,
                                onValueChange = { renameLabel = it },
                                label = { Text("New app label") },
                                singleLine = true,
                                enabled = !isWorking && result.appLabel != null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("apk_tools_rename_label_input")
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    pendingRenameOldLabel = result.appLabel
                                    pendingRenameNewLabel = renameLabel.trim()
                                    val base = result.fileName.substringBeforeLast('.')
                                    renameLauncher.launch("$base-renamed.apk")
                                },
                                enabled = !isWorking && result.appLabel != null &&
                                    renameLabel.isNotBlank() &&
                                    renameLabel.trim() != result.appLabel,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("apk_tools_rename_button")
                            ) {
                                Text("Rename app label + re-sign")
                            }
                            Text(
                                text = "Rename rewrites the label in the binary " +
                                    "AndroidManifest.xml. It also works when the label comes " +
                                    "from resources (the common @string/app_name case): the " +
                                    "reference is converted to the new name directly.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                            Text(
                                text = "Icon replacement rewrites ic_launcher*.png entries, including " +
                                    "adaptive-icon foreground PNGs (ic_launcher_foreground.png) when present" +
                                    (if (result.adaptiveIconXmlCount > 0) {
                                        " — this APK has ${result.adaptiveIconXmlCount} adaptive-icon XML entr" +
                                            (if (result.adaptiveIconXmlCount == 1) "y" else "ies") +
                                            "; if its foreground is a vector drawable instead of a PNG, that part cannot be replaced on-device."
                                    } else ".") +
                                    " Re-signed APKs will not update installs signed with the original key.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }

                        if (result.fileType == "AAB") {
                            SectionTitle("AAB tools")
                            Text(
                                text = "AAB → APK conversion needs Google's bundletool, so it runs on " +
                                    "your own Linux build server (the same one used for native builds), " +
                                    "or via the ready GitHub Actions workflow below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            if (buildServerUrl.isBlank()) {
                                Text(
                                    text = "Set your own Linux build server in Studio to convert " +
                                        "AAB→APK here, or share the workflow below.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Button(
                                    onClick = {
                                        val source = pickedUri
                                        if (source != null) {
                                            runTool {
                                                val aabBytes = readAllBytes(context, source)
                                                val converted = RemoteBuildServerClient.convertAabOnServer(
                                                    context = context,
                                                    serverUrl = buildServerUrl,
                                                    apiKey = buildServerKey,
                                                    aabBytes = aabBytes,
                                                    originalFileName = result.fileName,
                                                    onStatus = { message -> statusMessage = message }
                                                )
                                                converted.fold(
                                                    onSuccess = { apk ->
                                                        "Converted AAB to APK on your server: ${apk.fileName} " +
                                                            "(${formatFileSize(apk.fileSizeBytes)}) — ${apk.savedLocationLabel}" +
                                                            if (apk.warnings.isEmpty()) "" else
                                                                "\n" + apk.warnings.joinToString("\n")
                                                    },
                                                    onFailure = { error ->
                                                        "AAB→APK conversion failed: " +
                                                            (error.localizedMessage ?: error.javaClass.simpleName)
                                                    }
                                                )
                                            }
                                        }
                                    },
                                    enabled = !isWorking && pickedUri != null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("apk_tools_convert_aab_server_button")
                                ) {
                                    Text("Convert AAB to APK on my server")
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    val source = pickedUri
                                    if (source != null && !isWorking) {
                                        isWorking = true
                                        statusMessage = null
                                        scope.launch {
                                            try {
                                                val apkBytes = withContext(Dispatchers.IO) {
                                                    val aabBytes = readAllBytes(context, source)
                                                    convertAabViaGitHubActions(
                                                        token = githubToken,
                                                        activeRepoFullName = activeRepo,
                                                        aabBytes = aabBytes,
                                                        onStatus = { message ->
                                                            scope.launch { statusMessage = message }
                                                        }
                                                    )
                                                }
                                                pendingConvertedApk = apkBytes
                                                statusMessage =
                                                    "Conversion finished on GitHub Actions. Choose where to save the APK."
                                                val base = result.fileName
                                                    .substringBeforeLast('.')
                                                    .ifBlank { "app" }
                                                convertedSaveLauncher.launch("$base-universal.apk")
                                            } catch (e: Exception) {
                                                statusMessage = "AAB→APK (GitHub) failed: " +
                                                    (e.localizedMessage ?: e.javaClass.simpleName)
                                            }
                                            isWorking = false
                                        }
                                    }
                                },
                                enabled = !isWorking && pickedUri != null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("apk_tools_convert_aab_github_button")
                            ) {
                                Text("Convert AAB to APK (GitHub)")
                            }
                            Text(
                                text = "One tap: uploads this AAB + a bundletool workflow to your " +
                                    "private builder repo, runs it on GitHub Actions, then downloads " +
                                    "the universal APK. Needs your GitHub token (GitHub tab).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { shareBundletoolWorkflow(context) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("apk_tools_share_bundletool_workflow_button")
                            ) {
                                Text("Share bundletool AAB→APK workflow (YAML)")
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Persistent signing identity card
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "XD AI Studio signing identity",
                            style = MaterialTheme.typography.titleSmall,
                            color = ForgeEmerald,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val identity = signingIdentity
                        if (identity == null) {
                            Text(
                                text = "Loading persistent signing certificate…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            InspectionRow("Subject", identity.subject, mono = true)
                            InspectionRow("SHA-256", identity.sha256Fingerprint, mono = true)
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { certExportLauncher.launch("xd-ai-studio-certificate.pem") },
                                enabled = !isWorking,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("apk_tools_export_cert_button")
                            ) {
                                Text("Export certificate (PEM)")
                            }
                        }
                    }
                }

                if (isWorking) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Working…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                statusMessage?.let { message ->
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Close")
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Spacer(modifier = Modifier.height(10.dp))
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = ForgeEmerald,
        fontWeight = FontWeight.SemiBold
    )
    Spacer(modifier = Modifier.height(4.dp))
}

@Composable
private fun MonoLine(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        fontFamily = JetBrainsMonoFamily,
        modifier = Modifier.padding(vertical = 1.dp)
    )
}

@Composable
private fun InspectionRow(label: String, value: String, mono: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(118.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            fontFamily = if (mono) JetBrainsMonoFamily else null,
            modifier = Modifier.weight(1f)
        )
    }
}

/** Blocking file inspection — call from a background dispatcher. */

/** Android runtime ("dangerous") permissions, by short name. */
private val DANGEROUS_PERMISSION_NAMES = setOf(
    "READ_CALENDAR", "WRITE_CALENDAR", "CAMERA",
    "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS",
    "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION",
    "RECORD_AUDIO", "READ_PHONE_STATE", "CALL_PHONE", "READ_CALL_LOG",
    "WRITE_CALL_LOG", "ADD_VOICEMAIL", "USE_SIP", "PROCESS_OUTGOING_CALLS",
    "ANSWER_PHONE_CALLS", "READ_PHONE_NUMBERS", "ACCEPT_HANDOVER",
    "BODY_SENSORS", "BODY_SENSORS_BACKGROUND", "SEND_SMS", "RECEIVE_SMS",
    "READ_SMS", "RECEIVE_WAP_PUSH", "RECEIVE_MMS", "READ_EXTERNAL_STORAGE",
    "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO",
    "READ_MEDIA_AUDIO", "READ_MEDIA_VISUAL_USER_SELECTED",
    "ACCESS_MEDIA_LOCATION", "POST_NOTIFICATIONS", "NEARBY_WIFI_DEVICES",
    "BLUETOOTH_SCAN", "BLUETOOTH_CONNECT", "BLUETOOTH_ADVERTISE",
    "UWB_RANGING", "ACTIVITY_RECOGNITION"
)

private fun isDangerousPermission(permission: String): Boolean =
    permission.substringAfterLast('.').uppercase(Locale.US) in DANGEROUS_PERMISSION_NAMES

/** Human-readable diff between two inspections (first vs second file). */
private fun buildComparisonLines(
    first: ApkInspection,
    second: ApkInspection
): List<String> {
    fun row(label: String, a: String?, b: String?): String =
        "$label: ${a ?: "—"}  →  ${b ?: "—"}" +
            if (a == b) "  (same)" else "  (changed)"
    val lines = mutableListOf<String>()
    lines += "Comparing ${first.fileName} → ${second.fileName}"
    lines += row("Package", first.packageName, second.packageName)
    lines += row("App label", first.appLabel, second.appLabel)
    lines += row(
        "Version",
        listOfNotNull(first.versionName, first.versionCode?.let { "($it)" })
            .joinToString(" ").ifBlank { null },
        listOfNotNull(second.versionName, second.versionCode?.let { "($it)" })
            .joinToString(" ").ifBlank { null }
    )
    val sizeDelta = second.fileSizeBytes - first.fileSizeBytes
    lines += "Size: ${formatFileSize(first.fileSizeBytes)} → " +
        "${formatFileSize(second.fileSizeBytes)} (" +
        (if (sizeDelta >= 0) "+" else "-") +
        "${formatFileSize(kotlin.math.abs(sizeDelta))})"
    lines += row("Min SDK", first.minSdk?.toString(), second.minSdk?.toString())
    lines += row("Target SDK", first.targetSdk?.toString(), second.targetSdk?.toString())
    lines += if (first.signerSha256 != null && first.signerSha256 == second.signerSha256) {
        "Signer: same certificate (updates can install over each other)"
    } else {
        "Signer: DIFFERENT certificate (will not update over the other)"
    }
    val added = second.permissions.toSet() - first.permissions.toSet()
    val removed = first.permissions.toSet() - second.permissions.toSet()
    lines += "Permissions: ${first.permissions.size} → ${second.permissions.size}"
    added.sorted().forEach { lines += "  + $it" }
    removed.sorted().forEach { lines += "  - $it" }
    if (added.isEmpty() && removed.isEmpty()) lines += "  (permission set unchanged)"
    return lines
}

/** Plain-text inspection report for sharing. */
private fun buildInspectionReport(
    result: ApkInspection,
    compare: ApkInspection?
): String = buildString {
    appendLine("APK / AAB inspection report")
    appendLine("File: ${result.fileName} (${result.fileType})")
    if (result.fileSizeBytes > 0L) appendLine("Size: ${formatFileSize(result.fileSizeBytes)}")
    result.appLabel?.let { appendLine("App label: $it") }
    result.packageName?.let { appendLine("Package: $it") }
    result.versionName?.let { appendLine("Version name: $it") }
    result.versionCode?.let { appendLine("Version code: $it") }
    result.minSdk?.let { appendLine("Min SDK: $it") }
    result.targetSdk?.let { appendLine("Target SDK: $it") }
    result.signerSha256?.let { appendLine("Signer SHA-256: $it") }
    if (result.sizeBreakdown.isNotEmpty()) {
        appendLine()
        appendLine("Size breakdown (compressed):")
        result.sizeBreakdown.forEach { appendLine("  $it") }
    }
    if (result.largestEntries.isNotEmpty()) {
        appendLine()
        appendLine("Largest entries:")
        result.largestEntries.forEach { appendLine("  $it") }
    }
    if (result.zipSummary.isNotEmpty()) {
        appendLine()
        appendLine("Bundle contents:")
        result.zipSummary.forEach { appendLine("  $it") }
    }
    if (result.permissions.isNotEmpty()) {
        val dangerous = result.permissions.filter { isDangerousPermission(it) }
        val normal = result.permissions.filterNot { isDangerousPermission(it) }
        appendLine()
        appendLine(
            "Permissions (${result.permissions.size}): " +
                "${dangerous.size} dangerous, ${normal.size} normal/other"
        )
        dangerous.forEach { appendLine("  [dangerous] $it") }
        normal.forEach { appendLine("  [normal] $it") }
    }
    result.errorMessage?.let {
        appendLine()
        appendLine("Error: $it")
    }
    if (compare != null) {
        appendLine()
        buildComparisonLines(result, compare).forEach { appendLine(it) }
    }
}.trim()

fun inspectApkOrAab(context: Context, uri: Uri): ApkInspection {
    val (displayName, displaySize) = queryDisplayNameAndSize(context, uri)
    val fileName = displayName.ifBlank { uri.lastPathSegment ?: "picked-file" }
    val extension = fileName.substringAfterLast('.', "").lowercase()

    return when (extension) {
        "apk" -> inspectApk(context, uri, fileName, displaySize)
        "aab" -> inspectAab(context, uri, fileName, displaySize)
        else -> ApkInspection(
            fileName = fileName,
            fileSizeBytes = displaySize,
            fileType = if (extension.isBlank()) "Unknown" else extension.uppercase(),
            errorMessage = "Pick an .apk or .aab file to inspect it."
        )
    }
}

private data class ZipEntryInfo(
    val name: String,
    val compressedSize: Long,
    val uncompressedSize: Long
)

private fun readZipEntries(file: File): List<ZipEntryInfo> {
    val entries = mutableListOf<ZipEntryInfo>()
    ZipFile(file).use { zip ->
        val enumeration = zip.entries()
        while (enumeration.hasMoreElements() && entries.size < MAX_ZIP_ENTRIES_SCANNED) {
            val entry = enumeration.nextElement()
            if (!entry.isDirectory) {
                entries += ZipEntryInfo(
                    name = entry.name,
                    compressedSize = entry.compressedSize.coerceAtLeast(0L),
                    uncompressedSize = entry.size.coerceAtLeast(0L)
                )
            }
        }
    }
    return entries
}

private fun sizeCategoryOf(entryName: String): String {
    val name = entryName.trimStart('/')
    // AAB entries are module-prefixed (base/dex/..., base/lib/<abi>/...).
    val unprefixed = if (name.contains("/dex/") || name.contains("/lib/") ||
        name.contains("/assets/") || name.contains("/res/")
    ) {
        name.substringAfter('/')
    } else {
        name
    }
    return when {
        name.startsWith("META-INF/") -> "META-INF (signing)"
        unprefixed.endsWith(".dex") && !unprefixed.contains('/') -> "DEX code"
        unprefixed.startsWith("dex/") && unprefixed.endsWith(".dex") -> "DEX code"
        unprefixed.startsWith("lib/") -> {
            val abi = unprefixed.removePrefix("lib/").substringBefore('/')
            if (abi.isNotBlank()) "Native libs ($abi)" else "Native libs"
        }
        unprefixed.startsWith("assets/") -> "Assets"
        unprefixed.startsWith("res/") || name == "resources.arsc" -> "Resources (res/ + arsc)"
        else -> "Other"
    }
}

private fun buildSizeBreakdown(entries: List<ZipEntryInfo>): Pair<List<String>, List<String>> {
    if (entries.isEmpty()) return emptyList<String>() to emptyList()
    val totalCompressed = entries.sumOf { it.compressedSize }.coerceAtLeast(1L)
    val byCategory = entries
        .groupBy { sizeCategoryOf(it.name) }
        .mapValues { (_, list) -> list.sumOf { it.compressedSize } }
        .entries
        .sortedByDescending { it.value }
    val breakdown = byCategory.map { (category, bytes) ->
        val percent = bytes * 100.0 / totalCompressed
        "• $category: ${formatFileSize(bytes)} (${String.format(Locale.US, "%.1f", percent)}%)"
    }
    val largest = entries
        .sortedByDescending { it.compressedSize }
        .take(5)
        .map { entry ->
            val percent = entry.compressedSize * 100.0 / totalCompressed
            "• ${entry.name}: ${formatFileSize(entry.compressedSize)} " +
                "(${String.format(Locale.US, "%.1f", percent)}%)"
        }
    return breakdown to largest
}

// Matches ic_launcher.png / ic_launcher_round.png and adaptive-icon
// foreground PNGs (ic_launcher_foreground.png) in any density folder.
private val LAUNCHER_ICON_REGEX = Regex("(?i)(^|/)ic_launcher[^/]*\\.png$")

private fun findLauncherIcons(file: File, entries: List<ZipEntryInfo>): List<LauncherIconEntry> {
    val iconNames = entries.map { it.name }.filter { LAUNCHER_ICON_REGEX.containsMatchIn(it) }
    if (iconNames.isEmpty()) return emptyList()
    val result = mutableListOf<LauncherIconEntry>()
    runCatching {
        ZipFile(file).use { zip ->
            for (name in iconNames) {
                val entry = zip.getEntry(name) ?: continue
                val header = ByteArray(24)
                var read = 0
                zip.getInputStream(entry).use { input ->
                    while (read < header.size) {
                        val n = input.read(header, read, header.size - read)
                        if (n < 0) break
                        read += n
                    }
                }
                val (width, height) = parsePngSize(header, read)
                result += LauncherIconEntry(name, width, height)
            }
        }
    }
    return result
}

/** Parses width/height from a PNG IHDR chunk; defaults to 192x192. */
private fun parsePngSize(header: ByteArray, length: Int): Pair<Int, Int> {
    // PNG signature (8) + IHDR length (4) + "IHDR" (4) + width (4 BE) + height (4 BE)
    if (length < 24) return 192 to 192
    val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    for (i in signature.indices) {
        if (header[i] != signature[i]) return 192 to 192
    }
    fun beInt(offset: Int): Int =
        ((header[offset].toInt() and 0xFF) shl 24) or
            ((header[offset + 1].toInt() and 0xFF) shl 16) or
            ((header[offset + 2].toInt() and 0xFF) shl 8) or
            (header[offset + 3].toInt() and 0xFF)
    val width = beInt(16)
    val height = beInt(20)
    return if (width in 1..4096 && height in 1..4096) width to height else 192 to 192
}

@Suppress("DEPRECATION")
private fun inspectApk(
    context: Context,
    uri: Uri,
    fileName: String,
    displaySize: Long
): ApkInspection {
    var tempFile: File? = null
    return try {
        tempFile = File.createTempFile("inspect-", ".apk", context.cacheDir)
        val copiedBytes = context.contentResolver.openInputStream(uri)?.use { input ->
            tempFile.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Could not open the picked file.")

        val flags = PackageManager.GET_PERMISSIONS or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
        val packageInfo: PackageInfo? =
            context.packageManager.getPackageArchiveInfo(tempFile.absolutePath, flags)

        if (packageInfo == null) {
            return ApkInspection(
                fileName = fileName,
                fileSizeBytes = if (displaySize > 0L) displaySize else copiedBytes,
                fileType = "APK",
                errorMessage = "Android could not parse this APK. It may be corrupt or not a real APK."
            )
        }

        val appInfo = packageInfo.applicationInfo
        if (appInfo != null) {
            // Needed so loadLabel() can read resources from the archive.
            appInfo.sourceDir = tempFile.absolutePath
            appInfo.publicSourceDir = tempFile.absolutePath
        }
        val label = appInfo?.let {
            runCatching { it.loadLabel(context.packageManager).toString() }.getOrNull()
        }?.ifBlank { null }

        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            packageInfo.versionCode.toLong()
        }

        val entries = runCatching { readZipEntries(tempFile) }.getOrDefault(emptyList())
        val (breakdown, largest) = buildSizeBreakdown(entries)

        ApkInspection(
            fileName = fileName,
            fileSizeBytes = if (displaySize > 0L) displaySize else copiedBytes,
            fileType = "APK",
            appLabel = label,
            packageName = packageInfo.packageName,
            versionName = packageInfo.versionName,
            versionCode = versionCode,
            minSdk = appInfo?.minSdkVersion,
            targetSdk = appInfo?.targetSdkVersion,
            permissions = packageInfo.requestedPermissions?.toList().orEmpty().sorted(),
            signerSha256 = signerSha256Fingerprint(packageInfo),
            sizeBreakdown = breakdown,
            largestEntries = largest,
            assetEntryCount = entries.count { it.name.startsWith("assets/") },
            launcherIcons = findLauncherIcons(tempFile, entries),
            adaptiveIconXmlCount = entries.count {
                Regex("(?i)(^|/)mipmap-anydpi-v26/ic_launcher[^/]*\\.xml$").containsMatchIn(it.name)
            }
        )
    } catch (e: Exception) {
        ApkInspection(
            fileName = fileName,
            fileSizeBytes = displaySize,
            fileType = "APK",
            errorMessage = "Could not inspect this APK: ${e.localizedMessage ?: e.javaClass.simpleName}"
        )
    } finally {
        tempFile?.delete()
    }
}

@Suppress("DEPRECATION")
private fun signerSha256Fingerprint(packageInfo: PackageInfo): String? {
    val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val signingInfo = packageInfo.signingInfo ?: return null
        val signers = if (signingInfo.hasMultipleSigners()) {
            signingInfo.apkContentsSigners
        } else {
            signingInfo.signingCertificateHistory
        }
        signers?.firstOrNull()?.toByteArray()
    } else {
        packageInfo.signatures?.firstOrNull()?.toByteArray()
    }
    if (certBytes == null || certBytes.isEmpty()) return null
    return sha256Fingerprint(certBytes)
}

private fun sha256Fingerprint(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    return digest.joinToString(":") { byte -> "%02X".format(byte) }
}

private fun inspectAab(
    context: Context,
    uri: Uri,
    fileName: String,
    displaySize: Long
): ApkInspection {
    var tempFile: File? = null
    return try {
        tempFile = File.createTempFile("inspect-", ".aab", context.cacheDir)
        val copiedBytes = context.contentResolver.openInputStream(uri)?.use { input ->
            tempFile.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Could not open the picked file.")

        val entries = readZipEntries(tempFile)
        if (entries.isEmpty()) {
            return ApkInspection(
                fileName = fileName,
                fileSizeBytes = if (displaySize > 0L) displaySize else copiedBytes,
                fileType = "AAB",
                errorMessage = "No entries found — this does not look like a valid AAB bundle."
            )
        }

        var totalUncompressed = 0L
        var hasBaseManifest = false
        var hasBundleConfig = false
        var dexCount = 0
        var nativeLibCount = 0
        val modules = sortedSetOf<String>()
        val abis = sortedSetOf<String>()
        val signingFiles = mutableListOf<String>()

        for (entry in entries) {
            val name = entry.name
            totalUncompressed += entry.uncompressedSize
            val topLevel = name.substringBefore('/')
            if (topLevel.isNotBlank() && name.contains('/')) {
                modules += topLevel
            }
            when {
                name == "base/manifest/AndroidManifest.xml" -> hasBaseManifest = true
                name == "BundleConfig.pb" -> hasBundleConfig = true
                name.startsWith("base/dex/") && name.endsWith(".dex") -> dexCount++
                name.startsWith("base/lib/") && name.endsWith(".so") -> {
                    nativeLibCount++
                    name.removePrefix("base/lib/")
                        .substringBefore('/')
                        .takeIf { it.isNotBlank() }
                        ?.let { abis += it }
                }
                name.startsWith("META-INF/") &&
                    (name.endsWith(".SF") || name.endsWith(".RSA") || name.endsWith(".DSA") || name.endsWith(".EC")) ->
                    signingFiles += name
            }
        }

        val summary = buildList {
            add("Entries: ${entries.size}")
            if (totalUncompressed > 0L) {
                add("Uncompressed size: ${formatFileSize(totalUncompressed)}")
            }
            if (modules.isNotEmpty()) add("Modules: ${modules.joinToString(", ")}")
            add("Base manifest: ${if (hasBaseManifest) "base/manifest/AndroidManifest.xml" else "not found"}")
            add("BundleConfig.pb: ${if (hasBundleConfig) "present" else "not found"}")
            add("DEX files in base: $dexCount")
            if (nativeLibCount > 0) {
                add("Native libraries: $nativeLibCount (${abis.joinToString(", ")})")
            }
            if (signingFiles.isNotEmpty()) {
                add("Signing files: ${signingFiles.joinToString(", ")}")
            } else {
                add("Signing files: none found in META-INF")
            }
        }

        val (breakdown, largest) = buildSizeBreakdown(entries)

        ApkInspection(
            fileName = fileName,
            fileSizeBytes = if (displaySize > 0L) displaySize else copiedBytes,
            fileType = "AAB",
            zipSummary = summary,
            sizeBreakdown = breakdown,
            largestEntries = largest
        )
    } catch (e: Exception) {
        ApkInspection(
            fileName = fileName,
            fileSizeBytes = displaySize,
            fileType = "AAB",
            errorMessage = "Could not inspect this AAB: ${e.localizedMessage ?: e.javaClass.simpleName}"
        )
    } finally {
        tempFile?.delete()
    }
}

private fun readAllBytes(context: Context, uri: Uri): ByteArray {
    return context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        ?: throw IllegalStateException("Could not open the picked file.")
}

private fun writeAllBytes(context: Context, uri: Uri, bytes: ByteArray) {
    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
        ?: throw IllegalStateException("Could not open the destination you chose.")
}

// Writes every assets/ entry of the APK into a ZIP at [destination]. Returns file count.
private fun extractAssetsToZip(context: Context, source: Uri, destination: Uri): Int {
    val input = context.contentResolver.openInputStream(source)
        ?: throw IllegalStateException("Could not open the picked APK.")
    val output = context.contentResolver.openOutputStream(destination, "wt")
        ?: throw IllegalStateException("Could not open the destination you chose.")
    var count = 0
    input.use { rawInput ->
        ZipOutputStream(output).use { zipOut ->
            ZipInputStream(rawInput).use { zipIn ->
                var entry: ZipEntry? = zipIn.nextEntry
                while (entry != null) {
                    val name = entry.name.trimStart('/')
                    if (!entry.isDirectory && name.startsWith("assets/")) {
                        val relative = name.removePrefix("assets/")
                        if (relative.isNotBlank() && !relative.split('/').contains("..")) {
                            zipOut.putNextEntry(ZipEntry(relative))
                            zipIn.copyTo(zipOut)
                            zipOut.closeEntry()
                            count++
                        }
                    }
                    zipIn.closeEntry()
                    entry = zipIn.nextEntry
                }
            }
        }
    }
    if (count == 0) {
        throw IllegalStateException("This APK has no assets/ files to extract.")
    }
    return count
}

/**
 * Scales the picked image to each launcher-icon entry size, replaces those
 * entries, strips old signatures and re-signs with the persistent identity.
 */
private fun replaceLauncherIconAndResign(
    context: Context,
    source: Uri,
    iconUri: Uri,
    icons: List<LauncherIconEntry>
): ByteArray {
    if (icons.isEmpty()) {
        throw IllegalStateException(
            "No ic_launcher PNG entries (including adaptive foreground PNGs) found in this APK — " +
                "its icon is likely a vector drawable, which cannot be replaced on-device without " +
                "rebuilding resources.arsc. No APK was produced."
        )
    }
    val bitmap = context.contentResolver.openInputStream(iconUri)?.use { input ->
        BitmapFactory.decodeStream(input)
    } ?: throw IllegalStateException("Could not decode the image you picked.")

    try {
        val replacements = icons.associate { icon ->
            val scaled = Bitmap.createScaledBitmap(bitmap, icon.widthPx, icon.heightPx, true)
            val png = ByteArrayOutputStream().use { out ->
                if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException("Could not encode the new icon as PNG.")
                }
                out.toByteArray()
            }
            if (scaled !== bitmap) scaled.recycle()
            icon.entryName to png
        }
        val raw = readAllBytes(context, source)
        return OnDeviceApkBuilder.replaceEntriesAndResignApk(context, raw, replacements)
    } finally {
        bitmap.recycle()
    }
}

private fun loadSigningIdentity(context: Context): SigningIdentityInfo {
    val (_, cert) = ApkSigner.loadOrCreatePersistentKeyAndCert(context, "XD AI Studio")
    val encoded = cert.encoded
    val base64 = Base64.encodeToString(encoded, Base64.NO_WRAP)
    val pem = buildString {
        appendLine("-----BEGIN CERTIFICATE-----")
        base64.chunked(64).forEach { appendLine(it) }
        appendLine("-----END CERTIFICATE-----")
    }
    return SigningIdentityInfo(
        subject = cert.subjectX500Principal.name,
        sha256Fingerprint = sha256Fingerprint(encoded),
        certificatePem = pem
    )
}

private fun shareBundletoolWorkflow(context: Context) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "aab-to-apk.yml — bundletool GitHub Actions workflow")
        putExtra(Intent.EXTRA_TEXT, BUNDLETOOL_WORKFLOW_YAML)
    }
    context.startActivity(Intent.createChooser(intent, "Share AAB→APK workflow YAML"))
}

private const val BUNDLETOOL_WORKFLOW_YAML = """# AAB to universal APK with bundletool
# 1. Save this file as .github/workflows/aab-to-apk.yml in your repository.
# 2. Put your .aab file in the repository root (default name: app.aab).
# 3. Run the workflow from the Actions tab and download the universal-apk artifact.
# Note: the universal APK is signed with the debug key unless you add your own
# signing options to the build-apks command.
name: AAB to APK (bundletool)

on:
  workflow_dispatch:
    inputs:
      aab_path:
        description: "Path to the .aab file in this repository"
        required: true
        default: "app.aab"

jobs:
  convert:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout
        uses: actions/checkout@v5

      - name: Set up JDK 17
        uses: actions/setup-java@v5
        with:
          distribution: temurin
          java-version: "17"

      - name: Download bundletool
        run: |
          BUNDLETOOL_VERSION="1.18.1"
          curl -L -o bundletool.jar "https://github.com/google/bundletool/releases/download/${'$'}BUNDLETOOL_VERSION/bundletool-all-${'$'}BUNDLETOOL_VERSION.jar"
          java -jar bundletool.jar version

      - name: Build universal APK set
        run: |
          java -jar bundletool.jar build-apks \
            --bundle="${'$'}{{ inputs.aab_path }}" \
            --output=app.apks \
            --mode=universal \
            --overwrite

      - name: Extract universal.apk
        run: |
          mkdir -p out
          unzip -o app.apks universal.apk -d out
          ls -lh out/

      - name: Upload universal APK
        uses: actions/upload-artifact@v6
        with:
          name: universal-apk
          path: out/universal.apk
"""

private fun queryDisplayNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
    var name = ""
    var size = 0L
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    name = cursor.getString(nameIndex).orEmpty()
                }
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }
    }
    if (size <= 0L) {
        size = runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
        }.getOrDefault(0L).coerceAtLeast(0L)
    }
    return name to size
}

private const val MAX_ZIP_ENTRIES_SCANNED = 20_000

// ---------------------------------------------------------------------------
// One-tap AAB -> APK via GitHub Actions (self-contained; does not depend on
// ApkForgeRepository). Pushes app.aab + the bundletool workflow to the user's
// private builder repo (active repo, or an auto-created xdai-aab-tools repo),
// triggers workflow_dispatch, polls the run, downloads the universal-apk
// artifact and returns the universal.apk bytes.
// ---------------------------------------------------------------------------

private val githubToolsClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()
}

private fun githubToolsRequest(token: String, url: String): Request.Builder =
    Request.Builder()
        .url(url)
        .header("Accept", "application/vnd.github+json")
        .header("X-GitHub-Api-Version", "2022-11-28")
        .header("User-Agent", "APKForge-Android/1.0")
        .header("Authorization", "Bearer ${token.trim()}")

private fun githubToolsJson(
    token: String,
    method: String,
    url: String,
    body: JSONObject? = null
): Pair<Int, JSONObject> {
    val builder = githubToolsRequest(token, url)
    when (method) {
        "GET" -> builder.get()
        "POST" -> builder.post(
            (body?.toString() ?: "{}").toRequestBody("application/json".toMediaType())
        )
        "PATCH" -> builder.patch(
            (body?.toString() ?: "{}").toRequestBody("application/json".toMediaType())
        )
        else -> error("Unsupported method $method")
    }
    githubToolsClient.newCall(builder.build()).execute().use { response ->
        val text = response.body?.string().orEmpty()
        val json = if (text.isBlank()) JSONObject() else runCatching { JSONObject(text) }
            .getOrElse { JSONObject().put("message", text.take(300)) }
        return response.code to json
    }
}

private suspend fun convertAabViaGitHubActions(
    token: String,
    activeRepoFullName: String,
    aabBytes: ByteArray,
    onStatus: (String) -> Unit
): ByteArray {
    require(token.isNotBlank()) {
        "Add your GitHub token in the GitHub tab first, then try again."
    }
    require(aabBytes.isNotEmpty()) { "The picked AAB file is empty." }
    require(aabBytes.size <= 95 * 1024 * 1024) {
        "AAB is larger than 95 MB; GitHub's blob API cannot accept it. " +
            "Use your own Linux build server for this file."
    }
    val api = "https://api.github.com"

    onStatus("Connecting to GitHub…")
    val (userCode, userJson) = githubToolsJson(token, "GET", "$api/user")
    if (userCode !in 200..299) {
        error("GitHub authentication failed (HTTP $userCode). Check your token.")
    }
    val login = userJson.optString("login")
    require(login.isNotBlank()) { "Could not read your GitHub username." }

    // Resolve target repo: the active builder repo if set, else a dedicated
    // private xdai-aab-tools repo (created on first use).
    val cleanedActive = activeRepoFullName.trim()
        .removePrefix("https://github.com/").trim('/')
    val (owner, repo) = if (cleanedActive.contains("/")) {
        cleanedActive.substringBefore("/") to cleanedActive.substringAfter("/")
    } else {
        login to "xdai-aab-tools"
    }

    var (repoCode, repoJson) = githubToolsJson(token, "GET", "$api/repos/$owner/$repo")
    if (repoCode == 404) {
        onStatus("Creating private repository $owner/$repo…")
        val createBody = JSONObject()
            .put("name", repo)
            .put("description", "AAB to APK conversion with XD AI Studio via GitHub Actions")
            .put("private", true)
            .put("auto_init", true)
        val (createCode, createJson) = githubToolsJson(token, "POST", "$api/user/repos", createBody)
        if (createCode !in 200..299) {
            error(
                "Could not create repository $owner/$repo (HTTP $createCode): " +
                    createJson.optString("message")
            )
        }
        repoCode = createCode
        repoJson = createJson
        delay(1500)
    } else if (repoCode !in 200..299) {
        error("Could not access repository $owner/$repo (HTTP $repoCode).")
    }
    val branch = repoJson.optString("default_branch").ifBlank { "main" }

    // Head commit + tree.
    val (refCode, refJson) = githubToolsJson(
        token, "GET", "$api/repos/$owner/$repo/git/ref/heads/$branch"
    )
    if (refCode !in 200..299) error("Could not read branch '$branch' of $owner/$repo.")
    val headSha = refJson.optJSONObject("object")?.optString("sha").orEmpty()
    require(headSha.isNotBlank()) { "Could not resolve HEAD of $owner/$repo." }
    val (headCode, headCommitJson) = githubToolsJson(
        token, "GET", "$api/repos/$owner/$repo/git/commits/$headSha"
    )
    val baseTreeSha = headCommitJson.optJSONObject("tree")?.optString("sha").orEmpty()
    require(headCode in 200..299 && baseTreeSha.isNotBlank()) {
        "Could not read the current commit tree of $owner/$repo; aborting so no files are lost."
    }

    fun createBlob(bytes: ByteArray): String {
        val body = JSONObject()
            .put("content", Base64.encodeToString(bytes, Base64.NO_WRAP))
            .put("encoding", "base64")
        val (code, json) = githubToolsJson(
            token, "POST", "$api/repos/$owner/$repo/git/blobs", body
        )
        if (code !in 200..299) {
            error("Uploading to $owner/$repo failed (HTTP $code): ${json.optString("message")}")
        }
        return json.optString("sha").also {
            require(it.isNotBlank()) { "GitHub returned no blob SHA." }
        }
    }

    onStatus("Uploading AAB to $owner/$repo…")
    val aabBlob = createBlob(aabBytes)
    val workflowBlob = createBlob(BUNDLETOOL_WORKFLOW_YAML.toByteArray(Charsets.UTF_8))

    val treeBody = JSONObject()
        .put(
            "tree",
            JSONArray()
                .put(
                    JSONObject().put("path", "app.aab").put("mode", "100644")
                        .put("type", "blob").put("sha", aabBlob)
                )
                .put(
                    JSONObject().put("path", ".github/workflows/aab-to-apk.yml")
                        .put("mode", "100644").put("type", "blob").put("sha", workflowBlob)
                )
        )
    treeBody.put("base_tree", baseTreeSha)
    val (treeCode, treeJson) = githubToolsJson(
        token, "POST", "$api/repos/$owner/$repo/git/trees", treeBody
    )
    if (treeCode !in 200..299) error("Creating commit tree failed (HTTP $treeCode).")

    val commitBody = JSONObject()
        .put("message", "XD AI Studio: convert AAB to universal APK")
        .put("tree", treeJson.optString("sha"))
        .put("parents", JSONArray().put(headSha))
    val (commitCode, commitJson) = githubToolsJson(
        token, "POST", "$api/repos/$owner/$repo/git/commits", commitBody
    )
    if (commitCode !in 200..299) error("Creating commit failed (HTTP $commitCode).")
    val commitSha = commitJson.optString("sha")

    val (updateCode, _) = githubToolsJson(
        token, "PATCH", "$api/repos/$owner/$repo/git/refs/heads/$branch",
        JSONObject().put("sha", commitSha).put("force", false)
    )
    if (updateCode !in 200..299) error("Pushing to $owner/$repo failed (HTTP $updateCode).")

    // Trigger workflow_dispatch (retry while GitHub indexes the new workflow).
    onStatus("Starting bundletool workflow on GitHub Actions…")
    val dispatchBody = JSONObject()
        .put("ref", branch)
        .put("inputs", JSONObject().put("aab_path", "app.aab"))
    var dispatched = false
    var lastDispatchCode = 0
    repeat(6) {
        if (!dispatched) {
            val (code, _) = githubToolsJson(
                token, "POST",
                "$api/repos/$owner/$repo/actions/workflows/aab-to-apk.yml/dispatches",
                dispatchBody
            )
            lastDispatchCode = code
            if (code == 204) dispatched = true else delay(5000)
        }
    }
    if (!dispatched) {
        error(
            "Could not start the workflow (HTTP $lastDispatchCode). " +
                "Check that Actions is enabled on $owner/$repo and the token can run workflows."
        )
    }

    // Poll for the run belonging to our commit.
    onStatus("Converting on GitHub Actions (bundletool)…")
    var runId = 0L
    var conclusion: String? = null
    val deadlineMs = System.currentTimeMillis() + 10 * 60 * 1000L
    while (System.currentTimeMillis() < deadlineMs) {
        delay(10_000)
        val (runsCode, runsJson) = githubToolsJson(
            token, "GET",
            "$api/repos/$owner/$repo/actions/workflows/aab-to-apk.yml/runs" +
                "?event=workflow_dispatch&per_page=10"
        )
        if (runsCode !in 200..299) continue
        val runs = runsJson.optJSONArray("workflow_runs") ?: continue
        for (i in 0 until runs.length()) {
            val run = runs.optJSONObject(i) ?: continue
            if (run.optString("head_sha") == commitSha) {
                runId = run.optLong("id")
                val status = run.optString("status")
                onStatus("GitHub Actions run #$runId: $status…")
                if (status == "completed") {
                    conclusion = run.optString("conclusion")
                }
                break
            }
        }
        if (conclusion != null) break
    }
    if (runId == 0L) {
        error("Timed out waiting for the GitHub Actions run to appear. Check $owner/$repo Actions tab.")
    }
    if (conclusion == null) {
        error("Conversion is still running after 10 minutes (run #$runId). Check $owner/$repo Actions tab.")
    }
    if (conclusion != "success") {
        error("Bundletool workflow finished with '$conclusion' (run #$runId). Open the run log on GitHub for details.")
    }

    // Download the universal-apk artifact.
    onStatus("Downloading converted APK…")
    val (artCode, artJson) = githubToolsJson(
        token, "GET", "$api/repos/$owner/$repo/actions/runs/$runId/artifacts"
    )
    if (artCode !in 200..299) error("Could not list run artifacts (HTTP $artCode).")
    val artifacts = artJson.optJSONArray("artifacts") ?: JSONArray()
    var downloadUrl = ""
    for (i in 0 until artifacts.length()) {
        val artifact = artifacts.optJSONObject(i) ?: continue
        if (artifact.optString("name") == "universal-apk") {
            downloadUrl = artifact.optString("archive_download_url")
            break
        }
    }
    require(downloadUrl.isNotBlank()) { "The workflow produced no universal-apk artifact." }

    val downloadRequest = githubToolsRequest(token, downloadUrl).get().build()
    val zipBytes = githubToolsClient.newCall(downloadRequest).execute().use { response ->
        if (!response.isSuccessful) {
            error("Downloading the converted APK failed (HTTP ${response.code}).")
        }
        response.body?.bytes() ?: error("GitHub returned an empty artifact.")
    }

    ZipInputStream(zipBytes.inputStream()).use { zipIn ->
        var entry = zipIn.nextEntry
        while (entry != null) {
            if (!entry.isDirectory && entry.name.endsWith("universal.apk")) {
                return zipIn.readBytes()
            }
            entry = zipIn.nextEntry
        }
    }
    error("universal.apk was not found inside the downloaded artifact.")
}
