package com.example.omr

import android.graphics.Bitmap
import kotlin.math.roundToInt

object OmrFormLayout {
    const val CORNER_INSET_X_RATIO = 0.045f
    const val CORNER_INSET_Y_RATIO = 0.03214f
    const val GRID_TOP_RATIO = 0.305f
    const val GRID_BOTTOM_RATIO = 0.945f

    // 4-digit Student Number bubble grid coordinates
    val studentNoColRatios = listOf(0.145f, 0.190f, 0.235f, 0.280f)
    const val STUDENT_NO_TOP_RATIO = 0.148f
    const val STUDENT_NO_ROW_STEP = 0.0132f
    const val STUDENT_NO_RADIUS_RATIO = 0.0085f

    // Booklet A/B bubble coordinates
    val bookletOptionXRatios = listOf("A" to 0.61f, "B" to 0.69f)
    const val BOOKLET_Y_RATIO = 0.190f
    const val BOOKLET_RADIUS_RATIO = 0.015f

    data class BubbleCenterNorm(
        val questionNumber: Int,
        val optionIndex: Int,
        val optionLabel: String,
        val xRatio: Float,
        val yRatio: Float,
        val radiusRatio: Float
    )

    fun computeBubbleCenters(template: OmrTemplate, totalQuestions: Int = template.questionCount): List<BubbleCenterNorm> {
        val count = totalQuestions.coerceIn(1, template.questionCount.coerceAtLeast(1))
        val cols = template.columns.coerceIn(1, 3)
        val rowsPerCol = when (cols) {
            1 -> count
            2 -> ((count + 1) / 2).coerceAtLeast(template.questionsPerColumn)
            else -> ((count + 2) / 3).coerceAtLeast(template.questionsPerColumn)
        }
        val rowStep = (GRID_BOTTOM_RATIO - GRID_TOP_RATIO) / rowsPerCol.coerceAtLeast(1)
        val bubbleRadiusRatio = when (cols) {
            3 -> minOf(0.013f, rowStep * 0.33f)
            else -> minOf(0.017f, rowStep * 0.33f)
        }

        val result = ArrayList<BubbleCenterNorm>(count * template.optionsCount)
        for (qIdx in 0 until count) {
            val colIdx = if (cols == 1) 0 else qIdx / rowsPerCol
            val rowIdx = if (cols == 1) qIdx else qIdx % rowsPerCol
            val colStartX = when (cols) {
                1 -> 0.16f
                2 -> if (colIdx == 0) 0.09f else 0.53f
                else -> when (colIdx) {
                    0 -> 0.07f
                    1 -> 0.37f
                    else -> 0.67f
                }
            }
            val firstOptionX = when (cols) {
                1 -> colStartX + 0.14f
                2 -> colStartX + 0.105f
                else -> colStartX + 0.072f
            }
            val optionStepX = when (cols) {
                1 -> 0.11f
                2 -> 0.062f
                else -> 0.042f
            }
            val cy = GRID_TOP_RATIO + (rowIdx + 0.5f) * rowStep

            template.optionLabels.forEachIndexed { optIdx, label ->
                result.add(
                    BubbleCenterNorm(
                        questionNumber = qIdx + 1,
                        optionIndex = optIdx,
                        optionLabel = label,
                        xRatio = firstOptionX + optIdx * optionStepX,
                        yRatio = cy,
                        radiusRatio = bubbleRadiusRatio
                    )
                )
            }
        }
        return result
    }
}

object OmrBubbleReader {

    /**
     * Reads Student Number (4-digit bubble grid), Booklet Type (A/B), and A/B/C/D/(E) answers
     * from a rectified A4 optical form bitmap completely offline.
     */
    fun readOpticalForm(
        rectifiedBitmap: Bitmap,
        template: OmrTemplate,
        totalQuestions: Int = template.questionCount
    ): OmrReadOutput {
        val width = rectifiedBitmap.width
        val height = rectifiedBitmap.height
        val pixels = IntArray(width * height)
        rectifiedBitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val luma = FloatArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }

        // 1. Read 4-digit Student Number bubbles (if marked)
        val detectedDigits = OmrFormLayout.studentNoColRatios.mapNotNull { colXRatio ->
            val scores = (0..9).map { digit ->
                val cyRatio = OmrFormLayout.STUDENT_NO_TOP_RATIO + digit * OmrFormLayout.STUDENT_NO_ROW_STEP
                measureBubbleFillScore(
                    luma = luma,
                    width = width,
                    height = height,
                    cx = (colXRatio * width).roundToInt(),
                    cy = (cyRatio * height).roundToInt(),
                    radius = (OmrFormLayout.STUDENT_NO_RADIUS_RATIO * width).roundToInt().coerceIn(4, 14)
                )
            }
            val maxVal = scores.maxOrNull() ?: 0f
            val avgVal = scores.average().toFloat()
            if (maxVal >= 0.28f && (maxVal - avgVal) >= 0.11f) {
                scores.indexOfFirst { it == maxVal }.toString()
            } else {
                null
            }
        }
        val detectedStudentNumber = if (detectedDigits.size >= 2) {
            detectedDigits.joinToString("")
        } else null

