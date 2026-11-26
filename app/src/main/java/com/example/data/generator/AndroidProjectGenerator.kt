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

    fun inspectZipSummary(context: Context, uri: Uri): ZipInspectionResult {
        var count = 0
        var hasRootDistIndex = false
        var hasPackageJson = false
        var hasAnyIndexHtml = false
        var hasAppGradle = false
        var hasAndroidManifest = false

        val stream = if (uri.scheme == "file" && uri.path != null) {
            java.io.File(uri.path!!).inputStream()
        } else {
            context.contentResolver.openInputStream(uri)
        }
        stream?.use { input ->
            ZipInputStream(input).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    val name = entry.name.trimStart('/')
                    if (!entry.isDirectory && !name.startsWith("__MACOSX") && !name.contains("node_modules/")) {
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

        val isNative = hasAppGradle && hasAndroidManifest
        val isNode = !isNative && hasPackageJson && !hasRootDistIndex
        val note = when {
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
                    bytes = buildWorkflowYaml(config, detectedGradle).toByteArray(Charsets.UTF_8)
                )
                files += syncNativeStringsAppName(rawNativeEntries, config.appName)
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
            bytes = "# ProGuard rules for ${config.appName}\n".toByteArray(Charsets.UTF_8)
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

        // 5. AndroidManifest.xml
        files += GeneratedFile(
            path = "app/src/main/AndroidManifest.xml",
            bytes = buildManifestXml(config).toByteArray(Charsets.UTF_8)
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
                    <color name="colorPrimary">${config.accentHex}</color>
                    <color name="colorSplash">${config.splashBgHex}</color>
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
                }
            }
        }

        // 10. README.md
        files += GeneratedFile(
            path = "README.md",
            bytes = """
                # ${config.appName}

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

    fun buildWorkflowYaml(config: AppBuildConfig, detectedGradleVersion: String? = null): String {
        val isNativeZip = config.sourceType == SourceType.PROJECT_ZIP && config.zipIsNativeAndroid
        val rawAlias = config.keystoreAlias.ifBlank { "apkforge" }
        val alias = if (isNativeZip && config.signingMode == SigningMode.AUTO_KEYSTORE && rawAlias == "apkforge") {
            "upload"
        } else {
            rawAlias
        }
        val storePass = config.keystoreStorePass.ifBlank { "android" }
        val keyPass = config.keystoreKeyPass.ifBlank { "android" }
        val gradleVersion = detectedGradleVersion ?: if (isNativeZip) "9.3.1" else "8.10.2"

        val gradleTasks = when (config.buildTarget) {
            BuildTarget.RELEASE_APK -> "assembleRelease"
            BuildTarget.DEBUG_APK -> "assembleDebug"
            BuildTarget.RELEASE_AAB_AND_APK -> "assembleRelease bundleRelease"
        }

        val tagBase = config.releaseTag.trim().ifEmpty { "v${config.versionName}" }

        val nodeBuildStep = if (config.sourceType == SourceType.PROJECT_ZIP && config.zipIsNodeProject && !isNativeZip) {
            """
                  - name: Set up Node.js for Web Bundle
                    uses: actions/setup-node@v5
                    with:
                      node-version: '20'

                  - name: Build Web Project to Android Assets
                    run: |
                      cd web-src
                      npm install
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
                      elif [ ! -f my-upload-key.jks ]; then
                        keytool -genkeypair -noprompt -keystore my-upload-key.jks -storepass "$storePass" -alias "$alias" -keypass "$keyPass" -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=XDAIStudio, OU=Mobile, O=XDAIStudio, C=US"
                      fi
                      echo "KEYSTORE_PATH=${'$'}GITHUB_WORKSPACE/my-upload-key.jks" >> "${'$'}GITHUB_ENV"
                      echo "STORE_PASSWORD=$storePass" >> "${'$'}GITHUB_ENV"
                      echo "KEY_PASSWORD=$keyPass" >> "${'$'}GITHUB_ENV"
            """.trimEnd()
        } else ""

        val signingStep = when (config.signingMode) {
            SigningMode.GITHUB_SECRETS -> """
                  - name: Decode Signing Keystore from GitHub Secrets
                    run: |
                      mkdir -p app
                      if [ -n "${'$'}{{ secrets.KEYSTORE_BASE64 }}" ]; then
                        echo "${'$'}{{ secrets.KEYSTORE_BASE64 }}" | base64 -d > app/release-keystore.jks
                        cp app/release-keystore.jks my-upload-key.jks
                      elif [ ! -f app/release-keystore.jks ]; then
                        keytool -genkeypair -v \
                          -keystore app/release-keystore.jks \
                          -alias "$alias" \
                          -keyalg RSA -keysize 2048 -validity 10000 \
                          -storepass "$storePass" \
                          -keypass "$keyPass" \
                          -dname "CN=XDAIStudio, OU=Mobile, O=XDAIStudio, L=Cloud, ST=Cloud, C=US"
                      fi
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
                          -alias "$alias" \
                          -keyalg RSA -keysize 2048 -validity 10000 \
                          -storepass "$storePass" \
                          -keypass "$keyPass" \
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
                          -alias "$alias" \
                          -keyalg RSA -keysize 2048 -validity 10000 \
                          -storepass "$storePass" \
                          -keypass "$keyPass" \
                          -dname "CN=XDAIStudio, OU=Mobile, O=XDAIStudio, L=Cloud, ST=Cloud, C=US"
                      fi
            ${if (nativeExtraKeystoreInit.isNotEmpty()) "\n$nativeExtraKeystoreInit" else ""}
            """.trimEnd()
        }

        val buildRunBlock = if (isNativeZip) {
            """
                    run: |
                      chmod +x ./gradlew 2>/dev/null || true
                      KS_PATH="${'$'}PWD/app/release-keystore.jks"
                      KS_PASS="${'$'}{KEYSTORE_PASSWORD:-$storePass}"
                      KS_ALIAS="${'$'}{KEY_ALIAS:-$alias}"
                      K_PASS="${'$'}{KEY_PASSWORD:-$keyPass}"
                      if [ -f ./gradlew ]; then
                        ./gradlew $gradleTasks --no-daemon --no-parallel --max-workers=2 --no-configuration-cache \
                          -Dkotlin.compiler.execution.strategy=in-process -Pksp.incremental=false \
                          -Dorg.gradle.jvmargs="-Xmx3g -XX:MaxMetaspaceSize=768m -Djava.awt.headless=true -Dfile.encoding=UTF-8" \
                          -Pandroid.injected.signing.store.file="${'$'}KS_PATH" \
                          -Pandroid.injected.signing.store.password="${'$'}KS_PASS" \
                          -Pandroid.injected.signing.key.alias="${'$'}KS_ALIAS" \
                          -Pandroid.injected.signing.key.password="${'$'}K_PASS"
                      else
                        gradle $gradleTasks --no-daemon --no-parallel --max-workers=2 --no-configuration-cache \
                          -Dkotlin.compiler.execution.strategy=in-process -Pksp.incremental=false \
                          -Dorg.gradle.jvmargs="-Xmx3g -XX:MaxMetaspaceSize=768m -Djava.awt.headless=true -Dfile.encoding=UTF-8" \
                          -Pandroid.injected.signing.store.file="${'$'}KS_PATH" \
                          -Pandroid.injected.signing.store.password="${'$'}KS_PASS" \
                          -Pandroid.injected.signing.key.alias="${'$'}KS_ALIAS" \
                          -Pandroid.injected.signing.key.password="${'$'}K_PASS"
                      fi
            """.trimEnd()
        } else {
            """
                    run: gradle $gradleTasks --no-daemon --no-parallel --max-workers=2 --no-configuration-cache
            """.trimEnd()
        }

        val gradleEnvBlock = when {
            config.signingMode == SigningMode.GITHUB_SECRETS && isNativeZip -> """
                    env:
                      JAVA_TOOL_OPTIONS: "-Djava.awt.headless=true"
                      KEYSTORE_PASSWORD: ${'$'}{{ secrets.KEYSTORE_PASSWORD || 'android' }}
                      KEY_ALIAS: ${'$'}{{ secrets.KEY_ALIAS || '$alias' }}
                      KEY_PASSWORD: ${'$'}{{ secrets.KEY_PASSWORD || 'android' }}
            """.trimEnd()
            config.signingMode == SigningMode.GITHUB_SECRETS -> """
                    env:
                      KEYSTORE_PASSWORD: ${'$'}{{ secrets.KEYSTORE_PASSWORD || 'android' }}
                      KEY_ALIAS: ${'$'}{{ secrets.KEY_ALIAS || '$alias' }}
                      KEY_PASSWORD: ${'$'}{{ secrets.KEY_PASSWORD || 'android' }}
            """.trimEnd()
            isNativeZip -> """
                    env:
                      JAVA_TOOL_OPTIONS: "-Djava.awt.headless=true"
            """.trimEnd()
            else -> ""
        }

        val collectStep = """
                  - name: Collect & Ensure Auto-Signed Artifacts
                    run: |
                      mkdir -p release-dist
                      find . -path "*/build/outputs/apk/*.apk" -exec cp {} release-dist/ \; 2>/dev/null || true
                      find . -path "*/build/outputs/apk/*/*.apk" -exec cp {} release-dist/ \; 2>/dev/null || true
                      find . -path "*/build/outputs/bundle/*/*.aab" -exec cp {} release-dist/ \; 2>/dev/null || true
                      APKSIGNER="${'$'}(find "${'$'}{ANDROID_HOME:-/usr/local/lib/android/sdk}/build-tools" -name apksigner 2>/dev/null | sort -V | tail -n 1)"
                      for apk in release-dist/*unsigned*.apk; do
                        [ -f "${'$'}apk" ] || continue
                        if [ -n "${'$'}APKSIGNER" ] && [ -f app/release-keystore.jks ]; then
                          signed="${'$'}{apk/-unsigned/-signed}"
                          "${'$'}APKSIGNER" sign --ks app/release-keystore.jks --ks-key-alias "$alias" --ks-pass "pass:$storePass" --key-pass "pass:$keyPass" --out "${'$'}signed" "${'$'}apk" && rm -f "${'$'}apk"
                        fi
                      done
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
                steps:
                  - name: Checkout Source
                    uses: actions/checkout@v5
            ${if (nodeBuildStep.isNotEmpty()) "\n$nodeBuildStep\n" else ""}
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
            ${if (gradleEnvBlock.isNotEmpty()) "$gradleEnvBlock\n" else ""}$buildRunBlock

            $collectStep

                  - name: Publish GitHub Release
                    uses: softprops/action-gh-release@v2
                    with:
                      tag_name: $tagBase-b${'$'}{{ github.run_number }}
                      name: "${escapeKotlinString(config.appName)} ${config.versionName} (Build #${'$'}{{ github.run_number }})"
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
            it.path.equals("gradle/wrapper/gradle-wrapper.properties", ignoreCase = true)
        }?.bytes?.toString(Charsets.UTF_8)
        if (wrapperProps != null) {
            val m = Regex("""gradle-(\d+\.\d+(?:\.\d+)?)-(?:bin|all)\.zip""").find(wrapperProps)
            val ver = m?.groupValues?.getOrNull(1)
            if (!ver.isNullOrBlank()) return ver
        }
        val libsToml = entries.firstOrNull {
            it.path.equals("gradle/libs.versions.toml", ignoreCase = true)
        }?.bytes?.toString(Charsets.UTF_8)
        if (libsToml != null && Regex("""agp\s*=\s*["']9\.""").containsMatchIn(libsToml)) {
            return "9.3.1"
        }
        val rootBuild = entries.firstOrNull {
            it.path.equals("build.gradle.kts", ignoreCase = true) || it.path.equals("build.gradle", ignoreCase = true)
        }?.bytes?.toString(Charsets.UTF_8)
        if (rootBuild != null && Regex("""com\.android\.application["')]\s*version\s*["']9\.""").containsMatchIn(rootBuild)) {
            return "9.3.1"
        }
        return "8.10.2"
    }

    private fun syncNativeStringsAppName(entries: List<GeneratedFile>, appName: String): List<GeneratedFile> {
        val cleanName = appName.trim()
        if (cleanName.isBlank()) return entries
        return entries.map { file ->
            if (file.path.equals("app/src/main/res/values/strings.xml", ignoreCase = true)) {
                val xml = file.bytes.toString(Charsets.UTF_8)
                val updated = xml.replace(
                    Regex("""(<string\s+name\s*=\s*["']app_name["'][^>]*>)([^<]*)(</string>)""")
                ) { m -> "${m.groupValues[1]}${escapeXml(cleanName)}${m.groupValues[3]}" }
                file.copy(bytes = updated.toByteArray(Charsets.UTF_8))
            } else {
                file
            }
        }
    }

    private fun buildAppGradle(pkg: String, config: AppBuildConfig): String {
        val admobDep = if (config.admobAppId.isNotBlank()) {
            "\n            implementation(\"com.google.android.gms:play-services-ads:23.6.0\")"
        } else ""

        val alias = escapeKotlinString(config.keystoreAlias.ifBlank { "apkforge" })
        val storePass = escapeKotlinString(config.keystoreStorePass.ifBlank { "android" })
        val keyPass = escapeKotlinString(config.keystoreKeyPass.ifBlank { "android" })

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
                versionCode = ${config.versionCode}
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

    private fun buildManifestXml(config: AppBuildConfig): String {
        val iconAttr = if (config.iconUriString.isNotBlank()) {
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
        val useAssetLoader = config.sourceType != SourceType.WEB_URL
        val entryUrl = when (config.sourceType) {
            SourceType.WEB_URL -> config.websiteUrl.trim().let {
                if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it"
            }
            SourceType.HTML_CODE, SourceType.PROJECT_ZIP -> "https://appassets.androidplatform.net/assets/index.html"
        }

        val hasAdMob = config.admobAppId.isNotBlank() && config.admobBannerId.isNotBlank()
        val admobImports = if (config.admobAppId.isNotBlank()) {
            """
            import com.google.android.gms.ads.AdRequest
            import com.google.android.gms.ads.AdSize
            import com.google.android.gms.ads.AdView
            import com.google.android.gms.ads.MobileAds
            """.trimIndent()
        } else ""

        val admobSetup = if (hasAdMob) {
            """
                    MobileAds.initialize(this) {}
                    val adView = AdView(this).apply {
                        setAdSize(AdSize.BANNER)
                        adUnitId = "${escapeKotlinString(config.admobBannerId.trim())}"
                        loadAd(AdRequest.Builder().build())
                    }
                    rootLayout.addView(
                        adView,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                    )
            """.trimIndent()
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
                                swipeRefresh.isRefreshing = false
                                progressBar?.visibility = View.GONE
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
                                    val offlineHtml = "<html><body style='background:#0b111e;color:#f1f5f9;font-family:sans-serif;display:flex;height:100vh;align-items:center;justify-content:center;text-align:center;padding:24px;'><div><h2 style='color:${config.accentHex}'>Offline</h2><p>${escapeKotlinString(config.offlineMessage)}</p></div></body></html>"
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
                                request?.grant(request.resources)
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
                            setBackgroundColor(Color.parseColor("${config.splashBgHex}"))
                            addView(TextView(this@MainActivity).apply {
                                text = "${escapeKotlinString(config.appName)}"
                                textSize = 26f
                                setTextColor(Color.WHITE)
                                gravity = Gravity.CENTER
                            })
                            addView(TextView(this@MainActivity).apply {
                                text = "${escapeKotlinString(config.splashTagline)}"
                                textSize = 14f
                                setTextColor(Color.parseColor("${config.accentHex}"))
                                gravity = Gravity.CENTER
                                setPadding(0, 16, 0, 0)
                            })
                        }
                        container.addView(splashView)
                        Handler(Looper.getMainLooper()).postDelayed({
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

                    webView.loadUrl("${escapeKotlinString(entryUrl)}")
                }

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
                        val name = entry.name.trimStart('/')
                        if (!entry.isDirectory && !name.contains("..") &&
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
        .replace("\n", "\\n")
        .replace("$", "\\$")
}
