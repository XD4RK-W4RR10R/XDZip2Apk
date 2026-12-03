package com.example.data.remote

import com.example.data.local.AiProvider
import com.example.data.model.AppBuildConfig
import com.example.data.model.BuildTarget
import com.example.data.model.ScreenOrientationMode
import com.example.data.model.SourceType
import com.example.data.model.SigningMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Diagnoses a failed GitHub Actions build.
 *
 * Two layers:
 *  1. [deterministicHints] — instant, offline pattern checks for the most
 *     common build failures. No API key needed.
 *  2. [diagnoseWithGemini] — sends the tail of the failed job log to the
 *     user's own Gemini API key and asks for the root cause plus exact
 *     fix steps in simple language.
 */
object GeminiBuildDoctor {

    private const val MODEL = "gemini-2.5-flash"
    private const val ENDPOINT =
        "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"

    // Free OpenAI-compatible alternatives (no card required for a key).
    private const val GROQ_ENDPOINT = "https://api.groq.com/openai/v1/chat/completions"
    private const val GROQ_MODEL = "openai/gpt-oss-120b"
    private const val OPENROUTER_ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
    private const val OPENROUTER_MODEL = "qwen/qwen3-coder:free"

    /** Keep the request small: build errors almost always sit at the end of the log. */
    private const val MAX_LOG_CHARS = 12_000

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Offline checks for well-known failure signatures.
     * Returns human-readable fix hints, most specific first.
     */
    fun deterministicHints(log: String): List<String> {
        if (log.isBlank()) return emptyList()
        val text = log.lowercase()
        val hints = mutableListOf<String>()

        fun has(vararg needles: String): Boolean = needles.any { text.contains(it) }

        // --- Android SDK location / licences ---
        if (has("sdk location not found", "android_home is not set", "no android sdk found")) {
            hints += "Android SDK not found on the runner. In the workflow, set up the SDK " +
                "(android-actions/setup-android) or export ANDROID_HOME / ANDROID_SDK_ROOT, " +
                "and make sure local.properties does not point to a path from your own PC."
        }
        if (has("licences have not been accepted", "licenses have not been accepted", "you have not accepted the license")) {
            hints += "Android SDK licences are not accepted. Add a step that runs " +
                "`yes | sdkmanager --licenses` before building."
        }
        if (has("failed to install the following sdk components", "no version of ndk matched", "platforms;android-")) {
            hints += "A required SDK platform/build-tools version could not be installed. " +
                "Check compileSdk/targetSdk in build.gradle against the platforms the " +
                "workflow installs with sdkmanager."
        }

        // --- Gradle / AGP / JDK version mismatches ---
        if (has("minimum supported gradle version", "gradle version is too old", "requires gradle")) {
            hints += "Gradle version mismatch: the Android Gradle Plugin needs a newer Gradle. " +
                "Update gradle/wrapper/gradle-wrapper.properties (distributionUrl) to the " +
                "version named in the error, or lower the AGP version in libs.versions.toml."
        }
        if (has("unsupported class file major version", "invalid source release", "source option", "target option")) {
            hints += "JDK version mismatch between the workflow and the project. Use JDK 17 or 21 " +
                "in actions/setup-java and keep compileOptions/kotlin jvmTarget consistent with it."
        }
        if (has("could not resolve com.android.tools.build:gradle", "could not resolve org.jetbrains.kotlin", "plugin [id:")) {
            hints += "A Gradle plugin could not be downloaded/resolved. Check the plugin versions " +
                "in gradle/libs.versions.toml exist, and that google()/mavenCentral()/" +
                "gradlePluginPortal() are declared in settings.gradle."
        }

        // --- Signing / keystore ---
        if (has("keystore password was incorrect", "failed to read key", "keystore was tampered with")) {
            hints += "Signing failed: the keystore password is wrong. Check the STORE_PASSWORD / " +
                "KEY_PASSWORD secrets match the keystore you uploaded (base64)."
        }
        if (has("no key with alias", "alias not found", "key alias")) {
            hints += "Signing failed: the key alias does not exist in the keystore. Set keyAlias " +
                "to the alias used when the keystore was created (often \"upload\")."
        }
        if (has("keystore file", "signingconfig") && has("does not exist", "not found", "no such file")) {
            hints += "The release keystore file is missing on the runner. Make sure the workflow " +
                "decodes the RELEASE_KEYSTORE_BASE64 secret to the path KEYSTORE_PATH points to " +
                "before running Gradle."
        }

        // --- Web bundle entry point ---
        if (has("index.html") && has("not found", "does not exist", "no such file", "missing")) {
            hints += "index.html is missing from the bundle. For AI Studio / Vite ZIPs, build the " +
                "web project first (npm run build) and make sure the output folder contains " +
                "index.html at its root before packaging."
        }

        // --- Node / npm ---
        if (has("npm err!", "npm error", "eresolve", "could not resolve dependency")) {
            hints += "npm failed to install dependencies. Check package.json for conflicting " +
                "versions; try deleting package-lock.json and node_modules, then run npm install again."
        }
        if (has("vite: command not found", "vite: not found", "'vite' is not recognized", "command not found: npm", "command not found: node")) {
            hints += "Node/npm tooling is missing or dependencies were not installed. Add " +
                "actions/setup-node and run npm ci (or npm install) before npm run build."
        }
        if (has("enoent") && has("package.json")) {
            hints += "package.json was not found where the build expected it. The ZIP probably " +
                "wraps the project in an extra folder — re-zip so package.json sits at the root, " +
                "or point the workflow working-directory at the project folder."
        }

        // --- Kotlin / resources / manifest ---
        if (has("aapt2", "resource linking failed", "failed linking resources")) {
            hints += "Android resource linking failed (AAPT). Open the first 'error:' line above " +
                "this message — it names the exact XML/drawable file and line to fix."
        }
        if (has("manifest merger failed", "manifest merger")) {
            hints += "AndroidManifest merging failed, usually a duplicate permission/activity or " +
                "a conflicting android:exported / theme value. The log names the two manifests " +
                "that conflict; align or remove the duplicate entry."
        }
        if (has("duplicate class", "duplicate entry")) {
            hints += "Duplicate class/entry: two dependencies (or a bundled jar) provide the same " +
                "class. Remove one of them or add an exclude in the Gradle dependencies block."
        }
        if (text.contains("e: file:") || has("compilation error", "kotlin compile")) {
            hints += "Kotlin compilation error. The lines starting with 'e:' give the exact file, " +
                "line and message — fix those first; later errors are usually knock-on effects."
        }

        // --- Runner limits / auth ---
        if (has("outofmemoryerror", "java heap space", "gc overhead limit")) {
            hints += "The build ran out of memory. Lower Gradle workers " +
                "(--max-workers=2), raise org.gradle.jvmargs -Xmx within the runner limit, " +
                "or disable parallel execution."
        }
        if (has("403 forbidden", "resource not accessible by integration", "permission denied") &&
            has("github", "release", "actions")
        ) {
            hints += "GitHub token permission problem. The workflow needs " +
                "`permissions: contents: write` to publish a Release, and a personal token " +
                "needs repo + workflow scopes."
        }

        // --- compileSdk / platform / build-tools ---
        if (has("compilesdk", "compile sdk", "failed to find target with hash",
                "no installed build tools", "build tools revision", "target sdk version")) {
            hints += "compileSdk/platform problem: the SDK platform or build-tools version in " +
                "build.gradle is not installed on the runner. Install that exact platform " +
                "(sdkmanager \"platforms;android-XX\" \"build-tools;XX.0.0\") or lower " +
                "compileSdk/targetSdk to a version the workflow installs."
        }

        // --- JDK version (class file / JVM target) ---
        if (has("class file version", "requires jvm", "incompatible because this component declares",
                "jvm target", "kotlin jvm", "java version 17", "java version 21")) {
            hints += "JDK/JVM target mismatch: a library or plugin was compiled for a newer Java " +
                "than the workflow JDK. Use JDK 21 in actions/setup-java and align " +
                "compileOptions source/targetCompatibility and kotlinOptions jvmTarget."
        }

        // --- Duplicate class / multidex / 64K ---
        if (has("multidex", "too many method references", "cannot fit requested classes in a single dex",
                "64k", "method count", "dex limit")) {
            hints += "DEX method limit (64K) reached. Enable multiDexEnabled true in " +
                "defaultConfig (and the multidex support library on minSdk < 21), or shrink " +
                "dependencies with R8/minify and remove unused libraries."
        }

        // --- AAPT resource specifics ---
        if (has("resource not found", "invalid resource directory name", "duplicate resources",
                "styleable", "attr/", "error: resource", "no resource found that matches")) {
            hints += "A missing/duplicate Android resource broke AAPT linking. The first " +
                "'error: resource ...' line names it: add the missing drawable/string/style, " +
                "fix the @drawable/@string reference, or remove the duplicate resource file."
        }

        // --- Manifest merger specifics (allowBackup / exported) ---
        if (has("allowbackup", "android:exported", "tools:replace", "attribute application@",
                "attribute activity@")) {
            hints += "Manifest merger conflict on an application/activity attribute (often " +
                "android:allowBackup or android:exported from a library). Add " +
                "tools:replace=\"android:allowBackup\" (or the named attribute) to your " +
                "<application> tag, or align the value with the library's."
        }

        // --- Signing scheme v2 / zipalign ---
        if (has("apksigner", "v2 signature", "signature scheme", "zipalign", "not zipaligned",
                "install_parse_failed_no_certificates", "jar signing")) {
            hints += "APK signing/zipalign problem: sign with apksigner (v2/v3 scheme) AFTER " +
                "zipalign, never modify the APK after signing, and make sure the release " +
                "signingConfig is applied to the release build type."
        }

        // --- ZIP entry / size limits ---
        if (has("too many entries", "zip entry", "entry count", "request entity too large",
                "file too large", "exceeds the maximum", "413")) {
            hints += "The project ZIP is too large or has too many entries for the builder. " +
                "Remove node_modules/.git/build folders and large media from the ZIP and " +
                "re-zip only the source files."
        }

        // --- Network timeout / GitHub API rate limit ---
        if (has("rate limit", "secondary rate limit", "api rate limit exceeded", "429",
                "timed out", "connection reset", "could not resolve host", "network is unreachable")) {
            hints += "Network or GitHub API rate-limit failure, not a code error. Wait a few " +
                "minutes and re-run; use a personal token for higher rate limits and check " +
                "the runner can reach github.com / dl.google.com / registry.npmjs.org."
        }

        // --- Node engine version ---
        if (has("ebadengine", "unsupported engine", "requires node", "node version",
                "the engine \"node\" is incompatible", "engine \"node\"")) {
            hints += "Node version mismatch: package.json engines requires a different Node " +
                "than the workflow installs. Pin actions/setup-node to the required major " +
                "version (often 20 or 22) and re-run npm install."
        }

        return hints.distinct()
    }


