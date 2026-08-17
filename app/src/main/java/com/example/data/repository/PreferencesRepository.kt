package com.example.data.repository
import kotlinx.coroutines.sync.withLock

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "localshare_settings")

class PreferencesRepository(private val context: Context) {

    private val KEY_DEVICE_ID = stringPreferencesKey("device_id")
    private val KEY_DEVICE_NAME = stringPreferencesKey("device_name")
    private val KEY_AVATAR_INDEX = intPreferencesKey("avatar_index")
    private val KEY_AUTO_ACCEPT_TRUSTED = booleanPreferencesKey("auto_accept_trusted")
    private val KEY_APP_LANGUAGE = stringPreferencesKey("app_language")

    val deviceIdFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_DEVICE_ID] ?: UUID.randomUUID().toString()
    }

    val deviceNameFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_DEVICE_NAME] ?: getDefaultDeviceName()
    }

    val avatarIndexFlow: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[KEY_AVATAR_INDEX] ?: 0
    }

    val autoAcceptTrustedFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_AUTO_ACCEPT_TRUSTED] ?: true
    }

    val appLanguageFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_APP_LANGUAGE] ?: "en"
    }

    private val mutex = kotlinx.coroutines.sync.Mutex()
    suspend fun getDeviceId(): String = mutex.withLock {
        val current = context.dataStore.data.first()[KEY_DEVICE_ID]
        if (current != null) return current
        val newId = UUID.randomUUID().toString()
        context.dataStore.edit { it[KEY_DEVICE_ID] = newId }
        return newId
    }

    suspend fun getDeviceName(): String {
        return context.dataStore.data.first()[KEY_DEVICE_NAME] ?: getDefaultDeviceName()
    }

    suspend fun getAvatarIndex(): Int {
        return context.dataStore.data.first()[KEY_AVATAR_INDEX] ?: 0
    }

    suspend fun isAutoAcceptTrusted(): Boolean {
        return context.dataStore.data.first()[KEY_AUTO_ACCEPT_TRUSTED] ?: true
    }

    suspend fun setDeviceName(name: String) {
        context.dataStore.edit { it[KEY_DEVICE_NAME] = name.trim() }
    }

    suspend fun setAvatarIndex(index: Int) {
        context.dataStore.edit { it[KEY_AVATAR_INDEX] = index }
    }

    suspend fun setAutoAcceptTrusted(enabled: Boolean) {
        context.dataStore.edit { it[KEY_AUTO_ACCEPT_TRUSTED] = enabled }
    }

    suspend fun setAppLanguage(lang: String) {
        context.dataStore.edit { it[KEY_APP_LANGUAGE] = lang }
    }

    private fun getDefaultDeviceName(): String {
        val model = Build.MODEL ?: "Android"
        return if (model.startsWith(Build.MANUFACTURER, ignoreCase = true)) {
            model.replaceFirstChar { it.uppercase() }
        } else {
            "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} $model"
        }
    }
}
