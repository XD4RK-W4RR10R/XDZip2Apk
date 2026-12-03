package com.example.data.generator

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.data.model.AppBuildConfig
import com.example.data.model.SourceType
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class LocalApkBuildResult(
    val fileName: String,
    val fileSizeBytes: Long,
    val savedLocationLabel: String,
    val localApkPath: String,
    val apkBytes: ByteArray,
    val packageName: String,
    val warnings: List<String> = emptyList()
)

/**
 * Generates a real, signed, installable Android APK directly on-device without requiring
 * GitHub or any external server. Packages URL, HTML, or Web/AI Studio ZIP assets alongside
 * runtime config, custom icon, auto-detected permissions, and patched binary AndroidManifest.xml + resources.arsc.
 */
object OnDeviceApkBuilder {

    private const val STUB_ASSET_NAME = "apkforge_stub.apk"
    private const val STUB_PKG_PLACEHOLDER = "com.apkforge.stub.template00000000"
    private const val STUB_LABEL_PLACEHOLDER = "APKForgeStubAppLabelPlaceholder0000000000000000000000"
    private const val STUB_VERSION_PLACEHOLDER = "1.0.0"

    fun buildInstantApk(context: Context, config: AppBuildConfig): LocalApkBuildResult {
        val pkg = AndroidProjectGenerator.sanitizePackageName(config.packageName)
        val appLabel = config.appName.trim().ifEmpty { "XD AI App" }
        val versionName = config.versionName.trim().ifEmpty { "1.0.0" }
        val warnings = mutableListOf<String>()

        if (config.sourceType == SourceType.PROJECT_ZIP && config.zipFileUriString.isNotBlank()) {
            val prebuiltApkBytes = extractPrebuiltApkFromZip(context, config.zipFileUriString)
            if (prebuiltApkBytes != null) {
                val resignedBytes = stripSignaturesAndResignApk(context, prebuiltApkBytes, appLabel)
                val fileName = "${config.safeSlug}-v${versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}-signed.apk"
                val internalPath = saveInternalBuildCopy(context, fileName, resignedBytes)
                val savedLabel = saveApkToDownloads(context, fileName, resignedBytes)
                warnings += "Pre-built native APK extracted from ZIP and auto-signed on-device (APK Signature Scheme v2)."
                return LocalApkBuildResult(
                    fileName = fileName,
                    fileSizeBytes = resignedBytes.size.toLong(),
                    savedLocationLabel = savedLabel,
                    localApkPath = internalPath,
                    apkBytes = resignedBytes,
                    packageName = pkg,
                    warnings = warnings
                )
            }
            if (config.zipIsNativeAndroid) {
                throw IllegalStateException(
                    "Native Android Kotlin/Gradle source detected (${config.zipFileName}). " +
                        "Android Gradle/Kotlin compilation requires Cloud Build: tap 'Build Native APK & Publish GitHub Release' below to compile an auto-signed native APK & AAB."
                )
            }
        }

        val stubEntries = readStubEntries(context)
        val rawManifest = stubEntries["AndroidManifest.xml"]
            ?: error("Missing AndroidManifest.xml in stub template")
        val rawArsc = stubEntries["resources.arsc"]
            ?: error("Missing resources.arsc in stub template")
        val classesDex = stubEntries["classes.dex"]
            ?: error("Missing classes.dex in stub template")

        val enabledPermissions = buildEnabledPermissionsSet(config)
        val patchedManifest = patchBinaryManifest(
            manifestBytes = rawManifest,
            newPackage = pkg,
            newLabel = appLabel,
            newVersionName = versionName,
            newVersionCode = config.versionCode,
            enabledPermissions = enabledPermissions
        )
        val patchedArsc = patchResourcesArscPackage(rawArsc, pkg)
        val iconPng = buildIconPngBytes(context, config)
        val configJsonBytes = buildConfigJson(config, appLabel).toByteArray(Charsets.UTF_8)

        val wwwMap = WebBundlePreparer.prepareWebAssetsForRuntime(context, config)
        if (config.sourceType == SourceType.PROJECT_ZIP && config.zipIsNodeProject) {
            warnings += "AI Studio / React TypeScript bundle compiled with embedded runtime loader (requires internet on first launch for CDN dependencies)."
        }

        // Package unsigned APK with 4-byte aligned STORED resources.arsc (required on Android 11+ R+)
        val unsignedBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                // 1. resources.arsc MUST be STORED & 4-byte aligned
                writeStoredAlignedEntry(zos, "resources.arsc", patchedArsc, currentStream = baos)
                // 2. AndroidManifest.xml
                writeDeflatedEntry(zos, "AndroidManifest.xml", patchedManifest)
                // 3. classes.dex
                writeDeflatedEntry(zos, "classes.dex", classesDex)
                // 4. Icon
                writeStoredAlignedEntry(zos, "res/mipmap-xxxhdpi-v4/ic_launcher.png", iconPng, currentStream = baos)
                // 5. Runtime configuration
                writeDeflatedEntry(zos, "assets/apkforge_config.json", configJsonBytes)
                // 6. Web / HTML / ZIP contents
                wwwMap.forEach { (relPath, data) ->
                    val clean = relPath.trimStart('/')
                    if (clean.isNotBlank()) {
                        writeDeflatedEntry(zos, "assets/www/$clean", data)
                    }
                }
            }
            baos.toByteArray()
        }

        val (privateKey, cert) = ApkSigner.loadOrCreatePersistentKeyAndCert(context, appLabel)
        val signedBytes = ApkSigner.signApkV2(unsignedBytes, privateKey, cert)

        val fileName = "${config.safeSlug}-v${versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.apk"
        val internalPath = saveInternalBuildCopy(context, fileName, signedBytes)
        val savedLabel = saveApkToDownloads(context, fileName, signedBytes)

        return LocalApkBuildResult(
            fileName = fileName,
            fileSizeBytes = signedBytes.size.toLong(),
            savedLocationLabel = savedLabel,
            localApkPath = internalPath,
            apkBytes = signedBytes,
            packageName = pkg,
            warnings = warnings
        )
    }

    private fun extractPrebuiltApkFromZip(context: Context, uriString: String): ByteArray? {
        return runCatching {
            val uri = Uri.parse(uriString)
            val stream = if (uri.scheme == "file" && uri.path != null) {
                File(uri.path!!).inputStream()
            } else {
                context.contentResolver.openInputStream(uri)
            }
            var bestApk: ByteArray? = null
            stream?.use { input ->
                ZipInputStream(input).use { zis ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name.trimStart('/')
                        if (!entry.isDirectory && name.endsWith(".apk", ignoreCase = true) && !name.startsWith("__MACOSX")) {
                            val bytes = zis.readBytes()
                            if (bytes.size > 10_000 && (bestApk == null || bytes.size > bestApk!!.size)) {
                                bestApk = bytes
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            bestApk
        }.getOrNull()
    }

    private fun stripSignaturesAndResignApk(context: Context, rawApkBytes: ByteArray, signerLabel: String): ByteArray {
        val cleanedUnsigned = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                ZipInputStream(rawApkBytes.inputStream()).use { zis ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        val isOldSig = name.startsWith("META-INF/") &&
                            (name.endsWith(".SF", ignoreCase = true) ||
                                name.endsWith(".RSA", ignoreCase = true) ||
                                name.endsWith(".DSA", ignoreCase = true) ||
                                name.endsWith(".EC", ignoreCase = true) ||
                                name.equals("META-INF/MANIFEST.MF", ignoreCase = true))
                        if (!entry.isDirectory && !isOldSig) {
                            val data = zis.readBytes()
                            if (entry.method == ZipEntry.STORED) {
                                writeStoredAlignedEntry(zos, name, data, currentStream = baos)
                            } else {
                                writeDeflatedEntry(zos, name, data)
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            baos.toByteArray()
        }
        val (privateKey, cert) = ApkSigner.loadOrCreatePersistentKeyAndCert(context, signerLabel)
        return ApkSigner.signApkV2(cleanedUnsigned, privateKey, cert)
    }

    fun buildEnabledPermissionsSet(config: AppBuildConfig): Set<String> = buildSet {
        add("android.permission.INTERNET")
        add("android.permission.ACCESS_NETWORK_STATE")
        if (config.permLocation) {
            add("android.permission.ACCESS_COARSE_LOCATION")
            add("android.permission.ACCESS_FINE_LOCATION")
        }
        if (config.permCamera) {
            add("android.permission.CAMERA")
        }
        if (config.permMicrophone) {
            add("android.permission.RECORD_AUDIO")
            add("android.permission.MODIFY_AUDIO_SETTINGS")
        }
        if (config.permVibrate) {
            add("android.permission.VIBRATE")
        }
        if (config.permNotifications) {
            add("android.permission.POST_NOTIFICATIONS")
        }
    }

    private fun readStubEntries(context: Context): Map<String, ByteArray> {
        val map = linkedMapOf<String, ByteArray>()
        context.assets.open(STUB_ASSET_NAME).use { input ->
            ZipInputStream(input).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        map[entry.name] = zis.readBytes()
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        return map
    }

    private fun buildConfigJson(config: AppBuildConfig, appLabel: String): String {
        return JSONObject().apply {
            put("appName", appLabel)
            put("sourceType", config.sourceType.name)
            put("websiteUrl", config.websiteUrl.trim())
            put("accentHex", config.accentHex)
            put("splashBgHex", config.splashBgHex)
            put("splashTagline", config.splashTagline)
            put("splashDurationMs", config.splashDurationMs)
            put("enableSplashScreen", config.enableSplashScreen)
            put("enableOfflinePage", config.enableOfflinePage)
            put("offlineMessage", config.offlineMessage)
            put("jsEnabled", config.jsEnabled)
            put("domStorageEnabled", config.domStorageEnabled)
            put("zoomEnabled", config.zoomEnabled)
            put("allowFileAccess", config.allowFileAccess)
            put("openExternalInBrowser", config.openExternalInBrowser)
            put("fullscreenMode", config.fullscreenMode)
            put("showProgressBar", config.showProgressBar)
            put("permLocation", config.permLocation)
            put("permCamera", config.permCamera)
            put("permMicrophone", config.permMicrophone)
            put("permNotifications", config.permNotifications)
            put("customUserAgent", config.customUserAgent)
            put("customJsInjection", config.customJsInjection)
            put("orientation", config.orientation.name)
        }.toString()
    }

    private fun buildIconPngBytes(context: Context, config: AppBuildConfig): ByteArray {
        if (config.iconUriString.isNotBlank()) {
            runCatching {
                val uri = Uri.parse(config.iconUriString)
                val stream = if (uri.scheme == "file" && uri.path != null) {
                    File(uri.path!!).inputStream()
                } else {
                    context.contentResolver.openInputStream(uri)
                }
                stream?.use { input ->
                    val bmp = BitmapFactory.decodeStream(input)
                    if (bmp != null) {
                        val scaled = Bitmap.createScaledBitmap(bmp, 192, 192, true)
                        return ByteArrayOutputStream().use { out ->
                            scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
                            if (scaled !== bmp) scaled.recycle()
                            bmp.recycle()
                            out.toByteArray()
                        }
                    }
                }
            }
        }
        // Generate clean branded vector-like icon PNG dynamically
        val bmp = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = runCatching { android.graphics.Color.parseColor(config.splashBgHex) }
                .getOrDefault(0xFF0B111E.toInt())
        }
        canvas.drawRect(0f, 0f, 192f, 192f, bgPaint)
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = runCatching { android.graphics.Color.parseColor(config.accentHex) }
                .getOrDefault(0xFF00D084.toInt())
        }
        canvas.drawRoundRect(RectF(28f, 28f, 164f, 164f), 36f, 36f, accentPaint)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 84f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val letter = config.appName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "X"
        val y = 96f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(letter, 96f, y, textPaint)
        return ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            bmp.recycle()
            out.toByteArray()
        }
    }

    /**
     * Rebuilds the AXML ResStringPool chunk with updated package, label, and versionName strings,
     * patches versionCode integer attribute in-place, and prunes unused <uses-permission> elements.
     */
    fun patchBinaryManifest(
        manifestBytes: ByteArray,
        newPackage: String,
        newLabel: String,
        newVersionName: String,
        newVersionCode: Int,
        enabledPermissions: Set<String> = setOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE"
        )
    ): ByteArray {
        val buf = ByteBuffer.wrap(manifestBytes).order(ByteOrder.LITTLE_ENDIAN)
        val spOffset = 8
        val spHeaderSize = buf.getShort(spOffset + 2).toInt() and 0xFFFF
        val spOldSize = buf.getInt(spOffset + 4)
        val stringCount = buf.getInt(spOffset + 8)
        val flags = buf.getInt(spOffset + 16)
        val isUtf8 = (flags and (1 shl 8)) != 0
        val stringsStart = buf.getInt(spOffset + 20)

        val strings = MutableList(stringCount) { "" }
        val poolDataBase = spOffset + stringsStart
        for (i in 0 until stringCount) {
            val relOff = buf.getInt(spOffset + spHeaderSize + i * 4)
            var p = poolDataBase + relOff
            if (isUtf8) {
                var u16 = manifestBytes[p++].toInt() and 0xFF
                if ((u16 and 0x80) != 0) u16 = ((u16 and 0x7F) shl 8) or (manifestBytes[p++].toInt() and 0xFF)
                var u8 = manifestBytes[p++].toInt() and 0xFF
                if ((u8 and 0x80) != 0) u8 = ((u8 and 0x7F) shl 8) or (manifestBytes[p++].toInt() and 0xFF)
                strings[i] = String(manifestBytes, p, u8, Charsets.UTF_8)
            } else {
                val u16Len = buf.getShort(p).toInt() and 0xFFFF
                p += 2
                strings[i] = String(manifestBytes, p, u16Len * 2, Charsets.UTF_16LE)
            }
        }

        var versionCodeNameIdx = -1
        var usesPermTagIdx = -1
        var nameAttrIdx = -1
        for (i in strings.indices) {
            when (strings[i]) {
                STUB_PKG_PLACEHOLDER -> strings[i] = newPackage
                STUB_LABEL_PLACEHOLDER -> strings[i] = newLabel
                STUB_VERSION_PLACEHOLDER -> strings[i] = newVersionName
                "versionCode" -> versionCodeNameIdx = i
                "uses-permission" -> usesPermTagIdx = i
                "name" -> nameAttrIdx = i
            }
        }

        val rawStringsOut = ByteArrayOutputStream()
        val newOffsets = IntArray(stringCount)
        for (i in 0 until stringCount) {
            newOffsets[i] = rawStringsOut.size()
            val chars = strings[i]
            if (isUtf8) {
                val u8 = chars.toByteArray(Charsets.UTF_8)
                writeLen8(rawStringsOut, chars.length)
                writeLen8(rawStringsOut, u8.size)
                rawStringsOut.write(u8)
                rawStringsOut.write(0)
            } else {
                val u16 = chars.toByteArray(Charsets.UTF_16LE)
                rawStringsOut.write(chars.length and 0xFF)
                rawStringsOut.write((chars.length ushr 8) and 0xFF)
                rawStringsOut.write(u16)
                rawStringsOut.write(0)
                rawStringsOut.write(0)
            }
        }
        while (rawStringsOut.size() % 4 != 0) {
            rawStringsOut.write(0)
        }

        val newStringsBytes = rawStringsOut.toByteArray()
        val newStringsStart = spHeaderSize + stringCount * 4
        val newSpSize = newStringsStart + newStringsBytes.size

        val spOut = ByteBuffer.allocate(newSpSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0001)
            putShort(spHeaderSize.toShort())
            putInt(newSpSize)
            putInt(stringCount)
            putInt(0)
            putInt(flags)
            putInt(newStringsStart)
            putInt(0)
            newOffsets.forEach { putInt(it) }
            put(newStringsBytes)
        }.array()

        val rawTail = manifestBytes.copyOfRange(spOffset + spOldSize, manifestBytes.size)
        if (versionCodeNameIdx >= 0) {
            patchVersionCodeInXmlTail(rawTail, versionCodeNameIdx, newVersionCode)
        }
        val tail = filterPermissionsInXmlTail(
            tail = rawTail,
            strings = strings,
            usesPermTagIdx = usesPermTagIdx,
            nameAttrIdx = nameAttrIdx,
            enabledPermissions = enabledPermissions
        )

        val totalSize = 8 + spOut.size + tail.size
        val header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0003)
            putShort(8)
            putInt(totalSize)
        }.array()

        return header + spOut + tail
    }

    private fun filterPermissionsInXmlTail(
        tail: ByteArray,
        strings: List<String>,
        usesPermTagIdx: Int,
        nameAttrIdx: Int,
        enabledPermissions: Set<String>
    ): ByteArray {
        if (usesPermTagIdx < 0 || nameAttrIdx < 0) return tail
        val buf = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
        val out = ByteArrayOutputStream(tail.size)
        var pos = 0
        var skipNextEndElem = false

        while (pos + 8 <= tail.size) {
            val type = buf.getShort(pos).toInt() and 0xFFFF
            val size = buf.getInt(pos + 4)
            if (size <= 0 || pos + size > tail.size) {
                out.write(tail, pos, tail.size - pos)
                break
            }

            if (type == 0x0102 && pos + 36 <= tail.size) {
                val elemNameIdx = buf.getInt(pos + 20)
                if (elemNameIdx == usesPermTagIdx) {
                    val attrCount = buf.getShort(pos + 28).toInt() and 0xFFFF
                    val attrStart = pos + 36
                    var permName: String? = null
                    for (a in 0 until attrCount) {
                        val attrOff = attrStart + a * 20
                        if (attrOff + 20 > pos + size) break
                        val aNameIdx = buf.getInt(attrOff + 4)
                        val dataType = tail[attrOff + 15].toInt() and 0xFF
                        val data = buf.getInt(attrOff + 16)
                        if (aNameIdx == nameAttrIdx && dataType == 0x03 && data in strings.indices) {
                            permName = strings[data]
                            break
                        }
                    }
                    if (permName != null && permName !in enabledPermissions) {
                        skipNextEndElem = true
                        pos += size
                        continue
                    }
                }
            } else if (type == 0x0103 && skipNextEndElem && pos + 24 <= tail.size) {
                val elemNameIdx = buf.getInt(pos + 20)
                if (elemNameIdx == usesPermTagIdx) {
                    skipNextEndElem = false
                    pos += size
                    continue
                }
            }

            out.write(tail, pos, size)
            pos += size
        }
        return out.toByteArray()
    }

    private fun patchVersionCodeInXmlTail(tail: ByteArray, versionCodeNameIdx: Int, newVersionCode: Int) {
        val buf = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 0
        while (pos + 8 <= tail.size) {
            val type = buf.getShort(pos).toInt() and 0xFFFF
            val size = buf.getInt(pos + 4)
            if (size <= 0 || pos + size > tail.size) break
            if (type == 0x0102 && pos + 36 <= tail.size) {
                val attrCount = buf.getShort(pos + 28).toInt() and 0xFFFF
                val attrStart = pos + 36
                for (a in 0 until attrCount) {
                    val attrOff = attrStart + a * 20
                    if (attrOff + 20 > pos + size) break
                    val nameIdx = buf.getInt(attrOff + 4)
                    val dataType = tail[attrOff + 15].toInt() and 0xFF
                    if (nameIdx == versionCodeNameIdx && dataType == 0x10) {
                        buf.putInt(attrOff + 16, newVersionCode)
                    }
                }
            }
            pos += size
        }
    }

    fun patchResourcesArscPackage(arscBytes: ByteArray, newPackage: String): ByteArray {
        val copy = arscBytes.copyOf()
        val marker = STUB_PKG_PLACEHOLDER.toByteArray(Charsets.UTF_16LE)
        val idx = indexOfBytes(copy, marker)
        if (idx >= 0 && idx + 256 <= copy.size) {
            for (i in 0 until 256) copy[idx + i] = 0
            val pkgBytes = newPackage.toByteArray(Charsets.UTF_16LE)
            val limit = minOf(pkgBytes.size, 254)
            System.arraycopy(pkgBytes, 0, copy, idx, limit)
        }
        return copy
    }

    private fun writeLen8(out: ByteArrayOutputStream, len: Int) {
        if (len >= 128) {
            out.write(((len ushr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        } else {
            out.write(len)
        }
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun writeStoredAlignedEntry(
        zos: ZipOutputStream,
        name: String,
        data: ByteArray,
        currentStream: ByteArrayOutputStream
    ) {
        val crc = CRC32().apply { update(data) }.value
        val headerSize = 30 + name.toByteArray(Charsets.UTF_8).size
        val predictedDataOffset = currentStream.size() + headerSize
        val pad = (4 - (predictedDataOffset % 4)) % 4

        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = data.size.toLong()
            compressedSize = data.size.toLong()
            this.crc = crc
            if (pad > 0) {
                extra = ByteArray(pad)
            }
        }
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
    }

    private fun writeDeflatedEntry(zos: ZipOutputStream, name: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(data)
        zos.closeEntry()
    }

    internal fun saveInternalBuildCopy(context: Context, fileName: String, apkBytes: ByteArray): String {
        val dir = File(context.filesDir, "builds")
        dir.mkdirs()
        val outFile = File(dir, fileName)
        FileOutputStream(outFile).use { it.write(apkBytes) }
        return outFile.absolutePath
    }

    internal fun saveApkToDownloads(context: Context, fileName: String, apkBytes: ByteArray): String {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/XD-AI-Studio")
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { it.write(apkBytes) }
                    "Downloads/XD-AI-Studio/$fileName"
                } else {
                    saveFallbackFile(context, fileName, apkBytes)
                }
            } else {
                saveFallbackFile(context, fileName, apkBytes)
            }
        }.getOrElse {
            saveFallbackFile(context, fileName, apkBytes)
        }
    }

    private fun saveFallbackFile(context: Context, fileName: String, apkBytes: ByteArray): String {
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "XD-AI-Studio")
        dir.mkdirs()
        val outFile = File(dir, fileName)
        FileOutputStream(outFile).use { it.write(apkBytes) }
        return outFile.absolutePath
    }
}
