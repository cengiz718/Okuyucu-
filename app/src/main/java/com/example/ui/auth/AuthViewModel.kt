package com.example.ui.auth

import android.content.Context
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.OFFLINE_USER_ID
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.firebase.Firebase
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val TAG = "AuthViewModel"

sealed interface AuthState {
    data object SignedOut : AuthState
    data class SignedIn(
        val userId: String,
        val email: String?,
        val displayName: String?,
        val isOfflineMode: Boolean = false
    ) : AuthState
    data class Error(val message: String) : AuthState
}

class AuthViewModel : ViewModel() {
    // Firebase is optional: the app must still start and work offline when no
    // google-services.json has been supplied by the project owner.
    private val authInstance: FirebaseAuth? = runCatching { Firebase.auth }
        .onFailure { Log.w(TAG, "Firebase is not configured; offline mode remains available", it) }
        .getOrNull()

    private val _authState = MutableStateFlow<AuthState>(
        authInstance?.currentUser?.let { user ->
            AuthState.SignedIn(user.uid, user.email, user.displayName, isOfflineMode = false)
        } ?: AuthState.SignedOut
    )
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    fun enterOfflineMode() {
        _authState.value = AuthState.SignedIn(
            userId = OFFLINE_USER_ID,
            email = null,
            displayName = "Çevrimdışı Öğretmen",
            isOfflineMode = true
        )
    }

    fun signInWithGoogle(context: Context) {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                val firebaseAuth = authInstance
                    ?: throw IllegalStateException("Google ile giriş için Firebase yapılandırması eksik. Çevrimdışı modu kullanabilirsiniz.")

                // Resolve the generated resource dynamically. Referencing R.string.default_web_client_id
                // directly breaks compilation when google-services.json is intentionally absent.
                val webClientIdResource = context.resources.getIdentifier(
                    "default_web_client_id",
                    "string",
                    context.packageName
                )
                if (webClientIdResource == 0) {
                    throw IllegalStateException("Google ile giriş henüz yapılandırılmamış. Çevrimdışı modu kullanabilirsiniz.")
                }
                val webClientId = context.getString(webClientIdResource)
                val googleIdOption = GetSignInWithGoogleOption.Builder(webClientId).build()

                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()

                val credentialManager = CredentialManager.create(context)
                val result = credentialManager.getCredential(context, request)
                val credential = result.credential
                val googleIdTokenCredential =
                    com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.createFrom(credential.data)
                val firebaseCredential: AuthCredential =
                    GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)

                val authResult = firebaseAuth.signInWithCredential(firebaseCredential).await()
                val user = authResult.user
                if (user != null) {
                    _authState.value = AuthState.SignedIn(
                        user.uid, user.email, user.displayName, isOfflineMode = false
                    )
                } else {
                    _authState.value = AuthState.Error("Giriş başarısız: kullanıcı bulunamadı.")
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w(TAG, "Sign-in cancelled by user", e)
            } catch (e: Exception) {
                Log.e(TAG, "Google Sign-In failed", e)
                _authState.value = AuthState.Error(
                    e.localizedMessage
                        ?: "Google ile giriş yapılamadı. İnternet yoksa çevrimdışı modu kullanabilirsiniz."
                )
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            withContext(NonCancellable) {
                runCatching { authInstance?.signOut() }
                _authState.value = AuthState.SignedOut
            }
        }
    }
}
