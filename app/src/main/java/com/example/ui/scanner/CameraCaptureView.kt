package com.example.ui.scanner

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.omr.LiveAlignmentAnalysis
import com.example.omr.OmrPerspectiveProcessor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val TAG = "CameraCaptureView"

private enum class ScanLightingState {
    ANALYZING,
    LOW_LIGHT,
    ALIGNED_READY,
    NEEDS_ALIGNMENT
}

@Composable
fun CameraCaptureView(
    examTitle: String? = null,
    studentLabel: String? = null,
    batchProgressLabel: String? = null,
    onImageCaptured: (Bitmap) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    BackHandler { onClose() }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (!hasCameraPermission) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .systemBarsPadding()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.widthIn(max = 420.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
                Text(
                    text = "Kamera İzni Gerekli",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Test Plus, optik sınav kağıtlarını doğrudan cihaz kamerasıyla taramak için kamera erişimine ihtiyaç duyar.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("grant_camera_permission_button")
                ) {
                    Text("Kamera İzni Ver")
                }
                TextButton(
                    onClick = onClose,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("cancel_camera_permission_button")
                ) {
                    Text("İptal")
                }
            }
        }
        return
    }

    var camera by remember { mutableStateOf<Camera?>(null) }
    var isTorchEnabled by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var autoCaptureEnabled by remember { mutableStateOf(true) }
    var alignedSteadySteps by remember { mutableStateOf(0) }
    var liveAnalysis by remember { mutableStateOf<LiveAlignmentAnalysis?>(null) }
    var captureError by remember { mutableStateOf<String?>(null) }

    val isFormDetected = liveAnalysis?.isAligned == true
    val lightingState = when {
        liveAnalysis == null -> ScanLightingState.ANALYZING
        liveAnalysis!!.isLowLight -> ScanLightingState.LOW_LIGHT
        isFormDetected -> ScanLightingState.ALIGNED_READY
        else -> ScanLightingState.NEEDS_ALIGNMENT
    }

    // Smooth scaling animation highlighting the document boundaries when the OMR form is detected
    val viewfinderBoundaryScale by animateFloatAsState(
        targetValue = if (isFormDetected) 1.035f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "viewfinderScaleAnimation"
    )
    val boundaryGlowAlpha by animateFloatAsState(
        targetValue = if (isFormDetected) 0.32f else 0.0f,
        animationSpec = tween(durationMillis = 280),
        label = "boundaryGlowAlpha"
    )
    val autoCaptureProgress by animateFloatAsState(
        targetValue = if (autoCaptureEnabled && isFormDetected) (alignedSteadySteps / 3f).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "autoCaptureProgress"
    )

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build()
    }

    val imageAnalysis = remember {
        ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
    }

    fun triggerCapture() {
        if (isCapturing) return
        isCapturing = true
        captureError = null
        alignedSteadySteps = 0

        playCaptureFeedback(context)

        imageCapture.takePicture(
            mainExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val rotatedBitmap = imageProxyToOrientedBitmap(image)
                        isCapturing = false
                        camera?.cameraControl?.enableTorch(false)
                        onImageCaptured(rotatedBitmap)
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to decode captured ImageProxy", e)
                        isCapturing = false
                        captureError = "Görüntü işlenemedi: ${e.localizedMessage}"
                    } finally {
                        image.close()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Photo capture failed: ${exception.message}", exception)
                    isCapturing = false
                    captureError = "Fotoğraf çekilemedi: ${exception.localizedMessage}"
                }
            }
        )
    }

    DisposableEffect(Unit) {
        var lastAnalysisTime = 0L
        imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
            val now = System.currentTimeMillis()
            if (now - lastAnalysisTime >= 300L) {
                lastAnalysisTime = now
                val result = runCatching { OmrPerspectiveProcessor.analyzeCameraFrame(imageProxy) }
                    .onFailure { error -> Log.w(TAG, "Live camera analysis failed; skipping frame", error) }
                    .getOrNull()
                if (result != null) mainExecutor.execute {
                    liveAnalysis = result
                    if (autoCaptureEnabled && !isCapturing && result.isAligned) {
                        alignedSteadySteps = (alignedSteadySteps + 1).coerceAtMost(3)
                        if (alignedSteadySteps >= 3) {
                            triggerCapture()
                        }
                    } else if (!result.isAligned) {
                        alignedSteadySteps = 0
                    }
                }
            }
            imageProxy.close()
        }

        onDispose {
            imageAnalysis.clearAnalyzer()
            analysisExecutor.shutdownNow()
            runCatching {
                ProcessCameraProvider.getInstance(context).get(1, TimeUnit.SECONDS).unbindAll()
            }
        }
    }

    val frameColor by animateColorAsState(
        targetValue = when (lightingState) {
            ScanLightingState.ALIGNED_READY -> Color(0xFF22C55E)
            ScanLightingState.NEEDS_ALIGNMENT -> Color(0xFF38BDF8)
            ScanLightingState.LOW_LIGHT -> Color(0xFFF59E0B)
            ScanLightingState.ANALYZING -> Color.White
        },
        label = "omrFrameColor"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    // COMPATIBLE avoids SurfaceView rendering problems seen on some
                    // Android 14/15/16 devices and keeps the Compose overlay reliable.
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    try {
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

                        cameraProvider.unbindAll()
                        val boundCamera = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            cameraSelector,
                            preview,
                            imageCapture,
                            imageAnalysis
                        )
                        camera = boundCamera

                        previewView.setOnTouchListener { view, event ->
                            if (event.action == MotionEvent.ACTION_UP) {
                                val factory = previewView.meteringPointFactory
                                val point = factory.createPoint(event.x, event.y)
                                val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF)
                                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                    .build()
                                boundCamera.cameraControl.startFocusAndMetering(action)
                                view.performClick()
                            }
                            true
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "CameraX provider/binding failed", e)
                        captureError = "Kamera başlatılamadı. Kamera başka bir uygulama tarafından kullanılıyor olabilir."
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            },
            modifier = Modifier.fillMaxSize()
        )

        // Live OMR Viewfinder with Smooth Scaling Boundary Animation, Corner Polygon & Bubble Highlights
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        ) {
            val baseInset = size.width * 0.08f
            val baseWidth = size.width - (baseInset * 2f)
            val baseHeight = minOf(size.height * 0.62f, baseWidth * 1.414f)
            val centerX = size.width / 2f
            val centerY = size.height / 2f

            // Apply smooth scaling animation to the viewfinder boundary frame when OMR form is detected
            val frameWidth = baseWidth * viewfinderBoundaryScale
            val frameHeight = baseHeight * viewfinderBoundaryScale
            val frameLeft = centerX - frameWidth / 2f
            val frameTop = centerY - frameHeight / 2f

            // Dim outside A4 target window
            drawRect(color = Color.Black.copy(alpha = 0.48f))
            drawRoundRect(
                color = Color.Transparent,
                topLeft = Offset(frameLeft, frameTop),
                size = Size(frameWidth, frameHeight),
                cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                blendMode = BlendMode.Clear
            )

            // Highlighted boundary halo when OMR document is locked
            if (boundaryGlowAlpha > 0.01f) {
                drawRoundRect(
                    color = Color(0xFF22C55E).copy(alpha = boundaryGlowAlpha),
                    topLeft = Offset(frameLeft - 3.dp.toPx(), frameTop - 3.dp.toPx()),
                    size = Size(frameWidth + 6.dp.toPx(), frameHeight + 6.dp.toPx()),
                    cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                    style = Stroke(width = 6.dp.toPx())
                )
            }

            // Detected 4-corner perspective polygon
            val corners = liveAnalysis?.detectedCornersNormalized.orEmpty()
            if (corners.size == 4) {
                val mapped = corners.map { pt ->
                    Offset(frameLeft + pt.x * frameWidth, frameTop + pt.y * frameHeight)
                }
                val polyPath = Path().apply {
                    moveTo(mapped[0].x, mapped[0].y)
                    lineTo(mapped[1].x, mapped[1].y)
                    lineTo(mapped[2].x, mapped[2].y)
                    lineTo(mapped[3].x, mapped[3].y)
                    close()
                }
                drawPath(
                    path = polyPath,
                    color = if (isFormDetected) Color(0xFF22C55E).copy(alpha = 0.85f)
                    else Color(0xFF38BDF8).copy(alpha = 0.65f),
                    style = Stroke(width = 2.5.dp.toPx())
                )
                mapped.forEach { cornerPt ->
                    drawCircle(
                        color = Color(0xFF22C55E),
                        radius = 6.5.dp.toPx(),
                        center = cornerPt
                    )
                }
            }

            // Real-time detected OMR bubble highlights
            liveAnalysis?.bubbleCandidatesNormalized.orEmpty().forEach { normalizedPos ->
                val cx = frameLeft + normalizedPos.x * frameWidth
                val cy = frameTop + normalizedPos.y * frameHeight
                drawCircle(
                    color = Color(0xFF22C55E).copy(alpha = 0.25f),
                    radius = 8.dp.toPx(),
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = Color(0xFF4ADE80),
                    radius = 8.dp.toPx(),
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }

            // Guide border & animated L-shaped corner markers
            drawRoundRect(
                color = frameColor.copy(alpha = if (isFormDetected) 0.85f else 0.45f),
                topLeft = Offset(frameLeft, frameTop),
                size = Size(frameWidth, frameHeight),
                cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                style = Stroke(width = if (isFormDetected) 2.5.dp.toPx() else 1.5.dp.toPx())
            )

            val cornerLen = (if (isFormDetected) 34.dp else 28.dp).toPx()
            val strokeW = (if (isFormDetected) 5.dp else 4.dp).toPx()
            val right = frameLeft + frameWidth
            val bottom = frameTop + frameHeight

            drawLine(frameColor, Offset(frameLeft, frameTop), Offset(frameLeft + cornerLen, frameTop), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(frameLeft, frameTop), Offset(frameLeft, frameTop + cornerLen), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(right - cornerLen, frameTop), Offset(right, frameTop), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(right, frameTop), Offset(right, frameTop + cornerLen), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(frameLeft, bottom), Offset(frameLeft + cornerLen, bottom), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(frameLeft, bottom - cornerLen), Offset(frameLeft, bottom), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(right - cornerLen, bottom), Offset(right, bottom), strokeW, StrokeCap.Round)
            drawLine(frameColor, Offset(right, bottom - cornerLen), Offset(right, bottom), strokeW, StrokeCap.Round)
        }

        // Top Controls & Context Info
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        val nextTorch = !isTorchEnabled
                        isTorchEnabled = nextTorch
                        camera?.cameraControl?.enableTorch(nextTorch)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                        .testTag("camera_torch_button")
                ) {
                    Icon(
                        imageVector = if (isTorchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                        contentDescription = if (isTorchEnabled) "Flaşı Kapat" else "Flaşı Aç",
                        tint = if (isTorchEnabled) Color(0xFFFACC15) else Color.White
                    )
                }

                val bubbleCount = liveAnalysis?.bubbleCandidatesNormalized?.size ?: 0
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Black.copy(alpha = 0.68f),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                ) {
                    Text(
                        text = when (lightingState) {
                            ScanLightingState.ALIGNED_READY -> if (autoCaptureEnabled) {
                                "Form Algılandı • Sabit Tutun (Otomatik Çekim)"
                            } else {
                                "Köşeler Hizalı • $bubbleCount işaret algılandı"
                            }
                            ScanLightingState.NEEDS_ALIGNMENT -> if (bubbleCount > 0) {
                                "Formu Çerçeveye Oturtun • $bubbleCount işaret"
                            } else {
                                "4 Siyah Köşeyi Çerçeveye Hizalayın"
                            }
                            ScanLightingState.LOW_LIGHT -> "Işık Az • Flaş veya Otomatik İyileştirme Aktif"
                            ScanLightingState.ANALYZING -> "Kamera Hazırlanıyor..."
                        },
                        color = frameColor,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                        .testTag("camera_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Kamerayı Kapat",
                        tint = Color.White
                    )
                }
            }

            Row(
                modifier = Modifier.align(Alignment.CenterHorizontally),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = autoCaptureEnabled,
                    onClick = {
                        autoCaptureEnabled = !autoCaptureEnabled
                        alignedSteadySteps = 0
                    },
                    leadingIcon = {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = {
                        Text(if (autoCaptureEnabled) "Oto Çekim: Açık" else "Oto Çekim: Kapalı")
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Color.Black.copy(alpha = 0.55f),
                        labelColor = Color.White,
                        selectedContainerColor = Color(0xFF15803D),
                        selectedLabelColor = Color.White,
                        selectedLeadingIconColor = Color.White
                    ),
                    modifier = Modifier.testTag("camera_autocapture_chip")
                )

                if (!examTitle.isNullOrBlank() || !batchProgressLabel.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Black.copy(alpha = 0.62f)
                    ) {
                        Text(
                            text = listOfNotNull(batchProgressLabel, examTitle, studentLabel).joinToString(" • "),
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // Bottom Shutter Controls with Auto-Capture Ring
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 28.dp, start = 16.dp, end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (captureError != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Text(
                        text = captureError!!,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            Text(
                text = "Odaklamak için kağıda dokunun • Öğrenci No ve Kitapçık otomatik okunur",
                color = Color.White.copy(alpha = 0.85f),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )

            Box(contentAlignment = Alignment.Center) {
                if (autoCaptureProgress > 0.02f) {
                    CircularProgressIndicator(
                        progress = { autoCaptureProgress },
                        modifier = Modifier.size(94.dp),
                        color = Color(0xFF22C55E),
                        strokeWidth = 4.dp
                    )
                }
                Button(
                    onClick = { triggerCapture() },
                    enabled = !isCapturing,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(80.dp)
                        .testTag("camera_shutter_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    if (isCapturing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 3.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Camera,
                            contentDescription = "Optik Formu Çek",
                            modifier = Modifier.size(38.dp),
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
        }
    }
}

private fun playCaptureFeedback(context: Context) {
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator?.vibrate(
                VibrationEffect.createOneShot(65L, VibrationEffect.DEFAULT_AMPLITUDE)
            )
        } else {
            @Suppress("DEPRECATION")
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(65L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(65L)
            }
        }
    }
    runCatching {
        val toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
        toneGen.startTone(ToneGenerator.TONE_PROP_BEEP, 130)
    }
}

private fun imageProxyToOrientedBitmap(image: ImageProxy): Bitmap {
    val rawBitmap = image.toBitmap()
    val rotation = image.imageInfo.rotationDegrees
    val maxDim = 1600f
    val scale = minOf(1f, maxDim / maxOf(rawBitmap.width, rawBitmap.height).toFloat())

    if (rotation == 0 && scale >= 0.99f) {
        return rawBitmap
    }

    val matrix = Matrix().apply {
        if (rotation != 0) postRotate(rotation.toFloat())
        if (scale < 1f) postScale(scale, scale)
    }
    val transformed = Bitmap.createBitmap(
        rawBitmap,
        0,
        0,
        rawBitmap.width,
        rawBitmap.height,
        matrix,
        true
    )
    if (transformed != rawBitmap) {
        rawBitmap.recycle()
    }
    return transformed
}
