package com.example.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.OFFLINE_USER_ID
import com.example.data.SyncManager
import com.example.data.TestRepository
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    userId: String,
    userEmail: String?,
    displayName: String?,
    isOfflineMode: Boolean,
    repository: TestRepository,
    onConnectGoogle: () -> Unit,
    onSignOut: () -> Unit,
    onOpenStudents: () -> Unit,
    onOpenTemplates: () -> Unit,
    onOpenAiAssistant: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val syncManager = remember { SyncManager(context, repository) }
    var isSyncing by remember { mutableStateOf(false) }
    var syncStatus by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Ayarlar ve Araçlar") })
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Account & Cloud Backup Card
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (isOfflineMode) Icons.Default.CloudOff else Icons.Default.CloudDone,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text(
                                    text = displayName ?: "Öğretmen Hesabı",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isOfflineMode || userId == OFFLINE_USER_ID) {
                                        "Çevrimdışı Mod (Veriler cihazda güvenle saklanır)"
                                    } else {
                                        userEmail ?: "Firebase Bulut Bağlı"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (isOfflineMode || userId == OFFLINE_USER_ID) {
                            Button(
                                onClick = onConnectGoogle,
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Bulut Yedekleme İçin Google ile Giriş Yap")
                            }
                        } else {
                            Button(
                                onClick = {
                                    scope.launch {
                                        isSyncing = true
                                        syncStatus = null
                                        val res = syncManager.syncLocalToCloud(userId)
                                        isSyncing = false
                                        syncStatus = res.fold(
                                            onSuccess = { s ->
                                                "Senkronizasyon tamamlandı (${s.syncedExams} sınav, ${s.syncedStudents} öğrenci, ${s.syncedResults} sonuç)."
                                            },
                                            onFailure = { e -> "Hata: ${e.localizedMessage}" }
                                        )
                                    }
                                },
                                enabled = !isSyncing,
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Default.CloudSync, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(if (isSyncing) "Yedekleniyor..." else "Firebase'e Şimdi Yedekle")
                            }
                        }
                        if (syncStatus != null) {
                            Text(
                                text = syncStatus!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Yönetim ve Araçlar",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            item {
                SettingsActionCard(
                    title = "Öğrenci Listesi & Sınıflar",
                    subtitle = "Öğrenci adı, numarası ve sınıf/şube bilgilerini yönetin",
                    icon = Icons.Default.People,
                    onClick = onOpenStudents,
                    tag = "settings_open_students"
                )
            }

            item {
                SettingsActionCard(
                    title = "Optik Form Şablonları (20/40/50/60 Soru)",
                    subtitle = "Yazdırılabilir A4 optik cevap kağıdı PDF oluşturun",
                    icon = Icons.Default.Print,
                    onClick = onOpenTemplates,
                    tag = "settings_open_templates"
                )
            }

            item {
                SettingsActionCard(
                    title = "Yapay Zeka Öğretmen Asistanı",
                    subtitle = "Sınav analizi ve soru değerlendirme desteği",
                    icon = Icons.Default.AutoAwesome,
                    onClick = onOpenAiAssistant,
                    tag = "settings_open_ai"
                )
            }

            item {
                OutlinedButton(
                    onClick = onSignOut,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("settings_signout_button")
                ) {
                    Icon(Icons.Default.Logout, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isOfflineMode) "Giriş Ekranına Dön" else "Oturumu Kapat")
                }
            }

            item {
                Text(
                    text = "Test Plus Optik Okuyucu • Yerel OMR Motoru (İnternetsiz Çalışır)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingsActionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    tag: String
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = CardDefaults.outlinedCardBorder(),
        modifier = Modifier.fillMaxWidth().testTag(tag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
