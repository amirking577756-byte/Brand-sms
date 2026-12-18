package com.example.data.repo

import android.content.Context
import android.os.Build
import androidx.work.WorkManager
import com.example.data.api.ApiParser
import com.example.data.api.ApiResult
import com.example.data.api.ChangePasswordRequest
import com.example.data.api.FcmTokenRequest
import com.example.data.api.LoginRequest
import com.example.data.api.LogoutRequest
import com.example.data.api.RegisterRequest
import com.example.data.api.SupportApi
import com.example.data.api.UserDto
import com.example.data.db.MessageDao
import com.example.data.prefs.SessionStore
import com.example.util.ImageUtils
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class AuthRepository(
    private val context: Context,
    private val api: SupportApi,
    private val sessionStore: SessionStore,
    private val messageDao: MessageDao
) {

    private fun deviceLabel(): String {
        return "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})".take(80)
    }

    suspend fun login(phone: String, password: String): ApiResult<UserDto> = withContext(Dispatchers.IO) {
        try {
            val response = api.login(
                LoginRequest(
                    phone = phone.trim(),
                    password = password,
                    device = deviceLabel()
                )
            )
            val body = response.body()
            if (response.isSuccessful && body != null && body.ok != false && !body.token.isNullOrBlank() && body.user != null) {
                sessionStore.saveSession(body.token, body.user)
                syncFcmTokenBestEffort()
                ApiResult.Success(body.user)
            } else {
                val (code, msg) = if (body != null && !body.message.isNullOrBlank()) {
                    body.error to body.message
                } else {
                    ApiParser.extractErrorMessage(
                        response.errorBody(),
                        ApiParser.defaultHttpErrorMessage(response.code())
                    )
                }
                ApiResult.Error(code = code, message = msg, httpCode = response.code())
            }
        } catch (t: Throwable) {
            ApiResult.Error(
                code = "network_error",
                message = "Unable to connect. Please check your internet connection.",
                isNetworkError = true
            )
        }
    }

    suspend fun register(
        name: String,
        phone: String,
        password: String,
        panelUsername: String?
    ): ApiResult<UserDto> = withContext(Dispatchers.IO) {
        try {
            val cleanPanel = panelUsername?.trim()?.takeIf { it.isNotEmpty() }
            val response = api.register(
                RegisterRequest(
                    name = name.trim(),
                    phone = phone.trim(),
                    password = password,
                    panel_username = cleanPanel,
                    device = deviceLabel()
                )
            )
            val body = response.body()
            if (response.isSuccessful && body != null && body.ok != false && !body.token.isNullOrBlank() && body.user != null) {
                sessionStore.saveSession(body.token, body.user)
                syncFcmTokenBestEffort()
                ApiResult.Success(body.user)
            } else {
                val (code, msg) = if (body != null && !body.message.isNullOrBlank()) {
                    body.error to body.message
                } else {
                    ApiParser.extractErrorMessage(
                        response.errorBody(),
                        ApiParser.defaultHttpErrorMessage(response.code())
                    )
                }
                ApiResult.Error(code = code, message = msg, httpCode = response.code())
            }
        } catch (_: Throwable) {
            ApiResult.Error(
                code = "network_error",
                message = "Unable to connect. Please check your internet connection.",
                isNetworkError = true
            )
        }
    }

    suspend fun changePassword(oldPassword: String, newPassword: String): ApiResult<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val response = api.changePassword(
                    ChangePasswordRequest(old_password = oldPassword, new_password = newPassword)
                )
                val body = response.body()
                if (response.isSuccessful && body?.ok == true) {
                    ApiResult.Success(Unit)
                } else {
                    val (code, msg) = if (body != null && !body.message.isNullOrBlank()) {
                        body.error to body.message
                    } else {
                        ApiParser.extractErrorMessage(
                            response.errorBody(),
                            ApiParser.defaultHttpErrorMessage(response.code())
                        )
                    }
                    ApiResult.Error(code = code, message = msg, httpCode = response.code())
                }
            } catch (_: Throwable) {
                ApiResult.Error(
                    code = "network_error",
                    message = "Unable to connect. Please check your internet connection.",
                    isNetworkError = true
                )
            }
        }

    suspend fun logout() = withContext(Dispatchers.IO) {
        try {
            val fcm = sessionStore.getFcmToken()
            api.logout(LogoutRequest(fcm_token = fcm))
        } catch (_: Throwable) {
            // Proceed with local cleanup even if offline
        }
        clearLocalData()
    }

    suspend fun clearLocalData() = withContext(Dispatchers.IO) {
        try {
            WorkManager.getInstance(context).cancelAllWork()
        } catch (_: Throwable) {
        }
        sessionStore.clearSession()
        messageDao.deleteAll()
        ImageUtils.clearPendingUploads(context)
    }

    suspend fun syncFcmTokenBestEffort(explicitToken: String? = null) = withContext(Dispatchers.IO) {
        try {
            val fcmToken = explicitToken ?: fetchFirebaseTokenIfAvailable() ?: sessionStore.getFcmToken()
            if (!fcmToken.isNullOrBlank()) {
                sessionStore.saveFcmToken(fcmToken)
                if (!sessionStore.getToken().isNullOrBlank()) {
                    api.registerFcmToken(FcmTokenRequest(fcm_token = fcmToken))
                }
            }
        } catch (_: Throwable) {
            // Best effort; will retry on next login or token refresh
        }
    }

    private suspend fun fetchFirebaseTokenIfAvailable(): String? {
        return try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                null
            } else {
                FirebaseMessaging.getInstance().token.await()
            }
        } catch (_: Throwable) {
            null
        }
    }
}
