package com.example.ui.screens

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.example.ui.components.formatFileSize
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Result of inspecting a picked .apk / .aab file.
 * Only facts read from the file itself — no renaming or re-iconing is done.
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
    val errorMessage: String? = null
)

/**
 * APK / AAB inspector dialog.
 *
 * Pick a file and see what is really inside it: package, version, SDK levels,
 * permissions and the signing certificate fingerprint for APKs; module and
 * entry summary for AABs. It only reads the file — it does not modify,
 * rename, re-sign or convert it.
 */
@Composable
fun ApkToolsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var inspection by remember { mutableStateOf<ApkInspection?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            isLoading = true
            inspection = null
            scope.launch {
                inspection = withContext(Dispatchers.IO) {
                    inspectApkOrAab(context, uri)
                }
                isLoading = false
            }
        }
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
                            text = "APK / AAB Inspector",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Read package, version, permissions and signer from a file",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close inspector")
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
                            text = "No file picked yet. The inspector only reads the file — " +
                                "it does not rename, re-icon, re-sign or convert it.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    else -> {
                        val result = inspection!!
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 420.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            item { InspectionRow("File", result.fileName) }
                            item { InspectionRow("Type", result.fileType) }
                            if (result.fileSizeBytes > 0L) {
                                item { InspectionRow("Size", formatFileSize(result.fileSizeBytes)) }
                            }
                            result.appLabel?.let { item { InspectionRow("App label", it) } }
                            result.packageName?.let { item { InspectionRow("Package", it, mono = true) } }
                            result.versionName?.let { item { InspectionRow("Version name", it) } }
                            result.versionCode?.let { item { InspectionRow("Version code", it.toString()) } }
                            result.minSdk?.let { item { InspectionRow("Min SDK", it.toString()) } }
                            result.targetSdk?.let { item { InspectionRow("Target SDK", it.toString()) } }
                            result.signerSha256?.let {
                                item { InspectionRow("Signer SHA-256", it, mono = true) }
                            }

                            if (result.zipSummary.isNotEmpty()) {
                                item {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Bundle contents",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = ForgeEmerald,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                result.zipSummary.forEach { line ->
                                    item {
                                        Text(
                                            text = "• $line",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMonoFamily
                                        )
                                    }
                                }
                            }

                            if (result.permissions.isNotEmpty()) {
                                item {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Permissions (${result.permissions.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = ForgeEmerald,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                result.permissions.forEach { permission ->
                                    item {
                                        Text(
                                            text = "• $permission",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMonoFamily
                                        )
                                    }
                                }
                            }

                            result.errorMessage?.let { message ->
                                item {
                                    Spacer(modifier = Modifier.height(6.dp))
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
                            }
                        }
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
private fun InspectionRow(label: String, value: String, mono: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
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
            signerSha256 = signerSha256Fingerprint(packageInfo)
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
    val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
    return digest.joinToString(":") { byte -> "%02X".format(byte) }
}

private fun inspectAab(
    context: Context,
    uri: Uri,
    fileName: String,
    displaySize: Long
): ApkInspection {
    return try {
        var entryCount = 0
        var totalUncompressed = 0L
        var hasBaseManifest = false
        var hasBundleConfig = false
        var dexCount = 0
        var nativeLibCount = 0
        val modules = sortedSetOf<String>()
        val abis = sortedSetOf<String>()
        val signingFiles = mutableListOf<String>()

        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Could not open the picked file.")
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null && entryCount < MAX_ZIP_ENTRIES_SCANNED) {
                val name = entry.name
                if (!entry.isDirectory) {
                    entryCount++
                    if (entry.size > 0L) totalUncompressed += entry.size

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
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        if (entryCount == 0) {
            return ApkInspection(
                fileName = fileName,
                fileSizeBytes = displaySize,
                fileType = "AAB",
                errorMessage = "No entries found — this does not look like a valid AAB bundle."
            )
        }

        val summary = buildList {
            add("Entries: $entryCount")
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

        ApkInspection(
            fileName = fileName,
            fileSizeBytes = displaySize,
            fileType = "AAB",
            zipSummary = summary
        )
    } catch (e: Exception) {
        ApkInspection(
            fileName = fileName,
            fileSizeBytes = displaySize,
            fileType = "AAB",
            errorMessage = "Could not inspect this AAB: ${e.localizedMessage ?: e.javaClass.simpleName}"
        )
    }
}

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
