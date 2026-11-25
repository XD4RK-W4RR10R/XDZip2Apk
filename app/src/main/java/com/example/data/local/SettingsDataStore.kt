package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "apk_forge_prefs")

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val GITHUB_TOKEN = stringPreferencesKey("github_token")
        val ACTIVE_REPO = stringPreferencesKey("active_repo")
        val PUBLIC_RELEASE_REPO = stringPreferencesKey("public_release_repo")
    }

    val githubToken: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.GITHUB_TOKEN].orEmpty()
    }

    val activeRepo: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.ACTIVE_REPO].orEmpty()
    }

    val publicReleaseRepo: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.PUBLIC_RELEASE_REPO].orEmpty()
    }

    suspend fun saveGithubToken(token: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.GITHUB_TOKEN] = token.trim()
        }
    }

    suspend fun clearGithubToken() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.GITHUB_TOKEN)
        }
    }

    suspend fun saveActiveRepo(fullName: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_REPO] = fullName.trim()
        }
    }

    suspend fun savePublicReleaseRepo(fullName: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.PUBLIC_RELEASE_REPO] = fullName.trim()
        }
    }
}