    /** A safely automatable fix: applying [transform] to the config, then rebuilding. */
    data class AutoFixAction(
        val id: String,
        val title: String,
        val description: String,
        val transform: (AppBuildConfig) -> AppBuildConfig = { it }
    )

    private fun sanitizePackage(raw: String): String {
        val parts = raw.lowercase().split('.').map { seg ->
            val cleaned = seg.replace(Regex("[^a-z0-9_]"), "")
            when {
                cleaned.isEmpty() -> "app"
                cleaned.first().isDigit() -> "a$cleaned"
                else -> cleaned
            }
        }.filter { it.isNotBlank() }
        return when {
            parts.size >= 2 -> parts.joinToString(".")
            parts.size == 1 -> "com.xdaistudio.${parts.first()}"
            else -> "com.xdaistudio.webapp"
        }
    }

    private fun sanitizeAppName(raw: String): String =
        raw.replace(Regex("[<>&\"'`\\\\]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(30)
            .trim()
            .ifBlank { "My App" }

    /**
     * Detect failures that can be fixed automatically by adjusting the build
     * config and rebuilding. Only safe, reversible config changes are offered;
     * anything needing source edits (e.g. a missing index.html) is skipped.
     */
    fun detectAutoFixes(log: String, config: AppBuildConfig): List<AutoFixAction> {
        if (log.isBlank()) return emptyList()
        val text = log.lowercase()
        fun has(vararg needles: String): Boolean = needles.any { text.contains(it) }
        val actions = mutableListOf<AutoFixAction>()

        // Invalid package name / applicationId / namespace
        val sanitizedPkg = sanitizePackage(config.packageName)
        if (sanitizedPkg != config.packageName &&
            has("applicationid", "package name", "namespace", "invalid package", "not a valid")
        ) {
            actions += AutoFixAction(
                id = "sanitize_package",
                title = "Fix package name",
                description = "Change package from \"${config.packageName}\" to \"$sanitizedPkg\" and rebuild.",
                transform = { it.copy(packageName = sanitizedPkg) }
            )
        }

        // Keystore password / alias problems -> auto keystore
        if (config.signingMode != SigningMode.AUTO_KEYSTORE &&
            has(
                "keystore password was incorrect", "failed to read key",
                "keystore was tampered with", "no key with alias",
                "alias not found", "keystore_base64", "signingconfig"
            )
        ) {
            actions += AutoFixAction(
                id = "auto_keystore",
                title = "Switch to Auto Keystore signing",
                description = "Your keystore/password/alias failed. Build with an auto-generated " +
                    "keystore instead (note: a different signer than your own key).",
                transform = { it.copy(signingMode = SigningMode.AUTO_KEYSTORE) }
            )
        }

        // npm peer-dependency conflicts -> preventive legacy-peer-deps is now
        // emitted by the generator, so a rebuild applies it.
        if (has("eresolve", "could not resolve dependency", "peer dep", "conflicting peer")) {
            actions += AutoFixAction(
                id = "legacy_peer_deps",
                title = "Rebuild with legacy peer deps",
                description = "npm peer-dependency conflict. The generator now adds " +
                    ".npmrc legacy-peer-deps and an install fallback; rebuild to apply."
            )
        }

        // AAB bundling failure -> APK only
        if (config.buildTarget == BuildTarget.RELEASE_AAB_AND_APK &&
            has("bundlerelease", "bundle release", "app bundle", ".aab", "bundletool")
        ) {
            actions += AutoFixAction(
                id = "apk_only_target",
                title = "Build APK only (skip AAB)",
                description = "The AAB bundling step failed. Switch the target to " +
                    "Release APK and rebuild.",
                transform = { it.copy(buildTarget = BuildTarget.RELEASE_APK) }
            )
        }

        // versionCode conflict -> increment
        if (has("version code", "versioncode") &&
            has("already", "greater", "conflict", "must be", "downgrade")
        ) {
            val next = config.versionCode + 1
            actions += AutoFixAction(
                id = "bump_version_code",
                title = "Increase version code to $next",
                description = "Version code ${config.versionCode} conflicts with an existing " +
                    "build. Bump it to $next and rebuild.",
                transform = { it.copy(versionCode = next) }
            )
        }

        // App name too long / invalid characters
        val sanitizedName = sanitizeAppName(config.appName)
        if (sanitizedName != config.appName &&
            has("app_name", "android:label", "aapt", "resource linking", "invalid", "label")
        ) {
            actions += AutoFixAction(
                id = "sanitize_app_name",
                title = "Fix app name",
                description = "Change app name from \"${config.appName}\" to " +
                    "\"$sanitizedName\" and rebuild.",
                transform = { it.copy(appName = sanitizedName) }
            )
        }

        // Website URL missing http(s) scheme -> prepend https://
        val rawUrl = config.websiteUrl.trim()
        val fixedUrl = "https://" + rawUrl.removePrefix("//")
        if (rawUrl.isNotBlank() &&
            !rawUrl.startsWith("http://", ignoreCase = true) &&
            !rawUrl.startsWith("https://", ignoreCase = true) &&
            (config.sourceType == SourceType.WEB_URL ||
                has("invalid url", "malformed url", "no protocol", "unknown protocol",
                    "err_cleartext_not_permitted", "cleartext"))
        ) {
            actions += AutoFixAction(
                id = "fix_website_url_scheme",
                title = "Fix website URL",
                description = "Change website URL from \"$rawUrl\" to \"$fixedUrl\" and rebuild.",
                transform = { it.copy(websiteUrl = fixedUrl) }
            )
        }

        // AdMob app/ad-unit id errors -> build without ads
        val hasAdmobIds = config.admobAppId.isNotBlank() ||
            config.admobBannerId.isNotBlank() || config.admobInterstitialId.isNotBlank()
        val admobError = has("admob", "mobileads", "ad unit", "com.google.android.gms.ads") ||
            (has("application_id") && has("ads", "admob", "google.android.gms"))
        if (hasAdmobIds && admobError) {
            actions += AutoFixAction(
                id = "clear_admob_ids",
                title = "Build without AdMob ads",
                description = "The AdMob App ID / ad unit ID was rejected. Clear all AdMob IDs " +
                    "and rebuild without ads (warning: no ad revenue in this build; re-add " +
                    "correct IDs from your AdMob console later).",
                transform = {
                    it.copy(admobAppId = "", admobBannerId = "", admobInterstitialId = "")
                }
            )
        }

        // Missing/denied runtime permissions -> enable the matching toggle
        val permContext = has(
            "permission denied", "securityexception", "requires permission",
            "permission not declared", "missing permission", "not granted",
            "permission denial", "permission is required", "requires android.permission"
        )
        if (permContext) {
            if (!config.permCamera &&
                has("android.permission.camera", "camera permission")) {
                actions += AutoFixAction(
                    id = "enable_camera_permission",
                    title = "Enable Camera permission",
                    description = "The build/app needs the CAMERA permission. Turn it on and rebuild.",
                    transform = { it.copy(permCamera = true) }
                )
            }
            if (!config.permMicrophone &&
                has("android.permission.record_audio", "record_audio", "microphone permission",
                    "audio permission")) {
                actions += AutoFixAction(
                    id = "enable_microphone_permission",
                    title = "Enable Microphone permission",
                    description = "The build/app needs the RECORD_AUDIO permission. Turn it on and rebuild.",
                    transform = { it.copy(permMicrophone = true) }
                )
            }
            if (!config.permLocation &&
                has("access_fine_location", "access_coarse_location", "location permission")) {
                actions += AutoFixAction(
                    id = "enable_location_permission",
                    title = "Enable Location permission",
                    description = "The build/app needs location permission. Turn it on and rebuild.",
                    transform = { it.copy(permLocation = true) }
                )
            }
            if (!config.permNotifications &&
                has("post_notifications", "notification permission")) {
                actions += AutoFixAction(
                    id = "enable_notifications_permission",
                    title = "Enable Notifications permission",
                    description = "The build/app needs POST_NOTIFICATIONS permission. Turn it on and rebuild.",
                    transform = { it.copy(permNotifications = true) }
                )
            }
            if (!config.permVibrate && has("android.permission.vibrate", "vibrate permission")) {
                actions += AutoFixAction(
                    id = "enable_vibrate_permission",
                    title = "Enable Vibrate permission",
                    description = "The build/app needs the VIBRATE permission. Turn it on and rebuild.",
                    transform = { it.copy(permVibrate = true) }
                )
            }
        }

        // Icon / mipmap resource errors -> drop custom icon, use generated one
        if (config.iconUriString.isNotBlank() &&
            has("ic_launcher", "mipmap", "icon", "adaptive-icon", "adaptive icon")
        ) {
            actions += AutoFixAction(
                id = "clear_custom_icon",
                title = "Use generated app icon",
                description = "The custom icon caused a resource error. Remove it so the " +
                    "generated icon is used, then rebuild.",
                transform = { it.copy(iconUriString = "") }
            )
        }

        // Orientation / activity config errors -> Auto rotate
        if (config.orientation != ScreenOrientationMode.AUTO &&
            has("screenorientation", "orientation", "configchanges", "activity config")
        ) {
            actions += AutoFixAction(
                id = "orientation_auto",
                title = "Set orientation to Auto",
                description = "The fixed orientation conflicted with the activity config. " +
                    "Switch to Auto Rotate and rebuild.",
                transform = { it.copy(orientation = ScreenOrientationMode.AUTO) }
            )
        }

        // Blank page from disabled JS / DOM storage -> enable both
        if ((!config.jsEnabled || !config.domStorageEnabled) &&
            has("javascript", "dom storage", "domstorage", "localstorage",
                "blank page", "white screen", "webview")
        ) {
            actions += AutoFixAction(
                id = "enable_js_dom_storage",
                title = "Enable JavaScript + DOM storage",
                description = "The page renders blank because JavaScript/DOM storage is off. " +
                    "Enable both and rebuild.",
                transform = { it.copy(jsEnabled = true, domStorageEnabled = true) }
            )
        }

        // Invalid versionName -> sanitize to x.y.z
        val versionParts = config.versionName.split(Regex("[^0-9]+"))
            .filter { it.isNotBlank() }.take(3)
        val sanitizedVersion = (versionParts + listOf("0", "0", "0"))
            .take(3).joinToString(".")
        if (sanitizedVersion != config.versionName &&
            has("versionname", "version name", "version", "aapt", "manifest")
        ) {
            actions += AutoFixAction(
                id = "sanitize_version_name",
                title = "Fix version name",
                description = "Change version name from \"${config.versionName}\" to " +
                    "\"$sanitizedVersion\" and rebuild.",
                transform = { it.copy(versionName = sanitizedVersion) }
            )
        }

        // Custom JS injection syntax errors -> clear it
        if (config.customJsInjection.isNotBlank() &&
            has("syntaxerror", "custom js", "javascript injection", "evaluatejavascript")
        ) {
            actions += AutoFixAction(
                id = "clear_custom_js_injection",
                title = "Remove custom JS injection",
                description = "The custom JavaScript injection caused an error. Clear it and rebuild.",
                transform = { it.copy(customJsInjection = "") }
            )
        }

        // Splash screen resource errors -> disable splash
        if (config.enableSplashScreen &&
            has("splash", "windowbackground", "splashscreen")
        ) {
            actions += AutoFixAction(
                id = "disable_splash_screen",
                title = "Disable splash screen",
                description = "The splash screen caused a resource error. Turn it off and rebuild.",
                transform = { it.copy(enableSplashScreen = false) }
            )
        }

        // Invalid deep-link scheme -> clear it
        if (config.deepLinkScheme.isNotBlank() &&
            has("deep link", "deeplink", "intent-filter", "intent filter", "scheme")
        ) {
            actions += AutoFixAction(
                id = "clear_deep_link_scheme",
                title = "Remove deep-link scheme",
                description = "The deep-link scheme \"${config.deepLinkScheme}\" caused a " +
                    "manifest error. Clear it and rebuild.",
                transform = { it.copy(deepLinkScheme = "") }
            )
        }

        // Invalid release tag -> sanitize to git-tag-safe characters
        val sanitizedTag = config.releaseTag.trim()
            .replace(Regex("[^A-Za-z0-9._-]"), "-").trim('-', '.')
            .ifBlank { "v1.0.0" }
        if (sanitizedTag != config.releaseTag &&
            has("release tag", "invalid tag", "tag name", "refspec", "invalid ref")
        ) {
            actions += AutoFixAction(
                id = "sanitize_release_tag",
                title = "Fix release tag",
                description = "Change release tag from \"${config.releaseTag}\" to " +
                    "\"$sanitizedTag\" and rebuild.",
                transform = { it.copy(releaseTag = sanitizedTag) }
            )
        }

        return actions.distinctBy { it.id }
    }

    /**
     * Ask Gemini to explain the failure. [context] should briefly describe
     * what was being built (repo, workflow, app type).
     * Returns the diagnosis text, or a failure with a readable message.
     */
    suspend fun diagnoseWithGemini(
        apiKey: String,
        buildLog: String,
        context: String,
        provider: AiProvider = AiProvider.GEMINI
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException(
                    "Add your free ${provider.displayName} API key first (${provider.keyUrl})."
                )
            )
        }
        if (buildLog.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("No build log available to diagnose yet.")
            )
        }

