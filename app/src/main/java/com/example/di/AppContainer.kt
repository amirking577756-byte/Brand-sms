package com.example.di

import android.content.Context
import coil.ImageLoader
import com.example.BuildConfig
import com.example.data.api.AuthInterceptor
import com.example.data.api.SupportApi
import com.example.data.db.AppDatabase
import com.example.data.prefs.SessionStore
import com.example.data.repo.AuthRepository
import com.example.data.repo.ChatRepository
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val sessionStore = SessionStore(appContext)
    val database = AppDatabase.create(appContext)

    val okHttpClient: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .addInterceptor(AuthInterceptor(sessionStore))

        if (BuildConfig.DEBUG) {
            val logger = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
                redactHeader("Authorization")
            }
            builder.addInterceptor(logger)
        }
        builder.build()
    }

    val imageLoader: ImageLoader by lazy {
        ImageLoader.Builder(appContext)
            .okHttpClient(okHttpClient)
            .crossfade(true)
            .build()
    }

    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    val supportApi: SupportApi by lazy {
        val baseUrl = BuildConfig.BASE_URL.trimEnd('/') + "/"
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(SupportApi::class.java)
    }

    val authRepository: AuthRepository by lazy {
        AuthRepository(
            context = appContext,
            api = supportApi,
            sessionStore = sessionStore,
            messageDao = database.messageDao()
        )
    }

    val chatRepository: ChatRepository by lazy {
        ChatRepository(
            context = appContext,
            api = supportApi,
            messageDao = database.messageDao(),
            sessionStore = sessionStore
        )
    }
}
