package com.example.data.local

import android.content.Context

/**
 * Free AI providers for the AI Build Doctor. All three offer a free API
 * key with no card required; the user picks one and pastes their own key.
 */
enum class AiProvider(
    val displayName: String,
    val keyUrl: String,
    val keyHint: String
) {
    GEMINI("Gemini", "https://aistudio.google.com/apikey", "AIza..."),
    GROQ("Groq", "https://console.groq.com/keys", "gsk_..."),
    OPENROUTER("OpenRouter", "https://openrouter.ai/keys", "sk-or-...")
}

/**
 * Stores the user's own AI API keys for the AI Build Doctor — one key per
 * [AiProvider], plus which provider is currently selected.
 *
 * Kept in its own private SharedPreferences file, separate from
 * [SettingsDataStore], so keys never leave the device except in the auth
 * header of the selected provider's request itself.
 */
class GeminiKeyStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getProvider(): AiProvider {
        val name = prefs.getString(KEY_PROVIDER, AiProvider.GEMINI.name)
        return AiProvider.entries.firstOrNull { it.name == name } ?: AiProvider.GEMINI
    }

    fun saveProvider(provider: AiProvider) {
        prefs.edit().putString(KEY_PROVIDER, provider.name).apply()
    }

    fun getApiKey(provider: AiProvider): String =
        prefs.getString(keyPref(provider), "").orEmpty()

    fun saveApiKey(provider: AiProvider, apiKey: String) {
        prefs.edit().putString(keyPref(provider), apiKey.trim()).apply()
    }

    fun clearApiKey(provider: AiProvider) {
        prefs.edit().remove(keyPref(provider)).apply()
    }

    // Existing Gemini-specific accessors, kept for compatibility.
    fun getGeminiApiKey(): String = getApiKey(AiProvider.GEMINI)

    fun saveGeminiApiKey(apiKey: String) = saveApiKey(AiProvider.GEMINI, apiKey)

    fun clearGeminiApiKey() = clearApiKey(AiProvider.GEMINI)

    private fun keyPref(provider: AiProvider): String = when (provider) {
        AiProvider.GEMINI -> KEY_GEMINI_API_KEY
        AiProvider.GROQ -> KEY_GROQ_API_KEY
        AiProvider.OPENROUTER -> KEY_OPENROUTER_API_KEY
    }

    private companion object {
        const val PREFS_NAME = "gemini_build_doctor"
        const val KEY_PROVIDER = "ai_provider"
        const val KEY_GEMINI_API_KEY = "gemini_api_key"
        const val KEY_GROQ_API_KEY = "groq_api_key"
        const val KEY_OPENROUTER_API_KEY = "openrouter_api_key"
    }
}
