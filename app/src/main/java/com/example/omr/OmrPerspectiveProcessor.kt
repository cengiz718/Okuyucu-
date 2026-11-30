package com.example.omr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import androidx.camera.core.ImageProxy
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

data class LiveAlignmentAnalysis(
    val avgLuma: Double,
    val isLowLight: Boolean,
    val detectedCornersNormalized: List<Offset>, // TL, TR, BR, BL normalized to target frame (0..1)
    val isAligned: Boolean,
    val bubbleCandidatesNormalized: List<Offset>
)

data class RectifiedFormResult(
    val bitmap: Bitmap,
    val perspectiveApplied: Boolean,
    val lowLightEnhanced: Boolean,
    val detectedCorners: List<Offset> // Normalized 0..1 on source bitmap
)

object OmrPerspectiveProcessor {
    const val RECTIFIED_WIDTH = 1000
    const val RECTIFIED_HEIGHT = 1400
    const val CORNER_INSET_X = 45f
    const val CORNER_INSET_Y = 45f

    /**
     * Fast real-time CameraX ImageAnalysis pass (runs on Y luma plane in ~2ms).
     * Detects lighting, 4 optical form corner alignment candidates, and bubble marks.
     */
    fun analyzeCameraFrame(image: ImageProxy): LiveAlignmentAnalysis {
        val plane = image.planes.firstOrNull()
            ?: return LiveAlignmentAnalysis(128.0, false, emptyList(), false, emptyList())
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) {
            return LiveAlignmentAnalysis(128.0, false, emptyList(), false, emptyList())
        }

        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val buffer = plane.buffer
        val rotation = image.imageInfo.rotationDegrees

        fun sampleLuma(px: Int, py: Int): Int {
            val idx = py * rowStride + px * pixelStride
            return if (idx in 0 until buffer.limit()) (buffer.get(idx).toInt() and 0xFF) else 128
        }

        var sum = 0L
        var count = 0
        val stepX = maxOf(8, width / 24)
        val stepY = maxOf(8, height / 28)
        var y = (height * 0.15f).toInt()
        while (y < (height * 0.85f).toInt()) {
            var x = (width * 0.10f).toInt()
            while (x < (width * 0.90f).toInt()) {
                sum += sampleLuma(x, y)
                count++
                x += stepX
            }
            y += stepY
        }
        val avgLuma = if (count > 0) sum.toDouble() / count else 128.0
        val isLowLight = avgLuma < 60.0

        fun toDisplayNormalized(normX: Float, normY: Float): Offset {
            return when (rotation) {
                90 -> Offset(1f - normY, normX)
                180 -> Offset(1f - normX, 1f - normY)
                270 -> Offset(normY, 1f - normX)
                else -> Offset(normX, normY)
            }
        }

        val darkThreshold = (avgLuma * 0.62).coerceIn(20.0, 125.0)
        val quadrantAnchors = arrayOfNulls<Offset>(4)
        val quadrantBestLuma = DoubleArray(4) { 255.0 }

        val gridCols = 20
        val gridRows = 26
        val bubbleCandidates = mutableListOf<Offset>()

        for (r in 1 until gridRows) {
            val frameNormY = r.toFloat() / gridRows.toFloat()
            val imgNormY = 0.16f + frameNormY * 0.68f
            val py = (imgNormY * height).toInt().coerceIn(0, height - 1)

            for (c in 1 until gridCols) {
                val frameNormX = c.toFloat() / gridCols.toFloat()
                val imgNormX = 0.10f + frameNormX * 0.80f
                val px = (imgNormX * width).toInt().coerceIn(0, width - 1)

                val luma = sampleLuma(px, py).toDouble()
                val displayPt = toDisplayNormalized(frameNormX, frameNormY)

                if (luma < darkThreshold) {
                    when {
                        displayPt.x < 0.25f && displayPt.y < 0.25f -> {
                            if (luma < quadrantBestLuma[0]) {
                                quadrantBestLuma[0] = luma
                                quadrantAnchors[0] = displayPt
                            }
                        }
                        displayPt.x > 0.75f && displayPt.y < 0.25f -> {
                            if (luma < quadrantBestLuma[1]) {
                                quadrantBestLuma[1] = luma
                                quadrantAnchors[1] = displayPt
                            }
                        }
                        displayPt.x > 0.75f && displayPt.y > 0.75f -> {
                            if (luma < quadrantBestLuma[2]) {
                                quadrantBestLuma[2] = luma
                                quadrantAnchors[2] = displayPt
                            }
                        }
                        displayPt.x < 0.25f && displayPt.y > 0.75f -> {
                            if (luma < quadrantBestLuma[3]) {
                                quadrantBestLuma[3] = luma
                                quadrantAnchors[3] = displayPt
                            }
                        }
                        displayPt.x in 0.10f..0.90f && displayPt.y in 0.18f..0.92f -> {
                            if (bubbleCandidates.size < 50) {
                                bubbleCandidates.add(displayPt)
                            }
                        }
                    }
                }
            }
        }

