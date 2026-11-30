package com.example.ui.main

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.TestRepository
import com.example.ui.ai.AiAssistantScreen
import com.example.ui.ai.AiAssistantViewModel
import com.example.ui.dashboard.DashboardScreen
import com.example.ui.exams.ExamsScreen
import com.example.ui.reports.ReportsScreen
import com.example.ui.scanner.AiScannerViewModel
import com.example.ui.scanner.ExamScannerScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.students.StudentsScreen
import com.example.ui.templates.OpticalFormsScreen
import com.example.utils.VoiceCommandHelper

private enum class SecondaryRoute {
    NONE,
    STUDENTS,
    TEMPLATES,
    AI_ASSISTANT
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    userId: String,
    userEmail: String?,
    displayName: String?,
    isOfflineMode: Boolean = false,
    onConnectGoogle: () -> Unit = {},
    onSignOut: () -> Unit,
    repository: TestRepository,
    scannerViewModel: AiScannerViewModel
) {
    val context = LocalContext.current
    var selectedTabItem by remember { mutableStateOf(0) }
    var secondaryRoute by remember { mutableStateOf(SecondaryRoute.NONE) }
    var autoLaunchCamera by remember { mutableStateOf(false) }
    val aiAssistantViewModel: AiAssistantViewModel = viewModel()

    val exams by repository.observeExams(userId).collectAsState(initial = emptyList())
    val students by repository.observeStudents(userId).collectAsState(initial = emptyList())
    val results by repository.observeResults(userId).collectAsState(initial = emptyList())

    val voiceHelper = remember {
        VoiceCommandHelper(context) { command ->
            secondaryRoute = SecondaryRoute.NONE
            when {
                command.contains("tara") || command.contains("sınavı tara") || command.contains("form tara") -> {
                    selectedTabItem = 2
                    Toast.makeText(context, "Sesli Komut: Form Tarayıcı açıldı", Toast.LENGTH_SHORT).show()
                }
                command.contains("sonuç") || command.contains("rapor") -> {
                    selectedTabItem = 3
                    Toast.makeText(context, "Sesli Komut: Sonuçlar açıldı", Toast.LENGTH_SHORT).show()
                }
                command.contains("öğrenci") -> {
                    secondaryRoute = SecondaryRoute.STUDENTS
                    Toast.makeText(context, "Sesli Komut: Öğrenciler açıldı", Toast.LENGTH_SHORT).show()
                }
                command.contains("anahtar") || command.contains("sınav") -> {
                    selectedTabItem = 1
                    Toast.makeText(context, "Sesli Komut: Cevap Anahtarı ve Sınavlar açıldı", Toast.LENGTH_SHORT).show()
                }
                command.contains("ayar") -> {
                    selectedTabItem = 4
                    Toast.makeText(context, "Sesli Komut: Ayarlar açıldı", Toast.LENGTH_SHORT).show()
                }
                else -> {
                    Toast.makeText(context, "Anlaşılamadı: '$command'", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voiceHelper.startListening()
            Toast.makeText(context, "Dinleniyor... 'form tara' veya 'sonuçlar' deyin.", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(context, "Mikrofon izni gerekli.", Toast.LENGTH_SHORT).show()
        }
    }

    when (secondaryRoute) {
        SecondaryRoute.STUDENTS -> {
            StudentsScreen(
                userId = userId,
                students = students,
                repository = repository,
                onBack = { secondaryRoute = SecondaryRoute.NONE }
            )
            return
        }
        SecondaryRoute.TEMPLATES -> {
            OpticalFormsScreen(
                onBack = { secondaryRoute = SecondaryRoute.NONE }
            )
            return
        }
        SecondaryRoute.AI_ASSISTANT -> {
            AiAssistantScreen(
                viewModel = aiAssistantViewModel,
                onBack = { secondaryRoute = SecondaryRoute.NONE }
            )
            return
        }
        SecondaryRoute.NONE -> Unit
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (isOfflineMode) "Test Plus (Çevrimdışı)" else "Test Plus"
                    )
                },
                actions = {
                    if (isOfflineMode) {
                        TextButton(onClick = onConnectGoogle) {
                            Text("Buluta Bağlan")
                        }
                    } else {
                        IconButton(onClick = onSignOut) {
                            Icon(imageVector = Icons.Default.Logout, contentDescription = "Çıkış Yap")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(imageVector = Icons.Default.Mic, contentDescription = "Sesli Komut")
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTabItem == 0,
                    onClick = { selectedTabItem = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Ana Sayfa") },
                    label = { Text("Ana Sayfa") }
                )
                NavigationBarItem(
                    selected = selectedTabItem == 1,
                    onClick = { selectedTabItem = 1 },
                    icon = { Icon(Icons.Default.Key, contentDescription = "Cevap Anahtarı") },
                    label = { Text("Anahtarlar") }
                )
                NavigationBarItem(
                    selected = selectedTabItem == 2,
                    onClick = { selectedTabItem = 2 },
                    icon = { Icon(Icons.Default.CameraAlt, contentDescription = "Form Tara") },
                    label = { Text("Form Tara") }
                )
                NavigationBarItem(
                    selected = selectedTabItem == 3,
                    onClick = { selectedTabItem = 3 },
                    icon = { Icon(Icons.Default.Assessment, contentDescription = "Sonuçlar") },
                    label = { Text("Sonuçlar") }
                )
                NavigationBarItem(
                    selected = selectedTabItem == 4,
                    onClick = { selectedTabItem = 4 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "Ayarlar") },
                    label = { Text("Ayarlar") }
                )
            }
        }
    ) { padding ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTabItem) {
                0 -> DashboardScreen(
                    exams = exams,
                    students = students,
                    results = results,
                    isOfflineMode = isOfflineMode,
                    onNavigateToExams = { selectedTabItem = 1 },
                    onNavigateToStudents = { secondaryRoute = SecondaryRoute.STUDENTS },
                    onNavigateToScanner = {
                        autoLaunchCamera = false
                        selectedTabItem = 2
                    },
                    onNavigateToForms = { secondaryRoute = SecondaryRoute.TEMPLATES },
                    onNavigateToReports = { selectedTabItem = 3 },
                    onNavigateToSettings = { selectedTabItem = 4 }
                )
                1 -> ExamsScreen(
                    userId = userId,
                    exams = exams,
                    repository = repository,
                    onOpenTemplates = { secondaryRoute = SecondaryRoute.TEMPLATES }
                )
                2 -> ExamScannerScreen(
                    userId = userId,
                    exams = exams,
                    students = students,
                    results = results,
                    repository = repository,
                    viewModel = scannerViewModel,
                    autoLaunchCameraOnOpen = autoLaunchCamera,
                    onAutoLaunchConsumed = { autoLaunchCamera = false }
                )
                3 -> ReportsScreen(
                    userId = userId,
                    results = results,
                    exams = exams,
                    students = students,
                    repository = repository,
                    onConnectGoogle = onConnectGoogle
                )
                4 -> SettingsScreen(
                    userId = userId,
                    userEmail = userEmail,
                    displayName = displayName,
                    isOfflineMode = isOfflineMode,
                    repository = repository,
                    onConnectGoogle = onConnectGoogle,
                    onSignOut = onSignOut,
                    onOpenStudents = { secondaryRoute = SecondaryRoute.STUDENTS },
                    onOpenTemplates = { secondaryRoute = SecondaryRoute.TEMPLATES },
                    onOpenAiAssistant = { secondaryRoute = SecondaryRoute.AI_ASSISTANT }
                )
            }
        }
    }
}
