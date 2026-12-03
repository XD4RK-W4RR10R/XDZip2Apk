package com.example.data.generator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.example.data.model.AppBuildConfig
import com.example.data.model.BuildTarget
import com.example.data.model.SigningMode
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

data class ZipInspectionResult(
    val summaryNote: String,
    val entryCount: Int,
    val isNodeProject: Boolean,
    val isNativeAndroid: Boolean = false
)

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
            parts.size == 1 -> "com.xdaistudio.${parts.first()}"
            else -> "com.xdaistudio.webapp"
        }
    }

    internal fun isSecretFileName(path: String): Boolean {
        val base = path.replace('\\', '/').substringAfterLast('/').lowercase()
        return base == ".env" ||
            base.startsWith(".env.") ||
            base.endsWith(".keystore") ||
            base.endsWith(".jks") ||
            base.startsWith("id_rsa") ||
            base.startsWith("credentials")
    }

    private fun sanitizeYamlSingleQuoted(value: String): String =
        value.replace("\r", "").replace("\n", " ").replace("'", "''")

    private fun sanitizeYamlDoubleQuoted(value: String): String =
        value.replace("\r", "").replace("\n", " ")
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("$", "")
            .replace("`", "")

    private fun sanitizeReleaseTag(rawTag: String, versionName: String): String {
        val cleaned = rawTag.trim()
            .replace(Regex("[^A-Za-z0-9._/-]"), "-")
            .replace(Regex("\\.{2,}"), ".")
            .trim('.', '/', '-')
        if (cleaned.isNotBlank()) return cleaned
        val version = versionName.trim()
            .replace(Regex("[^A-Za-z0-9._-]"), "-")
            .trim('.', '-')
            .ifBlank { "1.0.0" }
        return "v$version"
    }

    private fun safeHexColor(raw: String, fallback: String): String {
        val value = raw.trim()
        return if (Regex("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$").matches(value)) value else fallback
    }

    private fun detectNativeKind(entries: List<GeneratedFile>): String {
        val paths = entries.map { it.path.replace('\\', '/') }
        val hasAndroidDir = paths.any { it.startsWith("android/") || it.contains("/android/") }
        if (!hasAndroidDir) return "GRADLE"
        val hasPubspec = paths.any { it.substringAfterLast('/').equals("pubspec.yaml", true) && it.count { ch -> ch == '/' } <= 1 }
        if (hasPubspec) return "FLUTTER"
        val hasCapacitorConfig = paths.any {
            it.substringAfterLast('/').lowercase().startsWith("capacitor.config.") && it.count { ch -> ch == '/' } <= 1
        }
        if (hasCapacitorConfig) return "CAPACITOR"
        val packageJson = entries.firstOrNull {
            it.path.substringAfterLast('/').equals("package.json", true) && it.path.count { ch -> ch == '/' } <= 1
        }?.bytes?.toString(Charsets.UTF_8).orEmpty()
        if (packageJson.contains("\"react-native\"")) return "REACT_NATIVE"
        return "GRADLE"
    }

    private fun detectNativeBuildDir(entries: List<GeneratedFile>): String {
        val paths = entries.map { it.path.replace('\\', '/').lowercase() }
        val hasRootGradleProject = paths.any {
            it == "settings.gradle.kts" || it == "settings.gradle" || it == "gradlew"
        }
        val hasAndroidGradleProject = paths.any {
            it == "android/settings.gradle.kts" || it == "android/settings.gradle" || it == "android/gradlew"
        }
        return if (!hasRootGradleProject && hasAndroidGradleProject) "android" else "."
    }

    fun inspectZipSummary(context: Context, uri: Uri): ZipInspectionResult {
        var count = 0
        var hasRootDistIndex = false
        var hasPackageJson = false
        var hasAnyIndexHtml = false
        var hasAppGradle = false
        var hasAndroidManifest = false
        var hasSettingsGradle = false
        var hasRootBuildGradle = false
        var hasPubspec = false
        var hasAndroidDir = false
        var hasCapacitorConfig = false
        var packageJsonText = ""

        val stream = if (uri.scheme == "file" && uri.path != null) {
            java.io.File(uri.path!!).inputStream()
        } else {
            context.contentResolver.openInputStream(uri)
        }
        stream?.use { input ->
            ZipInputStream(input).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    if (!entry.isDirectory && !isSecretFileName(name) && !name.startsWith("__MACOSX") && !name.contains("node_modules/")) {
                        count++
                        if (name.endsWith("app/build.gradle.kts", ignoreCase = true) ||
                            name.endsWith("app/build.gradle", ignoreCase = true)
                        ) {
                            hasAppGradle = true
                        }
                        if (name.endsWith("app/src/main/AndroidManifest.xml", ignoreCase = true)) {
                            hasAndroidManifest = true
                        }
                        if (name.endsWith("package.json", ignoreCase = true) && name.count { it == '/' } <= 1) {
                            hasPackageJson = true
                            packageJsonText = runCatching {
                                zis.readBytes().take(512 * 1024).toByteArray().toString(Charsets.UTF_8)
                            }.getOrDefault("")
                        }
                        val baseName = name.substringAfterLast('/')
                        if ((baseName.equals("settings.gradle.kts", true) || baseName.equals("settings.gradle", true)) &&
                            name.count { it == '/' } <= 2
                        ) {
                            hasSettingsGradle = true
                        }
                        if ((baseName.equals("build.gradle.kts", true) || baseName.equals("build.gradle", true)) &&
                            name.count { it == '/' } <= 1
                        ) {
                            hasRootBuildGradle = true
                        }
                        if (baseName.equals("pubspec.yaml", true) && name.count { it == '/' } <= 1) {
                            hasPubspec = true
                        }
                        if (name.startsWith("android/") || name.contains("/android/")) {
                            hasAndroidDir = true
                        }
                        if (baseName.lowercase().startsWith("capacitor.config.") && name.count { it == '/' } <= 1) {
                            hasCapacitorConfig = true
                        }
                        if (name.contains("dist/index.html", ignoreCase = true) ||
                            name.contains("build/index.html", ignoreCase = true)
                        ) {
                            hasRootDistIndex = true
                        }
                        if (name.endsWith("index.html", ignoreCase = true)) {
                            hasAnyIndexHtml = true
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        val isFlutter = hasPubspec && hasAndroidDir
        val isReactNative = hasAndroidDir && packageJsonText.contains("\"react-native\"")
        val isCapacitor = hasCapacitorConfig && hasAndroidDir
        val isNative = (hasAppGradle && hasAndroidManifest) ||
            (hasSettingsGradle && (hasAppGradle || hasRootBuildGradle || hasAndroidManifest)) ||
            isFlutter || isReactNative || isCapacitor
        val isNode = !isNative && hasPackageJson && !hasRootDistIndex
        val note = when {
            isFlutter -> "Native Flutter project (compiles APK & AAB)"
            isReactNative -> "Native React Native project (compiles APK & AAB)"
            isCapacitor -> "Native Capacitor project (compiles APK & AAB)"
            isNative -> "Native Android Gradle project (compiles Kotlin/Compose APK & AAB)"
            isNode -> "AI Studio / Node project (auto-builds with Vite/npm)"
            hasRootDistIndex -> "Pre-built dist/ bundle"
            hasAnyIndexHtml -> "Static HTML bundle"
            else -> "Web asset archive"
        }
        return ZipInspectionResult(note, count, isNode, isNative)
    }

    fun generateProjectFiles(context: Context, config: AppBuildConfig): List<GeneratedFile> {
        val pkg = sanitizePackageName(config.packageName)
        val pkgPath = pkg.replace('.', '/')
        val files = mutableListOf<GeneratedFile>()

        // 1. GitHub Actions workflow that compiles & publishes signed APK/AAB to GitHub Releases
        files += GeneratedFile(
            path = ".github/workflows/apkforge-release.yml",
            bytes = buildWorkflowYaml(config).toByteArray(Charsets.UTF_8)
        )

        // If user uploaded a Native Android Gradle ZIP, preserve its native Kotlin/Java/Compose tree directly
        if (config.sourceType == SourceType.PROJECT_ZIP && config.zipIsNativeAndroid) {
            val rawNativeEntries = extractZipEntries(context, config.zipFileUriString, targetPrefix = "")
                .filterNot { it.path.startsWith(".github/workflows/", ignoreCase = true) }
            if (rawNativeEntries.isNotEmpty()) {
                val detectedGradle = detectNativeGradleVersion(rawNativeEntries)
                files.clear()
                files += GeneratedFile(
                    path = ".github/workflows/apkforge-release.yml",
                    bytes = buildWorkflowYaml(
                        config,
                        detectedGradle,
                        nativeKind = detectNativeKind(rawNativeEntries),
                        nativeBuildDir = detectNativeBuildDir(rawNativeEntries)
                    ).toByteArray(Charsets.UTF_8)
                )
                files += syncNativeProjectConfig(rawNativeEntries, config)
                if (config.signingMode == SigningMode.CUSTOM_KEYSTORE && config.keystoreUriString.isNotBlank()) {
                    loadRawUriBytes(context, config.keystoreUriString)?.let { ksBytes ->
                        files += GeneratedFile(
                            path = "app/release-keystore.jks",
                            bytes = ksBytes,
                            isBinary = true
                        )
                    }
                }
                return files
            }
        }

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
            bytes = "# ProGuard rules for ${config.appName.replace(Regex("\\s+"), " ")}\n".toByteArray(Charsets.UTF_8)
        )

        // 4. Custom Keystore if uploaded
        if (config.signingMode == SigningMode.CUSTOM_KEYSTORE && config.keystoreUriString.isNotBlank()) {
            loadRawUriBytes(context, config.keystoreUriString)?.let { ksBytes ->
                files += GeneratedFile(
                    path = "app/release-keystore.jks",
                    bytes = ksBytes,
                    isBinary = true
                )
            }
        }

        // Decode the icon first so the manifest reference always matches the emitted file.
        val iconPngBytes = loadScaledIconPng(context, config.iconUriString)

        // 5. AndroidManifest.xml
        files += GeneratedFile(
            path = "app/src/main/AndroidManifest.xml",
            bytes = buildManifestXml(config, hasCustomIcon = iconPngBytes != null).toByteArray(Charsets.UTF_8)
        )

        // 6. Resources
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
                    <color name="colorPrimary">${safeHexColor(config.accentHex, "#00D084")}</color>
                    <color name="colorSplash">${safeHexColor(config.splashBgHex, "#0B111E")}</color>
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

        // 7. Custom Icon (or fallback)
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

        // 8. MainActivity.kt (Full WebView Engine + Splash + ProgressBar + Offline + Permissions + AdMob)
        files += GeneratedFile(
            path = "app/src/main/java/$pkgPath/MainActivity.kt",
            bytes = buildMainActivityKotlin(pkg, config).toByteArray(Charsets.UTF_8)
        )

        // 9. Assets for HTML_CODE or PROJECT_ZIP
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
                val targetPrefix = if (config.zipIsNodeProject) "web-src/" else "app/src/main/assets/"
                val extracted = extractZipEntries(context, config.zipFileUriString, targetPrefix)
                if (extracted.isEmpty()) {
                    files += GeneratedFile(
                        path = "app/src/main/assets/index.html",
                        bytes = config.htmlContent.ifBlank { AppBuildConfig.DEFAULT_HTML_TEMPLATE }
                            .toByteArray(Charsets.UTF_8)
                    )
                } else {
                    files += extracted
                    if (config.zipIsNodeProject &&
                        extracted.none { it.path.equals("web-src/.npmrc", ignoreCase = true) }
                    ) {
                        files += GeneratedFile(
                            path = "web-src/.npmrc",
                            bytes = "legacy-peer-deps=true\n".toByteArray(Charsets.UTF_8)
                        )
                    }
                }
            }
        }

        // 10. README.md
        files += GeneratedFile(
            path = "README.md",
            bytes = """
                # ${config.appName.replace(Regex("\\s+"), " ")}

                Generated with **XD AI Studio** — compiles Android APKs automatically via GitHub Actions and publishes them to **GitHub Releases**.

                - **Package ID:** `$pkg`
                - **Version:** `${config.versionName}` (${config.versionCode})
                - **Source Mode:** `${config.sourceType.label}`
                - **Build Target:** `${config.buildTarget.label}`
                - **Signing Mode:** `${config.signingMode.label}`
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

    fun buildWorkflowYaml(
        config: AppBuildConfig,
        detectedGradleVersion: String? = null,
        nativeKind: String = "GRADLE",
        nativeBuildDir: String = "."
    ): String {
        val isNativeZip = config.sourceType == SourceType.PROJECT_ZIP && config.zipIsNativeAndroid
        val kind = nativeKind.uppercase().takeIf { it in setOf("GRADLE", "FLUTTER", "REACT_NATIVE", "CAPACITOR") } ?: "GRADLE"
        val buildDir = if (nativeBuildDir == "android") "android" else "."
        val rawAlias = config.keystoreAlias.replace("\r", "").replace("\n", "").trim().ifBlank { "apkforge" }
        val alias = if (isNativeZip && config.signingMode == SigningMode.AUTO_KEYSTORE && rawAlias == "apkforge") {
            "upload"
        } else {
            rawAlias
        }
        val storePass = config.keystoreStorePass.replace("\r", "").replace("\n", "").ifBlank { "android" }
        val keyPass = config.keystoreKeyPass.replace("\r", "").replace("\n", "").ifBlank { "android" }
        val gradleVersion = detectedGradleVersion ?: if (isNativeZip) "9.3.1" else "8.10.2"

        val gradleTasks = when (config.buildTarget) {
            BuildTarget.RELEASE_APK -> "assembleRelease"
            BuildTarget.DEBUG_APK -> "assembleDebug"
            BuildTarget.RELEASE_AAB_AND_APK -> "assembleRelease bundleRelease"
        }

        val tagBase = sanitizeReleaseTag(config.releaseTag, config.versionName)

        val nodeBuildStep = if (config.sourceType == SourceType.PROJECT_ZIP && config.zipIsNodeProject && !isNativeZip) {
            """
                  - name: Set up Node.js for Web Bundle
                    uses: actions/setup-node@v5
                    with:
                      node-version: '20'

                  - name: Build Web Project to Android Assets
                    run: |
                      cd web-src
                      if [ -f package-lock.json ]; then npm ci --no-audit --no-fund || npm install --no-audit --no-fund --legacy-peer-deps; else npm install --no-audit --no-fund || npm install --no-audit --no-fund --legacy-peer-deps; fi
                      npx vite build --base=./ || npm run build -- --base=./ || npm run build
                      mkdir -p ../app/src/main/assets
                      if [ -d dist ]; then
                        cp -r dist/* ../app/src/main/assets/
                      elif [ -d build ]; then
                        cp -r build/* ../app/src/main/assets/
                      elif [ -d out ]; then
                        cp -r out/* ../app/src/main/assets/
                      fi
                      if [ -f ../app/src/main/assets/index.html ]; then
                        sed -i 's|src="/|src="./|g; s|href="/|href="./|g' ../app/src/main/assets/index.html
                      fi
            """.trimEnd()
        } else ""

        val nativePreBuildStep = if (isNativeZip) {
            when (kind) {
                "FLUTTER" -> """
                  - name: Set up Flutter
                    uses: subosito/flutter-action@v2
                    with:
                      channel: stable
                      cache: true

                  - name: Flutter Pub Get
                    run: flutter pub get
                """.trimEnd()
                "REACT_NATIVE" -> """
                  - name: Set up Node.js for React Native
                    uses: actions/setup-node@v5
                    with:
                      node-version: '20'

                  - name: Install React Native Dependencies
                    run: |
                      if [ -f package-lock.json ]; then npm ci --no-audit --no-fund || npm install --no-audit --no-fund --legacy-peer-deps; else npm install --no-audit --no-fund || npm install --no-audit --no-fund --legacy-peer-deps; fi
                """.trimEnd()
                "CAPACITOR" -> """
                  - name: Set up Node.js for Capacitor
                    uses: actions/setup-node@v5
                    with:
                      node-version: '20'

                  - name: Build Web App and Sync Capacitor Android
                    run: |
                      if [ -f package-lock.json ]; then npm ci --no-audit --no-fund || npm install --no-audit --no-fund --legacy-peer-deps; else npm install --no-audit --no-fund || npm install --no-audit --no-fund --legacy-peer-deps; fi
                      npm run build --if-present
                      if [ -x ./node_modules/.bin/cap ]; then ./node_modules/.bin/cap sync android; else npx --yes @capacitor/cli sync android; fi
                """.trimEnd()
                else -> ""
            }
        } else ""

        val sdkToolsStep = if (isNativeZip) {
            """
                  - name: Install Android SDK 36.1 & Build Tools
                    run: |
                      SDK_DIR="${'$'}{ANDROID_HOME:-${'$'}ANDROID_SDK_ROOT}"
                      { yes || true; } | "${'$'}SDK_DIR/cmdline-tools/latest/bin/sdkmanager" --licenses > /dev/null
                      "${'$'}SDK_DIR/cmdline-tools/latest/bin/sdkmanager" "platforms;android-36.1" "platforms;android-35" "build-tools;36.0.0" "platform-tools"
            """.trimEnd()
        } else ""

        val nativeExtraKeystoreInit = if (isNativeZip) {
            """
                      if [ -f debug.keystore.base64 ]; then
                        base64 -d debug.keystore.base64 > debug.keystore
                      elif [ ! -f debug.keystore ]; then
                        keytool -genkeypair -noprompt -keystore debug.keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
                      fi
                      if [ -f app/release-keystore.jks ] && [ ! -f my-upload-key.jks ]; then
                        cp app/release-keystore.jks my-upload-key.jks
                      fi
            """.trimEnd()
        } else ""

        val signingStep = when (config.signingMode) {
            SigningMode.GITHUB_SECRETS -> """
                  - name: Decode Signing Keystore from GitHub Secrets
                    env:
                      KEYSTORE_BASE64: ${'$'}{{ secrets.KEYSTORE_BASE64 }}
                    run: |
                      mkdir -p app
                      if [ -z "${'$'}KEYSTORE_BASE64" ]; then
                        echo "::error::KEYSTORE_BASE64 secret is missing. Add KEYSTORE_BASE64 (base64-encoded .jks) in repository Settings > Secrets and variables > Actions, or switch signing mode to Auto Keystore."
                        exit 1
                      fi
                      printf '%s' "${'$'}KEYSTORE_BASE64" | base64 -d > app/release-keystore.jks
                      cp app/release-keystore.jks my-upload-key.jks
            ${if (nativeExtraKeystoreInit.isNotEmpty()) "\n$nativeExtraKeystoreInit" else ""}
            """.trimEnd()
            SigningMode.CUSTOM_KEYSTORE -> """
                  - name: Verify Custom Release Keystore
                    run: |
                      mkdir -p app
                      if [ -f app/release-keystore.jks ] && [ ! -f my-upload-key.jks ]; then
                        cp app/release-keystore.jks my-upload-key.jks
                      elif [ ! -f app/release-keystore.jks ]; then
                        echo "Custom keystore not found, generating fallback keystore"
                        keytool -genkeypair -v \
                          -keystore app/release-keystore.jks \
                          -alias "${'$'}KS_ALIAS" \
                          -keyalg RSA -keysize 2048 -validity 10000 \
                          -storepass "${'$'}KS_STORE_PASS" \
                          -keypass "${'$'}KS_KEY_PASS" \
                          -dname "CN=XDAIStudio, OU=Mobile, O=XDAIStudio, L=Cloud, ST=Cloud, C=US"
                      fi
            ${if (nativeExtraKeystoreInit.isNotEmpty()) "\n$nativeExtraKeystoreInit" else ""}
            """.trimEnd()
            SigningMode.AUTO_KEYSTORE -> """
                  - name: Prepare Release Keystore
                    run: |
                      mkdir -p app
                      if [ ! -f app/release-keystore.jks ]; then
                        keytool -genkeypair -v \
                          -keystore app/release-keystore.jks \
                          -alias "${'$'}KS_ALIAS" \
                          -keyalg RSA -keysize 2048 -validity 10000 \
                          -storepass "${'$'}KS_STORE_PASS" \
                          -keypass "${'$'}KS_KEY_PASS" \
                          -dname "CN=XDAIStudio, OU=Mobile, O=XDAIStudio, L=Cloud, ST=Cloud, C=US"
                      fi
            ${if (nativeExtraKeystoreInit.isNotEmpty()) "\n$nativeExtraKeystoreInit" else ""}
            """.trimEnd()
        }

        val buildRunBlock = if (isNativeZip) {
            """
                    run: |
                      cd "$buildDir"
                      chmod +x ./gradlew 2>/dev/null || true
                      KS_PATH="${'$'}GITHUB_WORKSPACE/app/release-keystore.jks"
                      KS_PASS="${'$'}{KEYSTORE_PASSWORD:-${'$'}KS_STORE_PASS}"
                      KS_ALIAS_VALUE="${'$'}{KEY_ALIAS:-${'$'}KS_ALIAS}"
                      K_PASS="${'$'}{KEY_PASSWORD:-${'$'}KS_KEY_PASS}"
                      if [ -f ./gradlew ]; then
                        ./gradlew $gradleTasks --no-daemon --no-parallel --max-workers=2 --no-configuration-cache \
                          -Dkotlin.compiler.execution.strategy=in-process -Pksp.incremental=false \
                          -Dorg.gradle.jvmargs="-Xmx3g -XX:MaxMetaspaceSize=768m -Djava.awt.headless=true -Dfile.encoding=UTF-8" \
                          -Pandroid.injected.signing.store.file="${'$'}KS_PATH" \
                          -Pandroid.injected.signing.store.password="${'$'}KS_PASS" \
                          -Pandroid.injected.signing.key.alias="${'$'}KS_ALIAS_VALUE" \
                          -Pandroid.injected.signing.key.password="${'$'}K_PASS"
                      else
                        gradle $gradleTasks --no-daemon --no-parallel --max-workers=2 --no-configuration-cache \
                          -Dkotlin.compiler.execution.strategy=in-process -Pksp.incremental=false \
                          -Dorg.gradle.jvmargs="-Xmx3g -XX:MaxMetaspaceSize=768m -Djava.awt.headless=true -Dfile.encoding=UTF-8" \
                          -Pandroid.injected.signing.store.file="${'$'}KS_PATH" \
                          -Pandroid.injected.signing.store.password="${'$'}KS_PASS" \
                          -Pandroid.injected.signing.key.alias="${'$'}KS_ALIAS_VALUE" \
                          -Pandroid.injected.signing.key.password="${'$'}K_PASS"
                      fi
            """.trimEnd()
        } else {
            """
                    run: |
                      export KEYSTORE_PASSWORD="${'$'}{KEYSTORE_PASSWORD:-${'$'}KS_STORE_PASS}"
                      export KEY_ALIAS="${'$'}{KEY_ALIAS:-${'$'}KS_ALIAS}"
                      export KEY_PASSWORD="${'$'}{KEY_PASSWORD:-${'$'}KS_KEY_PASS}"
                      gradle $gradleTasks --no-daemon --no-parallel --max-workers=2 --no-configuration-cache
            """.trimEnd()
        }

        val gradleEnvBlock = if (config.signingMode == SigningMode.GITHUB_SECRETS) {
            """
                    env:
                      JAVA_TOOL_OPTIONS: "-Djava.awt.headless=true"
                      KEYSTORE_PATH: ${'$'}{{ github.workspace }}/app/release-keystore.jks
                      KEYSTORE_PASSWORD: ${'$'}{{ secrets.KEYSTORE_PASSWORD }}
                      KEY_ALIAS: ${'$'}{{ secrets.KEY_ALIAS }}
                      KEY_PASSWORD: ${'$'}{{ secrets.KEY_PASSWORD }}
            """.trimEnd()
        } else {
            """
                    env:
                      JAVA_TOOL_OPTIONS: "-Djava.awt.headless=true"
                      KEYSTORE_PATH: ${'$'}{{ github.workspace }}/app/release-keystore.jks
                      KEYSTORE_PASSWORD: '${sanitizeYamlSingleQuoted(storePass)}'
                      KEY_ALIAS: '${sanitizeYamlSingleQuoted(alias)}'
                      KEY_PASSWORD: '${sanitizeYamlSingleQuoted(keyPass)}'
            """.trimEnd()
        }

        val aabCheck = if (config.buildTarget == BuildTarget.RELEASE_AAB_AND_APK) {
            """
                      if ! compgen -G "release-dist/*.aab" > /dev/null; then
                        echo "::error::No AAB artifact was produced for the APK + AAB build target"
                        exit 1
                      fi
            """.trimEnd()
        } else ""

        val collectStep = """
                  - name: Collect & Verify Signed Artifacts
                    run: |
                      mkdir -p release-dist
                      find . -type f -path "*/build/outputs/apk/*" -name "*.apk" ! -path "*/androidTest/*" ! -iname "*androidTest*" -exec cp {} release-dist/ \; 2>/dev/null || true
                      find . -type f -path "*/build/outputs/bundle/*" -name "*.aab" -exec cp {} release-dist/ \; 2>/dev/null || true
                      APKSIGNER="${'$'}(find "${'$'}{ANDROID_HOME:-/usr/local/lib/android/sdk}/build-tools" -name apksigner 2>/dev/null | sort -V | tail -n 1)"
                      for apk in release-dist/*unsigned*.apk; do
                        [ -f "${'$'}apk" ] || continue
                        if [ -n "${'$'}APKSIGNER" ] && [ -f app/release-keystore.jks ]; then
                          signed="${'$'}{apk/-unsigned/-signed}"
                          "${'$'}APKSIGNER" sign --ks app/release-keystore.jks --ks-key-alias "${'$'}KS_ALIAS" --ks-pass "pass:${'$'}KS_STORE_PASS" --key-pass "pass:${'$'}KS_KEY_PASS" --out "${'$'}signed" "${'$'}apk" && rm -f "${'$'}apk"
                        fi
                      done
                      if ! compgen -G "release-dist/*.apk" > /dev/null; then
                        echo "::error::No APK artifact was produced"
                        exit 1
                      fi
            ${if (aabCheck.isNotEmpty()) "$aabCheck\n" else ""}                      if [ -n "${'$'}APKSIGNER" ]; then
                        for apk in release-dist/*.apk; do
                          "${'$'}APKSIGNER" verify --verbose "${'$'}apk"
                        done
                      else
                        echo "::warning::apksigner not found; skipping APK signature verification"
                      fi
                      ls -lh release-dist/
        """.trimEnd()

        val javaVersion = if (isNativeZip) "21" else "17"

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
                env:
                  KS_ALIAS: '${sanitizeYamlSingleQuoted(alias)}'
                  KS_STORE_PASS: '${sanitizeYamlSingleQuoted(storePass)}'
                  KS_KEY_PASS: '${sanitizeYamlSingleQuoted(keyPass)}'
                steps:
                  - name: Checkout Source
                    uses: actions/checkout@v5
            ${if (nodeBuildStep.isNotEmpty()) "\n$nodeBuildStep\n" else ""}${if (nativePreBuildStep.isNotEmpty()) "\n$nativePreBuildStep\n" else ""}
                  - name: Set up JDK $javaVersion
                    uses: actions/setup-java@v5
                    with:
                      distribution: 'temurin'
                      java-version: '$javaVersion'

                  - name: Set up Android SDK
                    uses: android-actions/setup-android@v3
            ${if (sdkToolsStep.isNotEmpty()) "\n$sdkToolsStep\n" else ""}
                  - name: Set up Gradle
                    uses: gradle/actions/setup-gradle@v6
                    with:
                      gradle-version: '$gradleVersion'

            $signingStep

                  - name: Build Android Package
            $gradleEnvBlock
            $buildRunBlock

            $collectStep

                  - name: Publish GitHub Release
                    uses: softprops/action-gh-release@v2
                    with:
                      tag_name: "$tagBase-b${'$'}{{ github.run_number }}"
                      name: "${sanitizeYamlDoubleQuoted(config.appName)} ${sanitizeYamlDoubleQuoted(config.versionName)} (Build #${'$'}{{ github.run_number }})"
                      body: |
                        Automated ${if (isNativeZip) "Native Android" else "Android"} build generated by **XD AI Studio** via GitHub Actions.
                        - **Package:** `${sanitizePackageName(config.packageName)}`
                        - **Target:** `${config.buildTarget.label}`
                        - **Signing:** `${config.signingMode.label}`
                      files: |
                        release-dist/*
        """.trimIndent()
    }


    private fun detectNativeGradleVersion(entries: List<GeneratedFile>): String {
        val wrapperProps = entries.firstOrNull {
            it.path.equals("gradle/wrapper/gradle-wrapper.properties", ignoreCase = true) ||
                it.path.equals("android/gradle/wrapper/gradle-wrapper.properties", ignoreCase = true)
        }?.bytes?.toString(Charsets.UTF_8)
        if (wrapperProps != null) {
            val m = Regex("""gradle-(\d+\.\d+(?:\.\d+)?)-(?:bin|all)\.zip""").find(wrapperProps)
            val ver = m?.groupValues?.getOrNull(1)
            if (!ver.isNullOrBlank()) return ver
        }
        val libsToml = entries.firstOrNull {
            it.path.equals("gradle/libs.versions.toml", ignoreCase = true) ||
                it.path.equals("android/gradle/libs.versions.toml", ignoreCase = true)
        }?.bytes?.toString(Charsets.UTF_8)
        if (libsToml != null && Regex("""agp\s*=\s*["']9\.""").containsMatchIn(libsToml)) {
            return "9.3.1"
        }
        val rootBuild = entries.firstOrNull {
            it.path.equals("build.gradle.kts", ignoreCase = true) || it.path.equals("build.gradle", ignoreCase = true) ||
                it.path.equals("android/build.gradle.kts", ignoreCase = true) || it.path.equals("android/build.gradle", ignoreCase = true)
        }?.bytes?.toString(Charsets.UTF_8)
        if (rootBuild != null && Regex("""com\.android\.application["')]\s*version\s*["']9\.""").containsMatchIn(rootBuild)) {
            return "9.3.1"
        }
        return "8.10.2"
    }

    private fun syncNativeProjectConfig(entries: List<GeneratedFile>, config: AppBuildConfig): List<GeneratedFile> {
        val cleanName = config.appName.trim()
        val pkg = sanitizePackageName(config.packageName)
        val versionName = config.versionName.trim()
            .filterNot { it == '"' || it == '\'' || it == '\\' || it == '\r' || it == '\n' }
            .ifBlank { "1.0.0" }
        val versionCode = config.versionCode.coerceAtLeast(1)
        return entries.map { file ->
            val path = file.path.replace('\\', '/')
            when {
                path.endsWith("src/main/res/values/strings.xml", ignoreCase = true) && cleanName.isNotBlank() -> {
                    val xml = file.bytes.toString(Charsets.UTF_8)
                    val updated = xml.replace(
                        Regex("""(<string\s+name\s*=\s*["']app_name["'][^>]*>)([^<]*)(</string>)""")
                    ) { m -> "${m.groupValues[1]}${escapeXml(cleanName)}${m.groupValues[3]}" }
                    file.copy(bytes = updated.toByteArray(Charsets.UTF_8))
                }
                Regex("""(?i)(^|.*/)app/build\.gradle(\.kts)?$""").matches(path) -> {
                    var text = file.bytes.toString(Charsets.UTF_8)
                    // applicationId (Kotlin DSL: applicationId = "x" / Groovy: applicationId "x")
                    text = replaceFirstMatch(text, Regex("""(?m)^([ \t]*applicationId[ \t]*(?:=[ \t]*)?)["'][^"']*["']""")) { m ->
                        "${m.groupValues[1]}\"$pkg\""
                    }
                    // versionName literal only; leaves flutterVersionName / variable references untouched
                    text = replaceFirstMatch(text, Regex("""(?m)^([ \t]*versionName[ \t]*(?:=[ \t]*)?)["'][^"']*["']""")) { m ->
                        "${m.groupValues[1]}\"$versionName\""
                    }
                    // versionCode literal only; leaves flutterVersionCode.toInteger() etc. untouched
                    text = replaceFirstMatch(text, Regex("""(?m)^([ \t]*versionCode[ \t]*(?:=[ \t]*)?)\d+""")) { m ->
                        "${m.groupValues[1]}$versionCode"
                    }
                    file.copy(bytes = text.toByteArray(Charsets.UTF_8))
                }
                path.equals("pubspec.yaml", ignoreCase = true) -> {
                    // Flutter reads versionName/versionCode from pubspec version: x.y.z+code
                    val text = file.bytes.toString(Charsets.UTF_8)
                    val updated = text.replaceFirst(
                        Regex("""(?m)^version:[ \t]*[^\r\n]*"""),
                        "version: $versionName+$versionCode"
                    )
                    file.copy(bytes = updated.toByteArray(Charsets.UTF_8))
                }
                else -> file
            }
        }
    }

    private fun buildAppGradle(pkg: String, config: AppBuildConfig): String {
        val hasAdMobUnit = config.admobAppId.isNotBlank() &&
            (config.admobBannerId.isNotBlank() || config.admobInterstitialId.isNotBlank())
        val admobDep = if (hasAdMobUnit) {
            "\n            implementation(\"com.google.android.gms:play-services-ads:23.6.0\")"
        } else ""

        val alias = escapeKotlinString(
            config.keystoreAlias.replace("\r", "").replace("\n", "").trim().ifBlank { "apkforge" }
        )
        val storePass = escapeKotlinString(
            config.keystoreStorePass.replace("\r", "").replace("\n", "").ifBlank { "android" }
        )
        val keyPass = escapeKotlinString(
            config.keystoreKeyPass.replace("\r", "").replace("\n", "").ifBlank { "android" }
        )

        return """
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
                versionCode = ${config.versionCode.coerceAtLeast(1)}
                versionName = "${escapeKotlinString(config.versionName)}"
            }

            signingConfigs {
                create("release") {
                    val ks = file("release-keystore.jks")
                    if (ks.exists()) {
                        storeFile = ks
                        storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "$storePass"
                        keyAlias = System.getenv("KEY_ALIAS") ?: "$alias"
                        keyPassword = System.getenv("KEY_PASSWORD") ?: "$keyPass"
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
            implementation("androidx.webkit:webkit:1.12.1")$admobDep
        }
    """.trimIndent()
    }

    private fun sanitizeDeepLinkScheme(raw: String): String {
        val cleaned = raw.trim().lowercase().removeSuffix("://").removeSuffix(":")
        return if (cleaned.matches(Regex("[a-z][a-z0-9+.-]*"))) cleaned else ""
    }

    private fun buildManifestXml(config: AppBuildConfig, hasCustomIcon: Boolean): String {
        val iconAttr = if (hasCustomIcon) {
            "@mipmap/ic_launcher"
        } else {
            "@drawable/ic_launcher"
        }

        val perms = buildList {
            add("""<uses-permission android:name="android.permission.INTERNET" />""")
            add("""<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />""")
            if (config.permLocation) {
                add("""<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />""")
                add("""<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />""")
            }
            if (config.permCamera) {
                add("""<uses-permission android:name="android.permission.CAMERA" />""")
            }
            if (config.permMicrophone) {
                add("""<uses-permission android:name="android.permission.RECORD_AUDIO" />""")
                add("""<uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS" />""")
            }
            if (config.permVibrate) {
                add("""<uses-permission android:name="android.permission.VIBRATE" />""")
            }
            if (config.permNotifications) {
                add("""<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />""")
            }
        }.joinToString("\n    ")

        val admobMeta = if (config.admobAppId.isNotBlank() &&
            (config.admobBannerId.isNotBlank() || config.admobInterstitialId.isNotBlank())
        ) {
            """
            <meta-data
                android:name="com.google.android.gms.ads.APPLICATION_ID"
                android:value="${escapeXml(config.admobAppId.trim())}" />
            """.trimIndent()
        } else ""

        val deepLinkScheme = sanitizeDeepLinkScheme(config.deepLinkScheme)
        val deepLinkFilter = if (deepLinkScheme.isNotEmpty()) {
            """
                        <intent-filter>
                            <action android:name="android.intent.action.VIEW" />
                            <category android:name="android.intent.category.DEFAULT" />
                            <category android:name="android.intent.category.BROWSABLE" />
                            <data android:scheme="$deepLinkScheme" android:host="open" />
                        </intent-filter>
            """.trimIndent()
        } else ""
        val shareFilter = if (config.enableShareTarget) {
            """
                        <intent-filter>
                            <action android:name="android.intent.action.SEND" />
                            <category android:name="android.intent.category.DEFAULT" />
                            <data android:mimeType="text/plain" />
                        </intent-filter>
            """.trimIndent()
        } else ""

        return """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">

                $perms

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
                        android:launchMode="singleTop"
                        android:screenOrientation="${config.orientation.manifestValue}">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                        $deepLinkFilter
                        $shareFilter
                    </activity>
                </application>
            </manifest>
        """.trimIndent()
    }

    private fun buildMainActivityKotlin(pkg: String, config: AppBuildConfig): String {
        val useAssetLoader = config.sourceType != SourceType.WEB_URL
        val entryUrl = when (config.sourceType) {
            SourceType.WEB_URL -> config.websiteUrl.trim().let {
                if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it"
            }
            SourceType.HTML_CODE, SourceType.PROJECT_ZIP -> "https://appassets.androidplatform.net/assets/index.html"
        }

        val accentHex = safeHexColor(config.accentHex, "#00D084")
        val splashBgHex = safeHexColor(config.splashBgHex, "#0B111E")
        val hasBanner = config.admobAppId.isNotBlank() && config.admobBannerId.isNotBlank()
        val hasInterstitial = config.admobAppId.isNotBlank() && config.admobInterstitialId.isNotBlank()
        val admobImports = if (hasBanner || hasInterstitial) {
            buildString {
                appendLine("import com.google.android.gms.ads.AdRequest")
                if (hasBanner) {
                    appendLine("import com.google.android.gms.ads.AdSize")
                    appendLine("import com.google.android.gms.ads.AdView")
                }
                appendLine("import com.google.android.gms.ads.MobileAds")
                if (hasInterstitial) {
                    appendLine("import com.google.android.gms.ads.AdError")
                    appendLine("import com.google.android.gms.ads.FullScreenContentCallback")
                    appendLine("import com.google.android.gms.ads.LoadAdError")
                    appendLine("import com.google.android.gms.ads.interstitial.InterstitialAd")
                    appendLine("import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback")
                }
            }.trimEnd()
        } else ""

        val interstitialFields = if (hasInterstitial) {
            """
                private var interstitialAd: InterstitialAd? = null
                private var interstitialShownThisSession = false
            """.trimIndent()
        } else ""

        val interstitialMethods = if (hasInterstitial) {
            """
                private fun maybeShowInterstitial() {
                    if (interstitialShownThisSession || !splashFinished || !firstPageFinished) return
                    val ad = interstitialAd ?: return
                    val prefs = getSharedPreferences("admob_frequency", MODE_PRIVATE)
                    val now = System.currentTimeMillis()
                    val lastShown = prefs.getLong("last_interstitial_ms", 0L)
                    // Frequency cap: at most once per session and once every 4 hours.
                    if (now - lastShown < 4L * 60L * 60L * 1000L) return
                    interstitialShownThisSession = true
                    interstitialAd = null
                    prefs.edit().putLong("last_interstitial_ms", now).apply()
                    ad.show(this)
                }
            """.trimIndent()
        } else ""

        val interstitialCall = if (hasInterstitial) "maybeShowInterstitial()" else ""

        val admobSetup = if (hasBanner || hasInterstitial) {
            buildString {
                appendLine("                    MobileAds.initialize(this) {}")
                if (hasBanner) {
                    appendLine("                    val adView = AdView(this).apply {")
                    appendLine("                        setAdSize(AdSize.BANNER)")
                    appendLine("                        adUnitId = \"${escapeKotlinString(config.admobBannerId.trim())}\"")
                    appendLine("                        loadAd(AdRequest.Builder().build())")
                    appendLine("                    }")
                    appendLine("                    rootLayout.addView(")
                    appendLine("                        adView,")
                    appendLine("                        LinearLayout.LayoutParams(")
                    appendLine("                            LinearLayout.LayoutParams.MATCH_PARENT,")
                    appendLine("                            LinearLayout.LayoutParams.WRAP_CONTENT")
                    appendLine("                        )")
                    appendLine("                    )")
                }
                if (hasInterstitial) {
                    appendLine("                    InterstitialAd.load(")
                    appendLine("                        this,")
                    appendLine("                        \"${escapeKotlinString(config.admobInterstitialId.trim())}\",")
                    appendLine("                        AdRequest.Builder().build(),")
                    appendLine("                        object : InterstitialAdLoadCallback() {")
                    appendLine("                            override fun onAdLoaded(ad: InterstitialAd) {")
                    appendLine("                                interstitialAd = ad")
                    appendLine("                                ad.fullScreenContentCallback = object : FullScreenContentCallback() {")
                    appendLine("                                    override fun onAdDismissedFullScreenContent() {")
                    appendLine("                                        interstitialAd = null")
                    appendLine("                                    }")
                    appendLine("                                    override fun onAdFailedToShowFullScreenContent(error: AdError) {")
                    appendLine("                                        interstitialAd = null")
                    appendLine("                                    }")
                    appendLine("                                }")
                    appendLine("                                maybeShowInterstitial()")
                    appendLine("                            }")
                    appendLine("                            override fun onAdFailedToLoad(error: LoadAdError) {")
                    appendLine("                                interstitialAd = null")
                    appendLine("                            }")
                    appendLine("                        }")
                    appendLine("                    )")
                }
            }.trimEnd()
        } else ""

        return """
            package $pkg

            import android.Manifest
            import android.annotation.SuppressLint
            import android.app.DownloadManager
            import android.content.Intent
            import android.content.pm.PackageManager
            import android.graphics.Color
            import android.net.Uri
            import android.os.Bundle
            import android.os.Environment
            import android.os.Handler
            import android.os.Looper
            import android.view.Gravity
            import android.view.View
            import android.webkit.GeolocationPermissions
            import android.webkit.PermissionRequest
            import android.webkit.URLUtil
            import android.webkit.ValueCallback
            import android.webkit.WebChromeClient
            import android.webkit.WebResourceError
            import android.webkit.WebResourceRequest
            import android.webkit.WebResourceResponse
            import android.webkit.WebSettings
            import android.webkit.WebView
            import android.webkit.WebViewClient
            import android.widget.FrameLayout
            import android.widget.LinearLayout
            import android.widget.ProgressBar
            import android.widget.TextView
            import android.widget.Toast
            import androidx.activity.OnBackPressedCallback
            import androidx.activity.result.contract.ActivityResultContracts
            import androidx.appcompat.app.AppCompatActivity
            import androidx.core.content.ContextCompat
            import androidx.core.view.WindowCompat
            import androidx.core.view.WindowInsetsCompat
            import androidx.core.view.WindowInsetsControllerCompat
            import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
            import androidx.webkit.WebViewAssetLoader
            $admobImports

            class MainActivity : AppCompatActivity() {

                private lateinit var webView: WebView
                private lateinit var swipeRefresh: SwipeRefreshLayout
                private var progressBar: ProgressBar? = null
                private var splashView: LinearLayout? = null
                private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
                private var splashFinished = ${!config.enableSplashScreen}
                private var firstPageFinished = false
                private var pendingSharedText: String? = null
                $interstitialFields
                private val assetLoader by lazy {
                    WebViewAssetLoader.Builder()
                        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
                        .build()
                }

                private val fileChooserLauncher = registerForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
                    fileUploadCallback?.onReceiveValue(uris)
                    fileUploadCallback = null
                }

                private val runtimePermLauncher = registerForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { }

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

                    requestConfiguredPermissions()

                    val container = FrameLayout(this)
                    val rootLayout = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                    }

                    if (${config.showProgressBar}) {
                        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                            max = 100
                            visibility = View.GONE
                        }
                        rootLayout.addView(
                            progressBar,
                            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 8)
                        )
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
                        settings.geolocationEnabled = ${config.permLocation}
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        val customUa = "${escapeKotlinString(config.customUserAgent.trim())}"
                        if (customUa.isNotEmpty()) {
                            settings.userAgentString = customUa
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val url = request?.url ?: return null
                                if ($useAssetLoader && url.host == "appassets.androidplatform.net") {
                                    return assetLoader.shouldInterceptRequest(url)
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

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
                                if (!firstPageFinished) {
                                    firstPageFinished = true
                                    $interstitialCall
                                }
                                swipeRefresh.isRefreshing = false
                                progressBar?.visibility = View.GONE
                                injectSharedText()
                                val customJs = "${escapeKotlinString(config.customJsInjection.trim())}"
                                if (customJs.isNotEmpty()) {
                                    view?.evaluateJavascript(customJs, null)
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true && ${config.enableOfflinePage}) {
                                    val offlineHtml = "<html><body style='background:#0b111e;color:#f1f5f9;font-family:sans-serif;display:flex;height:100vh;align-items:center;justify-content:center;text-align:center;padding:24px;'><div><h2 style='color:$accentHex'>Offline</h2><p>${escapeKotlinString(config.offlineMessage)}</p></div></body></html>"
                                    view?.loadDataWithBaseURL(null, offlineHtml, "text/html", "UTF-8", null)
                                }
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progressBar?.let { bar ->
                                    bar.progress = newProgress
                                    bar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                                }
                            }

                            override fun onGeolocationPermissionsShowPrompt(
                                origin: String?,
                                callback: GeolocationPermissions.Callback?
                            ) {
                                callback?.invoke(origin, ${config.permLocation}, false)
                            }

                            override fun onPermissionRequest(request: PermissionRequest?) {
                                if (request == null) return
                                val granted = request.resources.filter { resource ->
                                    when (resource) {
                                        PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                                            ${config.permCamera} && ContextCompat.checkSelfPermission(
                                                this@MainActivity, Manifest.permission.CAMERA
                                            ) == PackageManager.PERMISSION_GRANTED
                                        PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                                            ${config.permMicrophone} && ContextCompat.checkSelfPermission(
                                                this@MainActivity, Manifest.permission.RECORD_AUDIO
                                            ) == PackageManager.PERMISSION_GRANTED
                                        else -> false
                                    }
                                }.toTypedArray()
                                if (granted.isEmpty()) request.deny() else request.grant(granted)
                            }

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

                    swipeRefresh.setOnRefreshListener {
                        if (webView.url == "about:blank" || webView.url == null) {
                            webView.loadUrl("${escapeKotlinString(entryUrl)}")
                        } else {
                            webView.reload()
                        }
                    }
                    swipeRefresh.addView(webView)
                    rootLayout.addView(
                        swipeRefresh,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            0,
                            1f
                        )
                    )
                    $admobSetup
                    container.addView(rootLayout)

                    if (${config.enableSplashScreen}) {
                        splashView = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER
                            setBackgroundColor(Color.parseColor("$splashBgHex"))
                            addView(TextView(this@MainActivity).apply {
                                text = "${escapeKotlinString(config.appName)}"
                                textSize = 26f
                                setTextColor(Color.WHITE)
                                gravity = Gravity.CENTER
                            })
                            addView(TextView(this@MainActivity).apply {
                                text = "${escapeKotlinString(config.splashTagline)}"
                                textSize = 14f
                                setTextColor(Color.parseColor("$accentHex"))
                                gravity = Gravity.CENTER
                                setPadding(0, 16, 0, 0)
                            })
                        }
                        container.addView(splashView)
                        Handler(Looper.getMainLooper()).postDelayed({
                            splashFinished = true
                            $interstitialCall
                            splashView?.animate()?.alpha(0f)?.setDuration(250)?.withEndAction {
                                splashView?.visibility = View.GONE
                            }?.start()
                        }, ${config.splashDurationMs.toLong()})
                    }

                    setContentView(container)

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

                    handleIncomingIntent(intent, true)
                }

                override fun onNewIntent(intent: Intent) {
                    super.onNewIntent(intent)
                    setIntent(intent)
                    handleIncomingIntent(intent, false)
                }

                private fun handleIncomingIntent(incoming: Intent?, initial: Boolean) {
                    val entry = "${escapeKotlinString(entryUrl)}"
                    if (incoming?.action == Intent.ACTION_SEND && incoming.type == "text/plain") {
                        val shared = incoming.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
                        if (shared.startsWith("http://") || shared.startsWith("https://")) {
                            webView.loadUrl(shared)
                            return
                        }
                        if (shared.isNotEmpty()) {
                            pendingSharedText = shared
                            if (initial) webView.loadUrl(entry) else injectSharedText()
                            return
                        }
                    }
                    val data = incoming?.data
                    val scheme = "${sanitizeDeepLinkScheme(config.deepLinkScheme)}"
                    if (data != null && scheme.isNotEmpty() && data.scheme == scheme) {
                        val target = data.getQueryParameter("url")
                        if (!target.isNullOrBlank() &&
                            (target.startsWith("http://") || target.startsWith("https://"))
                        ) {
                            webView.loadUrl(target)
                            return
                        }
                        val path = data.path.orEmpty().trim('/')
                        if (path.isNotEmpty() && path != "open") {
                            val query = data.query?.let { "?" + it }.orEmpty()
                            webView.loadUrl(entry.trimEnd('/') + "/" + path + query)
                            return
                        }
                    }
                    if (initial) webView.loadUrl(entry)
                }

                private fun injectSharedText() {
                    val text = pendingSharedText ?: return
                    val quoted = org.json.JSONObject.quote(text)
                    webView.evaluateJavascript(
                        "window.__xdSharedText=" + quoted +
                            ";window.dispatchEvent(new CustomEvent('xd-shared-text',{detail:" + quoted + "}));",
                        null
                    )
                    pendingSharedText = null
                }

                $interstitialMethods

                private fun requestConfiguredPermissions() {
                    val toRequest = mutableListOf<String>()
                    if (${config.permLocation}) toRequest += Manifest.permission.ACCESS_FINE_LOCATION
                    if (${config.permCamera}) toRequest += Manifest.permission.CAMERA
                    if (${config.permMicrophone}) toRequest += Manifest.permission.RECORD_AUDIO
                    if (${config.permNotifications} && android.os.Build.VERSION.SDK_INT >= 33) {
                        toRequest += Manifest.permission.POST_NOTIFICATIONS
                    }
                    val missing = toRequest.filter {
                        ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
                    }
                    if (missing.isNotEmpty()) {
                        runtimePermLauncher.launch(missing.toTypedArray())
                    }
                }
            }
        """.trimIndent()
    }


    private fun replaceFirstMatch(
        input: String,
        regex: Regex,
        transform: (MatchResult) -> String
    ): String {
        val match = regex.find(input) ?: return input
        return input.substring(0, match.range.first) +
            transform(match) +
            input.substring(match.range.last + 1)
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
                android:fillColor="${safeHexColor(accentHex, "#00D084")}"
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
            val stream = if (uri.scheme == "file" && uri.path != null) {
                java.io.File(uri.path!!).inputStream()
            } else {
                context.contentResolver.openInputStream(uri)
            }
            stream?.use { input ->
                val bitmap = BitmapFactory.decodeStream(input) ?: return null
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

    private fun loadRawUriBytes(context: Context, uriString: String): ByteArray? {
        if (uriString.isBlank()) return null
        return runCatching {
            val uri = Uri.parse(uriString)
            val stream = if (uri.scheme == "file" && uri.path != null) {
                java.io.File(uri.path!!).inputStream()
            } else {
                context.contentResolver.openInputStream(uri)
            }
            stream?.use { it.readBytes() }
        }.getOrNull()
    }

    private fun extractZipEntries(
        context: Context,
        uriString: String,
        targetPrefix: String
    ): List<GeneratedFile> {
        if (uriString.isBlank()) return emptyList()
        val result = mutableListOf<GeneratedFile>()
        runCatching {
            val uri = Uri.parse(uriString)
            val rawEntries = mutableListOf<Pair<String, ByteArray>>()
            val stream = if (uri.scheme == "file" && uri.path != null) {
                java.io.File(uri.path!!).inputStream()
            } else {
                context.contentResolver.openInputStream(uri)
            }
            stream?.use { input ->
                ZipInputStream(input).use { zis ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null && rawEntries.size < 1000) {
                        val name = entry.name.replace('\\', '/').trimStart('/')
                        if (!entry.isDirectory && !isSecretFileName(name) && !name.contains("..") &&
                            !name.startsWith("__MACOSX") && !name.contains("node_modules/") &&
                            !name.startsWith(".git/")
                        ) {
                            val bytes = zis.readBytes()
                            if (bytes.size <= 15 * 1024 * 1024) {
                                rawEntries += name to bytes
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }

            // Strip common top-level wrapper folder when all entries share one or shallowest project root exists
            val topDirs = rawEntries.mapNotNull { (path, _) ->
                if (path.contains('/')) path.substringBefore('/') else ""
            }.toSet()
            val stripPrefix = if (topDirs.size == 1 && topDirs.first().isNotEmpty()) {
                topDirs.first() + "/"
            } else {
                val anchor = rawEntries
                    .filter { (path, _) ->
                        path.endsWith("settings.gradle.kts", ignoreCase = true) ||
                            path.endsWith("settings.gradle", ignoreCase = true) ||
                            path.endsWith("package.json", ignoreCase = true) ||
                            path.endsWith("index.html", ignoreCase = true)
                    }
                    .minByOrNull { it.first.count { ch -> ch == '/' } }
                    ?.first
                if (anchor != null && anchor.contains('/')) {
                    anchor.substringBeforeLast('/') + "/"
                } else {
                    ""
                }
            }

            rawEntries.forEach { (rawName, bytes) ->
                val relative = if (stripPrefix.isNotEmpty() && rawName.startsWith(stripPrefix)) {
                    rawName.removePrefix(stripPrefix)
                } else {
                    rawName
                }
                if (relative.isNotBlank()) {
                    result += GeneratedFile(
                        path = "$targetPrefix$relative",
                        bytes = bytes,
                        isBinary = !relative.endsWith(".html") &&
                            !relative.endsWith(".css") &&
                            !relative.endsWith(".js") &&
                            !relative.endsWith(".jsx") &&
                            !relative.endsWith(".ts") &&
                            !relative.endsWith(".tsx") &&
                            !relative.endsWith(".json") &&
                            !relative.endsWith(".txt") &&
                            !relative.endsWith(".md") &&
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
        .replace("\r", "\\r")
        .replace("\n", "\\n")
        .replace("\t", "\\t")
        .replace("$", "\\$")
}