        // 2. Read Booklet Type A / B bubbles
        val bookletScores = OmrFormLayout.bookletOptionXRatios.map { (label, xRatio) ->
            label to measureBubbleFillScore(
                luma = luma,
                width = width,
                height = height,
                cx = (xRatio * width).roundToInt(),
                cy = (OmrFormLayout.BOOKLET_Y_RATIO * height).roundToInt(),
                radius = (OmrFormLayout.BOOKLET_RADIUS_RATIO * width).roundToInt().coerceIn(5, 22)
            )
        }
        val topBooklet = bookletScores.maxByOrNull { it.second }
        val otherBookletScore = bookletScores.minOfOrNull { it.second } ?: 0f
        val detectedBooklet = if (topBooklet != null && topBooklet.second >= 0.28f && (topBooklet.second - otherBookletScore) >= 0.08f) {
            topBooklet.first
        } else null

        // 3. Read Question Answers (A/B/C/D/E)
        val centers = OmrFormLayout.computeBubbleCenters(template, totalQuestions)
        val byQuestion = centers.groupBy { it.questionNumber }

        val detectedAnswers = mutableListOf<String>()
        val overlayPositions = mutableListOf<BubbleReadPosition>()
        var confidenceSum = 0f
        var answeredQuestions = 0
        var doubleMarkedCount = 0

        for (qNum in 1..totalQuestions.coerceAtMost(template.questionCount)) {
            val rowOptions = byQuestion[qNum].orEmpty()
            if (rowOptions.isEmpty()) {
                detectedAnswers.add("-")
                continue
            }

            val fillScores = rowOptions.map { center ->
                measureBubbleFillScore(
                    luma = luma,
                    width = width,
                    height = height,
                    cx = (center.xRatio * width).roundToInt(),
                    cy = (center.yRatio * height).roundToInt(),
                    radius = (center.radiusRatio * width).roundToInt().coerceIn(4, 24)
                )
            }

            val maxScore = fillScores.maxOrNull() ?: 0f
            val sortedScores = fillScores.sortedDescending()
            val secondMaxScore = sortedScores.getOrElse(1) { 0f }
            val avgScore = fillScores.average().toFloat()

            val isMarked = maxScore >= 0.26f && (maxScore - avgScore) >= 0.10f
            val isDoubleMarked = isMarked && secondMaxScore >= 0.28f && (maxScore - secondMaxScore) < 0.07f

            val selectedIndex = if (isMarked && !isDoubleMarked) {
                fillScores.indexOfFirst { it == maxScore }
            } else {
                -1
            }

            val chosenAnswer = when {
                isDoubleMarked -> {
                    doubleMarkedCount++
                    "*"
                }
                selectedIndex >= 0 -> rowOptions[selectedIndex].optionLabel
                else -> "-"
            }
            detectedAnswers.add(chosenAnswer)

            if (isMarked) {
                answeredQuestions++
                confidenceSum += (maxScore - secondMaxScore).coerceIn(0.2f, 1.0f)
            }

            rowOptions.forEachIndexed { idx, opt ->
                val isBubbleMarked = fillScores[idx] >= 0.28f && isDoubleMarked
                overlayPositions.add(
                    BubbleReadPosition(
                        questionNumber = qNum,
                        optionLabel = opt.optionLabel,
                        normX = opt.xRatio,
                        normY = opt.yRatio,
                        isSelected = idx == selectedIndex || isBubbleMarked,
                        isDoubleMarked = isBubbleMarked
                    )
                )
            }
        }

        val overallConfidence = if (answeredQuestions > 0) {
            (confidenceSum / answeredQuestions).coerceIn(0.35f, 0.99f)
        } else {
            0.5f
        }

        return OmrReadOutput(
            answers = detectedAnswers,
            formattedAnswers = detectedAnswers.joinToString(","),
            detectedCount = answeredQuestions,
            doubleMarkedCount = doubleMarkedCount,
            confidence = overallConfidence,
            detectedStudentNumber = detectedStudentNumber,
            detectedBookletType = detectedBooklet,
            bubbles = overlayPositions
        )
    }

    private fun measureBubbleFillScore(
        luma: FloatArray,
        width: Int,
        height: Int,
        cx: Int,
        cy: Int,
        radius: Int
    ): Float {
        var bestFill = 0f
        val innerR = maxOf(2, (radius * 0.68f).roundToInt())
        val outerMinR = radius + 2
        val outerMaxR = radius + 5

        val shiftStep = maxOf(1, radius / 4)
        for (dyShift in -shiftStep..shiftStep step shiftStep) {
            for (dxShift in -shiftStep..shiftStep step shiftStep) {
                val testX = (cx + dxShift).coerceIn(outerMaxR, width - outerMaxR - 1)
                val testY = (cy + dyShift).coerceIn(outerMaxR, height - outerMaxR - 1)

                var innerSum = 0f
                var innerCount = 0
                var outerSum = 0f
                var outerCount = 0

                for (dy in -outerMaxR..outerMaxR) {
                    val rowOffset = (testY + dy) * width
                    for (dx in -outerMaxR..outerMaxR) {
                        val distSq = dx * dx + dy * dy
                        if (distSq <= innerR * innerR) {
                            innerSum += luma[rowOffset + (testX + dx)]
                            innerCount++
                        } else if (distSq in (outerMinR * outerMinR)..(outerMaxR * outerMaxR)) {
                            outerSum += luma[rowOffset + (testX + dx)]
                            outerCount++
                        }
                    }
                }

                if (innerCount > 0 && outerCount > 0) {
                    val innerMean = innerSum / innerCount
                    val paperMean = (outerSum / outerCount).coerceAtLeast(45f)
                    val contrastRatio = ((paperMean - innerMean) / paperMean).coerceIn(0f, 1f)
                    if (contrastRatio > bestFill) {
                        bestFill = contrastRatio
                    }
                }
            }
        }
        return bestFill
    }
}
