package com.example.ui.scanner

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.Exam
import com.example.data.ExamResult
import com.example.data.Student
import com.example.data.TestRepository
import com.example.omr.OmrTemplateCatalog
import com.example.utils.AnswerStatus
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamScannerScreen(
    userId: String,
    exams: List<Exam>,
    students: List<Student>,
    results: List<ExamResult> = emptyList(),
    repository: TestRepository,
    viewModel: AiScannerViewModel,
    autoLaunchCameraOnOpen: Boolean = false,
    onAutoLaunchConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsState()

    var selectedExam by remember { mutableStateOf<Exam?>(null) }
    var selectedStudent by remember { mutableStateOf<Student?>(null) }
    var manualAnswers by remember { mutableStateOf("") }
    var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showCameraView by remember { mutableStateOf(false) }
    var autoGradeOnCapture by remember { mutableStateOf(true) }
    var batchModeEnabled by remember { mutableStateOf(true) }
    var engineMode by remember { mutableStateOf(ScanEngineMode.OFFLINE_LOCAL_OMR) }
    var selectedBookletType by remember { mutableStateOf("A") }
    var showErrorCorrectionPanel by remember { mutableStateOf(false) }
    var showQuickAddStudentDialog by remember { mutableStateOf(false) }

    var quickStudentName by remember { mutableStateOf("") }
    var quickStudentNo by remember { mutableStateOf("") }
    var quickStudentClass by remember { mutableStateOf("") }

    var examExpanded by remember { mutableStateOf(false) }
    var studentExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(exams) {
        if (selectedExam == null && exams.isNotEmpty()) {
            selectedExam = exams.first()
        } else if (selectedExam != null) {
            selectedExam = exams.firstOrNull { it.id == selectedExam!!.id } ?: exams.firstOrNull()
        }
    }
    LaunchedEffect(students) {
        if (selectedStudent == null && students.isNotEmpty()) {
            selectedStudent = students.first()
        } else if (selectedStudent != null) {
            selectedStudent = students.firstOrNull { it.id == selectedStudent!!.id } ?: students.firstOrNull()
        }
    }
    LaunchedEffect(uiState) {
        val s = uiState as? ScanUiState.Success
        if (s != null && s.autoMatchedStudent) {
            val matched = students.firstOrNull {
                it.studentNumber == s.result.studentNumber || it.id == s.result.studentId
            }
            if (matched != null) {
                selectedStudent = matched
            }
        }
    }
    LaunchedEffect(autoLaunchCameraOnOpen) {
        if (autoLaunchCameraOnOpen) {
            onAutoLaunchConsumed()
            if (exams.isNotEmpty() && students.isNotEmpty()) {
                viewModel.resetState()
                showCameraView = true
            }
        }
    }

    val gradedCountForExam by remember(results, selectedExam) {
        derivedStateOf {
            val exam = selectedExam ?: return@derivedStateOf 0
            results.filter { it.examId == exam.id || it.examTitle == exam.title }
                .map { "${it.studentNumber}|${it.studentName}" }
                .distinct()
                .size
        }
    }

    fun startGrading(bitmapToGrade: Bitmap?) {
        val exam = selectedExam ?: return
        val student = selectedStudent ?: return
        showErrorCorrectionPanel = false
        viewModel.gradeExamPaper(
            userId = userId,
            exam = exam,
            student = student,
            allStudents = students,
            bitmap = bitmapToGrade,
            manualAnswers = manualAnswers.ifBlank { null },
            preferredBookletType = selectedBookletType,
            engineMode = engineMode,
            repository = repository
        )
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri))
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
            }
            capturedBitmap = bitmap
            if (autoGradeOnCapture && selectedExam != null && selectedStudent != null) {
                startGrading(bitmap)
            }
        }
    }

    if (showCameraView) {
        val batchText = if (batchModeEnabled && students.isNotEmpty()) {
            "Toplu Okuma: $gradedCountForExam/${students.size}"
        } else null

        CameraCaptureView(
            examTitle = selectedExam?.title,
            studentLabel = selectedStudent?.let { "${it.name} (${it.studentNumber})" },
            batchProgressLabel = batchText,
            onImageCaptured = { bitmap ->
                capturedBitmap = bitmap
                showCameraView = false
                if (autoGradeOnCapture && selectedExam != null && selectedStudent != null) {
                    startGrading(bitmap)
                }
            },
            onClose = { showCameraView = false }
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Optik Form Tarayıcı") },
                actions = {
                    if (batchModeEnabled && students.isNotEmpty() && selectedExam != null) {
                        AssistChip(
                            onClick = {},
                            label = { Text("$gradedCountForExam/${students.size} Okundu") },
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (exams.isEmpty() || students.isEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = if (exams.isEmpty()) {
                                "Tarama yapmadan önce Cevap Anahtarı sekmesinden bir sınav ve şablon oluşturun."
                            } else {
                                "Değerlendirme için öğrenci ekleyin (sağdaki + Öğrenci butonunu kullanabilirsiniz)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            // 1. Exam Selection
            ExposedDropdownMenuBox(
                expanded = examExpanded,
                onExpandedChange = { examExpanded = it }
            ) {
                val activeTpl = selectedExam?.let { OmrTemplateCatalog.resolve(it.templateId, it.totalQuestions) }
                OutlinedTextField(
                    value = selectedExam?.let { "${it.title} (${activeTpl?.shortLabel ?: "${it.totalQuestions} Soru"})" }
                        ?: "Sınav Seçin",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("1. Sınav ve Optik Şablon") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = examExpanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .testTag("scanner_exam_dropdown")
                )
                ExposedDropdownMenu(
                    expanded = examExpanded,
                    onDismissRequest = { examExpanded = false }
                ) {
                    exams.forEach { exam ->
                        val tpl = OmrTemplateCatalog.resolve(exam.templateId, exam.totalQuestions)
                        DropdownMenuItem(
                            text = { Text("${exam.title} (${tpl.shortLabel})") },
                            onClick = {
                                selectedExam = exam
                                examExpanded = false
                            }
                        )
                    }
                }
            }

            // 2. Student Selection + Quick Add Student
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ExposedDropdownMenuBox(
                    expanded = studentExpanded,
                    onExpandedChange = { studentExpanded = it },
                    modifier = Modifier.weight(1f)
                ) {
                    OutlinedTextField(
                        value = selectedStudent?.let { "${it.name} (${it.studentNumber} • ${it.className})" }
                            ?: "Öğrenci Seçin",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("2. Öğrenci Bilgisi") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = studentExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .testTag("scanner_student_dropdown")
                    )
                    ExposedDropdownMenu(
                        expanded = studentExpanded,
                        onDismissRequest = { studentExpanded = false }
                    ) {
                        students.forEach { student ->
                            DropdownMenuItem(
                                text = { Text("${student.name} (No: ${student.studentNumber} • ${student.className})") },
                                onClick = {
                                    selectedStudent = student
                                    studentExpanded = false
                                }
                            )
                        }
                    }
                }
                FilledTonalIconButton(
                    onClick = { showQuickAddStudentDialog = true },
                    modifier = Modifier
                        .size(52.dp)
                        .testTag("scanner_quick_add_student_button")
                ) {
                    Icon(Icons.Default.PersonAdd, contentDescription = "Hızlı Öğrenci Ekle")
                }
            }

            // Scanning Engine Mode + Booklet Type Selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ScanEngineMode.entries.forEach { mode ->
                    FilterChip(
                        selected = engineMode == mode,
                        onClick = { engineMode = mode },
                        label = { Text(mode.label) }
                    )
                }
                listOf("A", "B").forEach { booklet ->
                    FilterChip(
                        selected = selectedBookletType == booklet,
                        onClick = { selectedBookletType = booklet },
                        label = { Text("$booklet Kitapçığı") }
                    )
                }
            }

            // Workflow Toggles: Auto-grade & Batch Scanning Mode
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Çekim Sonrası Otomatik Puanla",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Perspektif düzeltme ve A/B/C/D/E okuma hemen başlar",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoGradeOnCapture,
                            onCheckedChange = { autoGradeOnCapture = it },
                            modifier = Modifier.testTag("scanner_autograde_switch")
                        )
                    }
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Toplu Okuma Modu (Seri Tarama)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Onlarca formu tek dokunuşla arka arkaya okutun",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = batchModeEnabled,
                            onCheckedChange = { batchModeEnabled = it },
                            modifier = Modifier.testTag("scanner_batch_switch")
                        )
                    }
                }
            }

            // CameraX & Gallery Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = {
                        viewModel.resetState()
                        showCameraView = true
                    },
                    modifier = Modifier
                        .weight(1.35f)
                        .defaultMinSize(minHeight = 54.dp)
                        .testTag("scanner_open_camerax_button")
                ) {
                    Icon(imageVector = Icons.Default.CameraAlt, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Kameradan Form Tara")
                }
                OutlinedButton(
                    onClick = {
                        viewModel.resetState()
                        imagePickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 54.dp)
                        .testTag("scanner_gallery_button")
                ) {
                    Icon(imageVector = Icons.Default.PhotoLibrary, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Galeri")
                }
            }

            OutlinedTextField(
                value = manualAnswers,
                onValueChange = { manualAnswers = it },
                label = { Text("İsteğe Bağlı Manuel Cevap (Örn: 1-A, 2-B, 3-C...)") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scanner_manual_answers_input")
            )

            // Preview card showing either Rectified Form + Bubble Overlays or Raw Captured Photo
            val successState = uiState as? ScanUiState.Success
            val previewBitmap = successState?.rectifiedBitmap ?: capturedBitmap
            if (previewBitmap != null) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    border = CardDefaults.outlinedCardBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (successState != null) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            ) {
                                AssistChip(
                                    onClick = {},
                                    label = {
                                        Text(
                                            if (successState.usedOfflineEngine) "İnternetsiz Yerel OMR"
                                            else "Gemini AI + Yerel OMR"
                                        )
                                    }
                                )
                                AssistChip(
                                    onClick = {},
                                    label = {
                                        Text(
                                            if (successState.perspectiveApplied) "Perspektif Düzeltildi"
                                            else "Otomatik Kırpıldı"
                                        )
                                    }
                                )
                                if (successState.lowLightEnhanced) {
                                    AssistChip(
                                        onClick = {},
                                        label = { Text("Düşük Işık İyileştirildi") }
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(if (successState?.rectifiedBitmap != null) 1000f / 1400f else 1.25f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = previewBitmap.asImageBitmap(),
                                contentDescription = "Optik Form Önizlemesi",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (successState != null && successState.bubbleOverlays.isNotEmpty() && successState.rectifiedBitmap != null) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    successState.bubbleOverlays.forEach { b ->
                                        if (b.isSelected || b.isDoubleMarked) {
                                            val color = if (b.isDoubleMarked) Color(0xFFF59E0B) else Color(0xFF22C55E)
                                            val cx = b.normX * size.width
                                            val cy = b.normY * size.height
                                            drawCircle(
                                                color = color.copy(alpha = 0.25f),
                                                radius = 8.dp.toPx(),
                                                center = Offset(cx, cy)
                                            )
                                            drawCircle(
                                                color = color,
                                                radius = 8.dp.toPx(),
                                                center = Offset(cx, cy),
                                                style = Stroke(width = 1.8.dp.toPx())
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.resetState()
                                    showCameraView = true
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(imageVector = Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Yeniden Çek")
                            }
                            TextButton(
                                onClick = {
                                    capturedBitmap = null
                                    showErrorCorrectionPanel = false
                                    viewModel.resetState()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(imageVector = Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Temizle")
                            }
                        }
                    }
                }
            }

            when (val state = uiState) {
                is ScanUiState.Scanning -> {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = state.stageMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                is ScanUiState.Success -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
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
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Değerlendirme Tamamlandı",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Text(
                                text = "${state.result.studentName} (No: ${state.result.studentNumber}) • ${state.detectedBookletType} Kitapçığı",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )

                            if (state.autoMatchedStudent) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "Öğrenci formdaki 4 haneli numaradan otomatik eşleştirildi",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            // KPI Grid: Puan, Net, Başarı %, Doğru/Yanlış/Boş
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ResultKpiPill("Puan", "%.1f".format(state.result.score), Modifier.weight(1f))
                                ResultKpiPill("Net", "%.2f".format(state.result.netScore), Modifier.weight(1f))
                                ResultKpiPill("Başarı", "%%%.0f".format(state.successPercentage), Modifier.weight(1f))
                            }

                            Text(
                                text = "Doğru: ${state.result.correctCount}  •  Yanlış: ${state.result.incorrectCount}  •  Boş: ${state.result.emptyCount}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )

                            if (state.topicStats.isNotEmpty()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "Ders / Kazanım Bazlı Analiz",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        state.topicStats.forEach { topic ->
                                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(
                                                        text = if (topic.needsImprovement) "${topic.topicName} (Tekrar Önerilir)" else topic.topicName,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = if (topic.needsImprovement) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                                    )
                                                    Text(
                                                        text = "${topic.correctCount}/${topic.questionCount} (%%${"%.0f".format(topic.accuracyPercent)})",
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

                            if (state.doubleMarkedCount > 0) {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Text(
                                            text = "${state.doubleMarkedCount} soruda çift işaretleme algılandı (*). Hata Düzeltme ile kontrol edebilirsiniz.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }

                            // Toggle Error Correction Screen / Panel
                            OutlinedButton(
                                onClick = { showErrorCorrectionPanel = !showErrorCorrectionPanel },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("scanner_error_correction_toggle")
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (showErrorCorrectionPanel) "Hata Düzeltme Panelini Gizle"
                                    else "Hata Düzeltme / Cevapları Düzenle"
                                )
                            }

                            if (showErrorCorrectionPanel) {
                                val examTpl = OmrTemplateCatalog.resolve(
                                    state.examSnapshot?.templateId,
                                    state.examSnapshot?.totalQuestions ?: state.evaluations.size
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Hata Düzeltme Ekranı (Yanlış okunan baloncuğu dokunarak düzeltin)",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        state.evaluations.forEachIndexed { idx, eval ->
                                            val statusColor = when (eval.status) {
                                                AnswerStatus.CORRECT -> Color(0xFF15803D)
                                                AnswerStatus.INCORRECT -> Color(0xFFB91C1C)
                                                AnswerStatus.EMPTY -> Color(0xFF64748B)
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.width(74.dp)) {
                                                    Text(
                                                        text = "${eval.questionNumber}. (Anahtar: ${eval.correctAnswer})",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = statusColor,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    (examTpl.optionLabels + "-").forEach { choice ->
                                                        val isChosen = eval.studentAnswer == choice
                                                        Box(
                                                            modifier = Modifier
                                                                .size(30.dp)
                                                                .clip(CircleShape)
                                                                .background(
                                                                    if (isChosen) MaterialTheme.colorScheme.primary
                                                                    else MaterialTheme.colorScheme.surfaceVariant
                                                                )
                                                                .clickable {
                                                                    viewModel.updateAnswerFromErrorCorrection(
                                                                        userId = userId,
                                                                        questionIndexZeroBased = idx,
                                                                        newAnswer = choice,
                                                                        repository = repository
                                                                    )
                                                                },
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Text(
                                                                text = if (choice == "-") "Boş" else choice,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.Bold,
                                                                color = if (isChosen) MaterialTheme.colorScheme.onPrimary
                                                                else MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (students.size > 1) {
                                Button(
                                    onClick = {
                                        val currentIndex = students.indexOfFirst { it.id == selectedStudent?.id }
                                        val nextIndex = if (currentIndex >= 0) (currentIndex + 1) % students.size else 0
                                        selectedStudent = students[nextIndex]
                                        capturedBitmap = null
                                        manualAnswers = ""
                                        showErrorCorrectionPanel = false
                                        viewModel.resetState()
                                        showCameraView = true
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 50.dp)
                                        .testTag("scanner_next_student_button")
                                ) {
                                    Text("Kaydet & Sonraki Öğrenciyi Tara")
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(imageVector = Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                                }
                            }
                        }
                    }
                }

                is ScanUiState.Error -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Hata: ${state.message}",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                else -> {}
            }

            Button(
                onClick = { startGrading(capturedBitmap) },
                enabled = selectedExam != null &&
                    selectedStudent != null &&
                    (capturedBitmap != null || manualAnswers.isNotBlank()) &&
                    uiState !is ScanUiState.Scanning,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("scanner_grade_button")
            ) {
                Text(
                    text = "Sınav Kağıdını Değerlendir",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }

    if (showQuickAddStudentDialog) {
        AlertDialog(
            onDismissRequest = { showQuickAddStudentDialog = false },
            title = { Text("Hızlı Öğrenci Ekle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = quickStudentName,
                        onValueChange = { quickStudentName = it },
                        label = { Text("Ad Soyad") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = quickStudentNo,
                        onValueChange = { quickStudentNo = it },
                        label = { Text("Öğrenci Numarası") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = quickStudentClass,
                        onValueChange = { quickStudentClass = it },
                        label = { Text("Sınıf / Şube (örn. 11-A)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (quickStudentName.isNotBlank() && quickStudentNo.isNotBlank()) {
                            scope.launch {
                                val res = repository.addStudent(
                                    userId,
                                    Student(
                                        name = quickStudentName.trim(),
                                        studentNumber = quickStudentNo.trim(),
                                        className = quickStudentClass.trim().ifBlank { "-" }
                                    )
                                )
                                res.getOrNull()?.let { selectedStudent = it }
                                quickStudentName = ""
                                quickStudentNo = ""
                                quickStudentClass = ""
                                showQuickAddStudentDialog = false
                            }
                        }
                    }
                ) {
                    Text("Ekle ve Seç")
                }
            },
            dismissButton = {
                TextButton(onClick = { showQuickAddStudentDialog = false }) {
                    Text("İptal")
                }
            }
        )
    }
}

@Composable
private fun ResultKpiPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
