package com.example.data.api

import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Query

interface SupportApi {

    @POST("api/auth/register")
    suspend fun register(@Body request: RegisterRequest): Response<AuthResponse>

    @POST("api/auth/login")
    suspend fun login(@Body request: LoginRequest): Response<AuthResponse>

    @POST("api/auth/logout")
    suspend fun logout(@Body request: LogoutRequest): Response<BasicOkResponse>

    @GET("api/me")
    suspend fun getMe(): Response<MeResponse>

    @POST("api/me/fcm")
    suspend fun registerFcmToken(@Body request: FcmTokenRequest): Response<BasicOkResponse>

    @POST("api/me/password")
    suspend fun changePassword(@Body request: ChangePasswordRequest): Response<BasicOkResponse>

    @GET("api/messages")
    suspend fun getMessages(
        @Query("limit") limit: Int? = null,
        @Query("before_id") beforeId: Long? = null,
        @Query("after_id") afterId: Long? = null,
        @Query("status_ts") statusTs: Long? = null
    ): Response<MessagesResponse>

    @POST("api/messages")
    suspend fun sendTextMessage(@Body request: SendTextRequest): Response<ResponseBody>

    @Multipart
    @POST("api/messages")
    suspend fun sendImageMessage(
        @Part image: MultipartBody.Part,
        @Part("text") text: RequestBody?,
        @Part("client_id") clientId: RequestBody
    ): Response<ResponseBody>

    @POST("api/read")
    suspend fun markRead(@Body request: ReadReceiptRequest): Response<BasicOkResponse>

    @POST("api/typing")
    suspend fun sendTyping(): Response<BasicOkResponse>
}
