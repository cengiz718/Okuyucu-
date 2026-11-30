package com.example

import com.example.utils.AnswerStatus
import com.example.utils.ExcelExporter
import com.example.utils.ReportExportData
import com.example.utils.ReportExportMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.zip.ZipFile

class ReportExporterTest {

    private val sampleResults = listOf(
        ReportExportData(
            id = "1",
            examId = "ex1",
            examTitle = "Matematik 1. Yazılı",
            subject = "Matematik",
            examDate = "30.11.2026",
            studentName = "Ayşe Yılmaz",
            studentNumber = "1045",
            className = "10-A",
            score = 85.0,
            correctCount = 17,
            incorrectCount = 2,
            emptyCount = 1,
            studentAnswers = "A,B,C,D,E,A,B,C,D,X,A,B,C,D,E,A,B,C,A,E",
            answerKey = "A,B,C,D,E,A,B,C,D,E,A,B,C,D,E,A,B,C,D,A"
        ),
        ReportExportData(
            id = "2",
            examId = "ex1",
            examTitle = "Matematik 1. Yazılı",
            subject = "Matematik",
            examDate = "30.11.2026",
            studentName = "Mehmet Demir",
            studentNumber = "1046",
            className = "10-A",
            score = 45.0,
            correctCount = 9,
            incorrectCount = 8,
            emptyCount = 3,
            studentAnswers = "A,B,A,A,E,A,C,C,D,X,X,X,C,D,E,B,B,D,D,A",
            answerKey = "A,B,C,D,E,A,B,C,D,E,A,B,C,D,E,A,B,C,D,A"
        )
    )

    @Test
    fun `evaluateQuestions computes correct incorrect and empty counts accurately`() {
        val evals = ReportExportMapper.evaluateQuestions(
            studentAnswersRaw = "A,B,X,E",
            answerKeyRaw = "A,C,D,E"
        )
        assertEquals(4, evals.size)
        assertEquals(AnswerStatus.CORRECT, evals[0].status)
        assertEquals(AnswerStatus.INCORRECT, evals[1].status)
        assertEquals(AnswerStatus.EMPTY, evals[2].status)
        assertEquals(AnswerStatus.CORRECT, evals[3].status)
    }

    @Test
    fun `computeClassStats and rank calculate accurate exam analytics`() {
        val stats = ReportExportMapper.computeClassStats(sampleResults)["Matematik 1. Yazılı"]!!
        assertEquals(2, stats.participantCount)
        assertEquals(65.0, stats.averageScore, 0.01)
        assertEquals(85.0, stats.highestScore, 0.01)
        assertEquals(45.0, stats.lowestScore, 0.01)
        assertEquals(50.0, stats.passRatePercent, 0.01)

        val (rank, total) = ReportExportMapper.computeRankInExam(sampleResults[0], sampleResults)
        assertEquals(1, rank)
        assertEquals(2, total)
    }

    @Test
    fun `excelExporter generates valid xlsx archive with both sheets`() {
        val outFile = Files.createTempFile("test_results_export", ".xlsx").toFile()
        outFile.deleteOnExit()

        ExcelExporter.generateExcelFile(outFile, sampleResults)

        assertTrue("Excel file should exist", outFile.exists())
        assertTrue("Excel file should be non-empty", outFile.length() > 500)

        ZipFile(outFile).use { zip ->
            val entries = zip.entries().toList().map { it.name }.toSet()
            assertTrue("Should contain xl/workbook.xml", "xl/workbook.xml" in entries)
            assertTrue("Should contain xl/worksheets/sheet1.xml", "xl/worksheets/sheet1.xml" in entries)
            assertTrue("Should contain xl/worksheets/sheet2.xml", "xl/worksheets/sheet2.xml" in entries)

            val sharedStringsXml = zip.getEntry("xl/sharedStrings.xml")?.let { entry ->
                zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
            } ?: ""
            val sheet1Xml = zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml"))
                .bufferedReader(Charsets.UTF_8)
                .readText()
            val combinedContent = sheet1Xml + sharedStringsXml
            assertTrue("Workbook should contain exam title. Content: ${combinedContent.take(500)}", combinedContent.contains("Matematik"))
            assertTrue("Workbook should contain student number", combinedContent.contains("1045"))
            assertTrue("Workbook should contain Turkish student surname", combinedContent.contains("Demir"))
        }
    }
}
