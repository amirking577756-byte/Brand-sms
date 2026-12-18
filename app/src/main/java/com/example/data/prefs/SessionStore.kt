package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.api.UserDto
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "brandsms_session")

class SessionStore(private val context: Context) {

    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val userAdapter = moshi.adapter(UserDto::class.java)

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var tokenLoaded: Boolean = false

    private object Keys {
        val AUTH_TOKEN_ENC = stringPreferencesKey("auth_token_enc")
        val USER_JSON_ENC = stringPreferencesKey("user_json_enc")
        val FCM_TOKEN = stringPreferencesKey("fcm_token")
        val LAST_SERVER_TS = longPreferencesKey("last_server_ts")
        val CONV_STATUS = stringPreferencesKey("conv_status")
        val HAS_MORE = booleanPreferencesKey("has_more")
        val NOTIF_PROMPTED = booleanPreferencesKey("notif_prompted")
    }

    val tokenFlow: Flow<String?> = context.sessionDataStore.data.map { prefs ->
        val raw = prefs[Keys.AUTH_TOKEN_ENC]
        val decrypted = raw?.let { AesGcmCrypto.decrypt(it) }
        cachedToken = decrypted
        tokenLoaded = true
        decrypted
    }

    val userFlow: Flow<UserDto?> = context.sessionDataStore.data.map { prefs ->
        val raw = prefs[Keys.USER_JSON_ENC]
        val decrypted = raw?.let { AesGcmCrypto.decrypt(it) }
        decrypted?.let {
            try {
                userAdapter.fromJson(it)
            } catch (_: Throwable) {
                null
            }
        }
    }

    val convStatusFlow: Flow<String> = context.sessionDataStore.data.map { prefs ->
        prefs[Keys.CONV_STATUS] ?: "open"
    }

    val lastServerTsFlow: Flow<Long?> = context.sessionDataStore.data.map { prefs ->
        prefs[Keys.LAST_SERVER_TS]
    }

    val hasMoreFlow: Flow<Boolean> = context.sessionDataStore.data.map { prefs ->
        prefs[Keys.HAS_MORE] ?: false
    }

    fun getTokenBlocking(): String? {
        if (tokenLoaded) return cachedToken
        return runBlocking {
            val token = tokenFlow.first()
            cachedToken = token
            tokenLoaded = true
            token
        }
    }

    suspend fun getToken(): String? {
        if (tokenLoaded) return cachedToken
        return tokenFlow.first()
    }

    suspend fun saveSession(token: String, user: UserDto) {
        cachedToken = token
        tokenLoaded = true
        val encryptedToken = AesGcmCrypto.encrypt(token)
        val encryptedUser = AesGcmCrypto.encrypt(userAdapter.toJson(user))
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.AUTH_TOKEN_ENC] = encryptedToken
            prefs[Keys.USER_JSON_ENC] = encryptedUser
        }
    }

    suspend fun saveUser(user: UserDto) {
        val encryptedUser = AesGcmCrypto.encrypt(userAdapter.toJson(user))
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.USER_JSON_ENC] = encryptedUser
        }
    }

    suspend fun saveFcmToken(fcmToken: String) {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.FCM_TOKEN] = fcmToken
        }
    }

    suspend fun getFcmToken(): String? {
        return context.sessionDataStore.data.first()[Keys.FCM_TOKEN]
    }

    suspend fun updateChatMeta(serverTs: Long?, convStatus: String?, hasMore: Boolean?) {
        context.sessionDataStore.edit { prefs ->
            if (serverTs != null) prefs[Keys.LAST_SERVER_TS] = serverTs
            if (convStatus != null) prefs[Keys.CONV_STATUS] = convStatus
            if (hasMore != null) prefs[Keys.HAS_MORE] = hasMore
        }
    }

    suspend fun wasNotificationPrompted(): Boolean {
        return context.sessionDataStore.data.first()[Keys.NOTIF_PROMPTED] ?: false
    }

    suspend fun markNotificationPrompted() {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.NOTIF_PROMPTED] = true
        }
    }

    suspend fun clearSession() {
        cachedToken = null
        tokenLoaded = true
        context.sessionDataStore.edit { prefs ->
            val fcm = prefs[Keys.FCM_TOKEN]
            val prompted = prefs[Keys.NOTIF_PROMPTED]
            prefs.clear()
            if (fcm != null) prefs[Keys.FCM_TOKEN] = fcm
            if (prompted != null) prefs[Keys.NOTIF_PROMPTED] = prompted
        }
    }
}
