package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import com.example.data.TestRepository
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.AuthState
import com.example.ui.auth.AuthViewModel
import com.example.ui.main.MainScreen
import com.example.ui.scanner.AiScannerViewModel
import com.example.ui.theme.MyApplicationTheme
import com.example.utils.configureAppCheck

class MainActivity : ComponentActivity() {
    private val authViewModel: AuthViewModel by viewModels()
    private val scannerViewModel: AiScannerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        configureAppCheck(this, intent)

        val repository = TestRepository(this)

        setContent {
            MyApplicationTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val authState by authViewModel.authState.collectAsState()
                    val isLoading by authViewModel.isLoading.collectAsState()

                    when (val state = authState) {
                        is AuthState.SignedOut, is AuthState.Error -> {
                            val errorMsg = (state as? AuthState.Error)?.message
                            AuthScreen(
                                onSignInClicked = { authViewModel.signInWithGoogle(this) },
                                onOfflineModeClicked = { authViewModel.enterOfflineMode() },
                                isLoading = isLoading,
                                errorMessage = errorMsg
                            )
                        }
                        is AuthState.SignedIn -> {
                            key(state.userId) {
                                MainScreen(
                                    userId = state.userId,
                                    userEmail = state.email,
                                    displayName = state.displayName,
                                    isOfflineMode = state.isOfflineMode,
                                    onConnectGoogle = { authViewModel.signInWithGoogle(this) },
                                    onSignOut = { authViewModel.signOut() },
                                    repository = repository,
                                    scannerViewModel = scannerViewModel
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
