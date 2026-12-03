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
    private const val STUB_SCHEME_PLACEHOLDER = "xdaischeme"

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
            enabledPermissions = enabledPermissions,
            newDeepLinkScheme = config.deepLinkScheme
        )
        val patchedArsc = patchResourcesArscPackage(rawArsc, pkg)
        val iconPng = buildIconPngBytes(context, config)
        val configJsonBytes = buildConfigJson(config, appLabel).toByteArray(Charsets.UTF_8)

        val wwwMap = WebBundlePreparer.prepareWebAssetsForRuntime(context, config)
        WebBundlePreparer.lastZipDroppedWarning?.let { warnings += it }
        // Pull-to-refresh, deep link and share target are implemented in
        // the stub activity. AdMob is not (no ads SDK in the stub), so
        // surface that instead of silently ignoring the setting.
        if (config.admobAppId.isNotBlank() || config.admobBannerId.isNotBlank() ||
            config.admobInterstitialId.isNotBlank()
        ) {
            warnings += "AdMob ads are not included in the on-device instant app (no ads SDK in the stub); use Cloud Build for ads."
        }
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

    private fun stripSignaturesAndResignApk(context: Context, rawApkBytes: ByteArray, signerLabel: String): ByteArray =
        rebuildApkStrippingSignatures(context, rawApkBytes, signerLabel, emptyMap())

    /**
     * Strips any existing v1 signature files and re-signs [rawApkBytes] with the
     * persistent XD AI Studio signing identity (APK Signature Scheme v2).
     * The output installs as a different signer than the original APK.
     */
    fun resignApkWithPersistentKey(
        context: Context,
        rawApkBytes: ByteArray,
        signerLabel: String = "XD AI Studio"
    ): ByteArray = stripSignaturesAndResignApk(context, rawApkBytes, signerLabel)

    /**
     * Replaces the named zip entries with [replacements], strips old signatures
     * and re-signs with the persistent XD AI Studio signing identity.
     * Entries not present in the APK are not added.
     */
    fun replaceEntriesAndResignApk(
        context: Context,
        rawApkBytes: ByteArray,
        replacements: Map<String, ByteArray>,
        signerLabel: String = "XD AI Studio"
    ): ByteArray = rebuildApkStrippingSignatures(context, rawApkBytes, signerLabel, replacements)


    /**
     * Renames the app label in the binary AndroidManifest.xml, then strips old
     * signatures and re-signs with the persistent XD AI Studio identity.
     *
     * Both label forms are handled: a literal label string in the manifest
     * string pool is replaced in place, and a resource reference
     * (@string/app_name, the common case where the text lives in
     * resources.arsc) is converted to a literal TYPE_STRING attribute pointing
     * at the new label appended to the manifest string pool. resources.arsc
     * itself is not modified.
     */
    fun renameApkLabelAndResign(
        context: Context,
        rawApkBytes: ByteArray,
        oldLabel: String,
        newLabel: String
    ): ByteArray {
        val trimmedNew = newLabel.trim()
        require(oldLabel.isNotBlank()) { "Current app label is unknown, cannot rename." }
        require(trimmedNew.isNotBlank()) { "New app label must not be blank." }
        var manifest: ByteArray? = null
        ZipInputStream(rawApkBytes.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "AndroidManifest.xml") {
                    manifest = zis.readBytes()
                    break
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val rawManifest = manifest
            ?: throw IllegalStateException("AndroidManifest.xml not found in this APK.")
        val patched = patchAxmlLabel(rawManifest, oldLabel, trimmedNew)
        return replaceEntriesAndResignApk(
            context,
            rawApkBytes,
            mapOf("AndroidManifest.xml" to patched)
        )
    }

    /**
     * Rebuilds the ResStringPool chunk of a binary XML (AXML) file so the
     * <application> android:label reads [newLabel]: pool strings exactly
     * equal to [oldLabel] are replaced, a literal label attribute's pool
     * entry is overwritten, and a reference label attribute
     * (TYPE_REFERENCE/TYPE_ATTRIBUTE, e.g. @string/app_name) is converted to
     * TYPE_STRING pointing at [newLabel] in the rebuilt pool (appended when
     * not already present). The file header size, pool chunk size, string
     * count/offsets and styles start are updated; every other chunk (and any
     * style data) is copied byte-for-byte apart from that one attribute.
     * Both UTF-8 and UTF-16 pools are supported, including the two-word
     * UTF-16 length form for long strings.
     */
    private fun patchAxmlLabel(axml: ByteArray, oldLabel: String, newLabel: String): ByteArray {
        fun u16(off: Int): Int {
            require(off in 0..axml.size - 2) { "Corrupt AndroidManifest.xml (truncated)." }
            return (axml[off].toInt() and 0xFF) or ((axml[off + 1].toInt() and 0xFF) shl 8)
        }
        fun u32(off: Int): Int {
            require(off in 0..axml.size - 4) { "Corrupt AndroidManifest.xml (truncated)." }
            return (axml[off].toInt() and 0xFF) or
                ((axml[off + 1].toInt() and 0xFF) shl 8) or
                ((axml[off + 2].toInt() and 0xFF) shl 16) or
                ((axml[off + 3].toInt() and 0xFF) shl 24)
        }
        require(axml.size >= 8 && u16(0) == 0x0003) {
            "AndroidManifest.xml is not binary XML (AXML)."
        }
        val fileHeaderSize = u16(2)
        require(fileHeaderSize >= 8 && fileHeaderSize <= axml.size) {
            "Corrupt AndroidManifest.xml header."
        }

        // Locate the string pool chunk (normally the first chunk).
        var poolOffset = -1
        var poolSize = 0
        var pos = fileHeaderSize
        while (pos + 8 <= axml.size) {
            val type = u16(pos)
            val size = u32(pos + 4)
            require(size >= 8 && pos + size <= axml.size) {
                "Corrupt AndroidManifest.xml chunk at offset $pos."
            }
            if (type == 0x0001) {
                poolOffset = pos
                poolSize = size
                break
            }
            pos += size
        }
        require(poolOffset >= 0) { "No string pool found in AndroidManifest.xml." }

        val poolHeaderSize = u16(poolOffset + 2)
        val stringCount = u32(poolOffset + 8)
        val styleCount = u32(poolOffset + 12)
        val flags = u32(poolOffset + 16)
        val stringsStart = u32(poolOffset + 20)
        val stylesStart = u32(poolOffset + 24)
        val isUtf8 = (flags and (1 shl 8)) != 0
        require(poolHeaderSize >= 28 && stringCount >= 0 && styleCount >= 0) {
            "Corrupt string pool header in AndroidManifest.xml."
        }
        require(stringsStart in poolHeaderSize..poolSize) {
            "Corrupt string pool strings offset in AndroidManifest.xml."
        }
        require(
            poolHeaderSize + (stringCount + styleCount) * 4 <= stringsStart ||
                (styleCount > 0 && stylesStart in 1..poolSize &&
                    poolHeaderSize + (stringCount + styleCount) * 4 <= poolSize)
        ) { "Corrupt string pool offsets table in AndroidManifest.xml." }
        if (styleCount > 0) {
            require(stylesStart in stringsStart..poolSize) {
                "Corrupt string pool styles offset in AndroidManifest.xml."
            }
        }

        // Decode every pool string.
        val strings = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            val rel = u32(poolOffset + poolHeaderSize + i * 4)
            var p = poolOffset + stringsStart + rel
            require(rel >= 0 && p in poolOffset until poolOffset + poolSize) {
                "Corrupt string offset in AndroidManifest.xml."
            }
            if (isUtf8) {
                fun len8(): Int {
                    require(p < poolOffset + poolSize) { "Truncated UTF-8 string in manifest." }
                    var v = axml[p++].toInt() and 0xFF
                    if ((v and 0x80) != 0) {
                        require(p < poolOffset + poolSize) { "Truncated UTF-8 string in manifest." }
                        v = ((v and 0x7F) shl 8) or (axml[p++].toInt() and 0xFF)
                    }
                    return v
                }
                len8() // UTF-16 length, not needed for decoding
                val byteLen = len8()
                require(p + byteLen <= poolOffset + poolSize) {
                    "Truncated UTF-8 string in manifest."
                }
                strings += String(axml, p, byteLen, Charsets.UTF_8)
            } else {
                var len = u16(p); p += 2
                if ((len and 0x8000) != 0) {
                    len = ((len and 0x7FFF) shl 16) or u16(p)
                    p += 2
                }
                require(len >= 0 && p + len * 2 <= poolOffset + poolSize) {
                    "Truncated UTF-16 string in manifest."
                }
                strings += String(axml, p, len * 2, Charsets.UTF_16LE)
            }
        }

        // Locate <application android:label="..."> among the element chunks.
        // ResXMLTree_attrExt follows the node header (lineNumber + comment);
        // each attribute is 20 bytes: ns, name, rawValue, then the typed
        // value (size u16, res0 u8, dataType u8, data u32).
        val androidNs = "http://schemas.android.com/apk/res/android"
        var labelAttrOffset = -1
        var labelAttrType = -1
        var labelAttrData = 0
        var chunkPos = fileHeaderSize
        while (chunkPos + 8 <= axml.size && labelAttrOffset < 0) {
            val chunkType = u16(chunkPos)
            val chunkHeaderSize = u16(chunkPos + 2)
            val chunkSize = u32(chunkPos + 4)
            require(chunkSize >= 8 && chunkPos + chunkSize <= axml.size) {
                "Corrupt AndroidManifest.xml chunk at offset $chunkPos."
            }
            if (chunkType == 0x0102 && chunkHeaderSize >= 16 &&
                chunkSize >= chunkHeaderSize + 20
            ) {
                val ext = chunkPos + chunkHeaderSize
                if (strings.getOrNull(u32(ext + 4)) == "application") {
                    val attributeStart = u16(ext + 8)
                    val attributeSize = u16(ext + 10)
                    val attributeCount = u16(ext + 12)
                    if (attributeSize >= 20) {
                        for (a in 0 until attributeCount) {
                            val attr = ext + attributeStart + a * attributeSize
                            if (attr + 20 > chunkPos + chunkSize) break
                            val attrNsIndex = u32(attr)
                            val attrNs = if (attrNsIndex == -1) {
                                null
                            } else {
                                strings.getOrNull(attrNsIndex)
                            }
                            if (strings.getOrNull(u32(attr + 4)) == "label" &&
                                (attrNs == null || attrNs == androidNs)
                            ) {
                                labelAttrOffset = attr
                                labelAttrType = axml[attr + 15].toInt() and 0xFF
                                labelAttrData = u32(attr + 16)
                                break
                            }
                        }
                    }
                }
            }
            chunkPos += chunkSize
        }

        val finalStrings = strings
            .map { if (it == oldLabel) newLabel else it }
            .toMutableList()
        // Pool index the label attribute must be converted to point at, or
        // -1 when no attribute conversion is needed (literal label).
        var convertAttrToStringIndex = -1
        when {
            labelAttrOffset >= 0 && (labelAttrType == 0x01 || labelAttrType == 0x02) -> {
                // TYPE_REFERENCE (@string/app_name) or TYPE_ATTRIBUTE:
                // append the new label to the pool if needed and repoint
                // the attribute at it as a literal string below.
                var index = finalStrings.indexOf(newLabel)
                if (index < 0) {
                    finalStrings += newLabel
                    index = finalStrings.lastIndex
                }
                convertAttrToStringIndex = index
            }
            labelAttrOffset >= 0 && labelAttrType == 0x03 -> {
                // TYPE_STRING: overwrite the pool entry the attribute uses,
                // even if it differs from oldLabel (e.g. localized label).
                if (labelAttrData in finalStrings.indices) {
                    finalStrings[labelAttrData] = newLabel
                } else if (strings.none { it == oldLabel }) {
                    throw IllegalStateException(
                        "App label \"$oldLabel\" was not found in AndroidManifest.xml. " +
                            "No APK was produced."
                    )
                }
            }
            labelAttrOffset >= 0 -> throw IllegalStateException(
                "android:label has unexpected value type $labelAttrType in " +
                    "AndroidManifest.xml, so rename is not supported for this APK. " +
                    "No APK was produced."
            )
            strings.none { it == oldLabel } -> throw IllegalStateException(
                "No android:label found on <application> and label \"$oldLabel\" is " +
                    "not in the manifest string pool. No APK was produced."
            )
        }

        // Re-encode the strings data in the pool's own encoding.
        val stringsOut = ByteArrayOutputStream()
        val newOffsets = IntArray(finalStrings.size)
        for (i in finalStrings.indices) {
            newOffsets[i] = stringsOut.size()
            val value = finalStrings[i]
            if (isUtf8) {
                val utf8 = value.toByteArray(Charsets.UTF_8)
                require(value.length < 0x8000 && utf8.size < 0x8000) {
                    "Label is too long for a UTF-8 string pool."
                }
                writeLen8(stringsOut, value.length)
                writeLen8(stringsOut, utf8.size)
                stringsOut.write(utf8)
                stringsOut.write(0)
            } else {
                val len = value.length
                if (len < 0x8000) {
                    stringsOut.write(len and 0xFF)
                    stringsOut.write((len ushr 8) and 0xFF)
                } else {
                    val hi = 0x8000 or (len ushr 16)
                    stringsOut.write(hi and 0xFF)
                    stringsOut.write((hi ushr 8) and 0xFF)
                    stringsOut.write(len and 0xFF)
                    stringsOut.write((len ushr 8) and 0xFF)
                }
                stringsOut.write(value.toByteArray(Charsets.UTF_16LE))
                stringsOut.write(0)
                stringsOut.write(0)
            }
        }
        while (stringsOut.size() % 4 != 0) stringsOut.write(0)
        val newStringsBytes = stringsOut.toByteArray()

        // Style offsets + style data are preserved verbatim.
        val styleOffsetsBytes = if (styleCount > 0) {
            axml.copyOfRange(
                poolOffset + poolHeaderSize + stringCount * 4,
                poolOffset + poolHeaderSize + (stringCount + styleCount) * 4
            )
        } else {
            ByteArray(0)
        }
        val stylesBytes = if (styleCount > 0 && stylesStart > 0) {
            axml.copyOfRange(poolOffset + stylesStart, poolOffset + poolSize)
        } else {
            ByteArray(0)
        }

        val newStringsStart = poolHeaderSize + (finalStrings.size + styleCount) * 4
        val newStylesStart = if (stylesBytes.isNotEmpty()) {
            newStringsStart + newStringsBytes.size
        } else {
            0
        }
        val newPoolSize = newStringsStart + newStringsBytes.size + stylesBytes.size

        val poolOut = ByteArrayOutputStream(newPoolSize)
        // Original pool header, with size / stringsStart / stylesStart patched
        // and the SORTED flag cleared (the replacement may break sort order).
        val header = axml.copyOfRange(poolOffset, poolOffset + poolHeaderSize)
        val headerBuf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        headerBuf.putInt(4, newPoolSize)
        headerBuf.putInt(8, finalStrings.size)
        headerBuf.putInt(12, styleCount)
        headerBuf.putInt(16, flags and (1 shl 0).inv())
        headerBuf.putInt(20, newStringsStart)
        headerBuf.putInt(24, newStylesStart)
        poolOut.write(header)
        val offsetsBuf = ByteBuffer.allocate(finalStrings.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        newOffsets.forEach { offsetsBuf.putInt(it) }
        poolOut.write(offsetsBuf.array())
        poolOut.write(styleOffsetsBytes)
        poolOut.write(newStringsBytes)
        poolOut.write(stylesBytes)
        val newPool = poolOut.toByteArray()
        check(newPool.size == newPoolSize) { "String pool rebuild size mismatch." }

        val out = ByteArrayOutputStream(axml.size - poolSize + newPool.size)
        val fileHeader = axml.copyOfRange(0, poolOffset)
        ByteBuffer.wrap(fileHeader).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(4, axml.size - poolSize + newPool.size)
        out.write(fileHeader)
        out.write(newPool)
        out.write(axml, poolOffset + poolSize, axml.size - poolOffset - poolSize)
        val result = out.toByteArray()
        if (convertAttrToStringIndex >= 0) {
            // The attribute sits after the pool chunk, so it shifts by the
            // pool size change. Convert it to a literal string attribute:
            // rawValue and typed data both become the pool index.
            val delta = newPool.size - poolSize
            val attrPos = if (labelAttrOffset >= poolOffset + poolSize) {
                labelAttrOffset + delta
            } else {
                labelAttrOffset
            }
            val buf = ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(attrPos + 8, convertAttrToStringIndex)
            buf.putShort(attrPos + 12, 8.toShort())
            result[attrPos + 14] = 0
            result[attrPos + 15] = 0x03 // TYPE_STRING
            buf.putInt(attrPos + 16, convertAttrToStringIndex)
        }
        return result
    }

    private fun rebuildApkStrippingSignatures(
        context: Context,
        rawApkBytes: ByteArray,
        signerLabel: String,
        replacements: Map<String, ByteArray>
    ): ByteArray {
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
                            val original = zis.readBytes()
                            val data = replacements[name] ?: original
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
            put("pullToRefresh", config.pullToRefresh)
            put("deepLinkScheme", config.deepLinkScheme.trim())
            put("enableShareTarget", config.enableShareTarget)
            put("admobAppId", config.admobAppId.trim())
            put("admobBannerId", config.admobBannerId.trim())
            put("admobInterstitialId", config.admobInterstitialId.trim())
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
        ),
        newDeepLinkScheme: String = ""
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

        val cleanScheme = newDeepLinkScheme.trim().lowercase()
            .removeSuffix("://").removeSuffix(":")
            .takeIf { it.matches(Regex("[a-z][a-z0-9+.-]*")) }
        var versionCodeNameIdx = -1
        var usesPermTagIdx = -1
        var nameAttrIdx = -1
        for (i in strings.indices) {
            when (strings[i]) {
                STUB_PKG_PLACEHOLDER -> strings[i] = newPackage
                STUB_LABEL_PLACEHOLDER -> strings[i] = newLabel
                STUB_VERSION_PLACEHOLDER -> strings[i] = newVersionName
                // Blank/invalid scheme: leave the harmless placeholder.
                STUB_SCHEME_PLACEHOLDER -> if (cleanScheme != null) strings[i] = cleanScheme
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
                    val out = resolver.openOutputStream(uri)
                    if (out == null) {
                        runCatching { resolver.delete(uri, null, null) }
                        error("Could not open Downloads output stream")
                    }
                    out.use { it.write(apkBytes) }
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
