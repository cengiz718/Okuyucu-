package com.example.utils

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.dhatim.fastexcel.Workbook
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ExcelExporter {
    private const val COLOR_NAVY = "1E3A8A"
    private const val COLOR_WHITE = "FFFFFF"
    private const val COLOR_ALT_ROW = "F1F5F9"
    private const val COLOR_SUBHEADER = "E2E8F0"
    private const val COLOR_PASS = "15803D"
    private const val COLOR_FAIL = "B91C1C"

    fun generateExcelFile(outputFile: File, results: List<ReportExportData>): File {
        val nowFormatted = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR")).format(Date())

        FileOutputStream(outputFile).use { fos ->
            Workbook(fos, "Test Plus", "1.0").use { wb ->
                // Sheet 1: Detailed Exam Results
                val ws = wb.newWorksheet("Sınav Sonuçları")

                // Title & Metadata
                ws.value(0, 0, "TEST PLUS - SINAV SONUÇ RAPORU")
                ws.style(0, 0).bold().fontSize(14).fontColor(COLOR_NAVY).set()
                ws.value(1, 0, "Oluşturulma Tarihi: $nowFormatted")
                ws.style(1, 0).italic().fontSize(10).fontColor("475569").set()

                val headers = listOf(
                    "Sıra",
                    "Sınav Adı",
                    "Ders",
                    "Tarih",
                    "Öğrenci No",
                    "Öğrenci Adı Soyadı",
                    "Sınıf",
                    "Doğru",
                    "Yanlış",
                    "Boş",
                    "Net",
                    "Puan",
                    "Öğrenci Cevapları"
                )

                val headerRow = 3
                headers.forEachIndexed { col, title ->
                    ws.value(headerRow, col, title)
                    ws.style(headerRow, col)
                        .bold()
                        .fontSize(11)
                        .fontColor(COLOR_WHITE)
                        .fillColor(COLOR_NAVY)
                        .horizontalAlignment("center")
                        .verticalAlignment("center")
                        .wrapText(true)
                        .set()
                }

                results.forEachIndexed { index, item ->
                    val row = headerRow + 1 + index
                    val isEven = index % 2 == 1

                    ws.value(row, 0, (index + 1).toLong())
                    ws.value(row, 1, item.examTitle)
                    ws.value(row, 2, item.subject)
                    ws.value(row, 3, item.examDate)
                    ws.value(row, 4, item.studentNumber)
                    ws.value(row, 5, item.studentName)
                    ws.value(row, 6, item.className)
                    ws.value(row, 7, item.correctCount.toLong())
                    ws.value(row, 8, item.incorrectCount.toLong())
                    ws.value(row, 9, item.emptyCount.toLong())
                    ws.value(row, 10, item.netScore)
                    ws.value(row, 11, item.score)
                    ws.value(row, 12, item.studentAnswers.ifBlank { "-" })

                    for (col in 0..12) {
                        val cellStyle = ws.style(row, col)
                        if (isEven) {
                            cellStyle.fillColor(COLOR_ALT_ROW)
                        }
                        when (col) {
                            0, 3, 4, 6, 7, 8, 9 -> cellStyle.horizontalAlignment("center")
                            10 -> cellStyle.format("0.00").horizontalAlignment("center")
                            11 -> cellStyle
                                .bold()
                                .format("0.0")
                                .horizontalAlignment("center")
                                .fontColor(if (item.score >= 50.0) COLOR_PASS else COLOR_FAIL)
                        }
                        cellStyle.verticalAlignment("center").set()
                    }
                }

                // Summary Row
                if (results.isNotEmpty()) {
                    val summaryRow = headerRow + 1 + results.size + 1
                    val avgScore = results.map { it.score }.average()
                    val maxScore = results.maxOf { it.score }
                    val minScore = results.minOf { it.score }

                    ws.value(summaryRow, 1, "GENEL ÖZET (${results.size} Kayıt)")
                    ws.value(summaryRow, 7, results.sumOf { it.correctCount }.toLong())
                    ws.value(summaryRow, 8, results.sumOf { it.incorrectCount }.toLong())
                    ws.value(summaryRow, 9, results.sumOf { it.emptyCount }.toLong())
                    ws.value(summaryRow, 10, "Ort. Puan:")
                    ws.value(summaryRow, 11, avgScore)
                    ws.value(summaryRow, 12, "En Yüksek: ${"%.1f".format(maxScore)} | En Düşük: ${"%.1f".format(minScore)}")

                    for (col in 0..12) {
                        val style = ws.style(summaryRow, col).bold().fillColor(COLOR_SUBHEADER)
                        if (col == 11) {
                            style.format("0.0").horizontalAlignment("center")
                        } else if (col in listOf(7, 8, 9)) {
                            style.horizontalAlignment("center")
                        }
                        style.set()
                    }
                }

                // Set readable column widths
                val widths = listOf(7.0, 26.0, 16.0, 14.0, 14.0, 26.0, 10.0, 9.0, 9.0, 9.0, 10.0, 11.0, 34.0)
                widths.forEachIndexed { col, w -> ws.width(col, w) }

                // Sheet 2: Per-Exam Summary Analytics
                val summarySheet = wb.newWorksheet("Sınav Özeti")
                summarySheet.value(0, 0, "SINAV BAZLI BAŞARI ÖZETİ")
                summarySheet.style(0, 0).bold().fontSize(14).fontColor(COLOR_NAVY).set()

                val summaryHeaders = listOf(
                    "Sınav Adı",
                    "Ders",
                    "Katılımcı Sayısı",
                    "Ortalama Puan",
                    "En Yüksek Puan",
                    "En Düşük Puan",
                    "Başarı Oranı (%)"
                )
                summaryHeaders.forEachIndexed { col, title ->
                    summarySheet.value(2, col, title)
                    summarySheet.style(2, col)
                        .bold()
                        .fontColor(COLOR_WHITE)
                        .fillColor(COLOR_NAVY)
                        .horizontalAlignment("center")
                        .set()
                }

                val statsByExam = ReportExportMapper.computeClassStats(results)
                val subjectByExam = results.associate { it.examTitle to it.subject }

                statsByExam.values.forEachIndexed { idx, stat ->
                    val row = 3 + idx
                    summarySheet.value(row, 0, stat.examTitle)
                    summarySheet.value(row, 1, subjectByExam[stat.examTitle] ?: "Genel")
                    summarySheet.value(row, 2, stat.participantCount.toLong())
                    summarySheet.value(row, 3, stat.averageScore)
                    summarySheet.value(row, 4, stat.highestScore)
                    summarySheet.value(row, 5, stat.lowestScore)
                    summarySheet.value(row, 6, stat.passRatePercent)

                    summarySheet.style(row, 2).horizontalAlignment("center").set()
                    summarySheet.style(row, 3).format("0.0").horizontalAlignment("center").set()
                    summarySheet.style(row, 4).format("0.0").horizontalAlignment("center").set()
                    summarySheet.style(row, 5).format("0.0").horizontalAlignment("center").set()
                    summarySheet.style(row, 6).format("0.0\"%\"").horizontalAlignment("center").set()
                }

                val summaryWidths = listOf(28.0, 18.0, 18.0, 16.0, 16.0, 16.0, 18.0)
                summaryWidths.forEachIndexed { col, w -> summarySheet.width(col, w) }
            }
        }
        return outputFile
    }

    fun exportAndShareExcel(
        context: Context,
        results: List<ReportExportData>,
        fileName: String = "TestPlus_Sinav_Sonuclari.xlsx"
    ): Result<File> {
        return try {
            val file = File(context.cacheDir, fileName)
            generateExcelFile(file, results)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Test Plus Sınav Sonuçları (Excel)")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            val chooser = Intent.createChooser(intent, "Excel (.xlsx) Raporunu Paylaş")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            Result.success(file)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
