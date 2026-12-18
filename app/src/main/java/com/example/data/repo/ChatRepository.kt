package com.example.data.repo

import android.content.Context
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import com.example.data.api.ApiParser
import com.example.data.api.ApiResult
import com.example.data.api.MessagesResponse
import com.example.data.api.ReadReceiptRequest
import com.example.data.api.SendTextRequest
import com.example.data.api.SupportApi
import com.example.data.db.MessageDao
import com.example.data.db.MessageEntity
import com.example.data.db.MessageSender
import com.example.data.db.MessageStatus
import com.example.data.prefs.SessionStore
import com.example.util.ImageUtils
import com.example.work.RetryPendingMessagesWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

data class PollResult(
    val hasNewMessages: Boolean,
    val typing: Boolean,
    val convStatus: String,
    val hasMore: Boolean,
    val serverTs: Long?,
    val highestAgentMessageId: Long?
)

class ChatRepository(
    private val context: Context,
    private val api: SupportApi,
    private val messageDao: MessageDao,
    private val sessionStore: SessionStore
) {
    private val syncMutex = Mutex()

    fun observeMessages(): Flow<List<MessageEntity>> = messageDao.observeAllDescending()

    suspend fun fetchInitialMessages(): ApiResult<PollResult> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val response = api.getMessages(limit = 50)
                handleMessagesResponse(response.isSuccessful, response.code(), response.body(), response.errorBody())
            } catch (_: Throwable) {
                ApiResult.Error("network_error", "Unable to reach server", isNetworkError = true)
            }
        }
    }

    suspend fun fetchOlderMessages(): ApiResult<Boolean> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val oldestId = messageDao.getMinServerId() ?: return@withContext ApiResult.Success(false)
                val response = api.getMessages(beforeId = oldestId, limit = 50)
                val body = response.body()
                if (response.isSuccessful && body != null && body.ok) {
                    val msgs = body.messages.orEmpty()
                    if (msgs.isNotEmpty()) {
                        messageDao.upsertServerMessages(msgs)
                    }
                    val hasMore = body.has_more ?: false
                    sessionStore.updateChatMeta(null, body.conv_status, hasMore)
                    ApiResult.Success(hasMore)
                } else {
                    val (code, msg) = if (body != null && !body.message.isNullOrBlank()) {
                        body.error to body.message
                    } else {
                        ApiParser.extractErrorMessage(
                            response.errorBody(),
                            ApiParser.defaultHttpErrorMessage(response.code())
                        )
                    }
                    ApiResult.Error(code, msg, response.code())
                }
            } catch (_: Throwable) {
                ApiResult.Error("network_error", "Unable to load older messages", isNetworkError = true)
            }
        }
    }

    suspend fun pollUpdates(lastServerTs: Long?): ApiResult<PollResult> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val maxId = messageDao.getMaxServerId()
                val response = if (maxId == null) {
                    api.getMessages(limit = 50)
                } else {
                    val statusTs = lastServerTs?.let { (it - 1L).coerceAtLeast(0L) }
                    api.getMessages(afterId = maxId, statusTs = statusTs)
                }
                handleMessagesResponse(response.isSuccessful, response.code(), response.body(), response.errorBody())
            } catch (_: Throwable) {
                ApiResult.Error("network_error", "Connecting…", isNetworkError = true)
            }
        }
    }

    private suspend fun handleMessagesResponse(
        isSuccessful: Boolean,
        httpCode: Int,
        body: MessagesResponse?,
        errorBody: okhttp3.ResponseBody?
    ): ApiResult<PollResult> {
        if (isSuccessful && body != null && body.ok) {
            val msgs = body.messages.orEmpty()
            if (msgs.isNotEmpty()) {
                messageDao.upsertServerMessages(msgs)
            }
            val updates = body.status_updates.orEmpty()
            for (upd in updates) {
                messageDao.updateStatusByServerId(upd.id, upd.status)
            }
            sessionStore.updateChatMeta(
                serverTs = body.server_ts,
                convStatus = body.conv_status,
                hasMore = body.has_more
            )
            val highestAgentId = msgs
                .filter { it.from == MessageSender.AGENT }
                .maxOfOrNull { it.id }
            return ApiResult.Success(
                PollResult(
                    hasNewMessages = msgs.isNotEmpty(),
                    typing = body.typing ?: false,
                    convStatus = body.conv_status ?: "open",
                    hasMore = body.has_more ?: false,
                    serverTs = body.server_ts,
                    highestAgentMessageId = highestAgentId
                )
            )
        }
        val (code, msg) = if (body != null && !body.message.isNullOrBlank()) {
            body.error to body.message
        } else {
            ApiParser.extractErrorMessage(errorBody, ApiParser.defaultHttpErrorMessage(httpCode))
        }
        return ApiResult.Error(code, msg, httpCode)
    }

    suspend fun sendTextMessage(text: String): ApiResult<Unit> = withContext(Dispatchers.IO) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@withContext ApiResult.Success(Unit)

        val clientId = UUID.randomUUID().toString()
        val nowMillis = System.currentTimeMillis()
        val entity = MessageEntity(
            localKey = clientId,
            serverId = null,
            fromRole = MessageSender.USER,
            text = trimmed,
            imageUrl = null,
            imageWidth = null,
            imageHeight = null,
            localImagePath = null,
            clientId = clientId,
            timeSeconds = nowMillis / 1000L,
            sortOrder = nowMillis,
            status = MessageStatus.SENDING
        )
        messageDao.upsert(entity)
        uploadMessageEntity(entity)
    }

    suspend fun sendImageMessage(sourceUri: Uri, caption: String?): ApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val clientId = UUID.randomUUID().toString()
            val destFile = File(ImageUtils.pendingUploadsDir(context), "$clientId.jpg")
            val dims = ImageUtils.compressToJpeg(context, sourceUri, destFile)
                ?: return@withContext ApiResult.Error(
                    "bad_image",
                    "Could not process selected image."
                )

            val nowMillis = System.currentTimeMillis()
            val cleanCaption = caption?.trim()?.takeIf { it.isNotEmpty() }
            val entity = MessageEntity(
                localKey = clientId,
                serverId = null,
                fromRole = MessageSender.USER,
                text = cleanCaption,
                imageUrl = null,
                imageWidth = dims.first,
                imageHeight = dims.second,
                localImagePath = destFile.absolutePath,
                clientId = clientId,
                timeSeconds = nowMillis / 1000L,
                sortOrder = nowMillis,
                status = MessageStatus.SENDING
            )
            messageDao.upsert(entity)
            uploadMessageEntity(entity)
        }

    suspend fun retryMessage(localKey: String): ApiResult<Unit> = withContext(Dispatchers.IO) {
        val existing = messageDao.getByLocalKey(localKey) ?: return@withContext ApiResult.Success(Unit)
        if (existing.serverId != null) return@withContext ApiResult.Success(Unit)
        messageDao.updateStatusByLocalKey(localKey, MessageStatus.SENDING)
        uploadMessageEntity(existing.copy(status = MessageStatus.SENDING))
    }

    suspend fun retryAllPending(): Boolean = withContext(Dispatchers.IO) {
        val pending = messageDao.getUnsentMessages()
        var allSucceeded = true
        for (entity in pending) {
            val res = uploadMessageEntity(entity)
            if (res is ApiResult.Error) {
                allSucceeded = false
            }
        }
        allSucceeded
    }

    private suspend fun uploadMessageEntity(entity: MessageEntity): ApiResult<Unit> {
        val clientId = entity.clientId ?: entity.localKey
        val result = try {
            if (!entity.localImagePath.isNullOrBlank()) {
                val file = File(entity.localImagePath)
                if (!file.exists()) {
                    messageDao.updateStatusByLocalKey(entity.localKey, MessageStatus.FAILED)
                    return ApiResult.Error("file_missing", "Image file no longer exists.")
                }
                val imageReqBody = file.asRequestBody("image/jpeg".toMediaType())
                val imagePart = MultipartBody.Part.createFormData("image", file.name, imageReqBody)
                val textPart = entity.text?.takeIf { it.isNotBlank() }
                    ?.toRequestBody("text/plain".toMediaType())
                val clientIdPart = clientId.toRequestBody("text/plain".toMediaType())

                val resp = api.sendImageMessage(imagePart, textPart, clientIdPart)
                ApiParser.parseSendMessageResponse(resp)
            } else {
                val resp = api.sendTextMessage(
                    SendTextRequest(
                        text = entity.text.orEmpty(),
                        client_id = clientId
                    )
                )
                ApiParser.parseSendMessageResponse(resp)
            }
        } catch (_: Throwable) {
            ApiResult.Error("network_error", "Network unreachable", isNetworkError = true)
        }

        return when (result) {
            is ApiResult.Success -> {
                messageDao.markLocalMessageSent(entity.localKey, result.data)
                sessionStore.updateChatMeta(null, "open", null)
                ApiResult.Success(Unit)
            }
            is ApiResult.Error -> {
                messageDao.updateStatusByLocalKey(entity.localKey, MessageStatus.FAILED)
                val shouldRetryInBackground = result.isNetworkError ||
                    (result.httpCode != null && (result.httpCode >= 500 || result.httpCode == 429))
                if (shouldRetryInBackground) {
                    scheduleRetryWorker()
                }
                result
            }
        }
    }

    fun scheduleRetryWorker() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<RetryPendingMessagesWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS
            )
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            RETRY_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    suspend fun markRead(upToId: Long) = withContext(Dispatchers.IO) {
        try {
            api.markRead(ReadReceiptRequest(up_to_id = upToId))
        } catch (_: Throwable) {
            // Non-fatal
        }
    }

    suspend fun sendTyping() = withContext(Dispatchers.IO) {
        try {
            api.sendTyping()
        } catch (_: Throwable) {
            // Non-fatal
        }
    }

    companion object {
        private const val RETRY_WORK_NAME = "brandsms_retry_pending_messages"
    }
}
