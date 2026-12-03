package com.example.data.model

enum class SourceType(val label: String, val subtitle: String) {
    WEB_URL("Website URL", "Convert any live web URL into a native WebView APK"),
    HTML_CODE("HTML / Single File", "Bundle inline HTML/CSS/JS or pick an HTML file"),
    PROJECT_ZIP("Project ZIP", "Upload an AI Studio / Vite / Web ZIP bundle to compile")
}

enum class BuildTarget(val label: String, val gradleTask: String, val description: String) {
    RELEASE_APK("Release APK", "assembleRelease", "Signed universal APK published to GitHub Release"),
    DEBUG_APK("Debug APK", "assembleDebug", "Fast debug-signed APK for testing & sideloading"),
    RELEASE_AAB_AND_APK("Release APK + AAB", "assembleRelease bundleRelease", "Both universal APK & Play Store App Bundle")
}

enum class ScreenOrientationMode(val label: String, val manifestValue: String) {
    AUTO("Auto Rotate", "unspecified"),
    PORTRAIT("Portrait", "portrait"),
    LANDSCAPE("Landscape", "landscape")
}

enum class SigningMode(val label: String, val description: String) {
    AUTO_KEYSTORE("Auto Keystore", "Generates a release keystore automatically in GitHub Actions"),
    GITHUB_SECRETS("GitHub Secrets", "Uses KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD secrets"),
    CUSTOM_KEYSTORE("Upload .jks File", "Select a local .jks / .keystore file to sign your release build")
}

data class AppBuildConfig(
    val id: Long = 0L,
    val appName: String = "My Web App",
    val packageName: String = "com.xdaistudio.webapp",
    val versionName: String = "1.0.0",
    val versionCode: Int = 1,
    val sourceType: SourceType = SourceType.WEB_URL,
    val websiteUrl: String = "https://example.com",
    val htmlContent: String = DEFAULT_HTML_TEMPLATE,
    val zipFileName: String = "",
    val zipFileUriString: String = "",
    val zipEntryCount: Int = 0,
    val zipIsNodeProject: Boolean = false,
    val zipIsNativeAndroid: Boolean = false,
    val zipHasPrebuiltApk: Boolean = false,
    val accentHex: String = "#00D084",
    val orientation: ScreenOrientationMode = ScreenOrientationMode.AUTO,
    val jsEnabled: Boolean = true,
    val domStorageEnabled: Boolean = true,
    val zoomEnabled: Boolean = false,
    val pullToRefresh: Boolean = true,
    val allowFileAccess: Boolean = true,
    val openExternalInBrowser: Boolean = true,
    val fullscreenMode: Boolean = false,
    val showProgressBar: Boolean = true,
    val customUserAgent: String = "",
    val customJsInjection: String = "",
    val deepLinkScheme: String = "",
    val enableShareTarget: Boolean = false,
    // Splash & Offline
    val enableSplashScreen: Boolean = true,
    val splashBgHex: String = "#0B111E",
    val splashTagline: String = "Powered by XD AI Studio",
    val splashDurationMs: Int = 1200,
    val enableOfflinePage: Boolean = true,
    val offlineMessage: String = "No internet connection. Pull down to retry.",
    // Generated APK Permissions (auto-detected from source + editable if needed)
    val permLocation: Boolean = false,
    val permCamera: Boolean = false,
    val permMicrophone: Boolean = false,
    val permVibrate: Boolean = false,
    val permNotifications: Boolean = false,
    // Monetization
    val admobAppId: String = "",
    val admobBannerId: String = "",
    val admobInterstitialId: String = "",
    // Signing & Release
    val signingMode: SigningMode = SigningMode.AUTO_KEYSTORE,
    val keystoreUriString: String = "",
    val keystoreFileName: String = "",
    val keystoreAlias: String = "apkforge",
    val keystoreStorePass: String = "android",
    val keystoreKeyPass: String = "android",
    val buildTarget: BuildTarget = BuildTarget.RELEASE_APK,
    val releaseTag: String = "v1.0.0",
    val targetRepoFullName: String = "",
    val iconUriString: String = "",
    val updatedAt: Long = System.currentTimeMillis()
) {
    val safeSlug: String
        get() = appName.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifEmpty { "xd-ai-app" }

    val activePermissionLabels: List<String>
        get() = buildList {
            add("Internet")
            if (permCamera) add("Camera")
            if (permMicrophone) add("Microphone")
            if (permLocation) add("Location")
            if (permVibrate) add("Vibrate")
            if (permNotifications) add("Notifications")
        }

    companion object {
        val DEFAULT_HTML_TEMPLATE = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>XD AI Studio App</title>
              <style>
                body {
                  margin: 0;
                  font-family: system-ui, -apple-system, sans-serif;
                  background: #0b111e;
                  color: #f1f5f9;
                  display: flex;
                  min-height: 100vh;
                  align-items: center;
                  justify-content: center;
                  text-align: center;
                  padding: 24px;
                }
                .card {
                  background: #111827;
                  border: 1px solid #334155;
                  border-radius: 20px;
                  padding: 28px;
                  max-width: 420px;
                }
                h1 { color: #00d084; margin-top: 0; }
              </style>
            </head>
            <body>
              <div class="card">
                <h1>Built with XD AI Studio</h1>
                <p>Edit this HTML or import your own HTML/ZIP bundle to preview and build signed APKs.</p>
              </div>
            </body>
            </html>
        """.trimIndent()
    }
}

data class BuildPushProgress(
    val isRunning: Boolean = false,
    val currentStep: Int = 0,
    val totalSteps: Int = 0,
    val currentFile: String = "",
    val statusMessage: String = "",
    val logs: List<String> = emptyList(),
    val isSuccess: Boolean = false,
    val errorMessage: String? = null,
    val repoHtmlUrl: String? = null,
    val actionsUrl: String? = null,
    val releaseTag: String? = null
)
