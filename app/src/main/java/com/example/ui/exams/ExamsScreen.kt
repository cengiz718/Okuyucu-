package com.example.ui.exams

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.Exam
import com.example.data.TestRepository
import com.example.omr.NetPenaltyRule
import com.example.omr.OmrBubbleReader
import com.example.omr.OmrPerspectiveProcessor
import com.example.omr.OmrTemplate
import com.example.omr.OmrTemplateCatalog
import com.example.ui.scanner.CameraCaptureView
import com.example.utils.formatNumberedAnswerKey
import com.example.utils.parseAnswerTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamsScreen(
    userId: String,
    exams: List<Exam>,
    repository: TestRepository,
    onOpenTemplates: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showEditorDialog by remember { mutableStateOf(false) }
    var editingExamId by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var selectedTemplate by remember { mutableStateOf(OmrTemplateCatalog.defaultTemplate) }
    var selectedPenaltyRule by remember { mutableStateOf(NetPenaltyRule.FOUR_WRONG_ONE_RIGHT) }
    var answerList by remember {
        mutableStateOf(List(OmrTemplateCatalog.defaultTemplate.questionCount) { idx ->
            listOf("A", "B", "C", "D", "E")[idx % 5]
        })
    }
    var rawKeyText by remember { mutableStateOf("") }
    var rawKeyBText by remember { mutableStateOf("") }
    var topicMappingText by remember { mutableStateOf("") }
    var showCameraForKey by remember { mutableStateOf(false) }
    var isReadingKeyPhoto by remember { mutableStateOf(false) }

    fun openNewExamEditor() {
        editingExamId = null
        title = ""
        subject = ""
        selectedTemplate = OmrTemplateCatalog.defaultTemplate
        selectedPenaltyRule = NetPenaltyRule.FOUR_WRONG_ONE_RIGHT
        val defaults = List(selectedTemplate.questionCount) { idx ->
            selectedTemplate.optionLabels[idx % selectedTemplate.optionsCount]
        }
        answerList = defaults
        rawKeyText = formatNumberedAnswerKey(defaults.joinToString(","))
        rawKeyBText = ""
        topicMappingText = ""
        showEditorDialog = true
    }

    fun openEditExam(exam: Exam) {
        editingExamId = exam.id
        title = exam.title
        subject = exam.subject
        selectedTemplate = OmrTemplateCatalog.resolve(exam.templateId, exam.totalQuestions)
        selectedPenaltyRule = NetPenaltyRule.fromDivisor(exam.wrongPenaltyDivisor)
        val parsed = parseAnswerTokens(exam.answerKey)
        val normalized = List(selectedTemplate.questionCount) { idx ->
            parsed.getOrElse(idx) { "-" }.take(1).ifBlank { "-" }
        }
        answerList = normalized
        rawKeyText = formatNumberedAnswerKey(normalized.joinToString(","))
        rawKeyBText = if (exam.answerKeyB.isNotBlank()) formatNumberedAnswerKey(exam.answerKeyB) else ""
        topicMappingText = exam.topicMapping
        showEditorDialog = true
    }

    fun applyTemplateChange(template: OmrTemplate) {
        selectedTemplate = template
        val updated = List(template.questionCount) { idx ->
            val prev = answerList.getOrNull(idx)
            if (prev != null && prev in template.optionLabels) prev
            else template.optionLabels[idx % template.optionsCount]
        }
        answerList = updated
        rawKeyText = formatNumberedAnswerKey(updated.joinToString(","))
    }

    fun decodeKeyFromBitmap(bitmap: Bitmap) {
        scope.launch {
            isReadingKeyPhoto = true
            val read = withContext(Dispatchers.Default) {
                val rect = OmrPerspectiveProcessor.rectifyOpticalForm(bitmap)
                OmrBubbleReader.readOpticalForm(rect.bitmap, selectedTemplate, selectedTemplate.questionCount)
            }
            isReadingKeyPhoto = false
            val cleaned = List(selectedTemplate.questionCount) { idx ->
                val ans = read.answers.getOrElse(idx) { "-" }
                if (ans in selectedTemplate.optionLabels) ans else "-"
            }
            answerList = cleaned
            rawKeyText = formatNumberedAnswerKey(cleaned.joinToString(","))
            snackbarHostState.showSnackbar("Cevap anahtarı fotoğraftan okundu (${read.detectedCount} soru).")
        }
    }

    val keyGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri))
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
            }
            decodeKeyFromBitmap(bitmap)
        }
    }

    if (showCameraForKey) {
        CameraCaptureView(
            examTitle = "Cevap Anahtarı Okutma",
            studentLabel = selectedTemplate.shortLabel,
            onImageCaptured = { bmp ->
                showCameraForKey = false
                decodeKeyFromBitmap(bmp)
            },
            onClose = { showCameraForKey = false }
        )
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Cevap Anahtarı & Sınavlar") },
                actions = {
                    if (onOpenTemplates != null) {
                        TextButton(onClick = onOpenTemplates) {
                            Text("Şablonlar")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { openNewExamEditor() },
                containerColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("add_exam_fab")
            ) {
                Icon(imageVector = Icons.Default.Add, contentDescription = "Sınav ve Cevap Anahtarı Ekle")
            }
        }
    ) { padding ->
        if (exams.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Description,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                    Text(
                        text = "Henüz kayıtlı sınav veya cevap anahtarı yok.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { openNewExamEditor() },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("İlk Sınavı ve Cevap Anahtarını Oluştur")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(
                        text = "Geçmiş Sınavlar ve Cevap Anahtarları (${exams.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                items(exams, key = { it.id }) { exam ->
                    val tpl = OmrTemplateCatalog.resolve(exam.templateId, exam.totalQuestions)
                    val rule = NetPenaltyRule.fromDivisor(exam.wrongPenaltyDivisor)
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = CardDefaults.outlinedCardBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Description,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = exam.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${exam.subject.ifBlank { "Genel" }} • ${tpl.shortLabel} • ${rule.shortLabel}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { openEditExam(exam) }) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Cevap Anahtarını Düzenle",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        repository.deleteExam(userId, exam.id)
                                    }
                                }) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Sınavı Sil",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }

                            HorizontalDivider()

                            Text(
                                text = "A Kitapçığı Cevap Anahtarı:",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = formatNumberedAnswerKey(exam.answerKey),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (exam.answerKeyB.isNotBlank()) {
                                Text(
                                    text = "B Kitapçığı: ${formatNumberedAnswerKey(exam.answerKeyB)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            if (exam.topicMapping.isNotBlank()) {
                                Text(
                                    text = "Kazanımlar: ${exam.topicMapping}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showEditorDialog) {
            AlertDialog(
                onDismissRequest = { showEditorDialog = false },
                title = {
                    Text(
                        if (editingExamId == null) "Yeni Sınav & Cevap Anahtarı" else "Cevap Anahtarını Düzenle"
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Sınav Adı (örn. Matematik Deneme 1)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = subject,
                            onValueChange = { subject = it },
                            label = { Text("Ders (örn. Matematik)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = "Optik Form Şablonu Seçin",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OmrTemplateCatalog.templates.forEach { tpl ->
                                FilterChip(
                                    selected = selectedTemplate.id == tpl.id,
                                    onClick = { applyTemplateChange(tpl) },
                                    label = { Text(tpl.shortLabel) }
                                )
                            }
                        }

                        Text(
                            text = "Net Hesaplama Kuralı",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            NetPenaltyRule.entries.forEach { rule ->
                                FilterChip(
                                    selected = selectedPenaltyRule == rule,
                                    onClick = { selectedPenaltyRule = rule },
                                    label = { Text(rule.shortLabel) }
                                )
                            }
                        }

                        // Scan answer key from photo / CameraX
                        Text(
                            text = "Fotoğraftan Cevap Anahtarı Okut",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { showCameraForKey = true },
                                enabled = !isReadingKeyPhoto,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Kameradan Okut", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    keyGalleryLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                enabled = !isReadingKeyPhoto,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Galeriden Seç", maxLines = 1)
                            }
                        }
                        if (isReadingKeyPhoto) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }

                        OutlinedTextField(
                            value = rawKeyText,
                            onValueChange = { input ->
                                rawKeyText = input
                                val parsed = parseAnswerTokens(input)
                                if (parsed.isNotEmpty()) {
                                    answerList = List(selectedTemplate.questionCount) { idx ->
                                        parsed.getOrElse(idx) { "-" }.take(1)
                                    }
                                }
                            },
                            label = { Text("A Kitapçığı Elle Giriş (1-A, 2-C, 3-B...)") },
                            supportingText = { Text("İster aşağıdan şıklara dokunun, ister 1-A, 2-C formatında yazın.") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = rawKeyBText,
                            onValueChange = { rawKeyBText = it },
                            label = { Text("B Kitapçığı Cevap Anahtarı (İsteğe Bağlı)") },
                            supportingText = { Text("Farklı B kitapçığı varsa 1-B, 2-D... formatında girin.") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = topicMappingText,
                            onValueChange = { topicMappingText = it },
                            label = { Text("Ders / Kazanım Eşleştirme (İsteğe Bağlı)") },
                            placeholder = { Text("1-10: Matematik - Sayılar, 11-20: Fen - Kuvvet") },
                            supportingText = { Text("Soru aralıklarını ders/konu ile eşleştirin; karnede başarı analizi çıkar.") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = "Hızlı Şık İşaretleme (${selectedTemplate.questionCount} Soru)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            answerList.forEachIndexed { qIdx, currentAns ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${qIdx + 1}.",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.width(28.dp)
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        selectedTemplate.optionLabels.forEach { opt ->
                                            val isSelected = currentAns.equals(opt, ignoreCase = true)
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isSelected) MaterialTheme.colorScheme.primary
                                                        else MaterialTheme.colorScheme.surfaceVariant
                                                    )
                                                    .clickable {
                                                        val updated = answerList.toMutableList()
                                                        updated[qIdx] = opt
                                                        answerList = updated
                                                        rawKeyText = formatNumberedAnswerKey(updated.joinToString(","))
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = opt,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (title.isNotBlank()) {
                                scope.launch {
                                    val normalizedKey = answerList.joinToString(",")
                                    val parsedB = parseAnswerTokens(rawKeyBText)
                                    val normalizedKeyB = if (parsedB.isNotEmpty()) {
                                        List(selectedTemplate.questionCount) { idx ->
                                            parsedB.getOrElse(idx) { "-" }.take(1).ifBlank { "-" }
                                        }.joinToString(",")
                                    } else {
                                        ""
                                    }
                                    val newExam = Exam(
                                        id = editingExamId.orEmpty(),
                                        title = title.trim(),
                                        subject = subject.trim().ifBlank { "Genel" },
                                        totalQuestions = selectedTemplate.questionCount,
                                        answerKey = normalizedKey,
                                        answerKeyB = normalizedKeyB,
                                        topicMapping = topicMappingText.trim(),
                                        templateId = selectedTemplate.id,
                                        wrongPenaltyDivisor = selectedPenaltyRule.divisor
                                    )
                                    repository.addExam(userId, newExam)
                                    showEditorDialog = false
                                }
                            }
                        }
                    ) {
                        Text("Kaydet")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showEditorDialog = false }) {
                        Text("İptal")
                    }
                }
            )
        }
    }
}
