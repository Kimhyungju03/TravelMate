package com.cookandroid.travelmate.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cookandroid.travelmate.data.AuthRepository
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AuthUiState(
    val loading: Boolean = false,
    val error: String? = null,
)

/** 로그인 여부: 확인 중 / 로그아웃 / 로그인됨 */
sealed interface SessionState {
    data object Checking : SessionState
    data object SignedOut : SessionState
    data class SignedIn(val user: FirebaseUser) : SessionState
}

class AuthViewModel(
    private val repo: AuthRepository = AuthRepository(),
) : ViewModel() {

    val session: StateFlow<SessionState> = repo.currentUser
        .map { user -> if (user == null) SessionState.SignedOut else SessionState.SignedIn(user) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SessionState.Checking)

    private val _ui = MutableStateFlow(AuthUiState())
    val ui: StateFlow<AuthUiState> = _ui.asStateFlow()

    fun signIn(email: String, password: String) = run(email, password) { e, p -> repo.signIn(e, p) }

    fun signUp(email: String, password: String) = run(email, password) { e, p -> repo.signUp(e, p) }

    fun signOut() = repo.signOut()

    private fun run(email: String, password: String, action: suspend (String, String) -> Unit) {
        val e = email.trim()
        if (e.isEmpty() || password.isEmpty()) {
            _ui.value = AuthUiState(error = "이메일과 비밀번호를 입력하세요.")
            return
        }
        _ui.value = AuthUiState(loading = true)
        viewModelScope.launch {
            _ui.value = try {
                action(e, password)
                AuthUiState()
            } catch (t: Throwable) {
                AuthUiState(error = t.toKoreanMessage())
            }
        }
    }
}

private fun Throwable.toKoreanMessage(): String = when (this) {
    is FirebaseAuthWeakPasswordException -> "비밀번호는 6자 이상이어야 해요."
    is FirebaseAuthUserCollisionException -> "이미 가입된 이메일이에요. 로그인해 주세요."
    is FirebaseAuthInvalidUserException,
    is FirebaseAuthInvalidCredentialsException -> "이메일 또는 비밀번호가 올바르지 않아요."
    else -> "오류가 발생했어요: ${message ?: javaClass.simpleName}"
}
