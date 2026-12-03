package com.example.data.remote

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Stores the user's own appetize.io API token for cloud-emulator previews.
 *
 * Kept in its own private SharedPreferences file. The token is optional:
 * live preview is an extra feature and nothing else in the app needs it.
 * It only ever leaves the device in the Authorization header of the
 * appetize.io upload request itself.
 */
class AppetizeTokenStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getToken(): String = prefs.getString(KEY_TOKEN, "").orEmpty()

    fun saveToken(token: String) {
        prefs.edit().putString(KEY_TOKEN, token.trim()).apply()
    }

    fun clearToken() {
        prefs.edit().remove(KEY_TOKEN).apply()
    }

    private companion object {
        const val PREFS_NAME = "appetize_preview"
        const val KEY_TOKEN = "appetize_api_token"
    }
}

/**
 * Uploads a built APK to appetize.io so it can run in a cloud Android
 * emulator, embedded right inside the app or shared as a preview link.
 */
object AppetizePreview {

    private const val UPLOAD_ENDPOINT = "https://api.appetize.io/v2/apps"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .build()
    }

    /** Embeddable emulator URL for in-app WebView preview. */
    fun embedUrl(publicKey: String, device: String = "pixel7"): String =
        "https://appetize.io/embed/$publicKey" +
            "?device=$device&osVersion=13.0&scale=75&autoplay=true"

    /** Public preview page URL for sharing. */
    fun appUrl(publicKey: String): String = "https://appetize.io/app/$publicKey"

    /**
     * Uploads [apkFile] and returns the appetize publicKey on success.
     * Errors are human-readable and never echo the token.
     */
    suspend fun uploadApk(token: String, apkFile: File): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanToken = token.trim()
                require(cleanToken.isNotBlank()) { "Add your appetize.io API token first." }
                require(apkFile.isFile && apkFile.length() > 0L) {
                    "APK file not found on this device."
                }

                val multipart = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart(
                        "file",
                        apkFile.name.ifBlank { "app.apk" },
                        apkFile.asRequestBody(
                            "application/vnd.android.package-archive".toMediaType()
                        )
                    )
                    .addFormDataPart("platform", "android")
                    .build()

                val request = Request.Builder()
                    .url(UPLOAD_ENDPOINT)
                    .header("Authorization", "Bearer $cleanToken")
                    .post(multipart)
                    .build()

                client.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        error(httpErrorMessage(response.code, body, cleanToken))
                    }
                    val publicKey = runCatching {
                        JSONObject(body).optString("publicKey")
                    }.getOrDefault("")
                    if (publicKey.isBlank()) {
                        error("Upload finished but appetize.io returned no preview key.")
                    }
                    publicKey
                }
            }
        }

    private fun httpErrorMessage(code: Int, body: String, token: String): String {
        val serverMessage = runCatching {
            val json = JSONObject(body)
            json.optString("message")
                .ifBlank { json.optString("error") }
                .ifBlank { json.optJSONObject("error")?.optString("message").orEmpty() }
        }.getOrDefault("")
            .replace(token, "***")
            .take(200)

        val hint = when (code) {
            401, 403 -> "Token rejected — check the appetize.io API token."
            413 -> "APK is too large for the appetize.io upload limit."
            429 -> "appetize.io rate limit reached — try again later."
            else -> "appetize.io upload failed."
        }
        return if (serverMessage.isNotBlank()) {
            "HTTP $code: $hint ($serverMessage)"
        } else {
            "HTTP $code: $hint"
        }
    }
}