        val detectedCorners = quadrantAnchors.filterNotNull()
        val isAligned = detectedCorners.size == 4 && validateQuadGeometry(
            tl = quadrantAnchors[0]!!,
            tr = quadrantAnchors[1]!!,
            br = quadrantAnchors[2]!!,
            bl = quadrantAnchors[3]!!
        )

        return LiveAlignmentAnalysis(
            avgLuma = avgLuma,
            isLowLight = isLowLight,
            detectedCornersNormalized = if (detectedCorners.size == 4) detectedCorners else emptyList(),
            isAligned = isAligned,
            bubbleCandidatesNormalized = bubbleCandidates
        )
    }

    /**
     * Automatically detects edges/corner markers of the optical form, crops & warps perspective
     * into an upright 1000x1400 A4 sheet, and enhances contrast if photographed in poor lighting.
     */
    fun rectifyOpticalForm(source: Bitmap): RectifiedFormResult {
        val analysisWidth = 320
        val analysisHeight = ((source.height.toFloat() / source.width.toFloat()) * analysisWidth)
            .toInt()
            .coerceIn(200, 640)

        val small = Bitmap.createScaledBitmap(source, analysisWidth, analysisHeight, true)
        val pixels = IntArray(analysisWidth * analysisHeight)
        small.getPixels(pixels, 0, analysisWidth, 0, 0, analysisWidth, analysisHeight)
        if (small != source) small.recycle()

        val luma = FloatArray(pixels.size)
        var globalSum = 0.0
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val yVal = 0.299f * r + 0.587f * g + 0.114f * b
            luma[i] = yVal
            globalSum += yVal
        }
        val globalMean = (globalSum / luma.size).toFloat().coerceAtLeast(35f)

        val tl = findCornerFiducial(luma, analysisWidth, analysisHeight, 0.02f, 0.34f, 0.02f, 0.30f, globalMean)
        val tr = findCornerFiducial(luma, analysisWidth, analysisHeight, 0.66f, 0.98f, 0.02f, 0.30f, globalMean)
        val br = findCornerFiducial(luma, analysisWidth, analysisHeight, 0.66f, 0.98f, 0.70f, 0.98f, globalMean)
        val bl = findCornerFiducial(luma, analysisWidth, analysisHeight, 0.02f, 0.34f, 0.70f, 0.98f, globalMean)

        val warpedBitmap = Bitmap.createBitmap(RECTIFIED_WIDTH, RECTIFIED_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(warpedBitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val canWarp = tl != null && tr != null && br != null && bl != null &&
            validateQuadGeometry(tl, tr, br, bl)

        var perspectiveApplied = false
        var detectedCorners: List<Offset> = emptyList()

        if (canWarp) {
            val srcPts = floatArrayOf(
                tl!!.x * source.width, tl.y * source.height,
                tr!!.x * source.width, tr.y * source.height,
                br!!.x * source.width, br.y * source.height,
                bl!!.x * source.width, bl.y * source.height
            )
            val dstPts = floatArrayOf(
                CORNER_INSET_X, CORNER_INSET_Y,
                RECTIFIED_WIDTH - CORNER_INSET_X, CORNER_INSET_Y,
                RECTIFIED_WIDTH - CORNER_INSET_X, RECTIFIED_HEIGHT - CORNER_INSET_Y,
                CORNER_INSET_X, RECTIFIED_HEIGHT - CORNER_INSET_Y
            )
            val matrix = Matrix()
            if (matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)) {
                canvas.drawBitmap(source, matrix, paint)
                perspectiveApplied = true
                detectedCorners = listOf(tl, tr, br, bl)
            } else {
                drawCenterCroppedA4(source, canvas, paint)
            }
        } else {
            drawCenterCroppedA4(source, canvas, paint)
        }

        val (finalBitmap, wasEnhanced) = enhanceLowLightIfNeeded(warpedBitmap)
        return RectifiedFormResult(
            bitmap = finalBitmap,
            perspectiveApplied = perspectiveApplied,
            lowLightEnhanced = wasEnhanced,
            detectedCorners = detectedCorners
        )
    }

    /**
     * Auto-crops source bitmap cleanly into the 1000x1400 A4 frame preserving aspect ratio.
     */
    private fun drawCenterCroppedA4(source: Bitmap, canvas: Canvas, paint: Paint) {
        val targetAspect = RECTIFIED_WIDTH.toFloat() / RECTIFIED_HEIGHT.toFloat()
        val srcAspect = source.width.toFloat() / source.height.toFloat()

        val scale: Float
        val dx: Float
        val dy: Float
        if (srcAspect > targetAspect) {
            scale = RECTIFIED_HEIGHT.toFloat() / source.height.toFloat()
            dx = (RECTIFIED_WIDTH - source.width * scale) / 2f
            dy = 0f
        } else {
            scale = RECTIFIED_WIDTH.toFloat() / source.width.toFloat()
            dx = 0f
            dy = (RECTIFIED_HEIGHT - source.height * scale) / 2f
        }

        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate(dx, dy)
        }
        canvas.drawBitmap(source, matrix, paint)
    }

    /**
     * Enhances brightness and contrast automatically when a photo was captured in dim lighting
     * or has weak dynamic range between paper and pencil/pen marks.
     */
    private fun enhanceLowLightIfNeeded(bitmap: Bitmap): Pair<Bitmap, Boolean> {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val hist = IntArray(256)
        var sum = 0L
        val sampleStep = 4
        var sampleCount = 0
        var idx = 0
        while (idx < pixels.size) {
            val c = pixels[idx]
            val l = (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
            hist[l.coerceIn(0, 255)]++
            sum += l
            sampleCount++
            idx += sampleStep
        }

        val mean = if (sampleCount > 0) sum.toFloat() / sampleCount else 150f
        var cumulative = 0
        var p5 = 0
        var p95 = 255
        val targetLow = (sampleCount * 0.04f).toInt()
        val targetHigh = (sampleCount * 0.96f).toInt()
        var foundLow = false
        for (bin in 0..255) {
            cumulative += hist[bin]
            if (!foundLow && cumulative >= targetLow) {
                p5 = bin
                foundLow = true
            }
            if (cumulative >= targetHigh) {
                p95 = bin
                break
            }
        }

        val range = (p95 - p5).coerceAtLeast(1)
        val needsEnhancement = mean < 125f || range < 115

        if (!needsEnhancement) {
            return bitmap to false
        }

        // Build lookup table for fast contrast stretching + mild gamma lift for dim scenes
        val gamma = if (mean < 95f) 0.76 else 0.88
        val lut = IntArray(256) { v ->
            val stretched = ((v - p5).toFloat() / range.toFloat()).coerceIn(0f, 1f)
            val lifted = stretched.toDouble().pow(gamma)
            (lifted * 255.0).roundToInt().coerceIn(0, 255)
        }

        for (i in pixels.indices) {
            val c = pixels[i]
            val r = lut[(c shr 16) and 0xFF]
            val g = lut[(c shr 8) and 0xFF]
            val b = lut[c and 0xFF]
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        val enhanced = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        enhanced.setPixels(pixels, 0, w, 0, 0, w, h)
        if (enhanced != bitmap) {
            bitmap.recycle()
        }
        return enhanced to true
    }

    private fun findCornerFiducial(
        luma: FloatArray,
        width: Int,
        height: Int,
        minXRatio: Float,
        maxXRatio: Float,
        minYRatio: Float,
        maxYRatio: Float,
        globalMean: Float
    ): Offset? {
        val xStart = (width * minXRatio).toInt().coerceIn(3, width - 4)
        val xEnd = (width * maxXRatio).toInt().coerceIn(xStart + 1, width - 4)
        val yStart = (height * minYRatio).toInt().coerceIn(3, height - 4)
        val yEnd = (height * maxYRatio).toInt().coerceIn(yStart + 1, height - 4)

        var bestAvg = Float.MAX_VALUE
        var bestX = -1
        var bestY = -1
        var quadrantSum = 0.0
        var quadrantCount = 0

        for (y in yStart until yEnd step 2) {
            for (x in xStart until xEnd step 2) {
                var patchSum = 0f
                for (dy in -2..2) {
                    val rowOffset = (y + dy) * width
                    for (dx in -2..2) {
                        patchSum += luma[rowOffset + (x + dx)]
                    }
                }
                val patchAvg = patchSum / 25f
                quadrantSum += patchAvg
                quadrantCount++

                if (patchAvg < bestAvg) {
                    bestAvg = patchAvg
                    bestX = x
                    bestY = y
                }
            }
        }

        if (bestX < 0 || quadrantCount == 0) return null
        val quadrantMean = (quadrantSum / quadrantCount).toFloat()
        val threshold = minOf(quadrantMean * 0.62f, globalMean * 0.68f)

        return if (bestAvg < threshold) {
            Offset(bestX.toFloat() / width.toFloat(), bestY.toFloat() / height.toFloat())
        } else {
            null
        }
    }

    private fun validateQuadGeometry(tl: Offset, tr: Offset, br: Offset, bl: Offset): Boolean {
        val topWidth = tr.x - tl.x
        val bottomWidth = br.x - bl.x
        val leftHeight = bl.y - tl.y
        val rightHeight = br.y - tr.y
        if (topWidth < 0.42f || bottomWidth < 0.42f) return false
        if (leftHeight < 0.42f || rightHeight < 0.42f) return false
        if (abs(topWidth - bottomWidth) > 0.35f) return false
        if (abs(leftHeight - rightHeight) > 0.35f) return false
        return true
    }
}
