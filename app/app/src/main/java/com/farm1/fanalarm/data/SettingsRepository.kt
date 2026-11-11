package com.farm1.fanalarm.data

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

data class FarmSettings(
    val host: String = "",
    val port: Int = DEFAULT_PORT,
    val username: String = "",
    val password: String = "",
    val deviceName: String = "",
    /** PROTOCOL 2: "app-<UUID>" generated once per phone. */
    val clientId: String = "",
) {
    val isComplete: Boolean
        get() = host.isNotBlank() && username.isNotBlank() && password.isNotEmpty() && clientId.isNotBlank()

    companion object {
        const val DEFAULT_PORT = 8883
    }
}

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val HOST = stringPreferencesKey("host")
        val PORT = intPreferencesKey("port")
        val USERNAME = stringPreferencesKey("username")
        val PASSWORD_ENC = stringPreferencesKey("password_enc")
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val CLIENT_ID = stringPreferencesKey("client_id")
        val STALE_IDS = stringSetPreferencesKey("stale_alarm_ids")
        val MANUAL_DONE = stringSetPreferencesKey("manual_steps_done")
    }

    val settings: Flow<FarmSettings> = context.dataStore.data.map { p ->
        FarmSettings(
            host = p[Keys.HOST].orEmpty(),
            port = p[Keys.PORT] ?: FarmSettings.DEFAULT_PORT,
            username = p[Keys.USERNAME].orEmpty(),
            password = p[Keys.PASSWORD_ENC]?.let(SecretCipher::decrypt).orEmpty(),
            deviceName = p[Keys.DEVICE_NAME] ?: defaultDeviceName(),
            clientId = p[Keys.CLIENT_ID].orEmpty(),
        )
    }

    /** Call once at startup: creates the per-phone MQTT client id if missing. */
    suspend fun ensureClientId() {
        context.dataStore.edit { p ->
            if (p[Keys.CLIENT_ID].isNullOrBlank()) p[Keys.CLIENT_ID] = "app-" + UUID.randomUUID().toString()
        }
    }

    suspend fun save(host: String, port: Int, username: String, password: String, deviceName: String) {
        val enc = SecretCipher.encrypt(password)
        context.dataStore.edit { p ->
            p[Keys.HOST] = host
            p[Keys.PORT] = port
            p[Keys.USERNAME] = username
            p[Keys.PASSWORD_ENC] = enc
            p[Keys.DEVICE_NAME] = deviceName
        }
    }

    /** ColorOS steps the user has ticked as done (they cannot be detected automatically). */
    val manualStepsDone: Flow<Set<String>> = context.dataStore.data.map { it[Keys.MANUAL_DONE].orEmpty() }

    suspend fun setManualStepDone(id: String, done: Boolean) {
        context.dataStore.edit { p ->
            val cur = p[Keys.MANUAL_DONE].orEmpty()
            p[Keys.MANUAL_DONE] = if (done) cur + id else cur - id
        }
    }

    suspend fun staleAlarmIds(): Set<String> = context.dataStore.data.first()[Keys.STALE_IDS].orEmpty()

    /** Keep only the last few — alarm ids are unique per boot, so old ones never come back. */
    suspend fun addStaleAlarmId(id: String) {
        context.dataStore.edit { p ->
            p[Keys.STALE_IDS] = (p[Keys.STALE_IDS].orEmpty().toList() + id).takeLast(20).toSet()
        }
    }

    private fun defaultDeviceName() = "มือถือ ${Build.MODEL}"
}

/** Accepts what people tend to paste: "mqtts://xxx.hivemq.cloud:8883/" → "xxx.hivemq.cloud". */
fun normalizeHost(raw: String): String =
    raw.trim()
        .substringAfter("://")
        .substringBefore("/")
        .substringBefore(":")
        .trim()
