package com.example.data.generator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.example.data.model.AppBuildConfig
import com.example.data.model.BuildTarget
import com.example.data.model.SourceType
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class GeneratedFile(
    val path: String,
    val bytes: ByteArray,
    val isBinary: Boolean = false
) {
    fun toBase64(): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
}

object AndroidProjectGenerator {

    fun sanitizePackageName(raw: String): String {
        val parts = raw.lowercase()
            .split('.')
            .map { seg ->
                val cleaned = seg.replace(Regex("[^a-z0-9_]"), "")
                when {
                    cleaned.isEmpty() -> "app"
                    cleaned.first().isDigit() -> "a$cleaned"
                    else -> cleaned
                }
            }
            .filter { it.isNotBlank() }
        return when {
            parts.size >= 2 -> parts.joinToString(".")
            parts.size == 1 -> "com.apkforge.${parts.first()}"
            else -> "com.apkforge.webapp"
        }
    }

    fun inspectZipSummary(context: Context, uri: Uri): Pair<String, Int> {
        var count = 0
        var hasIndexHtml = false
        context.contentResolver.openInputStream(uri)?.use { stream ->
            ZipInputStream(stream).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        count++
                        if (entry.name.endsWith("index.html", ignoreCase = true)) {
                            hasIndexHtml = true
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        val note = if (hasIndexHtml) "index.html detected" else "web bundle"
        return note to count
    }

    fun generateProjectFiles(context: Context, config: AppBuildConfig): List<GeneratedFile> {
        val pkg = sanitizePackageName(config.packageName)
        val pkgPath = pkg.replace('.', '/')
        val files = mutableListOf<GeneratedFile>()

        // 1. GitHub Actions workflow that builds APK & publishes to GitHub Releases
        files += GeneratedFile(
            path = ".github/workflows/apkforge-release.yml",
            bytes = buildWorkflowYaml(config).toByteArray(Charsets.UTF_8)
        )

        // 2. Gradle root files
        files += GeneratedFile(
            path = "gradle.properties",
            bytes = """
                org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
                android.useAndroidX=true
                kotlin.code.style=official
                android.nonTransitiveRClass=true
            """.trimIndent().toByteArray(Charsets.UTF_8)
        )

        files += GeneratedFile(
            path = "settings.gradle.kts",
            bytes = """
                pluginManagement {
                    repositories {
                        google()
                        mavenCentral()
                        gradlePluginPortal()
                    }
                }
                dependencyResolutionManagement {
                    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                    repositories {
                        google()
                        mavenCentral()
                    }
                }
                rootProject.name = "${escapeKotlinString(config.appName)}"
                include(":app")
            """.trimIndent().toByteArray(Charsets.UTF_8)
        )

        files += GeneratedFile(
            path = "build.gradle.kts",
            bytes = """
                plugins {
                    id("com.android.application") version "8.6.1" apply false
                    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
        )

        // 3. App module Gradle config
        files += GeneratedFile(
            path = "app/build.gradle.kts",
            bytes = buildAppGradle(pkg, config).toByteArray(Charsets.UTF_8)
        )

        files += GeneratedFile(
            path = "app/proguard-rules.pro",
            bytes = "# ProGuard rules for ${config.appName}\n".toByteArray(Charsets.UTF_8)
        )

        // 4. AndroidManifest.xml
        files += GeneratedFile(
            path = "app/src/main/AndroidManifest.xml",
            bytes = buildManifestXml(config).toByteArray(Charsets.UTF_8)
        )

        // 5. Resources
        files += GeneratedFile(
            path = "app/src/main/res/values/strings.xml",
            bytes = """
                <?xml version="1.0" encoding="utf-8"?>
                <resources>
                    <string name="app_name">${escapeXml(config.appName)}</string>
                </resources>
            """.trimIndent().toByteArray(Charsets.UTF_8)
        )

        files += GeneratedFile(
            path = "app/src/main/res/values/colors.xml",
            bytes = """
                <?xml version="1.0" encoding="utf-8"?>
                <resources>
                    <color name="colorPrimary">${config.accentHex}</color>
                    <color name="colorSplash">#0B111E</color>
                </resources>
            """.trimIndent().toByteArray(Charsets.UTF_8)
        )

        files += GeneratedFile(
            path = "app/src/main/res/values/themes.xml",
            bytes = """
                <?xml version="1.0" encoding="utf-8"?>
                <resources>
                    <style name="Theme.AppTheme" parent="Theme.AppCompat.DayNight.NoActionBar">
                        <item name="android:statusBarColor">@color/colorSplash</item>
                    </style>
                </resources>
            """.trimIndent().toByteArray(Charsets.UTF_8)
        )

        // 6. Custom Icon (or fallback)
        val iconPngBytes = loadScaledIconPng(context, config.iconUriString)
        if (iconPngBytes != null) {
            files += GeneratedFile(
                path = "app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
                bytes = iconPngBytes,
                isBinary = true
            )
        } else {
            files += GeneratedFile(
                path = "app/src/main/res/drawable/ic_launcher.xml",
                bytes = buildFallbackVectorIcon(config.accentHex).toByteArray(Charsets.UTF_8)
            )
        }

        // 7. MainActivity.kt (Real WebView wrapper engine)
        files += GeneratedFile(
            path = "app/src/main/java/$pkgPath/MainActivity.kt",
            bytes = buildMainActivityKotlin(pkg, config).toByteArray(Charsets.UTF_8)
        )

        // 8. Assets for HTML_CODE or PROJECT_ZIP
        when (config.sourceType) {
            SourceType.WEB_URL -> Unit
            SourceType.HTML_CODE -> {
                val html = config.htmlContent.ifBlank { AppBuildConfig.DEFAULT_HTML_TEMPLATE }
                files += GeneratedFile(
                    path = "app/src/main/assets/index.html",
                    bytes = html.toByteArray(Charsets.UTF_8)
                )
            }
            SourceType.PROJECT_ZIP -> {
                val extracted = extractZipAssets(context, config.zipFileUriString)
                if (extracted.isEmpty()) {
                    files += GeneratedFile(
                        path = "app/src/main/assets/index.html",
                        bytes = config.htmlContent.ifBlank { AppBuildConfig.DEFAULT_HTML_TEMPLATE }
                            .toByteArray(Charsets.UTF_8)
                    )
                } else {
                    files += extracted
                }
            }
        }

        // 9. README.md documenting the build
        files += GeneratedFile(
            path = "README.md",
            bytes = """
                # ${config.appName}

                Generated with **APK Forge** — builds signed Android APKs automatically via GitHub Actions and publishes them to **GitHub Releases**.

                - **Package ID:** `$pkg`
                - **Version:** `${config.versionName}` (${config.versionCode})
                - **Source Mode:** `${config.sourceType.label}`
                - **Build Target:** `${config.buildTarget.label}`
                - **Release Tag:** `${config.releaseTag}`
            """.trimIndent().toByteArray(Charsets.UTF_8)
        )

        return files
    }

    fun exportProjectAsZip(context: Context, config: AppBuildConfig, outputStream: OutputStream) {
        val files = generateProjectFiles(context, config)
        ZipOutputStream(outputStream).use { zos ->
            files.forEach { file ->
                zos.putNextEntry(ZipEntry(file.path))
                zos.write(file.bytes)
                zos.closeEntry()
            }
        }
    }

    fun buildWorkflowYaml(config: AppBuildConfig): String {
        val buildCommand = when (config.buildTarget) {
            BuildTarget.RELEASE_APK -> "gradle assembleRelease --no-daemon"
            BuildTarget.DEBUG_APK -> "gradle assembleDebug --no-daemon"
            BuildTarget.RELEASE_AAB_AND_APK -> "gradle assembleRelease bundleRelease --no-daemon"
        }
        val tagBase = config.releaseTag.trim().ifEmpty { "v${config.versionName}" }
        val safeName = config.safeSlug

        return """
            name: Build & Release APK

            on:
              push:
                branches: [ "main", "master" ]
              workflow_dispatch:

            permissions:
              contents: write

            jobs:
              build-apk:
                runs-on: ubuntu-latest
                steps:
                  - name: Checkout Source
                    uses: actions/checkout@v4

                  - name: Set up JDK 17
                    uses: actions/setup-java@v4
                    with:
                      distribution: 'temurin'
                      java-version: '17'

                  - name: Set up Android SDK
                    uses: android-actions/setup-android@v3

                  - name: Set up Gradle
                    uses: gradle/actions/setup-gradle@v4
                    with:
                      gradle-version: '8.10.2'

                  - name: Prepare Release Keystore
                    run: |
                      if [ ! -f app/release-keystore.jks ]; then
                        keytool -genkeypair -v \
                          -keystore app/release-keystore.jks \
                          -alias apkforge \
                          -keyalg RSA -keysize 2048 -validity 10000 \
                          -storepass android -keypass android \
                          -dname "CN=APKForge, OU=Mobile, O=APKForge, L=Cloud, ST=Cloud, C=US"
                      fi

                  - name: Build Android Package
                    run: $buildCommand

                  - name: Collect Release Artifacts
                    run: |
                      mkdir -p release-dist
                      find app/build/outputs/apk -name "*.apk" -exec cp {} release-dist/ \; || true
                      find app/build/outputs/bundle -name "*.aab" -exec cp {} release-dist/ \; || true
                      ls -lh release-dist/

                  - name: Publish GitHub Release
                    uses: softprops/action-gh-release@v2
                    with:
                      tag_name: $tagBase-b${'$'}{{ github.run_number }}
                      name: "${config.appName} ${config.versionName} (Build #${'$'}{{ github.run_number }})"
                      body: |
                        Automated Android build generated by **APK Forge** via GitHub Actions.
                        - **Package:** `${sanitizePackageName(config.packageName)}`
                        - **Target:** `${config.buildTarget.label}`
                      files: |
                        release-dist/*
        """.trimIndent()
    }

    private fun buildAppGradle(pkg: String, config: AppBuildConfig): String = """
        plugins {
            id("com.android.application")
            id("org.jetbrains.kotlin.android")
        }

        android {
            namespace = "$pkg"
            compileSdk = 35

            defaultConfig {
                applicationId = "$pkg"
                minSdk = 24
                targetSdk = 35
                versionCode = ${config.versionCode}
                versionName = "${escapeKotlinString(config.versionName)}"
            }

            signingConfigs {
                create("release") {
                    val ks = file("release-keystore.jks")
                    if (ks.exists()) {
                        storeFile = ks
                        storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "android"
                        keyAlias = System.getenv("KEY_ALIAS") ?: "apkforge"
                        keyPassword = System.getenv("KEY_PASSWORD") ?: "android"
                    }
                }
            }

            buildTypes {
                release {
                    isMinifyEnabled = false
                    proguardFiles(
                        getDefaultProguardFile("proguard-android-optimize.txt"),
                        "proguard-rules.pro"
                    )
                    signingConfig = signingConfigs.getByName("release")
                }
            }

            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }

            kotlinOptions {
                jvmTarget = "17"
            }
        }

        dependencies {
            implementation("androidx.core:core-ktx:1.15.0")
            implementation("androidx.appcompat:appcompat:1.7.0")
            implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
            implementation("androidx.webkit:webkit:1.12.1")
        }
    """.trimIndent()

    private fun buildManifestXml(config: AppBuildConfig): String {
        val iconAttr = if (config.iconUriString.isNotBlank()) {
            "@mipmap/ic_launcher"
        } else {
            "@drawable/ic_launcher"
        }
        val admobMeta = if (config.admobAppId.isNotBlank()) {
            """
            <meta-data
                android:name="com.google.android.gms.ads.APPLICATION_ID"
                android:value="${escapeXml(config.admobAppId.trim())}" />
            """.trimIndent()
        } else ""

        return """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">

                <uses-permission android:name="android.permission.INTERNET" />
                <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />

                <application
                    android:allowBackup="true"
                    android:icon="$iconAttr"
                    android:label="@string/app_name"
                    android:supportsRtl="true"
                    android:theme="@style/Theme.AppTheme"
                    android:usesCleartextTraffic="true">
                    $admobMeta
                    <activity
                        android:name=".MainActivity"
                        android:configChanges="orientation|screenSize|keyboardHidden"
                        android:exported="true"
                        android:screenOrientation="${config.orientation.manifestValue}">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
        """.trimIndent()
    }

    private fun buildMainActivityKotlin(pkg: String, config: AppBuildConfig): String {
        val entryUrl = when (config.sourceType) {
            SourceType.WEB_URL -> config.websiteUrl.trim().let {
                if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it"
            }
            SourceType.HTML_CODE, SourceType.PROJECT_ZIP -> "file:///android_asset/index.html"
        }

        return """
            package $pkg

            import android.annotation.SuppressLint
            import android.app.DownloadManager
            import android.content.Intent
            import android.net.Uri
            import android.os.Bundle
            import android.os.Environment
            import android.view.View
            import android.webkit.URLUtil
            import android.webkit.ValueCallback
            import android.webkit.WebChromeClient
            import android.webkit.WebResourceRequest
            import android.webkit.WebSettings
            import android.webkit.WebView
            import android.webkit.WebViewClient
            import android.widget.ProgressBar
            import android.widget.Toast
            import androidx.activity.OnBackPressedCallback
            import androidx.activity.result.contract.ActivityResultContracts
            import androidx.appcompat.app.AppCompatActivity
            import androidx.core.view.WindowCompat
            import androidx.core.view.WindowInsetsCompat
            import androidx.core.view.WindowInsetsControllerCompat
            import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

            class MainActivity : AppCompatActivity() {

                private lateinit var webView: WebView
                private lateinit var swipeRefresh: SwipeRefreshLayout
                private var fileUploadCallback: ValueCallback<Array<Uri>>? = null

                private val fileChooserLauncher = registerForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
                    fileUploadCallback?.onReceiveValue(uris)
                    fileUploadCallback = null
                }

                @SuppressLint("SetJavaScriptEnabled")
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)

                    if (${config.fullscreenMode}) {
                        WindowCompat.setDecorFitsSystemWindows(window, false)
                        WindowInsetsControllerCompat(window, window.decorView).apply {
                            hide(WindowInsetsCompat.Type.systemBars())
                            systemBarsBehavior =
                                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        }
                    }

                    swipeRefresh = SwipeRefreshLayout(this).apply {
                        isEnabled = ${config.pullToRefresh}
                    }

                    webView = WebView(this).apply {
                        settings.javaScriptEnabled = ${config.jsEnabled}
                        settings.domStorageEnabled = ${config.domStorageEnabled}
                        settings.setSupportZoom(${config.zoomEnabled})
                        settings.builtInZoomControls = ${config.zoomEnabled}
                        settings.displayZoomControls = false
                        settings.allowFileAccess = ${config.allowFileAccess}
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val target = request?.url ?: return false
                                val scheme = target.scheme.orEmpty()
                                if (scheme == "http" || scheme == "https" || scheme == "file") {
                                    if (${config.openExternalInBrowser} && "${config.sourceType.name}" == "WEB_URL") {
                                        val homeHost = Uri.parse("${escapeKotlinString(entryUrl)}").host
                                        if (homeHost != null && target.host != null && target.host != homeHost) {
                                            startActivity(Intent(Intent.ACTION_VIEW, target))
                                            return true
                                        }
                                    }
                                    return false
                                }
                                runCatching {
                                    startActivity(Intent(Intent.ACTION_VIEW, target))
                                }
                                return true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                swipeRefresh.isRefreshing = false
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onShowFileChooser(
                                webView: WebView?,
                                filePathCallback: ValueCallback<Array<Uri>>?,
                                fileChooserParams: FileChooserParams?
                            ): Boolean {
                                fileUploadCallback?.onReceiveValue(null)
                                fileUploadCallback = filePathCallback
                                val intent = fileChooserParams?.createIntent() ?: return false
                                return try {
                                    fileChooserLauncher.launch(intent)
                                    true
                                } catch (e: Exception) {
                                    fileUploadCallback = null
                                    false
                                }
                            }
                        }

                        setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                            runCatching {
                                val request = DownloadManager.Request(Uri.parse(url)).apply {
                                    setMimeType(mimeType)
                                    addRequestHeader("User-Agent", userAgent)
                                    setTitle(URLUtil.guessFileName(url, contentDisposition, mimeType))
                                    setNotificationVisibility(
                                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                                    )
                                    setDestinationInExternalPublicDir(
                                        Environment.DIRECTORY_DOWNLOADS,
                                        URLUtil.guessFileName(url, contentDisposition, mimeType)
                                    )
                                }
                                val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                                dm.enqueue(request)
                                Toast.makeText(this@MainActivity, "Downloading file...", Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        }
                    }

                    swipeRefresh.setOnRefreshListener { webView.reload() }
                    swipeRefresh.addView(webView)
                    setContentView(swipeRefresh)

                    onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
                        override fun handleOnBackPressed() {
                            if (webView.canGoBack()) {
                                webView.goBack()
                            } else {
                                isEnabled = false
                                onBackPressedDispatcher.onBackPressed()
                            }
                        }
                    })

                    webView.loadUrl("${escapeKotlinString(entryUrl)}")
                }
            }
        """.trimIndent()
    }

    private fun buildFallbackVectorIcon(accentHex: String): String = """
        <vector xmlns:android="http://schemas.android.com/apk/res/android"
            android:width="108dp"
            android:height="108dp"
            android:viewportWidth="108"
            android:viewportHeight="108">
            <path
                android:fillColor="#0B111E"
                android:pathData="M0,0h108v108h-108z" />
            <path
                android:fillColor="$accentHex"
                android:pathData="M54,24L80,39V69L54,84L28,69V39L54,24Z" />
            <path
                android:fillColor="#0B111E"
                android:pathData="M54,36L69,45V63L54,72L39,63V45L54,36Z" />
        </vector>
    """.trimIndent()

    private fun loadScaledIconPng(context: Context, uriString: String): ByteArray? {
        if (uriString.isBlank()) return null
        return runCatching {
            val uri = Uri.parse(uriString)
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bitmap = BitmapFactory.decodeStream(stream) ?: return null
                val scaled = Bitmap.createScaledBitmap(bitmap, 192, 192, true)
                ByteArrayOutputStream().use { baos ->
                    scaled.compress(Bitmap.CompressFormat.PNG, 100, baos)
                    if (scaled !== bitmap) scaled.recycle()
                    bitmap.recycle()
                    baos.toByteArray()
                }
            }
        }.getOrNull()
    }

    private fun extractZipAssets(context: Context, uriString: String): List<GeneratedFile> {
        if (uriString.isBlank()) return emptyList()
        val result = mutableListOf<GeneratedFile>()
        runCatching {
            val uri = Uri.parse(uriString)
            val rawEntries = mutableListOf<Pair<String, ByteArray>>()
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ZipInputStream(stream).use { zis ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null && rawEntries.size < 45) {
                        val name = entry.name.trimStart('/')
                        if (!entry.isDirectory && !name.contains("..") &&
                            !name.startsWith("__MACOSX") && !name.contains("/node_modules/")
                        ) {
                            val bytes = zis.readBytes()
                            if (bytes.size <= 512 * 1024) {
                                rawEntries += name to bytes
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }

            // Detect common root prefix (e.g. "dist/" or "project/") if index.html is nested
            val indexPath = rawEntries.firstOrNull {
                it.first.equals("index.html", ignoreCase = true) ||
                    it.first.endsWith("/index.html", ignoreCase = true)
            }?.first
            val stripPrefix = if (indexPath != null && indexPath.contains('/')) {
                indexPath.substringBeforeLast('/') + "/"
            } else {
                ""
            }

            rawEntries.forEach { (rawName, bytes) ->
                val relative = if (stripPrefix.isNotEmpty() && rawName.startsWith(stripPrefix)) {
                    rawName.removePrefix(stripPrefix)
                } else {
                    rawName
                }
                if (relative.isNotBlank()) {
                    result += GeneratedFile(
                        path = "app/src/main/assets/$relative",
                        bytes = bytes,
                        isBinary = !relative.endsWith(".html") &&
                            !relative.endsWith(".css") &&
                            !relative.endsWith(".js") &&
                            !relative.endsWith(".json") &&
                            !relative.endsWith(".txt") &&
                            !relative.endsWith(".svg")
                    )
                }
            }
        }
        return result
    }

    private fun escapeXml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun escapeKotlinString(input: String): String = input
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("$", "\\$")
}
