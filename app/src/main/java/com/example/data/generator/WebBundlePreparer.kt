package com.example.data.generator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.data.model.AppBuildConfig
import com.example.data.model.SourceType
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

data class DetectedPermissions(
    val location: Boolean = false,
    val camera: Boolean = false,
    val microphone: Boolean = false,
    val vibrate: Boolean = false,
    val notifications: Boolean = false
)

data class ImportedZipAnalysis(
    val cachedZipUriString: String,
    val summaryNote: String,
    val entryCount: Int,
    val isNodeProject: Boolean,
    val isNativeAndroid: Boolean = false,
    val hasPrebuiltApk: Boolean = false,
    val detectedAppName: String?,
    val detectedPackageName: String? = null,
    val detectedIconUriString: String?,
    val detectedPermissions: DetectedPermissions,
    val droppedEntryCount: Int = 0
)

object WebBundlePreparer {

    /** Warning from the most recent ZIP read when cap-dropped entries occurred. */
    @Volatile
    var lastZipDroppedWarning: String? = null
        private set

    private data class ZipReadResult(
        val entries: Map<String, ByteArray>,
        val droppedOversize: Int,
        val droppedOverCap: Int
    ) {
        val droppedTotal: Int get() = droppedOversize + droppedOverCap
        fun warningOrNull(): String? = if (droppedTotal == 0) null else buildString {
            append("Warning: $droppedTotal ZIP entr")
            append(if (droppedTotal == 1) "y was" else "ies were")
            append(" dropped")
            val parts = mutableListOf<String>()
            if (droppedOversize > 0) parts += "$droppedOversize over the 15 MB per-file limit"
            if (droppedOverCap > 0) parts += "$droppedOverCap over the 1000-entry limit"
            if (parts.isNotEmpty()) append(" (${parts.joinToString(", ")})")
            append(". The built app may be missing those files.")
        }
    }

    private val TEXT_EXTENSIONS = setOf(
        "html", "htm", "js", "mjs", "cjs", "jsx", "ts", "tsx", "css", "json", "webmanifest", "svg", "md", "txt"
    )

    private val GENERIC_TITLES = setOf(
        "vite + react + ts",
        "vite + react",
        "vite app",
        "react app",
        "document",
        "my app",
        "untitled",
        "index"
    )

    private val GENERIC_PKG_NAMES = setOf(
        "vite-react-starter",
        "react-example",
        "my-app",
        "app",
        "example",
        "frontend",
        "web"
    )

