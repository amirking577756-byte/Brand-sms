package com.example.data.api

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class UserDto(
    val id: Long,
    val name: String,
    val phone: String,
    val role: String? = null
)

@JsonClass(generateAdapter = true)
data class AuthResponse(
    val ok: Boolean? = null,
    val token: String? = null,
    val user: UserDto? = null,
    val error: String? = null,
    val message: String? = null
)

@JsonClass(generateAdapter = true)
data class RegisterRequest(
    val name: String,
    val phone: String,
    val password: String,
    val panel_username: String? = null,
    val device: String? = null
)

@JsonClass(generateAdapter = true)
data class LoginRequest(
    val phone: String,
    val password: String,
    val device: String? = null
)

@JsonClass(generateAdapter = true)
data class LogoutRequest(
    val fcm_token: String? = null
)

@JsonClass(generateAdapter = true)
data class FcmTokenRequest(
    val fcm_token: String
)

@JsonClass(generateAdapter = true)
data class ChangePasswordRequest(
    val old_password: String,
    val new_password: String
)

@JsonClass(generateAdapter = true)
data class BasicOkResponse(
    val ok: Boolean,
    val error: String? = null,
    val message: String? = null
)

@JsonClass(generateAdapter = true)
data class MeResponse(
    val ok: Boolean? = null,
    val user: UserDto? = null,
    val error: String? = null,
    val message: String? = null
)

@JsonClass(generateAdapter = true)
data class MessageImageDto(
    val url: String,
    val w: Int? = null,
    val h: Int? = null
)

@JsonClass(generateAdapter = true)
data class MessageDto(
    val id: Long,
    val from: String,
    val text: String? = null,
    val image: MessageImageDto? = null,
    val client_id: String? = null,
    val time: Long,
    val status: String? = null
)

@JsonClass(generateAdapter = true)
data class StatusUpdateDto(
    val id: Long,
    val status: String
)

@JsonClass(generateAdapter = true)
data class MessagesResponse(
    val ok: Boolean,
    val messages: List<MessageDto>? = null,
    val status_updates: List<StatusUpdateDto>? = null,
    val typing: Boolean? = null,
    val conv_status: String? = null,
    val unread: Int? = null,
    val has_more: Boolean? = null,
    val server_ts: Long? = null,
    val error: String? = null,
    val message: String? = null
)

@JsonClass(generateAdapter = true)
data class SendTextRequest(
    val text: String,
    val client_id: String
)

@JsonClass(generateAdapter = true)
data class ReadReceiptRequest(
    val up_to_id: Long
)
