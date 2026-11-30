package com.example.ui.reports

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.Exam
import com.example.data.ExamResult
import com.example.data.OFFLINE_USER_ID
import com.example.data.Student
import com.example.data.SyncManager
import com.example.data.TestRepository
import com.example.data.local.AppDatabase
import com.example.data.local.ExamResultEntity
import com.example.utils.CsvExporter
import com.example.utils.ExcelExporter
import com.example.utils.PdfReportCardExporter
import com.example.utils.ReportExportData
import com.example.utils.ReportExportMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(
    userId: String,
    results: List<ExamResult>,
    exams: List<Exam> = emptyList(),
    students: List<Student> = emptyList(),
    repository: TestRepository,
    onConnectGoogle: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val syncManager = remember { SyncManager(context, repository) }
    val roomDao = remember { AppDatabase.getDatabase(context).examResultDao() }
    val localResults by roomDao.getAllResults().collectAsStateWithLifecycle(initialValue = emptyList())

    var isSyncing by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    var syncMessage by remember { mutableStateOf<String?>(null) }
    var selectedExamFilter by remember { mutableStateOf("Tümü") }

    val allCombinedData by remember(results, localResults, exams, students) {
        derivedStateOf {
            val cloudMapped = ReportExportMapper.fromFirestoreResults(results, exams, students)
            val cloudKeys = cloudMapped.map {
                "${it.examTitle}|${it.studentNumber}|${it.studentName}|${"%.1f".format(it.score)}"
            }.toSet()
            val localMapped = ReportExportMapper.fromLocalEntities(localResults, exams, students)
                .filter { local ->
                    val key = "${local.examTitle}|${local.studentNumber}|${local.studentName}|${"%.1f".format(local.score)}"
                    key !in cloudKeys
                }
            cloudMapped + localMapped
        }
    }

    val examTitles by remember(allCombinedData) {
        derivedStateOf {
            listOf("Tümü") + allCombinedData.map { it.examTitle }.distinct()
        }
    }

    val filteredData by remember(allCombinedData, selectedExamFilter) {
        derivedStateOf {
            if (selectedExamFilter == "Tümü") allCombinedData
            else allCombinedData.filter { it.examTitle == selectedExamFilter }
        }
    }

    val classAverageScore by remember(filteredData) {
        derivedStateOf {
            if (filteredData.isEmpty()) 0.0 else filteredData.map { it.score }.average()
        }
    }

    val classPassRate by remember(filteredData) {
        derivedStateOf {
            if (filteredData.isEmpty()) 0.0 else (filteredData.count { it.score >= 50.0 } * 100.0) / filteredData.size
        }
    }

    val questionStats by remember(filteredData) {
        derivedStateOf { ReportExportMapper.computeQuestionStats(filteredData) }
    }

    val mostMissedQuestions by remember(questionStats) {
        derivedStateOf {
            questionStats.filter { it.wrongCount > 0 }
                .sortedByDescending { it.wrongCount }
                .take(5)
        }
    }

    val topicStats by remember(filteredData) {
        derivedStateOf { ReportExportMapper.computeTopicStats(filteredData) }
    }

    val unsyncedCount by remember(localResults) {
        derivedStateOf { localResults.count { !it.isSynced } }
    }

    fun exportExcel(itemsToExport: List<ReportExportData>) {
        if (itemsToExport.isEmpty()) return
        scope.launch {
            isExporting = true
            val exportRes = withContext(Dispatchers.IO) {
                ExcelExporter.exportAndShareExcel(context, itemsToExport)
            }
            isExporting = false
            val msg = if (exportRes.isSuccess) {
                "Excel (.xlsx) raporu hazırlandı ve paylaşım açıldı."
            } else {
                "Excel oluşturulamadı: ${exportRes.exceptionOrNull()?.localizedMessage ?: "Bilinmeyen hata"}"
            }
            snackbarHostState.showSnackbar(msg)
        }
    }

    fun exportPdf(targetItems: List<ReportExportData>, fileName: String) {
        if (targetItems.isEmpty()) return
        scope.launch {
            isExporting = true
            val exportRes = withContext(Dispatchers.IO) {
                PdfReportCardExporter.exportAndSharePdf(
                    context = context,
                    targetItems = targetItems,
                    allResultsForStats = allCombinedData,
                    fileName = fileName
                )
            }
            isExporting = false
            val msg = if (exportRes.isSuccess) {
                "Detaylı öğrenci karnesi (PDF) hazırlandı."
            } else {
                "PDF oluşturulamadı: ${exportRes.exceptionOrNull()?.localizedMessage ?: "Bilinmeyen hata"}"
            }
            snackbarHostState.showSnackbar(msg)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Sonuçlar ve Raporlar") },
                actions = {
                    if (filteredData.isNotEmpty()) {
                        IconButton(
                            onClick = { exportExcel(filteredData) },
                            enabled = !isExporting,
                            modifier = Modifier.testTag("topbar_export_excel_button")
                        ) {
                            Icon(Icons.Default.TableChart, contentDescription = "Excel (.xlsx) Dışa Aktar")
                        }
                        IconButton(
                            onClick = { exportPdf(filteredData, "TestPlus_Sinav_Karneleri.pdf") },
                            enabled = !isExporting,
                            modifier = Modifier.testTag("topbar_export_pdf_button")
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = "PDF Karne Dışa Aktar")
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Class Summary KPI Banner
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Sınıf Başarı Özeti (${filteredData.size} Öğrenci)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ReportStatPill("Sınıf Ort.", "%.1f".format(classAverageScore), Modifier.weight(1f))
                            ReportStatPill("Başarı Oranı", "%%%.0f".format(classPassRate), Modifier.weight(1f))
                            ReportStatPill(
                                "En Yüksek",
                                "%.1f".format(filteredData.maxOfOrNull { it.score } ?: 0.0),
                                Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Most Missed Questions & Question-Based Success Analysis
            if (questionStats.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = CardDefaults.outlinedCardBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (mostMissedQuestions.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "En Çok Yanlış Yapılan Sorular",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    mostMissedQuestions.forEach { q ->
                                        AssistChip(
                                            onClick = {},
                                            label = {
                                                Text("${q.questionNumber}. Soru (${q.wrongCount} Yanlış • %%${"%.0f".format(q.accuracyPercent)} Doğru)")
                                            }
                                        )
                                    }
                                }
                                HorizontalDivider()
                            }

                            Text(
                                text = "Soru Bazlı Başarı Dağılımı",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            questionStats.take(15).forEach { q ->
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Soru ${q.questionNumber}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${q.correctCount}D / ${q.wrongCount}Y / ${q.emptyCount}B (%%${"%.0f".format(q.accuracyPercent)})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { (q.accuracyPercent / 100.0).toFloat().coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (topicStats.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = CardDefaults.outlinedCardBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Ders ve Kazanım Başarı Analizi",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            topicStats.forEach { topic ->
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (topic.needsImprovement) "${topic.topicName} • Geliştirilmeli" else topic.topicName,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (topic.needsImprovement) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "${topic.correctCount}D / ${topic.wrongCount}Y / ${topic.emptyCount}B (%%${"%.0f".format(topic.accuracyPercent)})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { (topic.accuracyPercent / 100.0).toFloat().coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = if (topic.needsImprovement) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Firebase Backup & Sync Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Yerel Kayıt & Firebase Bulut Yedekleme",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (userId == OFFLINE_USER_ID) {
                                "Şu an çevrimdışı moddasınız (${localResults.size} yerel kayıt). Buluta yedeklemek için Google ile bağlanın."
                            } else {
                                "Toplam ${localResults.size} yerel kayıt ($unsyncedCount yedeklenmemiş). İnternet varken Firebase'e yedekleyebilirsiniz."
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (userId == OFFLINE_USER_ID && onConnectGoogle != null) {
                            Button(
                                onClick = onConnectGoogle,
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("Bulut Yedekleme İçin Google'a Bağlan")
                            }
                        } else {
                            Button(
                                onClick = {
                                    scope.launch {
                                        isSyncing = true
                                        syncMessage = null
                                        val res = syncManager.syncLocalToCloud(userId)
                                        isSyncing = false
                                        syncMessage = res.fold(
                                            onSuccess = { s ->
                                                "Yedeklendi: ${s.syncedExams} sınav, ${s.syncedStudents} öğrenci, ${s.syncedResults} sonuç."
                                            },
                                            onFailure = { e ->
                                                "Yedekleme başarısız: ${e.localizedMessage}"
                                            }
                                        )
                                    }
                                },
                                enabled = !isSyncing,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("sync_to_cloud_button")
                            ) {
                                if (isSyncing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(imageVector = Icons.Default.CloudSync, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Yerel Verileri Firebase'e Yedekle")
                                }
                            }
                        }
                        if (syncMessage != null) {
                            Text(
                                text = syncMessage!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Export Card (Excel .xlsx, PDF Karneler, CSV)
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Excel ve PDF Dışa Aktarma", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        if (isExporting) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { exportExcel(filteredData) },
                                enabled = filteredData.isNotEmpty() && !isExporting,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("export_excel_button")
                            ) {
                                Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Excel (.xlsx)")
                            }

                            FilledTonalButton(
                                onClick = { exportPdf(filteredData, "TestPlus_Sinav_Karneleri.pdf") },
                                enabled = filteredData.isNotEmpty() && !isExporting,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("export_all_pdf_button")
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Karneler (PDF)")
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                val entities = filteredData.map {
                                    ExamResultEntity(
                                        examTitle = it.examTitle,
                                        examDate = it.examDate,
                                        score = it.score,
                                        studentIdentifier = "${it.studentName} (${it.studentNumber})"
                                    )
                                }
                                CsvExporter.exportAndShareResults(context, entities)
                            },
                            enabled = filteredData.isNotEmpty() && !isExporting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("export_csv_button")
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("CSV Olarak Dışa Aktar")
                        }
                    }
                }
            }

            if (examTitles.size > 1) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        examTitles.forEach { title ->
                            FilterChip(
                                selected = selectedExamFilter == title,
                                onClick = { selectedExamFilter = title },
                                label = { Text(title) }
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Öğrenci Bazlı Sonuçlar (${filteredData.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (filteredData.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Assessment,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                            Text(
                                text = "Henüz değerlendirilen sınav sonucu yok.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(filteredData, key = { it.id }) { item ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = CardDefaults.outlinedCardBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.studentName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "No: ${item.studentNumber} • Sınıf: ${item.className} • ${item.bookletType} Kitapçığı • ${item.examTitle}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (item.score >= 50.0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Text(
                                        text = "%.1f Puan".format(item.score),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Doğru: ${item.correctCount} | Yanlış: ${item.incorrectCount} | Boş: ${item.emptyCount} | Net: ${"%.2f".format(item.netScore)} | Başarı: %%${"%.0f".format(item.successPercent)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            OutlinedButton(
                                onClick = {
                                    val safeName = item.studentName.replace(Regex("[^A-Za-z0-9_-]"), "_")
                                    exportPdf(listOf(item), "Karne_${safeName}.pdf")
                                },
                                enabled = !isExporting,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("student_pdf_button_${item.id}")
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Öğrenci Karnesi (PDF)")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportStatPill(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
    }
}
