package com.example.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.api.ApiResult
import com.example.data.prefs.SessionStore
import com.example.data.repo.AuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuthUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class AuthViewModel(
    private val authRepository: AuthRepository,
    private val sessionStore: SessionStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    suspend fun hasToken(): Boolean {
        return !sessionStore.getToken().isNullOrBlank()
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun login(phone: String, password: String, onSuccess: () -> Unit) {
        if (_uiState.value.isLoading) return
        val cleanPhone = phone.trim()
        if (cleanPhone.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Please enter your phone number.") }
            return
        }
        if (password.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Please enter your password.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val result = authRepository.login(cleanPhone, password)) {
                is ApiResult.Success -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = null) }
                    onSuccess()
                }
                is ApiResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = result.message) }
                }
            }
        }
    }

    fun register(
        name: String,
        phone: String,
        password: String,
        panelUsername: String?,
        onSuccess: () -> Unit
    ) {
        if (_uiState.value.isLoading) return
        val cleanName = name.trim()
        val cleanPhone = phone.trim()
        when {
            cleanName.isEmpty() -> {
                _uiState.update { it.copy(errorMessage = "Please enter your full name.") }
                return
            }
            cleanPhone.isEmpty() -> {
                _uiState.update { it.copy(errorMessage = "Please enter your phone number.") }
                return
            }
            password.length < 6 -> {
                _uiState.update { it.copy(errorMessage = "Password must be at least 6 characters.") }
                return
            }
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val result = authRepository.register(cleanName, cleanPhone, password, panelUsername)) {
                is ApiResult.Success -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = null) }
                    onSuccess()
                }
                is ApiResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = result.message) }
                }
            }
        }
    }

    class Factory(
        private val authRepository: AuthRepository,
        private val sessionStore: SessionStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AuthViewModel(authRepository, sessionStore) as T
        }
    }
}
