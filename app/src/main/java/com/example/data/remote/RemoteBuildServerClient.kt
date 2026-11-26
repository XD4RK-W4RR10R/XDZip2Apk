package com.example.data.remote

import android.content.Context
import android.net.Uri
import com.example.data.generator.AndroidProjectGenerator
import com.example.data.generator.LocalApkBuildResult
import com.example.data.generator.OnDeviceApkBuilder
import com.example.data.model.AppBuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

object RemoteBuildServerClient {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun checkServerHealth(serverUrl: String, apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeBaseUrl(serverUrl)
            val reqBuilder = Request.Builder()
                .url("$base/health")
                .get()
            applyAuthHeader(reqBuilder, apiKey)
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Server responded HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                json?.optString("service")?.ifBlank { null }
                    ?: "Connected to build server ($base)"
            }
        }
    }

    /**
     * Uploads the Android project ZIP (or exported Gradle ZIP) to a configured Linux Gradle
     * build server (`POST /api/build`), waits/polls for compilation, and saves the returned signed .apk.
     */
    suspend fun compileProjectOnRemoteServer(
        context: Context,
        serverUrl: String,
        apiKey: String,
        config: AppBuildConfig,
        onStatus: (String) -> Unit = {}
    ): Result<LocalApkBuildResult> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeBaseUrl(serverUrl)
            val tempZip = File(context.cacheDir, "remote_upload_${System.currentTimeMillis()}.zip")
            try {
                onStatus("Preparing project ZIP archive...")
                if (config.zipFileUriString.isNotBlank() && config.zipIsNativeAndroid) {
                    // Export clean project tree with app_name synced & stale CI stripped
                    FileOutputStream(tempZip).use { out ->
                        AndroidProjectGenerator.exportProjectAsZip(context, config, out)
                    }
                } else {
                    FileOutputStream(tempZip).use { out ->
                        AndroidProjectGenerator.exportProjectAsZip(context, config, out)
                    }
                }

                onStatus("Uploading (${tempZip.length() / 1024} KB) to $base...")
                val multipart = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart(
                        "projectZip",
                        config.zipFileName.ifBlank { "${config.safeSlug}.zip" },
                        tempZip.asRequestBody("application/zip".toMediaType())
                    )
                    .addFormDataPart("appName", config.appName)
                    .addFormDataPart("packageName", AndroidProjectGenerator.sanitizePackageName(config.packageName))
                    .addFormDataPart("versionName", config.versionName)
                    .addFormDataPart("versionCode", config.versionCode.toString())
                    .addFormDataPart("buildTarget", config.buildTarget.name)
                    .build()

                val buildReq = Request.Builder()
                    .url("$base/api/build")
                    .post(multipart)
                applyAuthHeader(buildReq, apiKey)

                val apkBytes: ByteArray = httpClient.newCall(buildReq.build()).execute().use { resp ->
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (!resp.isSuccessful) {
                        val errBody = resp.body?.string().orEmpty().take(300)
                        error("Build server HTTP ${resp.code}: $errBody")
                    }
                    val rawBytes = resp.body?.bytes() ?: error("Empty response from build server")
                    if (isZipOrApkBytes(rawBytes) || contentType.contains("android.package-archive")) {
                        rawBytes
                    } else {
                        val json = JSONObject(String(rawBytes, Charsets.UTF_8))
                        val jobId = json.optString("jobId").ifBlank { json.optString("id") }
                        val statusPath = json.optString("statusUrl").ifBlank {
                            if (jobId.isNotBlank()) "/api/builds/$jobId" else ""
                        }
                        var apkUrl = json.optString("apkUrl").ifBlank {
                            json.optString("downloadUrl")
                        }
                        if (statusPath.isBlank() && apkUrl.isBlank()) {
                            error("Unexpected build server response: ${json.toString().take(200)}")
                        }

                        if (statusPath.isNotBlank()) {
                            val resolvedStatusUrl = resolveEndpointUrl(base, statusPath)
                            var attempts = 0
                            while (attempts < 180) {
                                attempts++
                                delay(3_000)
                                onStatus("Compiling native APK on Linux server... (${attempts * 3}s)")
                                val pollReq = Request.Builder().url(resolvedStatusUrl).get()
                                applyAuthHeader(pollReq, apiKey)
                                httpClient.newCall(pollReq.build()).execute().use { pollResp ->
                                    val pollBody = pollResp.body?.string().orEmpty()
                                    val pollJson = runCatching { JSONObject(pollBody) }.getOrNull()
                                    val status = pollJson?.optString("status").orEmpty().lowercase()
                                    if (status == "failed" || status == "error") {
                                        val msg = pollJson?.optString("error")?.ifBlank { "Remote Gradle build failed" }
                                        error(msg ?: "Remote Gradle build failed")
                                    }
                                    if (status == "success" || status == "completed" || status == "done") {
                                        val nextUrl = pollJson?.optString("apkUrl").orEmpty()
                                            .ifBlank { pollJson?.optString("downloadUrl").orEmpty() }
                                        if (nextUrl.isNotBlank()) apkUrl = nextUrl
                                        return@use
                                    }
                                    if (pollResp.isSuccessful && status in listOf("queued", "building", "running", "pending")) {
                                        return@use
                                    }
                                }
                                // Break loop once status turned success
                                val verifyReq = Request.Builder().url(resolvedStatusUrl).get()
                                applyAuthHeader(verifyReq, apiKey)
                                val done = httpClient.newCall(verifyReq.build()).execute().use { r ->
                                    val obj = runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrNull()
                                    val st = obj?.optString("status").orEmpty().lowercase()
                                    if (st == "success" || st == "completed" || st == "done") {
                                        val nextUrl = obj?.optString("apkUrl").orEmpty()
                                        if (nextUrl.isNotBlank()) apkUrl = nextUrl
                                        true
                                    } else false
                                }
                                if (done) break
                            }
                        }

                        if (apkUrl.isBlank()) error("Timed out waiting for compiled APK")
                        onStatus("Downloading signed APK from build server...")
                        val downloadUrl = resolveEndpointUrl(base, apkUrl)
                        val dlReq = Request.Builder().url(downloadUrl).get()
                        applyAuthHeader(dlReq, apiKey)
                        httpClient.newCall(dlReq.build()).execute().use { dlResp ->
                            if (!dlResp.isSuccessful) error("APK download HTTP ${dlResp.code}")
                            dlResp.body?.bytes() ?: error("Empty APK download")
                        }
                    }
                }

                if (!isZipOrApkBytes(apkBytes)) {
                    error("Build server did not return a valid APK archive")
                }

                val ver = config.versionName.trim().ifEmpty { "1.0.0" }
                    .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val fileName = "${config.safeSlug}-v$ver-cloud.apk"
                val internalPath = OnDeviceApkBuilder.saveInternalBuildCopy(context, fileName, apkBytes)
                val savedLabel = OnDeviceApkBuilder.saveApkToDownloads(context, fileName, apkBytes)

                LocalApkBuildResult(
                    fileName = fileName,
                    fileSizeBytes = apkBytes.size.toLong(),
                    savedLocationLabel = savedLabel,
                    localApkPath = internalPath,
                    apkBytes = apkBytes,
                    packageName = AndroidProjectGenerator.sanitizePackageName(config.packageName),
                    warnings = listOf("Compiled remotely on Linux Build Server ($base).")
                )
            } finally {
                tempZip.delete()
            }
        }
    }

    /**
     * Downloads an APK triggered from an authenticated in-app WebView Cloud Builder
     * (e.g., apkbuilder.poodtv.com) using active session cookies and saves it into XD AI Studio.
     */
    suspend fun downloadRemoteWebApkWithCookies(
        context: Context,
        downloadUrl: String,
        cookieHeader: String?,
        userAgent: String?,
        suggestedFileName: String,
        config: AppBuildConfig
    ): Result<LocalApkBuildResult> = withContext(Dispatchers.IO) {
        runCatching {
            val reqBuilder = Request.Builder().url(downloadUrl).get()
            if (!cookieHeader.isNullOrBlank()) {
                reqBuilder.header("Cookie", cookieHeader)
            }
            if (!userAgent.isNullOrBlank()) {
                reqBuilder.header("User-Agent", userAgent)
            }

            val bytes = httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Cloud APK download failed (HTTP ${resp.code})")
                }
                resp.body?.bytes() ?: error("Empty APK file received")
            }
            if (!isZipOrApkBytes(bytes)) {
                error("Downloaded link is not an APK archive (login session may be required)")
            }

            val cleanName = suggestedFileName
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
                .ifBlank { "${config.safeSlug}-cloud.apk" }

            val internalPath = OnDeviceApkBuilder.saveInternalBuildCopy(context, cleanName, bytes)
            val savedLabel = OnDeviceApkBuilder.saveApkToDownloads(context, cleanName, bytes)

            LocalApkBuildResult(
                fileName = cleanName,
                fileSizeBytes = bytes.size.toLong(),
                savedLocationLabel = savedLabel,
                localApkPath = internalPath,
                apkBytes = bytes,
                packageName = AndroidProjectGenerator.sanitizePackageName(config.packageName),
                warnings = listOf("Downloaded from Remote Cloud Compiler (${Uri.parse(downloadUrl).host ?: "cloud"}) into XD AI Studio Builds.")
            )
        }
    }

    private fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        require(trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            "Server URL must start with http:// or https://"
        }
        return trimmed
    }

    private fun resolveEndpointUrl(base: String, pathOrUrl: String): String {
        return if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) {
            pathOrUrl
        } else {
            "$base/${pathOrUrl.trimStart('/')}"
        }
    }

    private fun applyAuthHeader(builder: Request.Builder, apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isNotEmpty()) {
            builder.header("Authorization", "Bearer $trimmed")
        }
    }

    private fun isZipOrApkBytes(bytes: ByteArray): Boolean {
        return bytes.size > 1000 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
    }
}