        val logTail = if (buildLog.length > MAX_LOG_CHARS) {
            buildLog.takeLast(MAX_LOG_CHARS)
        } else {
            buildLog
        }

        val prompt = """
            You are a build doctor for Android apps built with GitHub Actions.
            Context: $context

            Below is the end of a failed build log. Answer in simple, plain language:
            1. Root cause: what actually failed (one or two sentences).
            2. Exact fix: the concrete steps, file names and values to change.
            3. If it is a signing, SDK, Gradle version, missing index.html or npm
               problem, say so clearly.
            Do not invent file contents you cannot see. Keep it short.

            --- BUILD LOG (tail) ---
            $logTail
        """.trimIndent()

        callAi(provider, key, prompt, maxOutputTokens = 1024).mapCatching { reply ->
            reply.ifBlank {
                throw IllegalStateException(
                    "${provider.displayName} returned an empty diagnosis. Try again."
                )
            }
        }
    }

    /** One generateContent round-trip. Never echoes [key] in errors. */
    private fun callGemini(key: String, payload: JSONObject): Result<String> {
        val request = Request.Builder()
            .url(ENDPOINT)
            .header("x-goog-api-key", key)
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = runCatching {
                        JSONObject(bodyText)
                            .optJSONObject("error")
                            ?.optString("message")
                            .orEmpty()
                    }.getOrDefault("").replace(key, "***")
                    throw IllegalStateException(
                        "Gemini request failed (HTTP ${response.code})" +
                            if (detail.isNotBlank()) ": $detail" else ""
                    )
                }
                bodyText
            }
        }
    }

    /**
     * One AI round-trip on the selected [provider]; returns the reply text.
     * Gemini uses generateContent; Groq/OpenRouter use the OpenAI-compatible
     * chat-completions shape. Never echoes [key] in errors.
     */
    private fun callAi(
        provider: AiProvider,
        key: String,
        prompt: String,
        maxOutputTokens: Int
    ): Result<String> = when (provider) {
        AiProvider.GEMINI -> callGemini(key, geminiPayload(prompt, maxOutputTokens))
            .mapCatching { bodyText -> parseDiagnosis(bodyText).orEmpty() }
        AiProvider.GROQ -> callChatCompletions(
            provider, GROQ_ENDPOINT, GROQ_MODEL, key, prompt, maxOutputTokens
        )
        AiProvider.OPENROUTER -> callChatCompletions(
            provider, OPENROUTER_ENDPOINT, OPENROUTER_MODEL, key, prompt, maxOutputTokens
        )
    }

    /** OpenAI-compatible chat-completions round-trip (Groq / OpenRouter). */
    private fun callChatCompletions(
        provider: AiProvider,
        endpoint: String,
        model: String,
        key: String,
        prompt: String,
        maxOutputTokens: Int
    ): Result<String> {
        val payload = JSONObject().apply {
            put("model", model)
            put(
                "messages",
                JSONArray().put(
                    JSONObject().put("role", "user").put("content", prompt)
                )
            )
            put("temperature", 0.2)
            put("max_tokens", maxOutputTokens)
        }
        val request = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $key")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = runCatching {
                        JSONObject(bodyText)
                            .optJSONObject("error")
                            ?.optString("message")
                            .orEmpty()
                    }.getOrDefault("").replace(key, "***")
                    throw IllegalStateException(
                        "${provider.displayName} request failed (HTTP ${response.code})" +
                            if (detail.isNotBlank()) ": $detail" else ""
                    )
                }
                parseChatCompletion(bodyText)
            }
        }
    }

    /** Extract choices[0].message.content from a chat-completions response. */
    internal fun parseChatCompletion(responseJson: String): String {
        val root = JSONObject(responseJson)
        val choices = root.optJSONArray("choices") ?: return ""
        if (choices.length() == 0) return ""
        return choices.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content")
            .orEmpty()
            .trim()
    }

    /** Tiny call to verify a provider key. Returns a user-readable message. */
    suspend fun testProviderKey(provider: AiProvider, apiKey: String): String =
        withContext(Dispatchers.IO) {
            val key = apiKey.trim()
            if (key.isBlank()) {
                return@withContext "Paste or save a ${provider.displayName} API key first."
            }
            callAi(provider, key, "Reply with OK", maxOutputTokens = 8).fold(
                onSuccess = {
                    "Success — ${provider.displayName} key works. AI error fix is ready."
                },
                onFailure = { err ->
                    val message = (err.localizedMessage ?: "network error")
                        .replace(key, "***")
                    when {
                        message.contains("HTTP 429") ->
                            "Failed — ${provider.displayName} free quota/rate limit " +
                                "reached. Try again later."
                        message.contains("HTTP 400") || message.contains("HTTP 401") ||
                            message.contains("HTTP 403") ->
                            "Failed — key rejected. Check the key and try again. ($message)"
                        else -> "Failed — $message Check your internet connection."
                    }
                }
            )
        }

    private fun geminiPayload(prompt: String, maxOutputTokens: Int): JSONObject =
        JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.2)
                    put("maxOutputTokens", maxOutputTokens)
                }
            )
        }

    /** Extract candidates[0].content.parts[*].text from a generateContent response. */
    internal fun parseDiagnosis(responseJson: String): String? {
        val root = JSONObject(responseJson)
        val candidates = root.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null
        val parts = candidates.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?: return null
        val text = buildString {
            for (i in 0 until parts.length()) {
                val partText = parts.optJSONObject(i)?.optString("text").orEmpty()
                if (partText.isNotBlank()) {
                    if (isNotEmpty()) append('\n')
                    append(partText.trim())
                }
            }
        }
        return text.ifBlank { null }
    }

    // ---------------------------------------------------------------------
    // AI source patching: error lines -> implicated files -> Gemini JSON
    // patch list -> validated full-file replacements the user confirms.
    // ---------------------------------------------------------------------

    /**
     * Rough confidence label for the diagnosis, from how much deterministic
     * evidence matched. Shown in the dialog so users know how much to trust
     * the one-tap fixes vs. the Gemini prose.
     */
    fun diagnosisConfidence(
        log: String,
        hints: List<String>,
        autoFixes: List<AutoFixAction>
    ): String {
        val errorLines = extractErrorLines(log).size
        return when {
            autoFixes.isNotEmpty() && hints.isNotEmpty() ->
                "High — a known error pattern matched and a one-tap fix exists"
            hints.isNotEmpty() ->
                "Medium — a known error pattern matched ($errorLines error line(s) found)"
            errorLines > 0 ->
                "Low — no known pattern matched; relying on Gemini's reading of $errorLines error line(s)"
            else ->
                "Low — no clear error lines were found in the log"
        }
    }

    /** Lines added/removed between two file versions (multiset line diff). */
    data class PatchDiffSummary(val linesAdded: Int, val linesRemoved: Int)

    fun patchDiffSummary(oldContent: String, newContent: String): PatchDiffSummary {
        fun counts(text: String): Map<String, Int> =
            text.lineSequence().groupingBy { it }.eachCount()
        val oldCounts = counts(oldContent)
        val newCounts = counts(newContent)
        var added = 0
        var removed = 0
        for ((line, count) in newCounts) {
            val delta = count - (oldCounts[line] ?: 0)
            if (delta > 0) added += delta
        }
        for ((line, count) in oldCounts) {
            val delta = count - (newCounts[line] ?: 0)
            if (delta > 0) removed += delta
        }
        return PatchDiffSummary(added, removed)
    }

    /** A validated full-file replacement proposed by Gemini. */
    data class SourcePatch(
        val path: String,
        val newContent: String
    )

    const val MAX_PATCH_FILES = 3
    const val MAX_PATCH_ATTEMPTS = 3

    /** Per-file cap for content sent to Gemini; larger files are skipped. */
    const val MAX_SOURCE_FILE_CHARS = 30_000

    /** Cap for a single patched file coming back from Gemini. */
    private const val MAX_PATCH_CONTENT_CHARS = 200_000
    private const val MAX_ERROR_LINES = 60

    private val SECRET_FILE_NAMES = setOf(
        "google-services.json", "local.properties", "credentials.json",
        ".env", "id_rsa", "id_ed25519"
    )
    private val SECRET_EXTENSIONS = listOf(
        ".jks", ".keystore", ".p12", ".pfx", ".pem", ".key", ".der"
    )

    /**
     * A patch path is safe only if it is a plain relative repo path that is
     * not a workflow, secret, or signing file.
     */
    fun isSafePatchPath(path: String): Boolean {
        val clean = path.trim()
        if (clean.isEmpty() || clean.length > 300) return false
        if (clean.startsWith("/") || clean.startsWith("\\")) return false
        if (clean.contains("\\") || clean.contains("\u0000")) return false
        val segments = clean.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return false
        val lower = clean.lowercase()
        if (lower.startsWith(".github/")) return false
        val fileName = segments.last().lowercase()
        if (fileName in SECRET_FILE_NAMES) return false
        if (fileName.startsWith(".env")) return false
        if (fileName.startsWith("id_rsa") || fileName.startsWith("credentials")) return false
        if (SECRET_EXTENSIONS.any { fileName.endsWith(it) }) return false
        return true
    }

    /** Lines that look like build errors, deduplicated and capped. */
    fun extractErrorLines(log: String): List<String> {
        if (log.isBlank()) return emptyList()
        val markers = listOf(
            "e: file:", "error:", "error ", "failed", "failure", "exception",
            "unresolved reference", "cannot find symbol", "aapt", "manifest merger"
        )
        return log.lineSequence()
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() && markers.any { line.lowercase().contains(it) }
            }
            .distinct()
            .take(MAX_ERROR_LINES)
            .toList()
    }

    /**
     * Repo-relative paths implicated by the log: Kotlin/Java compiler
     * `file:///.../work/<repo>/<repo>/<path>:line` references, AAPT/XML
     * paths, and plain relative source paths. Only safe paths are returned.
     */
    fun extractImplicatedPaths(log: String): List<String> {
        if (log.isBlank()) return emptyList()
        val found = linkedSetOf<String>()

        // file:///home/runner/work/<repo>/<repo>/<path>:<line>:<col>
        val runnerRegex = Regex("""file:///[^\s]*?/work/[^/\s]+/[^/\s]+/([^\s:]+\.[A-Za-z0-9]+)(?::\d+)?""")
        runnerRegex.findAll(log).forEach { match ->
            found += match.groupValues[1]
        }

        // Relative source paths, e.g. app/src/main/java/com/x/Main.kt:12
        val relativeRegex = Regex(
            """(?<![\w/.-])((?:app|src|android|web|public)/[\w./-]+\.(?:kt|kts|java|xml|gradle|json|properties|html|js|jsx|ts|tsx|css|toml))(?::\d+)?"""
        )
        relativeRegex.findAll(log).forEach { match ->
            found += match.groupValues[1]
        }

        // Well-known root build files named in errors.
        listOf(
            "build.gradle", "build.gradle.kts", "settings.gradle",
            "settings.gradle.kts", "gradle.properties", "package.json",
            "app/build.gradle", "app/build.gradle.kts",
            "gradle/libs.versions.toml", "AndroidManifest.xml",
            "app/src/main/AndroidManifest.xml"
        ).forEach { candidate ->
            if (log.contains(candidate)) found += candidate
        }

        return found
            .map { it.trim().removePrefix("./").trimStart('/') }
            .filter { isSafePatchPath(it) }
            .distinct()
            .take(MAX_PATCH_FILES * 2)
    }

    /**
     * Ask Gemini for a structured patch list fixing [log]'s errors, given
     * the current contents of the implicated [files] (path -> content).
     * Only paths present in [files] may be patched; anything else in the
     * reply is discarded. Returns an empty list when Gemini proposes no
     * valid change.
     */
    suspend fun requestSourcePatches(
        apiKey: String,
        log: String,
        files: Map<String, String>,
        context: String,
        provider: AiProvider = AiProvider.GEMINI
    ): Result<List<SourcePatch>> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException(
                    "Add your free ${provider.displayName} API key first (${provider.keyUrl})."
                )
            )
        }
        val usable = files.filterKeys { isSafePatchPath(it) }
            .filterValues { it.isNotEmpty() && it.length <= MAX_SOURCE_FILE_CHARS }
            .entries.take(MAX_PATCH_FILES)
        if (usable.isEmpty()) {
            return@withContext Result.success(emptyList())
        }

        val errorLines = extractErrorLines(log).joinToString("\n")
            .ifBlank { log.takeLast(MAX_LOG_CHARS) }
        val fileBlocks = usable.joinToString("\n\n") { (path, content) ->
            "===== FILE: $path =====\n$content"
        }
        val allowedPaths = usable.map { it.key }.toSet()

        val prompt = """
            You fix Android/GitHub Actions build errors by editing source files.
            Context: $context

            Build error lines:
            $errorLines

            Current contents of the implicated files:
            $fileBlocks

            Reply with ONLY a JSON array, no markdown, no explanation, in exactly
            this shape:
            [{"path": "<one of the file paths above>", "newContent": "<complete corrected file content>"}]

            Rules:
            - At most $MAX_PATCH_FILES files. Only use paths listed above.
            - newContent must be the COMPLETE file, not a diff or snippet.
            - Make the smallest change that fixes the error. Keep everything else identical.
            - Never add secrets, passwords, tokens or signing keys.
            - If you cannot fix it by editing these files, reply with [].
        """.trimIndent()

        callAi(provider, key, prompt, maxOutputTokens = 8192)
            .mapCatching { reply ->
                if (reply.isBlank()) {
                    throw IllegalStateException(
                        "${provider.displayName} returned an empty reply. Try again."
                    )
                }
                parsePatchList(reply, allowedPaths)
                    .filter { patch ->
                        // Drop no-op patches identical to the current file.
                        patch.newContent != files[patch.path]
                    }
            }
    }

    /**
     * Defensive parse of Gemini's patch reply: tolerates code fences and
     * surrounding prose, validates every path against [allowedPaths] and
     * [isSafePatchPath], caps count and size, dedupes by path.
     */
    internal fun parsePatchList(reply: String, allowedPaths: Set<String>): List<SourcePatch> {
        val start = reply.indexOf('[')
        val end = reply.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        val array = runCatching { JSONArray(reply.substring(start, end + 1)) }
            .getOrNull() ?: return emptyList()

        val patches = linkedMapOf<String, SourcePatch>()
        for (i in 0 until array.length()) {
            if (patches.size >= MAX_PATCH_FILES) break
            val item = array.optJSONObject(i) ?: continue
            val path = item.optString("path").trim().removePrefix("./").trimStart('/')
            val newContent = item.optString("newContent")
            if (path.isEmpty() || newContent.isBlank()) continue
            if (path !in allowedPaths) continue
            if (!isSafePatchPath(path)) continue
            if (newContent.length > MAX_PATCH_CONTENT_CHARS) continue
            if (path !in patches) {
                patches[path] = SourcePatch(path = path, newContent = newContent)
            }
        }
        return patches.values.toList()
    }
}
