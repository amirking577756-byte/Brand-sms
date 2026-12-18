package com.example.data.api

import com.example.BuildConfig
import com.example.data.prefs.SessionStore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

object SessionEventBus {
    private val _unauthorizedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val unauthorizedEvents: SharedFlow<Unit> = _unauthorizedEvents.asSharedFlow()

    fun notifyUnauthorized() {
        _unauthorizedEvents.tryEmit(Unit)
    }
}

class AuthInterceptor(
    private val sessionStore: SessionStore
) : Interceptor {

    private val baseHost: String? = BuildConfig.BASE_URL.toHttpUrlOrNull()?.host

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val path = original.url.encodedPath
        val isPublicAuthCall = path.endsWith("/api/auth/login") || path.endsWith("/api/auth/register")
        val sameHost = baseHost == null || original.url.host.equals(baseHost, ignoreCase = true)

        val token = if (!isPublicAuthCall && sameHost) {
            sessionStore.getTokenBlocking()
        } else {
            null
        }

        val request = if (!token.isNullOrBlank()) {
            original.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            original
        }

        val response = chain.proceed(request)

        if (response.code == 401 && !isPublicAuthCall && sameHost) {
            SessionEventBus.notifyUnauthorized()
        }

        return response
    }
}
