package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.ui.components.formatFileSize
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.ForgeEmeraldContainer
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// ---------------------------------------------------------------------------
// ZIP Creator: package HTML / assets into a project ZIP ready to convert.
// ---------------------------------------------------------------------------

private data class PickedFile(
    val uri: Uri,
    val name: String,
    val sizeBytes: Long
)

@Composable
fun ZipCreatorDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf<List<PickedFile>>(emptyList()) }
    var isWorking by remember { mutableStateOf(false) }
    var resultMessage by remember { mutableStateOf<String?>(null) }

    val pickLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            resultMessage = null
            scope.launch {
                val picked = withContext(Dispatchers.IO) {
                    uris.map { uri -> describePickedFile(context, uri) }
                }
                // Keep earlier picks; skip exact same document picked twice.
                val existing = files.map { it.uri.toString() }.toSet()
                files = files + picked.filter { it.uri.toString() !in existing }
            }
        }
    }

    val createLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { destination ->
        if (destination != null && files.isNotEmpty()) {
            isWorking = true
            resultMessage = null
            val toZip = files
            scope.launch {
                resultMessage = withContext(Dispatchers.IO) {
                    runCatching { writeProjectZip(context, toZip, destination) }
                        .fold(
                            onSuccess = { count ->
                                "Created project ZIP with $count file(s). " +
                                    "Now pick it in Studio as a Project ZIP to convert it."
                            },
                            onFailure = { "ZIP creation failed: ${it.localizedMessage ?: "unknown error"}" }
                        )
                }
                isWorking = false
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
                StoreToolHeader(
                    title = "ZIP Creator",
                    subtitle = "Package HTML and asset files into a project ZIP",
                    onDismiss = onDismiss
                )

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedButton(
                    onClick = { pickLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("zip_creator_pick_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Files (HTML, CSS, JS, images…)")
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (files.isEmpty()) {
                    Text(
                        text = "No files picked yet. Tip: include an index.html as your " +
                            "app's home page, plus its CSS, JS and image files.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(files, key = { it.uri.toString() }) { file ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = file.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (file.sizeBytes >= 0) {
                                                formatFileSize(file.sizeBytes)
                                            } else {
                                                "size unknown"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = { files = files - file },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Delete,
                                            contentDescription = "Remove ${file.name}",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    val totalBytes = files.sumOf { if (it.sizeBytes > 0) it.sizeBytes else 0L }
                    Text(
                        text = "${files.size} file(s) • ${formatFileSize(totalBytes)} total",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                resultMessage?.let { message ->
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ForgeEmeraldContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = ForgeEmerald,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(text = message, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = { createLauncher.launch("project.zip") },
                    enabled = files.isNotEmpty() && !isWorking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("zip_creator_create_button")
                ) {
                    if (isWorking) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Creating ZIP…")
                    } else {
                        Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Create Project ZIP")
                    }
                }
            }
        }
    }
}

private fun describePickedFile(context: Context, uri: Uri): PickedFile {
    var name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "file"
    var size = -1L
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) {
                    cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }?.let { name = it }
                }
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }
    }
    return PickedFile(uri = uri, name = name, sizeBytes = size)
}

/** Writes [files] into a ZIP at [destination]; returns how many files were added. */
private fun writeProjectZip(context: Context, files: List<PickedFile>, destination: Uri): Int {
    val usedNames = mutableSetOf<String>()
    var written = 0
    val output = context.contentResolver.openOutputStream(destination, "wt")
        ?: error("Cannot open the chosen save location")
    ZipOutputStream(BufferedOutputStream(output)).use { zip ->
        for (file in files) {
            val entryName = dedupeEntryName(file.name, usedNames)
            val input = context.contentResolver.openInputStream(file.uri)
                ?: error("Cannot read ${file.name}")
            input.use { stream ->
                zip.putNextEntry(ZipEntry(entryName))
                stream.copyTo(zip)
                zip.closeEntry()
            }
            written++
        }
    }
    return written
}

