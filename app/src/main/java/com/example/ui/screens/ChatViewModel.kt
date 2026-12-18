package com.example.ui.screens

import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.api.ApiResult
import com.example.data.db.MessageEntity
import com.example.data.db.MessageSender
import com.example.data.prefs.SessionStore
import com.example.data.repo.AuthRepository
import com.example.data.repo.ChatRepository
import com.example.data.repo.PollResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ChatUiState(
    val messages: List<MessageEntity> = emptyList(),
    val isAgentTyping: Boolean = false,
    val convStatus: String = "open",
    val hasMore: Boolean = false,
    val isLoadingOlder: Boolean = false,
    val isConnecting: Boolean = false,
    val unreadScrolledCount: Int = 0,
    val pendingImageUri: Uri? = null,
    val viewingImageMessage: MessageEntity? = null,
    val showChangePasswordDialog: Boolean = false,
    val isChangingPassword: Boolean = false,
    val changePasswordError: String? = null,
    val snackbarMessage: String? = null
)

class ChatViewModel(
    private val chatRepository: ChatRepository,
    private val authRepository: AuthRepository,
    private val sessionStore: SessionStore
) : ViewModel() {

    private data class InternalState(
        val isAgentTyping: Boolean = false,
        val isLoadingOlder: Boolean = false,
        val isConnecting: Boolean = false,
        val unreadScrolledCount: Int = 0,
        val pendingImageUri: Uri? = null,
        val viewingImageMessage: MessageEntity? = null,
        val showChangePasswordDialog: Boolean = false,
        val isChangingPassword: Boolean = false,
        val changePasswordError: String? = null,
        val snackbarMessage: String? = null
    )

    private val internalState = MutableStateFlow(InternalState())

    val uiState: StateFlow<ChatUiState> = combine(
        chatRepository.observeMessages(),
        sessionStore.convStatusFlow,
        sessionStore.hasMoreFlow,
        internalState
    ) { messages, convStatus, hasMore, internal ->
        ChatUiState(
            messages = messages,
            isAgentTyping = internal.isAgentTyping,
            convStatus = convStatus,
            hasMore = hasMore,
            isLoadingOlder = internal.isLoadingOlder,
            isConnecting = internal.isConnecting,
            unreadScrolledCount = internal.unreadScrolledCount,
            pendingImageUri = internal.pendingImageUri,
            viewingImageMessage = internal.viewingImageMessage,
            showChangePasswordDialog = internal.showChangePasswordDialog,
            isChangingPassword = internal.isChangingPassword,
            changePasswordError = internal.changePasswordError,
            snackbarMessage = internal.snackbarMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ChatUiState()
    )

    private val _composerText = MutableStateFlow("")
    val composerText: StateFlow<String> = _composerText.asStateFlow()

    private var pollJob: Job? = null
    private var isForegroundActive = false
    private var lastActivityElapsedMs = SystemClock.elapsedRealtime()
    private var lastTypingSentElapsedMs = 0L
    private var lastReadAckedId = 0L
    private var isScrolledUp = false

    init {
        viewModelScope.launch {
            authRepository.syncFcmTokenBestEffort()
        }
    }

    fun setForegroundActive(active: Boolean) {
        if (isForegroundActive == active) return
        isForegroundActive = active
        if (active) {
            markActivity()
            startPolling()
            viewModelScope.launch {
                chatRepository.retryAllPending()
            }
        } else {
            stopPolling()
        }
    }

    private fun markActivity() {
        lastActivityElapsedMs = SystemClock.elapsedRealtime()
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            var errorDelayMs = 0L
            var didInitialLoad = false

            while (isActive && isForegroundActive) {
                val result: ApiResult<PollResult> = if (!didInitialLoad) {
                    val res = chatRepository.fetchInitialMessages()
                    if (res is ApiResult.Success) {
                        didInitialLoad = true
                    }
                    res
                } else {
                    val ts = sessionStore.lastServerTsFlow.first()
                    chatRepository.pollUpdates(ts)
                }

                when (result) {
                    is ApiResult.Success -> {
                        errorDelayMs = 0L
                        val data = result.data
                        if (data.hasNewMessages) {
                            markActivity()
                            if (isScrolledUp) {
                                val newAgentCount = uiState.value.messages
                                    .count { it.fromRole == MessageSender.AGENT && (it.serverId ?: 0L) > lastReadAckedId }
                                if (newAgentCount > 0) {
                                    internalState.update {
                                        it.copy(unreadScrolledCount = newAgentCount)
                                    }
                                }
                            }
                        }
                        internalState.update {
                            it.copy(
                                isAgentTyping = data.typing,
                                isConnecting = false
                            )
                        }
                        if (!isScrolledUp) {
                            acknowledgeVisibleAgentMessages()
                        }
                    }
                    is ApiResult.Error -> {
                        if (result.httpCode == 401) {
                            stopPolling()
                            return@launch
                        }
                        internalState.update {
                            it.copy(
                                isConnecting = true,
                                isAgentTyping = false
                            )
                        }
                        errorDelayMs = if (errorDelayMs == 0L) {
                            BASE_POLL_MS
                        } else {
                            (errorDelayMs * 2L).coerceAtMost(MAX_ERROR_BACKOFF_MS)
                        }
                    }
                }

                val idleMs = SystemClock.elapsedRealtime() - lastActivityElapsedMs
                val normalIntervalMs = if (idleMs >= IDLE_THRESHOLD_MS) IDLE_POLL_MS else BASE_POLL_MS
                val nextDelayMs = if (errorDelayMs > 0L) errorDelayMs else normalIntervalMs
                delay(nextDelayMs)
            }
        }
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    fun onScrolledStateChanged(scrolledUp: Boolean) {
        isScrolledUp = scrolledUp
        if (!scrolledUp) {
            internalState.update { it.copy(unreadScrolledCount = 0) }
            if (isForegroundActive) {
                acknowledgeVisibleAgentMessages()
            }
        }
    }

    private fun acknowledgeVisibleAgentMessages() {
        val highestAgentId = uiState.value.messages
            .filter { it.fromRole == MessageSender.AGENT }
            .mapNotNull { it.serverId }
            .maxOrNull() ?: return

        if (highestAgentId > lastReadAckedId) {
            lastReadAckedId = highestAgentId
            viewModelScope.launch {
                chatRepository.markRead(highestAgentId)
            }
        }
    }

    fun onComposerTextChanged(newText: String) {
        _composerText.value = newText
        if (newText.isNotBlank()) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastTypingSentElapsedMs >= TYPING_THROTTLE_MS) {
                lastTypingSentElapsedMs = now
                viewModelScope.launch {
                    chatRepository.sendTyping()
                }
            }
        }
    }

    fun sendTextMessage() {
        val text = _composerText.value.trim()
        if (text.isEmpty()) return
        _composerText.value = ""
        markActivity()
        restartPollingDelayIfIdle()

        viewModelScope.launch {
            when (val res = chatRepository.sendTextMessage(text)) {
                is ApiResult.Error -> {
                    if (!res.isNetworkError && res.httpCode != 401) {
                        internalState.update { it.copy(snackbarMessage = res.message) }
                    }
                }
                is ApiResult.Success -> Unit
            }
        }
    }

    fun onImagePicked(uri: Uri) {
        internalState.update { it.copy(pendingImageUri = uri) }
    }

    fun dismissImagePreview() {
        internalState.update { it.copy(pendingImageUri = null) }
    }

    fun sendPendingImage(caption: String) {
        val uri = internalState.value.pendingImageUri ?: return
        internalState.update { it.copy(pendingImageUri = null) }
        markActivity()
        restartPollingDelayIfIdle()

        viewModelScope.launch {
            when (val res = chatRepository.sendImageMessage(uri, caption)) {
                is ApiResult.Error -> {
                    if (!res.isNetworkError && res.httpCode != 401) {
                        internalState.update { it.copy(snackbarMessage = res.message) }
                    }
                }
                is ApiResult.Success -> Unit
            }
        }
    }

    fun retryMessage(message: MessageEntity) {
        markActivity()
        viewModelScope.launch {
            when (val res = chatRepository.retryMessage(message.localKey)) {
                is ApiResult.Error -> {
                    if (!res.isNetworkError && res.httpCode != 401) {
                        internalState.update { it.copy(snackbarMessage = res.message) }
                    }
                }
                is ApiResult.Success -> Unit
            }
        }
    }

    fun loadOlderMessages() {
        val current = internalState.value
        if (current.isLoadingOlder || !uiState.value.hasMore) return
        internalState.update { it.copy(isLoadingOlder = true) }

        viewModelScope.launch {
            val res = chatRepository.fetchOlderMessages()
            internalState.update { state ->
                state.copy(
                    isLoadingOlder = false,
                    snackbarMessage = if (res is ApiResult.Error && !res.isNetworkError) res.message else state.snackbarMessage
                )
            }
        }
    }

    private fun restartPollingDelayIfIdle() {
        val idleMs = SystemClock.elapsedRealtime() - lastActivityElapsedMs
        if (idleMs >= IDLE_THRESHOLD_MS && isForegroundActive) {
            stopPolling()
            startPolling()
        }
    }

    fun openImageViewer(message: MessageEntity) {
        internalState.update { it.copy(viewingImageMessage = message) }
    }

    fun closeImageViewer() {
        internalState.update { it.copy(viewingImageMessage = null) }
    }

    fun openChangePasswordDialog() {
        internalState.update {
            it.copy(
                showChangePasswordDialog = true,
                changePasswordError = null
            )
        }
    }

    fun dismissChangePasswordDialog() {
        internalState.update {
            it.copy(
                showChangePasswordDialog = false,
                changePasswordError = null,
                isChangingPassword = false
            )
        }
    }

    fun changePassword(oldPassword: String, newPassword: String) {
        if (internalState.value.isChangingPassword) return
        internalState.update { it.copy(isChangingPassword = true, changePasswordError = null) }

        viewModelScope.launch {
            when (val res = authRepository.changePassword(oldPassword, newPassword)) {
                is ApiResult.Success -> {
                    internalState.update {
                        it.copy(
                            isChangingPassword = false,
                            showChangePasswordDialog = false,
                            changePasswordError = null,
                            snackbarMessage = "Password updated successfully."
                        )
                    }
                }
                is ApiResult.Error -> {
                    internalState.update {
                        it.copy(
                            isChangingPassword = false,
                            changePasswordError = res.message
                        )
                    }
                }
            }
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        stopPolling()
        viewModelScope.launch {
            authRepository.logout()
            onLoggedOut()
        }
    }

    fun clearSnackbar() {
        internalState.update { it.copy(snackbarMessage = null) }
    }

    suspend fun shouldPromptNotificationPermission(): Boolean {
        if (sessionStore.wasNotificationPrompted()) return false
        sessionStore.markNotificationPrompted()
        return true
    }

    override fun onCleared() {
        super.onCleared()
        stopPolling()
    }

    class Factory(
        private val chatRepository: ChatRepository,
        private val authRepository: AuthRepository,
        private val sessionStore: SessionStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ChatViewModel(chatRepository, authRepository, sessionStore) as T
        }
    }

    companion object {
        private const val BASE_POLL_MS = 2_000L
        private const val IDLE_POLL_MS = 10_000L
        private const val IDLE_THRESHOLD_MS = 60_000L
        private const val MAX_ERROR_BACKOFF_MS = 30_000L
        private const val TYPING_THROTTLE_MS = 3_000L
    }
}
