package com.example.ui.templates

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.omr.OmrFormLayout
import com.example.omr.OmrTemplate
import com.example.omr.OmrTemplateCatalog
import com.example.utils.PdfOpticalFormGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpticalFormsScreen(
    onBack: (() -> Unit)? = null,
    selectedTemplateId: String = OmrTemplateCatalog.defaultTemplate.id,
    onTemplateSelected: ((OmrTemplate) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    if (onBack != null) {
        BackHandler { onBack() }
    }

    var activeTemplate by remember(selectedTemplateId) {
        mutableStateOf(OmrTemplateCatalog.findById(selectedTemplateId) ?: OmrTemplateCatalog.defaultTemplate)
    }
    var isGenerating by remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Optik Form Şablonları") },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("forms_back_button")) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Geri"
                            )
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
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
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Canlı Şablon Önizleme: ${activeTemplate.displayName}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "4 köşe hizalama kareli A4 optik cevap kağıdı. Yazdırıp doğrudan kamerayla taratabilirsiniz.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // A4 Optical Form Mini Preview Canvas
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            OpticalFormPreviewCanvas(
                                template = activeTemplate,
                                modifier = Modifier
                                    .width(210.dp)
                                    .aspectRatio(595f / 842f)
                                    .background(Color.White, RoundedCornerShape(8.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                            )
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    isGenerating = true
                                    val result = withContext(Dispatchers.IO) {
                                        PdfOpticalFormGenerator.exportAndShareOpticalForm(context, activeTemplate)
                                    }
                                    isGenerating = false
                                    val msg = if (result.isSuccess) {
                                        "${activeTemplate.shortLabel} PDF optik formu oluşturuldu."
                                    } else {
                                        "PDF oluşturulamadı: ${result.exceptionOrNull()?.localizedMessage}"
                                    }
                                    snackbarHostState.showSnackbar(msg)
                                }
                            },
                            enabled = !isGenerating,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 50.dp)
                                .testTag("generate_optical_form_pdf_button")
                        ) {
                            if (isGenerating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(imageVector = Icons.Default.Print, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Seçili Formu PDF Oluştur / Yazdır")
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Kullanılabilir Form Düzenleri (${OmrTemplateCatalog.templates.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            items(OmrTemplateCatalog.templates, key = { it.id }) { template ->
                val isSelected = template.id == activeTemplate.id
                Card(
                    onClick = {
                        activeTemplate = template
                        onTemplateSelected?.invoke(template)
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                    ),
                    border = if (isSelected) {
                        androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                    } else {
                        CardDefaults.outlinedCardBorder()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("template_card_${template.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = template.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${template.columns} Sütun • ${template.questionCount} Soru • ${template.optionsCount} Şık",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = template.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Seçili Şablon",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OpticalFormPreviewCanvas(
    template: OmrTemplate,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // 4 Corner Registration Marks
        val cx = OmrFormLayout.CORNER_INSET_X_RATIO * w
        val cy = OmrFormLayout.CORNER_INSET_Y_RATIO * h
        val markSize = (w * 0.036f).coerceAtLeast(4f)
        listOf(
            Offset(cx, cy),
            Offset(w - cx, cy),
            Offset(w - cx, h - cy),
            Offset(cx, h - cy)
        ).forEach { pt ->
            drawRect(
                color = Color.Black,
                topLeft = Offset(pt.x - markSize / 2f, pt.y - markSize / 2f),
                size = Size(markSize, markSize)
            )
        }

        // Header wireframe
        drawRect(
            color = Color(0xFF94A3B8),
            topLeft = Offset(w * 0.08f, h * 0.048f),
            size = Size(w * 0.84f, h * 0.067f),
            style = Stroke(width = 1.0f)
        )
        drawLine(
            color = Color(0xFF1E3A8A),
            start = Offset(w * 0.11f, h * 0.075f),
            end = Offset(w * 0.55f, h * 0.075f),
            strokeWidth = 2.5f
        )

        // Student Number & Booklet A/B boxes
        drawRect(
            color = Color(0xFF94A3B8),
            topLeft = Offset(w * 0.08f, h * 0.122f),
            size = Size(w * 0.36f, h * 0.160f),
            style = Stroke(width = 0.9f)
        )
        drawRect(
            color = Color(0xFF94A3B8),
            topLeft = Offset(w * 0.48f, h * 0.122f),
            size = Size(w * 0.44f, h * 0.160f),
            style = Stroke(width = 0.9f)
        )
        OmrFormLayout.studentNoColRatios.forEach { colX ->
            for (d in 0..9) {
                val cy = OmrFormLayout.STUDENT_NO_TOP_RATIO + d * OmrFormLayout.STUDENT_NO_ROW_STEP
                drawCircle(
                    color = Color(0xFF475569),
                    radius = (OmrFormLayout.STUDENT_NO_RADIUS_RATIO * w).coerceAtLeast(1.2f),
                    center = Offset(colX * w, cy * h),
                    style = Stroke(width = 0.6f)
                )
            }
        }
        OmrFormLayout.bookletOptionXRatios.forEach { (_, xRatio) ->
            drawCircle(
                color = Color(0xFF1E3A8A),
                radius = (OmrFormLayout.BOOKLET_RADIUS_RATIO * w).coerceAtLeast(2.2f),
                center = Offset(xRatio * w, OmrFormLayout.BOOKLET_Y_RATIO * h),
                style = Stroke(width = 1.0f)
            )
        }

        // Bubble grid matching exact OmrFormLayout
        val bubbles = OmrFormLayout.computeBubbleCenters(template)
        bubbles.forEach { b ->
            drawCircle(
                color = Color(0xFF334155),
                radius = (b.radiusRatio * w).coerceAtLeast(1.6f),
                center = Offset(b.xRatio * w, b.yRatio * h),
                style = Stroke(width = 0.8f)
            )
        }
    }
}