/** "index.html", then "index (2).html", "index (3).html", … for duplicates. */
private fun dedupeEntryName(name: String, usedNames: MutableSet<String>): String {
    val clean = name.replace('\\', '/').substringAfterLast('/').ifBlank { "file" }
    if (usedNames.add(clean.lowercase(Locale.US))) return clean
    val dot = clean.lastIndexOf('.')
    val base = if (dot > 0) clean.substring(0, dot) else clean
    val ext = if (dot > 0) clean.substring(dot) else ""
    var counter = 2
    while (true) {
        val candidate = "$base ($counter)$ext"
        if (usedNames.add(candidate.lowercase(Locale.US))) return candidate
        counter++
    }
}

// ---------------------------------------------------------------------------
// Play Store listing generator: pure local text generation, no AI.
// ---------------------------------------------------------------------------

private val PLAY_CATEGORIES = listOf(
    "Tools", "Business", "Education", "Entertainment", "Shopping", "Health"
)

@Composable
fun PlayListingDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var appName by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(PLAY_CATEGORIES.first()) }
    var purpose by remember { mutableStateOf("") }
    var featuresText by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }

    val features = remember(featuresText) {
        featuresText.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
    val listing = remember(appName, category, purpose, features) {
        if (appName.isBlank() || purpose.isBlank()) {
            null
        } else {
            buildPlayListing(appName.trim(), category, purpose.trim(), features)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                StoreToolHeader(
                    title = "Play Store Listing",
                    subtitle = "Title, descriptions and keywords for your app page",
                    onDismiss = onDismiss
                )

                Spacer(modifier = Modifier.height(14.dp))

                LazyColumn(
                    modifier = Modifier.heightIn(max = 520.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        OutlinedTextField(
                            value = appName,
                            onValueChange = { appName = it; copied = false },
                            label = { Text("App name") },
                            singleLine = true,
                            isError = appName.length > 30,
                            supportingText = { Text("${appName.length}/30 characters") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("play_listing_name_input")
                        )
                    }
                    item {
                        Text(
                            text = "Category",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        PLAY_CATEGORIES.chunked(3).forEach { rowCategories ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                rowCategories.forEach { option ->
                                    FilterChip(
                                        selected = category == option,
                                        onClick = { category = option; copied = false },
                                        label = { Text(option) }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                    item {
                        OutlinedTextField(
                            value = purpose,
                            onValueChange = { purpose = it; copied = false },
                            label = { Text("One-line purpose") },
                            placeholder = { Text("e.g. Track daily expenses easily") },
                            singleLine = true,
                            isError = purpose.length > 80,
                            supportingText = { Text("${purpose.length}/80 characters (short description)") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("play_listing_purpose_input")
                        )
                    }
                    item {
                        OutlinedTextField(
                            value = featuresText,
                            onValueChange = { featuresText = it; copied = false },
                            label = { Text("Key features (comma separated)") },
                            placeholder = { Text("Offline mode, Dark theme, Backup") },
                            supportingText = {
                                Text(
                                    if (features.isEmpty()) "Add 3-5 features for a stronger listing"
                                    else "${features.size} feature(s) — ${features.joinToString(", ")}"
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("play_listing_features_input")
                        )
                    }

                    if (listing == null) {
                        item {
                            Text(
                                text = "Enter an app name and a one-line purpose and your " +
                                    "listing text is generated here, on this device.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        item {
                            ListingSection("Title (${listing.title.length}/30)", listing.title)
                        }
                        item {
                            ListingSection(
                                "Short description (${listing.shortDescription.length}/80)",
                                listing.shortDescription
                            )
                        }
                        item {
                            ListingSection(
                                "Full description (${listing.fullDescription.length}/4000)",
                                listing.fullDescription
                            )
                        }
                        item {
                            val words = listing.fullDescription.lowercase(Locale.US)
                                .split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
                            val topKeyword = listing.keywords.maxByOrNull { kw ->
                                words.count { it == kw }
                            }
                            val topCount = topKeyword?.let { kw -> words.count { it == kw } } ?: 0
                            val density = if (words.isEmpty()) 0.0 else topCount * 100.0 / words.size
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ForgeEmeraldContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = when {
                                        topKeyword == null || topCount == 0 ->
                                            "Keyword hint: your keywords do not appear in the full description yet — add them naturally."
                                        density > 3.0 ->
                                            "Keyword hint: '$topKeyword' appears $topCount times (${"%.1f".format(density)}%) — that may look like stuffing; keep it under ~3%."
                                        else ->
                                            "Keyword hint: '$topKeyword' appears $topCount times (${"%.1f".format(density)}%) — healthy density."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        item {
                            ListingSection(
                                "Keyword suggestions (${listing.keywords.size} keywords)",
                                listing.keywords.joinToString(", ")
                            )
                        }
                    }
                }

                if (listing != null) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                copyToClipboard(context, "Play Store listing", listing.asText())
                                copied = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("play_listing_copy_button")
                        ) {
                            Icon(
                                if (copied) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (copied) "Copied All" else "Copy All")
                        }
                        OutlinedButton(
                            onClick = { shareText(context, listing.title, listing.asText()) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("play_listing_share_button")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Share")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListingSection(label: String, body: String) {
    val context = LocalContext.current
    var sectionCopied by remember(body) { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = ForgeEmerald,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        copyToClipboard(context, label, body)
                        sectionCopied = true
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        if (sectionCopied) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                        contentDescription = "Copy $label",
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private data class PlayListing(
    val title: String,
    val shortDescription: String,
    val fullDescription: String,
    val keywords: List<String>
) {
    fun asText(): String = buildString {
        appendLine("Title:")
        appendLine(title)
        appendLine()
        appendLine("Short description:")
        appendLine(shortDescription)
        appendLine()
        appendLine("Full description:")
        appendLine(fullDescription)
        appendLine()
        appendLine("Keywords:")
        append(keywords.joinToString(", "))
    }
}

private fun buildPlayListing(
    appName: String,
    category: String,
    purpose: String,
    features: List<String>
): PlayListing {
    val title = trimToLimit(appName, 30)
    val shortDescription = trimToLimit(
        ensureSentence(purpose.replaceFirstChar { it.uppercase(Locale.US) }),
        80
    )

    val fullDescription = buildString {
        appendLine("$appName — ${ensureSentence(purpose)}")
        appendLine()
        appendLine(
            "Looking for a simple, fast $category app? $appName helps you " +
                "${purpose.replaceFirstChar { it.lowercase(Locale.US) }.trimEnd('.')} " +
                "right from your phone, without any complicated setup."
        )
        if (features.isNotEmpty()) {
            appendLine()
            appendLine("Key features:")
            features.forEach { feature ->
                appendLine("• ${feature.replaceFirstChar { it.uppercase(Locale.US) }}")
            }
        }
        appendLine()
        appendLine(
            "Designed to be lightweight and easy to use every day. " +
                "Download $appName now and get started in seconds!"
        )
    }.trim().take(4000)

    val stopWords = setOf(
        "the", "and", "for", "with", "your", "you", "app", "easy", "easily",
        "daily", "simple", "fast", "free", "best", "online", "right", "from"
    )
    val words = (listOf(appName, purpose) + features)
        .flatMap { it.lowercase(Locale.US).split(Regex("[^a-z0-9]+")) }
        .filter { it.length > 3 && it !in stopWords }
    val keywords = (listOf(category.lowercase(Locale.US)) + words)
        .distinct()
        .take(12)

    return PlayListing(
        title = title,
        shortDescription = shortDescription,
        fullDescription = fullDescription,
        keywords = keywords
    )
}

/** Trims to [limit] characters, preferring a word boundary over a hard cut. */
private fun trimToLimit(text: String, limit: Int): String {
    val clean = text.trim()
    if (clean.length <= limit) return clean
    val cut = clean.take(limit)
    val lastSpace = cut.lastIndexOf(' ')
    return (if (lastSpace > limit / 2) cut.take(lastSpace) else cut).trimEnd(' ', ',', ';', ':')
}

private fun ensureSentence(text: String): String {
    val clean = text.trim()
    return if (clean.endsWith('.') || clean.endsWith('!') || clean.endsWith('?')) clean else "$clean."
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun shareText(context: Context, subject: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Share Play Store listing"))
}

// ---------------------------------------------------------------------------
// Shared dialog header, matching the APK inspector styling.
// ---------------------------------------------------------------------------

@Composable
private fun StoreToolHeader(title: String, subtitle: String, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, contentDescription = "Close $title")
        }
    }
}