    fun copyUriToWorkspaceFile(
        context: Context,
        sourceUri: Uri,
        subDir: String,
        fileName: String
    ): Uri? {
        return runCatching {
            val dir = File(context.filesDir, "workspace/$subDir")
            dir.mkdirs()
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .ifBlank { "file_${System.currentTimeMillis()}" }
            val dest = File(dir, "${System.currentTimeMillis()}_$safeName")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(dest).use { out ->
                    input.copyTo(out)
                }
            } ?: return null
            if (dest.length() == 0L) return null
            Uri.fromFile(dest)
        }.getOrNull()
    }

    private fun nativeProjectKind(keys: Set<String>, packageJsonText: String): String? {
        val paths = keys.map { it.replace('\\', '/') }
        val hasAndroidDir = paths.any { it.startsWith("android/") || it.contains("/android/") }
        val hasPubspec = paths.any {
            it.substringAfterLast('/').equals("pubspec.yaml", true) && it.count { ch -> ch == '/' } <= 1
        }
        if (hasPubspec && hasAndroidDir) return "FLUTTER"
        val hasCapacitorConfig = paths.any {
            it.substringAfterLast('/').lowercase().startsWith("capacitor.config.") &&
                it.count { ch -> ch == '/' } <= 1
        }
        if (hasCapacitorConfig && hasAndroidDir) return "CAPACITOR"
        if (hasAndroidDir && packageJsonText.contains("\"react-native\"")) return "REACT_NATIVE"
        val hasAppGradle = paths.any {
            it.endsWith("app/build.gradle.kts", true) || it.endsWith("app/build.gradle", true)
        }
        val hasManifest = paths.any { it.endsWith("src/main/AndroidManifest.xml", true) }
        val hasSettingsGradle = paths.any {
            val base = it.substringAfterLast('/')
            (base.equals("settings.gradle.kts", true) || base.equals("settings.gradle", true)) &&
                it.count { ch -> ch == '/' } <= 2
        }
        val hasRootBuildGradle = paths.any {
            val base = it.substringAfterLast('/')
            (base.equals("build.gradle.kts", true) || base.equals("build.gradle", true)) &&
                it.count { ch -> ch == '/' } <= 1
        }
        val isGradleNative = (hasAppGradle && hasManifest) ||
            (hasSettingsGradle && (hasAppGradle || hasRootBuildGradle || hasManifest))
        return if (isGradleNative) "GRADLE" else null
    }

    private fun packageJsonTextOf(entries: Map<String, ByteArray>): String {
        val entry = entries.entries.firstOrNull {
            it.key.substringAfterLast('/').equals("package.json", true) &&
                it.key.count { ch -> ch == '/' } <= 1
        } ?: return ""
        return entry.value.take(512 * 1024).toByteArray().toString(Charsets.UTF_8)
    }

    fun inspectAndCacheZip(
        context: Context,
        uri: Uri,
        displayName: String
    ): ImportedZipAnalysis {
        val cachedUri = copyUriToWorkspaceFile(context, uri, "zips", displayName.ifBlank { "project.zip" }) ?: uri
        val zipRead = readNormalizedZipEntries(context, cachedUri.toString())
        val entries = zipRead.entries

        val nativeKind = nativeProjectKind(entries.keys, packageJsonTextOf(entries))
        val isNativeAndroid = nativeKind != null
        val hasRootDistIndex = entries.keys.any {
            it.equals("dist/index.html", ignoreCase = true) ||
                it.equals("build/index.html", ignoreCase = true) ||
                it.equals("out/index.html", ignoreCase = true)
        }
        val hasPackageJson = entries.keys.any { it.equals("package.json", ignoreCase = true) }
        val hasTsxOrTs = entries.keys.any {
            it.endsWith(".tsx", ignoreCase = true) ||
                it.endsWith(".ts", ignoreCase = true) ||
                it.endsWith(".jsx", ignoreCase = true)
        }
        val hasAnyIndexHtml = entries.keys.any { it.endsWith("index.html", ignoreCase = true) }

        val hasPrebuiltApk = entries.entries.any { (path, bytes) ->
            path.endsWith(".apk", ignoreCase = true) && bytes.size > 10_000
        }
        val isNode = !isNativeAndroid && (hasPackageJson || hasTsxOrTs) && !hasRootDistIndex
        val note = when {
            nativeKind == "FLUTTER" -> "Native Flutter Project (Cloud Build Ready)"
            nativeKind == "REACT_NATIVE" -> "Native React Native Project (Cloud Build Ready)"
            nativeKind == "CAPACITOR" -> "Native Capacitor Project (Cloud Build Ready)"
            isNativeAndroid -> "Native Android Gradle Project (Kotlin/Compose Cloud Build Ready)"
            hasPrebuiltApk -> "Pre-built APK Archive (Instant On-Device Auto-Sign Ready)"
            hasRootDistIndex -> "Pre-built dist/ bundle (Instant & Offline Ready)"
            isNode -> "AI Studio / Vite React project (Live Runtime + Cloud Build Ready)"
            hasAnyIndexHtml -> "Static HTML/JS/CSS bundle"
            else -> "Web asset archive"
        }

        val detectedName = detectAppName(entries, displayName)
        val detectedPkg = if (isNativeAndroid) detectAndroidPackageName(entries) else null
        val detectedIconUri = detectAndCacheIcon(context, entries)
        val detectedPerms = detectPermissionsFromEntries(entries)

        return ImportedZipAnalysis(
            cachedZipUriString = cachedUri.toString(),
            summaryNote = listOfNotNull(note, zipRead.warningOrNull()).joinToString(" — "),
            entryCount = entries.size,
            isNodeProject = isNode,
            isNativeAndroid = isNativeAndroid,
            hasPrebuiltApk = hasPrebuiltApk,
            detectedAppName = detectedName,
            detectedPackageName = detectedPkg,
            detectedIconUriString = detectedIconUri,
            detectedPermissions = detectedPerms,
            droppedEntryCount = zipRead.droppedTotal
        )
    }

    fun detectPermissionsFromHtml(html: String): DetectedPermissions {
        return detectPermissionsFromTextChunks(listOf(html))
    }

    fun prepareWebAssetsForRuntime(
        context: Context,
        config: AppBuildConfig
    ): Map<String, ByteArray> {
        return when (config.sourceType) {
            SourceType.WEB_URL -> emptyMap()
            SourceType.HTML_CODE -> {
                val html = config.htmlContent.ifBlank { AppBuildConfig.DEFAULT_HTML_TEMPLATE }
                linkedMapOf("index.html" to html.toByteArray(Charsets.UTF_8))
            }
            SourceType.PROJECT_ZIP -> prepareZipWebAssets(context, config)
        }
    }

    private fun prepareZipWebAssets(
        context: Context,
        config: AppBuildConfig
    ): Map<String, ByteArray> {
        if (config.zipFileUriString.isBlank()) {
            return linkedMapOf("index.html" to AppBuildConfig.DEFAULT_HTML_TEMPLATE.toByteArray(Charsets.UTF_8))
        }

        val normalized = readNormalizedZipEntries(context, config.zipFileUriString).entries
        if (normalized.isEmpty()) {
            return linkedMapOf("index.html" to AppBuildConfig.DEFAULT_HTML_TEMPLATE.toByteArray(Charsets.UTF_8))
        }

        val isNativeAndroid = config.zipIsNativeAndroid ||
            nativeProjectKind(normalized.keys, packageJsonTextOf(normalized)) != null
        if (isNativeAndroid && !normalized.containsKey("index.html")) {
            val ktEntries = normalized.filter { (k, _) -> k.endsWith(".kt", true) || k.endsWith(".java", true) }
            val ktCount = ktEntries.size
            val xmlCount = normalized.keys.count { it.endsWith(".xml", true) }
            val permsList = config.activePermissionLabels

            // Extract Activities & Composable screens from source
            val activities = mutableSetOf<String>()
            val composables = mutableSetOf<String>()
            ktEntries.values.forEach { bytes ->
                val src = bytes.toString(Charsets.UTF_8)
                Regex("""class\s+([A-Za-z0-9_]+)\s*:\s*[A-Za-z0-9_.]*Activity""").findAll(src).forEach {
                    activities += it.groupValues[1]
                }
                Regex("""@Composable\s+(?:private\s+|internal\s+)?fun\s+([A-Z][A-Za-z0-9_]*(?:Screen|Dialog|Sheet|Bar|Card|Overlay|Panel|View))""").findAll(src).forEach {
                    composables += it.groupValues[1]
                }
            }

            // Extract key libraries from libs.versions.toml or app/build.gradle(.kts)
            val gradleText = (normalized["gradle/libs.versions.toml"] ?: normalized["android/gradle/libs.versions.toml"]
                ?: normalized["app/build.gradle.kts"] ?: normalized["app/build.gradle"]
                ?: normalized["android/app/build.gradle.kts"] ?: normalized["android/app/build.gradle"])
                ?.toString(Charsets.UTF_8).orEmpty()
            val techStack = buildList {
                if (gradleText.contains("compose", true)) add("Jetpack Compose")
                if (gradleText.contains("material3", true)) add("Material 3")
                if (gradleText.contains("room", true)) add("Room DB")
                if (gradleText.contains("datastore", true)) add("DataStore")
                if (gradleText.contains("navigation", true)) add("Navigation")
                if (gradleText.contains("retrofit", true) || gradleText.contains("okhttp", true)) add("Networking")
                if (gradleText.contains("coil", true)) add("Coil Images")
                if (gradleText.contains("ksp", true)) add("KSP")
                if (isEmpty()) add("Android Gradle")
            }

            // Embed detected app icon as data URI if available
            val iconDataUri = runCatching {
                if (config.iconUriString.isNotBlank()) {
                    val uri = Uri.parse(config.iconUriString)
                    val iconBytes = if (uri.scheme == "file" && uri.path != null) {
                        File(uri.path!!).takeIf { it.exists() }?.readBytes()
                    } else {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }
                    iconBytes?.let {
                        "data:image/png;base64," + android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP)
                    }
                } else null
            }.getOrNull()

            fun escapeHtmlText(s: String): String = s
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")

            val iconHtml = if (iconDataUri != null) {
                """<img src="$iconDataUri" style="width:56px;height:56px;border-radius:14px;object-fit:cover;border:1px solid #334155;" />"""
            } else {
                """<div style="width:56px;height:56px;border-radius:14px;background:#052e16;color:#34d399;display:flex;align-items:center;justify-content:center;font-weight:700;font-size:22px;">${escapeHtmlText(config.appName.take(1).uppercase().ifBlank { "A" })}</div>"""
            }

            val permsHtml = permsList.joinToString("") {
                "<span style='display:inline-block;background:#052e16;color:#34d399;border:1px solid #065f46;padding:4px 10px;border-radius:999px;font-size:11px;font-weight:600;margin:3px 4px 3px 0;'>${escapeHtmlText(it)}</span>"
            }
            val stackHtml = techStack.joinToString("") {
                "<span style='display:inline-block;background:#1e1b4b;color:#a5b4fc;border:1px solid #3730a3;padding:4px 10px;border-radius:999px;font-size:11px;font-weight:600;margin:3px 4px 3px 0;'>${escapeHtmlText(it)}</span>"
            }
            val screensList = (activities + composables).take(12)
            val screensHtml = if (screensList.isNotEmpty()) {
                screensList.joinToString("") {
                    "<div style='padding:6px 10px;background:#0f172a;border:1px solid #1e293b;border-radius:8px;font-family:monospace;font-size:12px;color:#e2e8f0;margin-bottom:6px;'>&#9656; ${escapeHtmlText(it)}</div>"
                }
            } else {
                "<div style='font-size:12px;color:#94a3b8;'>Standard Android Entry Point</div>"
            }

            val previewHtml = """
                <!DOCTYPE html>
                <html><head><meta name="viewport" content="width=device-width,initial-scale=1"/></head>
                <body style="margin:0;background:#090e1a;color:#f1f5f9;font-family:system-ui,-apple-system,sans-serif;padding:16px;">
                  <div style="max-width:480px;margin:0 auto;background:#111827;border:1px solid #263147;border-radius:20px;padding:18px;">
                    <div style="display:flex;align-items:center;gap:14px;margin-bottom:14px;">
                      $iconHtml
                      <div style="min-width:0;flex:1;">
                        <div style="display:inline-block;background:#052e16;color:#34d399;padding:2px 9px;border-radius:999px;font-size:10px;font-weight:700;letter-spacing:0.4px;margin-bottom:4px;">NATIVE ANDROID PROJECT</div>
                        <h2 style="margin:0;font-size:18px;color:#fff;">${escapeHtmlText(config.appName)}</h2>
                        <div style="font-family:monospace;color:#38bdf8;font-size:12px;word-break:break-all;">${escapeHtmlText(config.packageName)}</div>
                      </div>
                    </div>
                    <div style="background:#0f172a;border-radius:12px;padding:12px;font-size:12px;line-height:1.7;color:#cbd5e1;margin-bottom:14px;">
                      <div><strong>Source Archive:</strong> ${escapeHtmlText(config.zipFileName)} (${normalized.size} files)</div>
                      <div><strong>Codebase:</strong> $ktCount Kotlin/Java files &bull; $xmlCount XML resources</div>
                      <div><strong>Version:</strong> ${escapeHtmlText(config.versionName)} (Build ${config.versionCode})</div>
                    </div>
                    <div style="font-size:12px;font-weight:700;color:#94a3b8;margin-bottom:6px;">DETECTED STACK</div>
                    <div style="margin-bottom:12px;">$stackHtml</div>
                    <div style="font-size:12px;font-weight:700;color:#94a3b8;margin-bottom:6px;">DETECTED PERMISSIONS</div>
                    <div style="margin-bottom:14px;">$permsHtml</div>
                    <div style="font-size:12px;font-weight:700;color:#94a3b8;margin-bottom:6px;">ACTIVITIES &amp; UI COMPONENTS</div>
                    <div>$screensHtml</div>
                  </div>
                </body></html>
            """.trimIndent()
            return linkedMapOf("index.html" to previewHtml.toByteArray(Charsets.UTF_8))
        }

        // If dist/index.html, build/index.html, or out/index.html exists, use prebuilt output directly
        val prebuiltPrefix = listOf("dist/", "build/", "out/").firstOrNull { prefix ->
            normalized.keys.any { it.equals("${prefix}index.html", ignoreCase = true) }
        }
        if (prebuiltPrefix != null) {
            val outMap = linkedMapOf<String, ByteArray>()
            normalized.forEach { (path, bytes) ->
                if (path.startsWith(prebuiltPrefix, ignoreCase = true)) {
                    val rel = path.substring(prebuiltPrefix.length).trimStart('/')
                    if (rel.isNotBlank()) outMap[rel] = bytes
                }
            }
            if (outMap.containsKey("index.html")) return outMap
        }

        // Flatten public/ assets to root '/' just like Vite does
        val runtimeMap = linkedMapOf<String, ByteArray>()
        normalized.forEach { (path, bytes) ->
            runtimeMap[path] = bytes
            if (path.startsWith("public/", ignoreCase = true)) {
                val publicRel = path.substring("public/".length).trimStart('/')
                if (publicRel.isNotBlank() && !runtimeMap.containsKey(publicRel)) {
                    runtimeMap[publicRel] = bytes
                }
            }
        }

        // Ensure root index.html exists
        if (!runtimeMap.containsKey("index.html")) {
            val altHtmlKey = runtimeMap.keys.firstOrNull { it.equals("public/index.html", ignoreCase = true) }
                ?: runtimeMap.keys.firstOrNull { it.endsWith(".html", ignoreCase = true) }
            if (altHtmlKey != null) {
                runtimeMap["index.html"] = runtimeMap.getValue(altHtmlKey)
            }
        }

        val rawIndexHtml = runtimeMap["index.html"]?.toString(Charsets.UTF_8)
            ?: return linkedMapOf("index.html" to AppBuildConfig.DEFAULT_HTML_TEMPLATE.toByteArray(Charsets.UTF_8))

        val entryFromHtml = findModuleScriptSrc(rawIndexHtml)
        val hasTsxFiles = runtimeMap.keys.any {
            it.endsWith(".tsx", ignoreCase = true) ||
                it.endsWith(".ts", ignoreCase = true) ||
                it.endsWith(".jsx", ignoreCase = true)
        }
        val needsTranspiler = hasTsxFiles || (entryFromHtml != null && (
            entryFromHtml.endsWith(".tsx", ignoreCase = true) ||
                entryFromHtml.endsWith(".ts", ignoreCase = true) ||
                entryFromHtml.endsWith(".jsx", ignoreCase = true) ||
                runtimeMap.containsKey("package.json")
            ))

        if (!needsTranspiler) {
            return runtimeMap
        }

        // Transform index.html + inject __xd_boot.js for live TypeScript / JSX / Vite / AI Studio execution
        val entryPath = resolveEntryFile(entryFromHtml, runtimeMap.keys)
            ?: return runtimeMap

        val pkgDeps = parsePackageJsonDeps(runtimeMap["package.json"]?.toString(Charsets.UTF_8))
        val aliases = detectPathAliases(runtimeMap)
        val needsTailwind = shouldInjectTailwind(rawIndexHtml, runtimeMap, pkgDeps)
        val bootHtml = buildTranspilerIndexHtml(
            rawHtml = rawIndexHtml,
            entryPath = entryPath,
            filePaths = runtimeMap.keys.sorted(),
            aliases = aliases,
            pkgDeps = pkgDeps,
            injectTailwind = needsTailwind
        )

        runtimeMap["index.html"] = bootHtml.toByteArray(Charsets.UTF_8)
        runtimeMap["__xd_boot.js"] = BUILD_RUNTIME_BOOT_JS.toByteArray(Charsets.UTF_8)
        return runtimeMap
    }

    private fun readNormalizedZipEntries(context: Context, uriString: String): ZipReadResult {
        val raw = linkedMapOf<String, ByteArray>()
        var droppedOversize = 0
        var droppedOverCap = 0
        runCatching {
            val uri = Uri.parse(uriString)
            val stream = if (uri.scheme == "file" && uri.path != null) {
                File(uri.path!!).inputStream()
            } else {
                context.contentResolver.openInputStream(uri)
            }
            stream?.use { input ->
                ZipInputStream(input).use { zis ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null) {
                        if (raw.size >= 1000) {
                            if (!entry.isDirectory) droppedOverCap++
                            zis.closeEntry()
                            entry = zis.nextEntry
                            continue
                        }
                        val name = entry.name.replace('\\', '/').trimStart('/')
                        if (!entry.isDirectory &&
                            name.isNotBlank() &&
                            !AndroidProjectGenerator.isSecretFileName(name) &&
                            !name.contains("..") &&
                            !name.startsWith("__MACOSX/") &&
                            !name.contains("/__MACOSX/") &&
                            !name.contains("node_modules/") &&
                            !name.startsWith(".git/") &&
                            !name.contains("/.git/")
                        ) {
                            val bytes = zis.readBytes()
                            if (bytes.size <= 15 * 1024 * 1024) {
                                raw[name] = bytes
                            } else {
                                droppedOversize++
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
        }
        val result0 = ZipReadResult(raw, droppedOversize, droppedOverCap)
        lastZipDroppedWarning = result0.warningOrNull()
        if (raw.isEmpty()) return ZipReadResult(emptyMap(), droppedOversize, droppedOverCap)

        // Strip common single top-level wrapper directory if all entries share it
        val firstSegments = raw.keys.mapNotNull { path ->
            val slash = path.indexOf('/')
            if (slash > 0) path.substring(0, slash) else null
        }.toSet()
        val hasRootLevelFiles = raw.keys.any { !it.contains('/') }
        val wrapperPrefix = if (!hasRootLevelFiles && firstSegments.size == 1) {
            firstSegments.first() + "/"
        } else {
            ""
        }

        if (wrapperPrefix.isEmpty()) return result0
        val stripped = linkedMapOf<String, ByteArray>()
        raw.forEach { (k, v) ->
            val rel = k.removePrefix(wrapperPrefix)
            if (rel.isNotBlank()) stripped[rel] = v
        }
        return ZipReadResult(stripped, droppedOversize, droppedOverCap)
    }

    private fun detectAndroidPackageName(entries: Map<String, ByteArray>): String? {
        val gradleEntry = entries["app/build.gradle.kts"] ?: entries["app/build.gradle"]
            ?: entries["android/app/build.gradle.kts"] ?: entries["android/app/build.gradle"]
        if (gradleEntry != null) {
            val text = gradleEntry.toString(Charsets.UTF_8)
            val appIdMatch = Regex("""applicationId\s*(?:=\s*)?["']([a-zA-Z0-9_.]+)["']""").find(text)
            val appId = appIdMatch?.groupValues?.getOrNull(1)?.trim()
            if (!appId.isNullOrBlank() && !appId.equals("com.example", true)) return appId
            val nsMatch = Regex("""namespace\s*(?:=\s*)?["']([a-zA-Z0-9_.]+)["']""").find(text)
            val ns = nsMatch?.groupValues?.getOrNull(1)?.trim()
            if (!ns.isNullOrBlank() && !ns.equals("com.example", true)) return ns
        }
        val manifest = entries["app/src/main/AndroidManifest.xml"] ?: entries["src/main/AndroidManifest.xml"]
            ?: entries["android/app/src/main/AndroidManifest.xml"]
        if (manifest != null) {
            val pkgMatch = Regex("""package\s*=\s*["']([a-zA-Z0-9_.]+)["']""").find(manifest.toString(Charsets.UTF_8))
            val pkg = pkgMatch?.groupValues?.getOrNull(1)?.trim()
            if (!pkg.isNullOrBlank() && !pkg.equals("com.example", true)) return pkg
        }
        return null
    }

    private fun detectAppName(entries: Map<String, ByteArray>, zipFileName: String): String? {
        // 0. Android strings.xml / settings.gradle(.kts)
        val stringsXml = entries["app/src/main/res/values/strings.xml"] ?: entries["src/main/res/values/strings.xml"]
            ?: entries["android/app/src/main/res/values/strings.xml"]
        if (stringsXml != null) {
            val m = Regex("""<string\s+name\s*=\s*["']app_name["'][^>]*>([^<]+)</string>""", RegexOption.IGNORE_CASE)
                .find(stringsXml.toString(Charsets.UTF_8))
            val candidate = m?.groupValues?.getOrNull(1)?.trim()
            if (!candidate.isNullOrBlank() && candidate.lowercase() !in GENERIC_TITLES && !candidate.equals("my application", true)) {
                return candidate.take(40)
            }
        }
        val settingsGradle = entries["settings.gradle.kts"] ?: entries["settings.gradle"]
            ?: entries["android/settings.gradle.kts"] ?: entries["android/settings.gradle"]
        if (settingsGradle != null) {
            val m = Regex("""rootProject\.name\s*=\s*["']([^"']+)["']""").find(settingsGradle.toString(Charsets.UTF_8))
            val candidate = m?.groupValues?.getOrNull(1)?.trim()
            if (!candidate.isNullOrBlank() && candidate.lowercase() !in GENERIC_TITLES && !candidate.equals("my application", true)) {
                return candidate.take(40)
            }
        }

        // 1. metadata.json (Google AI Studio)
        entries.entries.firstOrNull { it.key.equals("metadata.json", ignoreCase = true) }?.let { entry ->
            runCatching {
                val name = JSONObject(entry.value.toString(Charsets.UTF_8)).optString("name", "").trim()
                if (name.isNotBlank() && name.lowercase() !in GENERIC_TITLES) return name
            }
        }

        // 2. manifest.json / manifest.webmanifest
        entries.entries.firstOrNull {
            it.key.equals("manifest.json", ignoreCase = true) ||
                it.key.equals("public/manifest.json", ignoreCase = true) ||
                it.key.equals("manifest.webmanifest", ignoreCase = true)
        }?.let { entry ->
            runCatching {
                val obj = JSONObject(entry.value.toString(Charsets.UTF_8))
                val candidate = obj.optString("name", "").trim()
                    .ifBlank { obj.optString("short_name", "").trim() }
                if (candidate.isNotBlank() && candidate.lowercase() !in GENERIC_TITLES) return candidate
            }
        }

        // 3. index.html <title>
        val indexBytes = entries["index.html"] ?: entries["dist/index.html"] ?: entries["build/index.html"]
        if (indexBytes != null) {
            val html = indexBytes.toString(Charsets.UTF_8)
            val titleMatch = Regex("<title[^>]*>([^<]+)</title>", RegexOption.IGNORE_CASE).find(html)
            val title = titleMatch?.groupValues?.getOrNull(1)?.trim()
            if (!title.isNullOrBlank() && title.lowercase() !in GENERIC_TITLES) {
                return title.take(40)
            }
        }

        // 4. package.json name
        entries["package.json"]?.let { pkgBytes ->
            runCatching {
                val rawName = JSONObject(pkgBytes.toString(Charsets.UTF_8)).optString("name", "").trim()
                if (rawName.isNotBlank() && rawName.lowercase() !in GENERIC_PKG_NAMES) {
                    return humanizeSlug(rawName)
                }
            }
        }

        // 5. ZIP filename
        val base = zipFileName.substringBeforeLast('.').trim()
        if (base.isNotBlank() && !base.equals("project", ignoreCase = true)) {
            return humanizeSlug(base)
        }
        return null
    }

    private fun humanizeSlug(raw: String): String {
        return raw.replace(Regex("[_-]+"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
            .take(36)
    }

    private fun detectAndCacheIcon(context: Context, entries: Map<String, ByteArray>): String? {
        val candidatePaths = mutableListOf<String>()

        // 1. manifest.json icons
        entries.entries.firstOrNull {
            it.key.equals("manifest.json", ignoreCase = true) ||
                it.key.equals("public/manifest.json", ignoreCase = true) ||
                it.key.equals("manifest.webmanifest", ignoreCase = true)
        }?.let { manifestEntry ->
            runCatching {
                val icons = JSONObject(manifestEntry.value.toString(Charsets.UTF_8)).optJSONArray("icons")
                if (icons != null) {
                    for (i in 0 until icons.length()) {
                        val src = icons.optJSONObject(i)?.optString("src", "")?.trimStart('/', '.')?.trim()
                        if (!src.isNullOrBlank()) {
                            candidatePaths += src
                            candidatePaths += "public/$src"
                        }
                    }
                }
            }
        }

        // 2. index.html <link rel="icon" / "apple-touch-icon">
        (entries["index.html"] ?: entries["dist/index.html"])?.let { idxBytes ->
            val html = idxBytes.toString(Charsets.UTF_8)
            val linkRegex = Regex("<link[^>]+href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>", RegexOption.IGNORE_CASE)
            linkRegex.findAll(html).forEach { m ->
                val tag = m.value.lowercase()
                if (tag.contains("icon")) {
                    val href = m.groupValues[1].trimStart('/', '.').substringBefore('?')
                    if (href.isNotBlank()) {
                        candidatePaths += href
                        candidatePaths += "public/$href"
                    }
                }
            }
        }

        // 3. Common web & Android mipmap icon filenames
        candidatePaths += listOf(
            "app/src/main/ic_launcher-playstore.png",
            "android/app/src/main/ic_launcher-playstore.png",
            "android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
            "android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
            "android/app/src/main/res/mipmap-xxhdpi/ic_launcher.png",
            "android/app/src/main/res/mipmap-xhdpi/ic_launcher.png",
            "app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
            "app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
            "app/src/main/res/mipmap-xxhdpi/ic_launcher.png",
            "app/src/main/res/mipmap-xxhdpi/ic_launcher.webp",
            "app/src/main/res/mipmap-xhdpi/ic_launcher.png",
            "app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png",
            "app/src/main/res/drawable/ic_launcher.png",
            "app/src/main/res/drawable/ic_launcher_foreground.png",
            "icon-512.png", "public/icon-512.png",
            "android-chrome-512x512.png", "public/android-chrome-512x512.png",
            "apple-touch-icon.png", "public/apple-touch-icon.png",
            "icon-192.png", "public/icon-192.png",
            "android-chrome-192x192.png", "public/android-chrome-192x192.png",
            "app-icon.png", "public/app-icon.png",
            "icon.png", "public/icon.png", "src/assets/icon.png", "assets/icon.png",
            "logo.png", "public/logo.png", "src/assets/logo.png", "assets/logo.png",
            "favicon.png", "public/favicon.png",
            "icon.jpg", "public/icon.jpg", "logo.jpg", "public/logo.jpg",
            "icon.webp", "public/icon.webp", "favicon.ico", "public/favicon.ico"
        )

        // Also scan any raster image whose name contains icon, logo, or ic_launcher
        entries.keys.filter { path ->
            val lower = path.lowercase()
            (lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")) &&
                (lower.contains("icon") || lower.contains("logo") || lower.contains("ic_launcher"))
        }.forEach { candidatePaths += it }

        for (candidate in candidatePaths.distinct()) {
            val key = entries.keys.firstOrNull { it.equals(candidate, ignoreCase = true) } ?: continue
            val bytes = entries[key] ?: continue
            if (key.endsWith(".svg", ignoreCase = true)) continue
            val bmp = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: continue
            val savedUri = runCatching {
                val dir = File(context.filesDir, "workspace/icons")
                dir.mkdirs()
                val outFile = File(dir, "auto_icon_${System.currentTimeMillis()}.png")
                val scaled = Bitmap.createScaledBitmap(bmp, 192, 192, true)
                FileOutputStream(outFile).use { fos ->
                    scaled.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                if (scaled !== bmp) scaled.recycle()
                bmp.recycle()
                Uri.fromFile(outFile).toString()
            }.getOrNull()
            if (savedUri != null) return savedUri
        }
        return null
    }

    private fun detectPermissionsFromEntries(entries: Map<String, ByteArray>): DetectedPermissions {
        var cam = false
        var mic = false
        var loc = false
        var vib = false
        var notif = false

        // 1. Check metadata.json requestFramePermissions explicitly
        entries.entries.firstOrNull { it.key.equals("metadata.json", ignoreCase = true) }?.let { metaEntry ->
            runCatching {
                val req = JSONObject(metaEntry.value.toString(Charsets.UTF_8)).optJSONArray("requestFramePermissions")
                if (req != null) {
                    for (i in 0 until req.length()) {
                        when (req.optString(i).lowercase()) {
                            "camera" -> cam = true
                            "microphone" -> mic = true
                            "geolocation", "location" -> loc = true
                        }
                    }
                }
            }
        }

        // 1b. Check AndroidManifest.xml <uses-permission> if present
        (entries["app/src/main/AndroidManifest.xml"] ?: entries["src/main/AndroidManifest.xml"]
            ?: entries["android/app/src/main/AndroidManifest.xml"])?.let { manifestBytes ->
            val xml = manifestBytes.toString(Charsets.UTF_8)
            if (xml.contains("android.permission.CAMERA")) cam = true
            if (xml.contains("android.permission.RECORD_AUDIO")) mic = true
            if (xml.contains("android.permission.ACCESS_FINE_LOCATION") || xml.contains("android.permission.ACCESS_COARSE_LOCATION")) loc = true
            if (xml.contains("android.permission.VIBRATE")) vib = true
            if (xml.contains("android.permission.POST_NOTIFICATIONS")) notif = true
        }

        // 2. Scan all source text files
        val textChunks = entries.entries.mapNotNull { (path, bytes) ->
            val ext = path.substringAfterLast('.', "").lowercase()
            if (ext in TEXT_EXTENSIONS && bytes.size <= 512 * 1024) {
                bytes.toString(Charsets.UTF_8)
            } else null
        }
        val scanned = detectPermissionsFromTextChunks(textChunks)
        return DetectedPermissions(
            location = loc || scanned.location,
            camera = cam || scanned.camera,
            microphone = mic || scanned.microphone,
            vibrate = vib || scanned.vibrate,
            notifications = notif || scanned.notifications
        )
    }

    private fun detectPermissionsFromTextChunks(chunks: List<String>): DetectedPermissions {
        var cam = false
        var mic = false
        var loc = false
        var vib = false
        var notif = false

        for (text in chunks) {
            if (!cam && (
                    Regex("""getUserMedia\s*\([^)]*video""", RegexOption.IGNORE_CASE).containsMatchIn(text) ||
                        Regex("""facingMode|BarcodeDetector|Html5Qrcode|jsQR|capture\s*=\s*['"](environment|user)['"]""", RegexOption.IGNORE_CASE).containsMatchIn(text)
                    )
            ) {
                cam = true
            }
            if (!mic && (
                    Regex("""getUserMedia\s*\([^)]*audio""", RegexOption.IGNORE_CASE).containsMatchIn(text) ||
                        Regex("""SpeechRecognition|webkitSpeechRecognition|MediaRecorder|createMediaStreamSource""", RegexOption.IGNORE_CASE).containsMatchIn(text)
                    )
            ) {
                mic = true
            }
            if (!loc && Regex("""navigator\.geolocation|geolocation\.(getCurrentPosition|watchPosition)""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                loc = true
            }
            if (!vib && Regex("""navigator\.vibrate\s*\(""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                vib = true
            }
            if (!notif && Regex("""Notification\.requestPermission|new\s+Notification\s*\(""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                notif = true
            }
        }
        return DetectedPermissions(location = loc, camera = cam, microphone = mic, vibrate = vib, notifications = notif)
    }

    private fun findModuleScriptSrc(html: String): String? {
        val scriptRegex = Regex("""<script\b([^>]*)>""", RegexOption.IGNORE_CASE)
        for (match in scriptRegex.findAll(html)) {
            val attrs = match.groupValues[1]
            if (attrs.contains("module", ignoreCase = true)) {
                val srcMatch = Regex("""src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(attrs)
                val src = srcMatch?.groupValues?.getOrNull(1)?.trim()
                if (!src.isNullOrBlank() && !src.startsWith("http://") && !src.startsWith("https://")) {
                    return src.trimStart('/').removePrefix("./")
                }
            }
        }
        return null
    }

    private fun resolveEntryFile(entryFromHtml: String?, keys: Set<String>): String? {
        val candidates = buildList {
            if (!entryFromHtml.isNullOrBlank()) {
                add(entryFromHtml)
                add("src/$entryFromHtml")
            }
            addAll(
                listOf(
                    "src/main.tsx", "src/index.tsx", "index.tsx", "main.tsx",
                    "src/main.ts", "src/index.ts", "index.ts",
                    "src/main.jsx", "src/index.jsx", "index.jsx",
                    "src/main.js", "src/index.js", "index.js",
                    "src/App.tsx", "App.tsx"
                )
            )
        }
        for (c in candidates) {
            val found = keys.firstOrNull { it.equals(c, ignoreCase = true) }
            if (found != null) return found
        }
        return keys.firstOrNull {
            it.endsWith(".tsx", ignoreCase = true) ||
                it.endsWith(".jsx", ignoreCase = true) ||
                it.endsWith(".ts", ignoreCase = true)
        }
    }

    private fun parsePackageJsonDeps(pkgJsonRaw: String?): Map<String, String> {
        if (pkgJsonRaw.isNullOrBlank()) return emptyMap()
        val out = linkedMapOf<String, String>()
        runCatching {
            val root = JSONObject(pkgJsonRaw)
            listOf("dependencies", "devDependencies").forEach { section ->
                val obj = root.optJSONObject(section) ?: return@forEach
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val name = keys.next()
                    val ver = obj.optString(name, "").trim()
                        .removePrefix("^")
                        .removePrefix("~")
                        .removePrefix(">=")
                        .trim()
                    if (name.isNotBlank() && !out.containsKey(name)) {
                        out[name] = ver.ifBlank { "latest" }
                    }
                }
            }
        }
        return out
    }

    private fun detectPathAliases(files: Map<String, ByteArray>): Map<String, String> {
        val aliases = linkedMapOf<String, String>()
        val hasSrc = files.keys.any { it.startsWith("src/", ignoreCase = true) }
        aliases["@/"] = if (hasSrc) "src/" else ""

        files["tsconfig.json"]?.let { bytes ->
            runCatching {
                val text = bytes.toString(Charsets.UTF_8)
                    .replace(Regex("""//.*"""), "")
                    .replace(Regex("""/\*[\s\S]*?\*/"""), "")
                val paths = JSONObject(text).optJSONObject("compilerOptions")?.optJSONObject("paths")
                if (paths != null) {
                    val keys = paths.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val arr = paths.optJSONArray(k)
                        val target = arr?.optString(0)?.removeSuffix("*")?.trimStart('.', '/')
                        if (target != null) {
                            aliases[k.removeSuffix("*")] = target
                        }
                    }
                }
            }
        }
        return aliases
    }

    private fun shouldInjectTailwind(
        rawHtml: String,
        files: Map<String, ByteArray>,
        pkgDeps: Map<String, String>
    ): Boolean {
        if (Regex("""<script\b[^>]+src\s*=\s*["'][^"']*cdn\.tailwindcss\.com[^"']*["']""", RegexOption.IGNORE_CASE).containsMatchIn(rawHtml)) {
            return false
        }
        if (pkgDeps.containsKey("tailwindcss")) return true
        return files.entries.any { (path, bytes) ->
            path.endsWith(".css", ignoreCase = true) && bytes.size < 256 * 1024 && (
                bytes.toString(Charsets.UTF_8).contains("@tailwind") ||
                    bytes.toString(Charsets.UTF_8).contains("tailwindcss")
                )
        } || files.entries.any { (path, bytes) ->
            (path.endsWith(".tsx", ignoreCase = true) || path.endsWith(".jsx", ignoreCase = true)) &&
                bytes.size < 256 * 1024 &&
                bytes.toString(Charsets.UTF_8).contains("className=")
        }
    }

    private fun buildTranspilerIndexHtml(
        rawHtml: String,
        entryPath: String,
        filePaths: List<String>,
        aliases: Map<String, String>,
        pkgDeps: Map<String, String>,
        injectTailwind: Boolean
    ): String {
        // Parse any existing importmap from rawHtml
        val existingImports = linkedMapOf<String, String>()
        val importMapRegex = Regex("""<script[^>]+type\s*=\s*["']importmap["'][^>]*>([\s\S]*?)</script>""", RegexOption.IGNORE_CASE)
        importMapRegex.find(rawHtml)?.let { m ->
            runCatching {
                val importsObj = JSONObject(m.groupValues[1].trim()).optJSONObject("imports")
                if (importsObj != null) {
                    val keys = importsObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        existingImports[k] = importsObj.optString(k, "")
                    }
                }
            }
        }

        val reactFromMap = existingImports["react"]?.let { url ->
            Regex("""react@([^/?&]+)""").find(url)?.groupValues?.getOrNull(1)?.removePrefix("^")?.removePrefix("~")
        }
        val reactVer = pkgDeps["react"]?.takeIf { it != "latest" && it.firstOrNull()?.isDigit() == true }
            ?: reactFromMap
            ?: "19"
        val reactDomVer = pkgDeps["react-dom"]?.takeIf { it != "latest" && it.firstOrNull()?.isDigit() == true }
            ?: reactFromMap
            ?: reactVer

        // Strip Vite client & local module script tags regardless of attribute ordering
        var cleaned = rawHtml.replace(
            Regex("""<script\b[^>]*>(?:\s*</script>)?""", RegexOption.IGNORE_CASE)
        ) { match ->
            val tag = match.value
            val isVite = tag.contains("@vite/client", ignoreCase = true)
            val isModule = Regex("""type\s*=\s*["']module["']""", RegexOption.IGNORE_CASE).containsMatchIn(tag)
            val src = Regex("""src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.getOrNull(1)
            val isLocalModule = isModule && src != null && !src.startsWith("http://") && !src.startsWith("https://")
            if (isVite || isLocalModule) "" else tag
        }

        // Normalize root-relative stylesheet hrefs regardless of attribute order
        cleaned = cleaned.replace(
            Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
        ) { match ->
            val tag = match.value
            if (tag.contains("stylesheet", ignoreCase = true)) {
                tag.replace(Regex("""(href\s*=\s*["'])/(?!/)([^"']+)["']""", RegexOption.IGNORE_CASE)) { m ->
                    "${m.groupValues[1]}./${m.groupValues[2]}\""
                }
            } else {
                tag
            }
        }

        val metaJson = JSONObject().apply {
            put("entry", entryPath)
            put("files", JSONArray(filePaths))
            put("aliases", JSONObject(aliases))
            put("pkgDeps", JSONObject(pkgDeps))
            put("existingImports", JSONObject(existingImports))
            put("reactVer", reactVer)
            put("reactDomVer", reactDomVer)
        }.toString()

        val headInjection = buildString {
            if (!cleaned.contains("viewport", ignoreCase = true)) {
                append("""<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />""" + "\n")
            }
            append("""<script>window.process = window.process || { env: { NODE_ENV: "production", API_KEY: "", GEMINI_API_KEY: "" } }; window.__XD_BOOT_META__ = $metaJson;</script>""" + "\n")
            if (injectTailwind) {
                append("""<script src="https://cdn.tailwindcss.com"></script>""" + "\n")
            }
        }

        val bootScripts = """
            <script src="https://cdn.jsdelivr.net/npm/@babel/standalone@7.26.9/babel.min.js" onerror="window.__XD_BABEL_CDN_ERR__=true"></script>
            <script type="module" src="./__xd_boot.js"></script>
        """.trimIndent()

        cleaned = if (cleaned.contains("</head>", ignoreCase = true)) {
            cleaned.replaceFirst(Regex("</head>", RegexOption.IGNORE_CASE), "$headInjection</head>")
        } else {
            "<head>$headInjection</head>$cleaned"
        }

        cleaned = if (cleaned.contains("</body>", ignoreCase = true)) {
            cleaned.replaceFirst(Regex("</body>", RegexOption.IGNORE_CASE), "$bootScripts\n</body>")
        } else {
            "$cleaned\n$bootScripts"
        }
        return cleaned
    }

    private const val BUILD_RUNTIME_BOOT_JS = """
(async function() {
  const meta = window.__XD_BOOT_META__;
  if (!meta) return;

  function showBootError(title, details) {
    console.error(title, details);
    const existing = document.getElementById('__xd_err_overlay');
    if (existing) return;
    const div = document.createElement('div');
    div.id = '__xd_err_overlay';
    div.style.cssText = 'position:fixed;inset:0;z-index:999999;background:#0b111e;color:#f1f5f9;font-family:system-ui,sans-serif;padding:24px;overflow:auto;display:flex;align-items:center;justify-content:center;';
    div.innerHTML = '<div style="max-width:480px;width:100%;background:#111827;border:1px solid #ef4444;border-radius:16px;padding:20px;"><h3 style="margin:0 0 8px;color:#f87171;">' + title + '</h3><pre style="white-space:pre-wrap;word-break:break-word;font-size:12px;color:#cbd5e1;margin:0;">' + String(details) + '</pre></div>';
    document.body.appendChild(div);
  }

  window.addEventListener('error', (e) => {
    if (!document.getElementById('root')?.hasChildNodes()) {
      showBootError('Runtime Error', e.message || e.error || 'Unknown script error');
    }
  });
  window.addEventListener('unhandledrejection', (e) => {
    if (!document.getElementById('root')?.hasChildNodes()) {
      showBootError('Unhandled Promise Error', e.reason?.stack || e.reason || 'Promise rejected');
    }
  });

  if (!window.Babel) {
    await new Promise((resolve) => {
      const s = document.createElement('script');
      s.src = 'https://unpkg.com/@babel/standalone@7.26.9/babel.min.js';
      s.onload = resolve;
      s.onerror = resolve;
      document.head.appendChild(s);
    });
  }

  if (!window.Babel) {
    showBootError('Compiler Offline', 'TypeScript/React compiler requires an active internet connection on first launch.');
    return;
  }

  const fileSet = new Set(meta.files || []);
  const fileMapLower = new Map();
  for (const f of fileSet) fileMapLower.set(f.toLowerCase(), f);

  function normalizePath(p) {
    const parts = [];
    for (const seg of p.split('/')) {
      if (!seg || seg === '.') continue;
      if (seg === '..') { if (parts.length) parts.pop(); }
      else parts.push(seg);
    }
    return parts.join('/');
  }

  function resolveLocalFile(spec, fromPath) {
    let candidate = spec;
    const aliases = meta.aliases || {};
    let matchedAlias = false;
    for (const [prefix, target] of Object.entries(aliases)) {
      if (candidate.startsWith(prefix)) {
        candidate = target + candidate.slice(prefix.length);
        matchedAlias = true;
        break;
      }
    }
    if (!matchedAlias) {
      if (candidate.startsWith('/')) {
        candidate = candidate.slice(1);
      } else if (candidate.startsWith('./') || candidate.startsWith('../')) {
        const baseDir = fromPath.includes('/') ? fromPath.slice(0, fromPath.lastIndexOf('/')) : '';
        candidate = normalizePath((baseDir ? baseDir + '/' : '') + candidate);
      } else {
        return null;
      }
    } else {
      candidate = normalizePath(candidate);
    }

    const exts = ['', '.tsx', '.ts', '.jsx', '.js', '.mjs', '.json', '.css',
      '/index.tsx', '/index.ts', '/index.jsx', '/index.js'];
    for (const ext of exts) {
      const test = candidate + ext;
      if (fileSet.has(test)) return test;
      const lower = fileMapLower.get(test.toLowerCase());
      if (lower) return lower;
    }
    return null;
  }

  function resolveBarePackage(spec) {
    const existing = meta.existingImports || {};
    if (existing[spec]) return existing[spec];
    for (const [k, url] of Object.entries(existing)) {
      if (k.endsWith('/') && spec.startsWith(k)) {
        return url + spec.slice(k.length);
      }
    }
    const deps = meta.pkgDeps || {};
    const reactVer = meta.reactVer || '19';
    const reactDomVer = meta.reactDomVer || reactVer;
    const depsQuery = '?deps=react@' + encodeURIComponent(reactVer) + ',react-dom@' + encodeURIComponent(reactDomVer);

    if (spec === 'react') return 'https://esm.sh/react@' + encodeURIComponent(reactVer);
    if (spec.startsWith('react/')) return 'https://esm.sh/react@' + encodeURIComponent(reactVer) + '/' + spec.slice(6);
    if (spec === 'react-dom') return 'https://esm.sh/react-dom@' + encodeURIComponent(reactDomVer) + '?deps=react@' + encodeURIComponent(reactVer);
    if (spec.startsWith('react-dom/')) return 'https://esm.sh/react-dom@' + encodeURIComponent(reactDomVer) + '/' + spec.slice(10) + '?deps=react@' + encodeURIComponent(reactVer);

    const parts = spec.split('/');
    const pkgName = spec.startsWith('@') && parts.length >= 2 ? parts[0] + '/' + parts[1] : parts[0];
    const subPath = spec.slice(pkgName.length);
    const ver = deps[pkgName];
    if (ver && ver !== 'latest') {
      return 'https://esm.sh/' + pkgName + '@' + encodeURIComponent(ver) + subPath + depsQuery;
    }
    return 'https://esm.sh/' + spec + depsQuery;
  }

  const blobCache = new Map();
  const loadingStack = new Set();

  async function compileModule(path) {
    if (blobCache.has(path)) return blobCache.get(path);
    if (loadingStack.has(path)) {
      throw new Error('Circular dependency involving ' + path);
    }
    loadingStack.add(path);

    try {
      const url = './' + path.split('/').map(encodeURIComponent).join('/');
      const resp = await fetch(url);
      if (!resp.ok) throw new Error('Failed to load ' + path + ' (' + resp.status + ')');

      if (path.endsWith('.css')) {
        let cssText = await resp.text();
        cssText = cssText.replace(/@import\s+["']tailwindcss["']\s*;?/g, '').replace(/@tailwind\s+[^;]+;/g, '');
        const style = document.createElement('style');
        style.setAttribute('data-xd-css', path);
        style.textContent = cssText;
        document.head.appendChild(style);
        const blobUrl = URL.createObjectURL(new Blob(['export default {};'], { type: 'application/javascript' }));
        blobCache.set(path, blobUrl);
        return blobUrl;
      }

      if (path.endsWith('.json')) {
        const jsonText = await resp.text();
        const blobUrl = URL.createObjectURL(new Blob(['export default ' + jsonText + ';'], { type: 'application/javascript' }));
        blobCache.set(path, blobUrl);
        return blobUrl;
      }

      if (!/\.(tsx?|jsx?|mjs|cjs)$/i.test(path)) {
        const blobUrl = URL.createObjectURL(new Blob(['export default ' + JSON.stringify(url) + ';'], { type: 'application/javascript' }));
        blobCache.set(path, blobUrl);
        return blobUrl;
      }

      let rawCode = await resp.text();
      rawCode = rawCode.replace(/import\.meta\.env/g, '({DEV:false,PROD:true,MODE:"production",BASE_URL:"./"})');

      const collectedSpecs = new Set();
      const collectPlugin = function() {
        return {
          visitor: {
            ImportDeclaration(p) { if (p.node.source) collectedSpecs.add(p.node.source.value); },
            ExportNamedDeclaration(p) { if (p.node.source) collectedSpecs.add(p.node.source.value); },
            ExportAllDeclaration(p) { if (p.node.source) collectedSpecs.add(p.node.source.value); },
            CallExpression(p) {
              if (p.node.callee && p.node.callee.type === 'Import' && p.node.arguments[0] && p.node.arguments[0].type === 'StringLiteral') {
                collectedSpecs.add(p.node.arguments[0].value);
              }
            }
          }
        };
      };

      const isTs = /\.tsx?$/i.test(path);
      const isJsx = /\.(tsx|jsx)$/i.test(path);
      const presets = [];
      if (isTs) presets.push(['typescript', { isTSX: isJsx, allExtensions: true }]);
      presets.push(['react', { runtime: 'automatic' }]);

      // Pass 1: Transpile TS/JSX to ES module JS & collect runtime dependencies
      const pass1 = window.Babel.transform(rawCode, {
        filename: path,
        presets,
        plugins: [collectPlugin],
        sourceType: 'module'
      });

      const resolvedMap = new Map();
      for (const spec of collectedSpecs) {
        if (spec.startsWith('http://') || spec.startsWith('https://') || spec.startsWith('data:') || spec.startsWith('blob:')) {
          resolvedMap.set(spec, spec);
        } else {
          const local = resolveLocalFile(spec, path);
          if (local) {
            const depBlob = await compileModule(local);
            resolvedMap.set(spec, depBlob);
          } else {
            resolvedMap.set(spec, resolveBarePackage(spec));
          }
        }
      }

      // Pass 2: Rewrite specifiers in AST accurately
      const rewritePlugin = function() {
        return {
          visitor: {
            ImportDeclaration(p) {
              if (p.node.source && resolvedMap.has(p.node.source.value)) {
                p.node.source.value = resolvedMap.get(p.node.source.value);
              }
            },
            ExportNamedDeclaration(p) {
              if (p.node.source && resolvedMap.has(p.node.source.value)) {
                p.node.source.value = resolvedMap.get(p.node.source.value);
              }
            },
            ExportAllDeclaration(p) {
              if (p.node.source && resolvedMap.has(p.node.source.value)) {
                p.node.source.value = resolvedMap.get(p.node.source.value);
              }
            },
            CallExpression(p) {
              if (p.node.callee && p.node.callee.type === 'Import' && p.node.arguments[0] && p.node.arguments[0].type === 'StringLiteral') {
                const v = p.node.arguments[0].value;
                if (resolvedMap.has(v)) p.node.arguments[0].value = resolvedMap.get(v);
              }
            }
          }
        };
      };

      const pass2 = window.Babel.transform(pass1.code, {
        filename: path + '.js',
        plugins: [rewritePlugin],
        sourceType: 'module'
      });

      const blobUrl = URL.createObjectURL(new Blob([pass2.code], { type: 'application/javascript' }));
      blobCache.set(path, blobUrl);
      return blobUrl;
    } finally {
      loadingStack.delete(path);
    }
  }

  try {
    const reactUrl = resolveBarePackage('react');
    try {
      const reactMod = await import(reactUrl);
      window.React = reactMod.default || reactMod;
    } catch (_) {}
    const entryBlob = await compileModule(meta.entry);
    await import(entryBlob);
  } catch (err) {
    showBootError('App Load Failed', err?.stack || err?.message || String(err));
  }
})();
"""
}
