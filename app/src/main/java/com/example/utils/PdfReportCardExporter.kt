package com.example.utils

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PdfReportCardExporter {
    private const val PAGE_WIDTH = 595 // A4 width in points (72 dpi)
    private const val PAGE_HEIGHT = 842 // A4 height in points
    private const val MARGIN = 36f

    private val colorPrimary = Color.parseColor("#1E3A8A")
    private val colorPrimaryLight = Color.parseColor("#DBEAFE")
    private val colorSurfaceAlt = Color.parseColor("#F8FAFC")
    private val colorBorder = Color.parseColor("#CBD5E1")
    private val colorTextDark = Color.parseColor("#0F172A")
    private val colorTextMuted = Color.parseColor("#475569")
    private val colorSuccess = Color.parseColor("#15803D")
    private val colorSuccessBg = Color.parseColor("#DCFCE7")
    private val colorError = Color.parseColor("#B91C1C")
    private val colorErrorBg = Color.parseColor("#FEE2E2")
    private val colorNeutralBg = Color.parseColor("#F1F5F9")

    fun generateReportCardPdf(
        outputFile: File,
        targetItems: List<ReportExportData>,
        allResultsForStats: List<ReportExportData> = targetItems
    ): File {
        val document = PdfDocument()
        val statsMap = ReportExportMapper.computeClassStats(allResultsForStats)
        val generatedDate = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR")).format(Date())

        var pageNumber = 1
        for (item in targetItems) {
            val evaluations = ReportExportMapper.evaluateQuestions(item.studentAnswers, item.answerKey)
            val classStats = statsMap[item.examTitle] ?: ClassExamStats(
                examTitle = item.examTitle,
                participantCount = 1,
                averageScore = item.score,
                highestScore = item.score,
                lowestScore = item.score,
                passRatePercent = if (item.score >= 50.0) 100.0 else 0.0
            )
            val (rank, totalStudents) = ReportExportMapper.computeRankInExam(item, allResultsForStats)

            // Draw page 1 for this student
            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            val page = document.startPage(pageInfo)
            val canvas = page.canvas

            var cursorY = drawHeaderBanner(canvas, generatedDate)
            cursorY = drawStudentAndExamInfoCard(canvas, item, cursorY + 14f)
            cursorY = drawScoreKpiRow(canvas, item, cursorY + 14f)
            cursorY = drawClassComparisonSection(canvas, item, classStats, rank, totalStudents, cursorY + 14f)

            val topicStats = ReportExportMapper.computeTopicStats(listOf(item))
            if (topicStats.isNotEmpty()) {
                cursorY = drawTopicBreakdownSection(canvas, topicStats, cursorY + 12f)
            }

            val remainingQuestions = drawQuestionTable(
                canvas = canvas,
                evaluations = evaluations,
                startIndex = 0,
                startY = cursorY + 14f,
                maxBottomY = PAGE_HEIGHT - 44f
            )
            drawFooter(canvas, pageNumber)
            document.finishPage(page)
            pageNumber++

            // Overflow pages if > ~42 questions
            var nextQuestionIdx = remainingQuestions
            while (nextQuestionIdx in evaluations.indices) {
                val extraPageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                val extraPage = document.startPage(extraPageInfo)
                val extraCanvas = extraPage.canvas

                val contHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colorPrimary
                    textSize = 13f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                extraCanvas.drawText(
                    "TEST PLUS - ${item.studentName} (${item.examTitle}) - Soru Analizi Devamı",
                    MARGIN,
                    MARGIN + 16f,
                    contHeaderPaint
                )

                val nextIdx = drawQuestionTable(
                    canvas = extraCanvas,
                    evaluations = evaluations,
                    startIndex = nextQuestionIdx,
                    startY = MARGIN + 34f,
                    maxBottomY = PAGE_HEIGHT - 44f
                )
                drawFooter(extraCanvas, pageNumber)
                document.finishPage(extraPage)
                pageNumber++
                if (nextIdx <= nextQuestionIdx) break
                nextQuestionIdx = nextIdx
            }
        }

        FileOutputStream(outputFile).use { fos ->
            document.writeTo(fos)
        }
        document.close()
        return outputFile
    }

    private fun drawHeaderBanner(canvas: Canvas, generatedDate: String): Float {
        val top = MARGIN
        val height = 64f
        val rect = RectF(MARGIN, top, PAGE_WIDTH - MARGIN, top + height)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorPrimary }
        canvas.drawRoundRect(rect, 10f, 10f, bgPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorPrimaryLight
            textSize = 11f
        }
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 10f
            textAlign = Paint.Align.RIGHT
        }

        canvas.drawText("TEST PLUS", MARGIN + 16f, top + 27f, titlePaint)
        canvas.drawText("DETAYLI ÖĞRENCİ SINAV SONUÇ KARNESİ", MARGIN + 16f, top + 47f, subtitlePaint)
        canvas.drawText("Rapor Tarihi: $generatedDate", PAGE_WIDTH - MARGIN - 16f, top + 36f, datePaint)

        return top + height
    }

    private fun drawStudentAndExamInfoCard(canvas: Canvas, item: ReportExportData, top: Float): Float {
        val height = 84f
        val rect = RectF(MARGIN, top, PAGE_WIDTH - MARGIN, top + height)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorSurfaceAlt }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorBorder
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRoundRect(rect, 8f, 8f, bgPaint)
        canvas.drawRoundRect(rect, 8f, 8f, borderPaint)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextMuted
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextDark
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }

        val col1X = MARGIN + 14f
        val col2X = PAGE_WIDTH / 2f + 10f

        // Left: Student Info
        canvas.drawText("ÖĞRENCİ ADI SOYADI", col1X, top + 20f, labelPaint)
        canvas.drawText(item.studentName, col1X, top + 34f, valuePaint)

        canvas.drawText("ÖĞRENCİ NO / SINIF", col1X, top + 54f, labelPaint)
        canvas.drawText("No: ${item.studentNumber}   |   Sınıf: ${item.className}", col1X, top + 68f, valuePaint)

        // Right: Exam Info
        canvas.drawText("SINAV ADI / KİTAPÇIK", col2X, top + 20f, labelPaint)
        canvas.drawText("${item.examTitle} (${item.bookletType} Kitapçığı)", col2X, top + 34f, valuePaint)

        canvas.drawText("DERS / SINAV TARİHİ", col2X, top + 54f, labelPaint)
        canvas.drawText("${item.subject}   |   ${item.examDate}", col2X, top + 68f, valuePaint)

        return top + height
    }

    private fun drawScoreKpiRow(canvas: Canvas, item: ReportExportData, top: Float): Float {
        val height = 68f
        val gap = 10f
        val totalWidth = PAGE_WIDTH - 2 * MARGIN
        val cardWidth = (totalWidth - 3 * gap) / 4f

        val isPass = item.score >= 50.0
        drawKpiBox(
            canvas = canvas,
            left = MARGIN,
            top = top,
            width = cardWidth,
            height = height,
            label = "SINAV PUANI",
            value = "%.1f".format(item.score),
            subValue = if (isPass) "Başarılı" else "Geliştirilmeli",
            bgColor = if (isPass) colorSuccessBg else colorErrorBg,
            accentColor = if (isPass) colorSuccess else colorError
        )
        drawKpiBox(
            canvas = canvas,
            left = MARGIN + (cardWidth + gap),
            top = top,
            width = cardWidth,
            height = height,
            label = "DOĞRU",
            value = item.correctCount.toString(),
            subValue = "Net: ${"%.2f".format(item.netScore)}",
            bgColor = colorSuccessBg,
            accentColor = colorSuccess
        )
        drawKpiBox(
            canvas = canvas,
            left = MARGIN + 2 * (cardWidth + gap),
            top = top,
            width = cardWidth,
            height = height,
            label = "YANLIŞ",
            value = item.incorrectCount.toString(),
            subValue = "Soru",
            bgColor = colorErrorBg,
            accentColor = colorError
        )
        drawKpiBox(
            canvas = canvas,
            left = MARGIN + 3 * (cardWidth + gap),
            top = top,
            width = cardWidth,
            height = height,
            label = "BOŞ",
            value = item.emptyCount.toString(),
            subValue = "Toplam: ${item.totalQuestions}",
            bgColor = colorNeutralBg,
            accentColor = colorTextMuted
        )

        return top + height
    }

    private fun drawKpiBox(
        canvas: Canvas,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        label: String,
        value: String,
        subValue: String,
        bgColor: Int,
        accentColor: Int
    ) {
        val rect = RectF(left, top, left + width, top + height)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            alpha = 80
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRoundRect(rect, 8f, 8f, bgPaint)
        canvas.drawRoundRect(rect, 8f, 8f, borderPaint)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = 9f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextMuted
            textSize = 8.5f
            textAlign = Paint.Align.CENTER
        }

        val cx = left + width / 2f
        canvas.drawText(label, cx, top + 16f, labelPaint)
        canvas.drawText(value, cx, top + 42f, valuePaint)
        canvas.drawText(subValue, cx, top + 58f, subPaint)
    }

    private fun drawClassComparisonSection(
        canvas: Canvas,
        item: ReportExportData,
        stats: ClassExamStats,
        rank: Int,
        totalStudents: Int,
        top: Float
    ): Float {
        val height = 74f
        val rect = RectF(MARGIN, top, PAGE_WIDTH - MARGIN, top + height)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorBorder
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRoundRect(rect, 8f, 8f, bgPaint)
        canvas.drawRoundRect(rect, 8f, 8f, borderPaint)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorPrimary
            textSize = 10.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextDark
            textSize = 10f
        }

        canvas.drawText("SINIF KARŞILAŞTIRMASI VE BAŞARI ÖZETİ", MARGIN + 14f, top + 20f, headerPaint)

        val diffFromAvg = item.score - stats.averageScore
        val diffText = if (diffFromAvg >= 0) "+%.1f (Ortalamanın Üstünde)".format(diffFromAvg)
        else "%.1f (Ortalamanın Altında)".format(diffFromAvg)

        canvas.drawText(
            "Sınıf Ortalaması: ${"%.1f".format(stats.averageScore)}   •   " +
                "En Yüksek: ${"%.1f".format(stats.highestScore)}   •   " +
                "Sıralama: $rank / $totalStudents   •   " +
                "Fark: $diffText",
            MARGIN + 14f,
            top + 38f,
            textPaint
        )

        // Visual Score Bar
        val barLeft = MARGIN + 14f
        val barRight = PAGE_WIDTH - MARGIN - 14f
        val barWidth = barRight - barLeft
        val barTop = top + 50f
        val barHeight = 10f

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorNeutralBg }
        canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barTop + barHeight), 5f, 5f, trackPaint)

        val scoreFraction = (item.score / 100.0).coerceIn(0.0, 1.0).toFloat()
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (item.score >= 50.0) colorSuccess else colorError
        }
        canvas.drawRoundRect(
            RectF(barLeft, barTop, barLeft + barWidth * scoreFraction, barTop + barHeight),
            5f,
            5f,
            fillPaint
        )

        // Class average marker line
        val avgFraction = (stats.averageScore / 100.0).coerceIn(0.0, 1.0).toFloat()
        val markerX = barLeft + barWidth * avgFraction
        val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorPrimary
            strokeWidth = 2.5f
        }
        canvas.drawLine(markerX, barTop - 3f, markerX, barTop + barHeight + 3f, markerPaint)

        return top + height
    }

    private fun drawTopicBreakdownSection(
        canvas: Canvas,
        topics: List<TopicPerformanceStat>,
        top: Float
    ): Float {
        val visibleTopics = topics.take(4)
        val rowHeight = 16f
        val height = 28f + visibleTopics.size * rowHeight
        val rect = RectF(MARGIN, top, PAGE_WIDTH - MARGIN, top + height)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorSurfaceAlt }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorBorder
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRoundRect(rect, 8f, 8f, bgPaint)
        canvas.drawRoundRect(rect, 8f, 8f, borderPaint)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorPrimary
            textSize = 10f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("DERS / KAZANIM BAZLI BAŞARI ANALİZİ", MARGIN + 14f, top + 18f, headerPaint)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextDark
            textSize = 9.5f
        }
        val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }

        visibleTopics.forEachIndexed { idx, t ->
            val y = top + 34f + idx * rowHeight
            canvas.drawText(
                "${t.topicName} (${t.correctCount}D / ${t.wrongCount}Y / ${t.emptyCount}B)",
                MARGIN + 14f,
                y,
                labelPaint
            )
            statusPaint.color = if (t.needsImprovement) colorError else colorSuccess
            val badge = if (t.needsImprovement) "%%%.0f (Eksik Konu)".format(t.accuracyPercent)
            else "%%%.0f (Başarılı)".format(t.accuracyPercent)
            canvas.drawText(badge, PAGE_WIDTH - MARGIN - 14f, y, statusPaint)
        }

        return top + height
    }

    private fun drawQuestionTable(
        canvas: Canvas,
        evaluations: List<QuestionEvaluation>,
        startIndex: Int,
        startY: Float,
        maxBottomY: Float
    ): Int {
        val sectionTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorPrimary
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("SORU BAZLI CEVAP ANALİZİ", MARGIN, startY, sectionTitlePaint)

        if (evaluations.isEmpty()) {
            val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colorTextMuted
                textSize = 10.5f
            }
            canvas.drawText(
                "Bu değerlendirme için soru bazlı optik form cevap detayı kaydedilmemiştir.",
                MARGIN,
                startY + 22f,
                emptyPaint
            )
            return evaluations.size
        }

        val tableTop = startY + 10f
        val rowHeight = 19f
        val headerHeight = 22f
        val usableRowsPerCol = ((maxBottomY - tableTop - headerHeight) / rowHeight).toInt().coerceAtLeast(1)

        val gapBetweenCols = 14f
        val totalTableWidth = PAGE_WIDTH - 2 * MARGIN
        val blockWidth = (totalTableWidth - gapBetweenCols) / 2f

        val remainingCount = evaluations.size - startIndex
        val itemsOnThisPage = minOf(remainingCount, usableRowsPerCol * 2)
        val leftCount = minOf(usableRowsPerCol, itemsOnThisPage)
        val rightCount = (itemsOnThisPage - leftCount).coerceAtLeast(0)

        drawQuestionBlock(
            canvas = canvas,
            items = evaluations.subList(startIndex, startIndex + leftCount),
            left = MARGIN,
            top = tableTop,
            width = blockWidth,
            headerHeight = headerHeight,
            rowHeight = rowHeight
        )

        if (rightCount > 0) {
            drawQuestionBlock(
                canvas = canvas,
                items = evaluations.subList(startIndex + leftCount, startIndex + leftCount + rightCount),
                left = MARGIN + blockWidth + gapBetweenCols,
                top = tableTop,
                width = blockWidth,
                headerHeight = headerHeight,
                rowHeight = rowHeight
            )
        }

        return startIndex + itemsOnThisPage
    }

    private fun drawQuestionBlock(
        canvas: Canvas,
        items: List<QuestionEvaluation>,
        left: Float,
        top: Float,
        width: Float,
        headerHeight: Float,
        rowHeight: Float
    ) {
        val headerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorPrimary }
        canvas.drawRoundRect(RectF(left, top, left + width, top + headerHeight), 4f, 4f, headerBg)

        val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 9f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        val colWidths = listOf(width * 0.20f, width * 0.25f, width * 0.25f, width * 0.30f)
        val colCenters = listOf(
            left + colWidths[0] / 2f,
            left + colWidths[0] + colWidths[1] / 2f,
            left + colWidths[0] + colWidths[1] + colWidths[2] / 2f,
            left + colWidths[0] + colWidths[1] + colWidths[2] + colWidths[3] / 2f
        )

        val titles = listOf("Soru", "Öğrenci", "Doğru", "Durum")
        titles.forEachIndexed { idx, title ->
            canvas.drawText(title, colCenters[idx], top + 14.5f, headerTextPaint)
        }

        val rowBgAlt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorSurfaceAlt }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorBorder
            strokeWidth = 0.7f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextDark
            textSize = 9.5f
            textAlign = Paint.Align.CENTER
        }
        val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        items.forEachIndexed { idx, q ->
            val y = top + headerHeight + idx * rowHeight
            if (idx % 2 == 1) {
                canvas.drawRect(left, y, left + width, y + rowHeight, rowBgAlt)
            }
            canvas.drawLine(left, y + rowHeight, left + width, y + rowHeight, borderPaint)

            val baseline = y + 13.5f
            canvas.drawText(q.questionNumber.toString(), colCenters[0], baseline, textPaint)
            canvas.drawText(q.studentAnswer, colCenters[1], baseline, textPaint)
            canvas.drawText(q.correctAnswer, colCenters[2], baseline, textPaint)

            val (statusLabel, statusColor) = when (q.status) {
                AnswerStatus.CORRECT -> "✓ Doğru" to colorSuccess
                AnswerStatus.INCORRECT -> "✗ Yanlış" to colorError
                AnswerStatus.EMPTY -> "– Boş" to colorTextMuted
            }
            statusPaint.color = statusColor
            canvas.drawText(statusLabel, colCenters[3], baseline, statusPaint)
        }
    }

    private fun drawFooter(canvas: Canvas, pageNumber: Int) {
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextMuted
            textSize = 8.5f
        }
        val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextMuted
            textSize = 8.5f
            textAlign = Paint.Align.RIGHT
        }
        val y = PAGE_HEIGHT - 20f
        canvas.drawText("Test Plus Optik Sınav Okuyucu ve Değerlendirme Sistemi", MARGIN, y, footerPaint)
        canvas.drawText("Sayfa $pageNumber", PAGE_WIDTH - MARGIN, y, rightPaint)
    }

    fun exportAndSharePdf(
        context: Context,
        targetItems: List<ReportExportData>,
        allResultsForStats: List<ReportExportData> = targetItems,
        fileName: String = "TestPlus_Ogrenci_Karnesi.pdf"
    ): Result<File> {
        return try {
            val file = File(context.cacheDir, fileName)
            generateReportCardPdf(file, targetItems, allResultsForStats)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Test Plus Öğrenci Sınav Karnesi (PDF)")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            val chooser = Intent.createChooser(intent, "Öğrenci Karnesi PDF Paylaş")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            Result.success(file)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
