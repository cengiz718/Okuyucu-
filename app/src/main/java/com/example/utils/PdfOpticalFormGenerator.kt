package com.example.utils

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.example.omr.OmrFormLayout
import com.example.omr.OmrTemplate
import java.io.File
import java.io.FileOutputStream

object PdfOpticalFormGenerator {
    private const val PAGE_WIDTH = 595 // A4 points
    private const val PAGE_HEIGHT = 842 // A4 points

    fun generateOpticalFormPdf(outputFile: File, template: OmrTemplate): File {
        val document = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
        val page = document.startPage(pageInfo)
        val canvas = page.canvas

        canvas.drawColor(Color.WHITE)

        // 1. Four Corner Registration Marks (matching OmrPerspectiveProcessor & OmrFormLayout)
        val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }
        val cxInset = OmrFormLayout.CORNER_INSET_X_RATIO * PAGE_WIDTH
        val cyInset = OmrFormLayout.CORNER_INSET_Y_RATIO * PAGE_HEIGHT
        val halfMarker = 10f

        listOf(
            cxInset to cyInset,
            (PAGE_WIDTH - cxInset) to cyInset,
            (PAGE_WIDTH - cxInset) to (PAGE_HEIGHT - cyInset),
            cxInset to (PAGE_HEIGHT - cyInset)
        ).forEach { (cx, cy) ->
            canvas.drawRect(cx - halfMarker, cy - halfMarker, cx + halfMarker, cy + halfMarker, markerPaint)
        }

        // 2. Top Compact Header Bar (y: 0.048 .. 0.115)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            style = Paint.Style.STROKE
            strokeWidth = 1.0f
        }
        val headerLeft = PAGE_WIDTH * 0.08f
        val headerRight = PAGE_WIDTH * 0.92f
        val headerTop = PAGE_HEIGHT * 0.048f
        val headerBottom = PAGE_HEIGHT * 0.115f
        canvas.drawRoundRect(RectF(headerLeft, headerTop, headerRight, headerBottom), 6f, 6f, borderPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E3A8A")
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 8.5f
        }
        val fieldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            strokeWidth = 0.8f
        }

        canvas.drawText("TEST PLUS - OPTİK CEVAP FORMU", headerLeft + 10f, headerTop + 18f, titlePaint)
        canvas.drawText(template.displayName, headerLeft + 10f, headerTop + 31f, subPaint)
        canvas.drawText("Ad Soyad:", headerLeft + 240f, headerTop + 20f, fieldPaint)
        canvas.drawLine(headerLeft + 292f, headerTop + 22f, headerRight - 10f, headerTop + 22f, linePaint)
        canvas.drawText("Sınıf / Sınav:", headerLeft + 240f, headerTop + 42f, fieldPaint)
        canvas.drawLine(headerLeft + 306f, headerTop + 44f, headerRight - 10f, headerTop + 44f, linePaint)

        // 3. Coding Band: 4-Digit Student Number + Booklet A/B (y: 0.125 .. 0.285)
        val bandTop = PAGE_HEIGHT * 0.122f
        val bandBottom = PAGE_HEIGHT * 0.282f
        canvas.drawRoundRect(RectF(headerLeft, bandTop, PAGE_WIDTH * 0.44f, bandBottom), 6f, 6f, borderPaint)
        canvas.drawRoundRect(RectF(PAGE_WIDTH * 0.48f, bandTop, headerRight, bandBottom), 6f, 6f, borderPaint)

        canvas.drawText("ÖĞRENCİ NUMARASI", headerLeft + 10f, bandTop + 14f, fieldPaint)

        val bubbleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            style = Paint.Style.STROKE
            strokeWidth = 0.9f
        }
        val smallDigitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 6.2f
            textAlign = Paint.Align.CENTER
        }

        val numRadius = OmrFormLayout.STUDENT_NO_RADIUS_RATIO * PAGE_WIDTH
        OmrFormLayout.studentNoColRatios.forEach { colXRatio ->
            val cx = colXRatio * PAGE_WIDTH
            for (digit in 0..9) {
                val cy = (OmrFormLayout.STUDENT_NO_TOP_RATIO + digit * OmrFormLayout.STUDENT_NO_ROW_STEP) * PAGE_HEIGHT
                canvas.drawCircle(cx, cy, numRadius, bubbleStrokePaint)
                canvas.drawText(digit.toString(), cx, cy + 2.2f, smallDigitPaint)
            }
        }

        // Booklet Type A / B box
        canvas.drawText("KİTAPÇIK TÜRÜ", PAGE_WIDTH * 0.52f, bandTop + 16f, fieldPaint)
        val bookletRadius = OmrFormLayout.BOOKLET_RADIUS_RATIO * PAGE_WIDTH
        val bookletLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        OmrFormLayout.bookletOptionXRatios.forEach { (label, xRatio) ->
            val bx = xRatio * PAGE_WIDTH
            val by = OmrFormLayout.BOOKLET_Y_RATIO * PAGE_HEIGHT
            canvas.drawCircle(bx, by, bookletRadius, bubbleStrokePaint)
            canvas.drawText(label, bx, by + 3.5f, bookletLabelPaint)
        }
        canvas.drawText("Kodlamaları koyu ve tam doldurunuz.", PAGE_WIDTH * 0.50f, bandBottom - 16f, subPaint)

        // 4. Answer Bubble Grid matching OmrFormLayout exact coordinates
        val bubbles = OmrFormLayout.computeBubbleCenters(template)
        val byQuestion = bubbles.groupBy { it.questionNumber }

        val qNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = if (template.questionCount >= 40) 8f else 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val optionTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = if (template.questionCount >= 40) 6.5f else 7.8f
            textAlign = Paint.Align.CENTER
        }

        byQuestion.forEach { (qNum, opts) ->
            val first = opts.first()
            val y = first.yRatio * PAGE_HEIGHT
            val radius = first.radiusRatio * PAGE_WIDTH
            val numberX = (first.xRatio * PAGE_WIDTH) - radius - 8f

            canvas.drawText("$qNum.", numberX, y + 3.0f, qNumPaint)

            opts.forEach { opt ->
                val x = opt.xRatio * PAGE_WIDTH
                canvas.drawCircle(x, y, radius, bubbleStrokePaint)
                canvas.drawText(opt.optionLabel, x, y + (optionTextPaint.textSize * 0.35f), optionTextPaint)
            }
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 8f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            "Test Plus Optik Okuyucu • ${template.shortLabel} • Öğrenci No & Kitapçık Destekli",
            PAGE_WIDTH / 2f,
            PAGE_HEIGHT - 14f,
            footerPaint
        )

        document.finishPage(page)
        FileOutputStream(outputFile).use { fos ->
            document.writeTo(fos)
        }
        document.close()
        return outputFile
    }

    fun exportAndShareOpticalForm(context: Context, template: OmrTemplate): Result<File> {
        return try {
            val safeId = template.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val file = File(context.cacheDir, "TestPlus_Optik_Form_$safeId.pdf")
            generateOpticalFormPdf(file, template)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Test Plus Optik Form (${template.displayName})")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Optik Formu Yazdır / Paylaş")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            Result.success(file)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
