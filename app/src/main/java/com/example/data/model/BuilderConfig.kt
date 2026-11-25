package com.example.data.model

enum class SourceType(val label: String, val subtitle: String) {
    WEB_URL("Website URL", "Convert any live web URL into a native WebView APK"),
    HTML_CODE("HTML / Single File", "Bundle inline HTML/CSS/JS or pick an HTML file"),
    PROJECT_ZIP("Project ZIP", "Upload an AI Studio / Web ZIP bundle to compile")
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

data class AppBuildConfig(
    val id: Long = 0L,
    val appName: String = "My Web App",
    val packageName: String = "com.apkforge.webapp",
    val versionName: String = "1.0.0",
    val versionCode: Int = 1,
    val sourceType: SourceType = SourceType.WEB_URL,
    val websiteUrl: String = "https://example.com",
    val htmlContent: String = DEFAULT_HTML_TEMPLATE,
    val zipFileName: String = "",
    val zipFileUriString: String = "",
    val zipEntryCount: Int = 0,
    val accentHex: String = "#00D084",
    val orientation: ScreenOrientationMode = ScreenOrientationMode.AUTO,
    val jsEnabled: Boolean = true,
    val domStorageEnabled: Boolean = true,
    val zoomEnabled: Boolean = false,
    val pullToRefresh: Boolean = true,
    val allowFileAccess: Boolean = true,
    val openExternalInBrowser: Boolean = true,
    val fullscreenMode: Boolean = false,
    val admobAppId: String = "",
    val admobBannerId: String = "",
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
            .ifEmpty { "apkforge-app" }

    companion object {
        val DEFAULT_HTML_TEMPLATE = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>APK Forge App</title>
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
                <h1>Built with APK Forge</h1>
                <p>Edit this HTML or import your own HTML/ZIP bundle to compile via GitHub Releases.</p>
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
