package com.example.data.api

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.ResponseBody
import org.json.JSONObject
import retrofit2.Response

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class Error(
        val code: String?,
        val message: String,
        val httpCode: Int? = null,
        val isNetworkError: Boolean = false
    ) : ApiResult<Nothing>()
}

object ApiParser {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val errorAdapter = moshi.adapter(BasicOkResponse::class.java)
    private val messageDtoAdapter = moshi.adapter(MessageDto::class.java)

    fun extractErrorMessage(errorBody: ResponseBody?, fallback: String): Pair<String?, String> {
        val raw = try {
            errorBody?.string()
        } catch (_: Throwable) {
            null
        }
        if (raw.isNullOrBlank()) return null to fallback
        return try {
            val parsed = errorAdapter.fromJson(raw)
            parsed?.error to (parsed?.message?.takeIf { it.isNotBlank() } ?: fallback)
        } catch (_: Throwable) {
            try {
                val json = JSONObject(raw)
                val err = json.optString("error").takeIf { it.isNotBlank() }
                val msg = json.optString("message").takeIf { it.isNotBlank() } ?: fallback
                err to msg
            } catch (_: Throwable) {
                null to fallback
            }
        }
    }

    fun parseSendMessageResponse(response: Response<ResponseBody>): ApiResult<MessageDto> {
        if (!response.isSuccessful) {
            val (code, msg) = extractErrorMessage(
                response.errorBody(),
                defaultHttpErrorMessage(response.code())
            )
            return ApiResult.Error(code = code, message = msg, httpCode = response.code())
        }
        val raw = try {
            response.body()?.string()
        } catch (_: Throwable) {
            null
        } ?: return ApiResult.Error(null, "Empty server response", response.code())

        return try {
            val json = JSONObject(raw)
            val ok = json.optBoolean("ok", json.has("message") && json.optJSONObject("message") != null)
            if (!ok) {
                val err = json.optString("error").takeIf { it.isNotBlank() }
                val msg = json.optString("message").takeIf { it.isNotBlank() }
                    ?: "Failed to send message"
                return ApiResult.Error(code = err, message = msg, httpCode = response.code())
            }
            val msgObj = json.optJSONObject("message")
                ?: return ApiResult.Error(null, "Malformed message response", response.code())
            val dto = messageDtoAdapter.fromJson(msgObj.toString())
                ?: return ApiResult.Error(null, "Could not parse message", response.code())
            ApiResult.Success(dto)
        } catch (_: Throwable) {
            ApiResult.Error(null, "Unexpected server response", response.code())
        }
    }

    fun defaultHttpErrorMessage(httpCode: Int): String = when (httpCode) {
        401 -> "Session expired. Please login again."
        403 -> "Access denied or account blocked."
        409 -> "Account already exists."
        429 -> "Too many requests. Please wait a moment and try again."
        in 500..599 -> "Support server is temporarily unavailable."
        else -> "Request failed (HTTP $httpCode)."
    }
}
