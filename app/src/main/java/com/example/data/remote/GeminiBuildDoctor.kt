package com.example.data.remote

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

        return hints.distinct()
    }

    /**
     * Ask Gemini to explain the failure. [context] should briefly describe
     * what was being built (repo, workflow, app type).
     * Returns the diagnosis text, or a failure with a readable message.
     */
    suspend fun diagnoseWithGemini(
        apiKey: String,
        buildLog: String,
        context: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("Add your free Gemini API key first (aistudio.google.com/apikey).")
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

        val payload = JSONObject().apply {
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
                    put("maxOutputTokens", 1024)
                }
            )
        }

        val request = Request.Builder()
            .url(ENDPOINT)
            .header("x-goog-api-key", key)
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = runCatching {
                        JSONObject(bodyText)
                            .optJSONObject("error")
                            ?.optString("message")
                            .orEmpty()
                    }.getOrDefault("")
                    throw IllegalStateException(
                        "Gemini request failed (HTTP ${response.code})" +
                            if (detail.isNotBlank()) ": $detail" else ""
                    )
                }
                parseDiagnosis(bodyText)
                    ?: throw IllegalStateException("Gemini returned an empty diagnosis. Try again.")
            }
        }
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
}
