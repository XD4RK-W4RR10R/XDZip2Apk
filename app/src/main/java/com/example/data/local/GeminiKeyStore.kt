package com.example.data.local

import android.content.Context

/**
 * Stores the user's own Gemini API key for the AI Build Doctor.
 *
 * Kept in its own private SharedPreferences file, separate from
 * [SettingsDataStore], so the key never leaves the device except in the
 * x-goog-api-key header of the Gemini request itself.
 */
class GeminiKeyStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getGeminiApiKey(): String = prefs.getString(KEY_GEMINI_API_KEY, "").orEmpty()

    fun saveGeminiApiKey(apiKey: String) {
        prefs.edit().putString(KEY_GEMINI_API_KEY, apiKey.trim()).apply()
    }

    fun clearGeminiApiKey() {
        prefs.edit().remove(KEY_GEMINI_API_KEY).apply()
    }

    private companion object {
        const val PREFS_NAME = "gemini_build_doctor"
        const val KEY_GEMINI_API_KEY = "gemini_api_key"
    }
}
