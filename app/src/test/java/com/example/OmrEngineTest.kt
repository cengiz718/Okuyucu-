package com.example

import com.example.omr.OmrFormLayout
import com.example.omr.OmrGradingEngine
import com.example.omr.OmrTemplateCatalog
import com.example.utils.ReportExportData
import com.example.utils.ReportExportMapper
import com.example.utils.StudentRosterImporter
import com.example.utils.parseAnswerTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OmrEngineTest {

    @Test
    fun parseAnswerTokens_supportsNumberedCommaAndCompactFormats() {
        assertEquals(
            listOf("A", "C", "B", "D", "E"),
            parseAnswerTokens("1-A, 2-C, 3-B, 4-D, 5-E")
        )
        assertEquals(
            listOf("A", "B", "-", "*"),
            parseAnswerTokens("A,B,-,*")
        )
        assertEquals(
            listOf("A", "B", "C", "D"),
            parseAnswerTokens("abcd")
        )
    }

    @Test
    fun gradeAnswers_computesCorrectWrongEmptyDoubleMarkNetScoreAndSuccessPercent() {
        val summary = OmrGradingEngine.gradeAnswers(
            studentAnswersRaw = "1-A, 2-C, 3-D, 4--, 5-*",
            answerKeyRaw = "1-A, 2-B, 3-D, 4-E, 5-A",
            totalQuestions = 5,
            wrongPenaltyDivisor = 4
        )

        assertEquals(2, summary.correctCount)
        assertEquals(2, summary.incorrectCount) // Q2 wrong + Q5 double-marked
        assertEquals(1, summary.emptyCount)
        assertEquals(1, summary.doubleMarkedCount)
        assertEquals(1.5, summary.netScore, 0.001)
        assertEquals(30.0, summary.score, 0.001)
        assertEquals(40.0, summary.successPercentage, 0.001)
    }

    @Test
    fun templatesAndBubbleLayouts_cover20_40_50_60QuestionsWithinNormalizedBounds() {
        val requiredCounts = listOf(20, 40, 50, 60)
        requiredCounts.forEach { count ->
            val tpl = OmrTemplateCatalog.templates.firstOrNull { it.questionCount == count && it.optionsCount == 5 }
            assertTrue("Template for $count questions missing", tpl != null)
            val centers = OmrFormLayout.computeBubbleCenters(tpl!!)
            assertEquals(tpl.questionCount * tpl.optionsCount, centers.size)
            assertTrue(centers.all { it.xRatio in 0.05f..0.95f && it.yRatio in 0.2f..0.95f })
        }
    }

    @Test
    fun questionMissStats_identifiesMostMissedQuestions() {
        val results = listOf(
            ReportExportData(
                id = "1", examId = "e1", examTitle = "Mat", subject = "Matematik",
                examDate = "30.11.2026", studentName = "Ali", studentNumber = "1", className = "10A",
                score = 50.0, correctCount = 1, incorrectCount = 1, emptyCount = 0,
                studentAnswers = "A,C", answerKey = "A,B"
            ),
            ReportExportData(
                id = "2", examId = "e1", examTitle = "Mat", subject = "Matematik",
                examDate = "30.11.2026", studentName = "Ayşe", studentNumber = "2", className = "10A",
                score = 50.0, correctCount = 1, incorrectCount = 1, emptyCount = 0,
                studentAnswers = "A,D", answerKey = "A,B"
            )
        )
        val stats = ReportExportMapper.computeQuestionStats(results)
        assertEquals(2, stats.size)
        assertEquals(100.0, stats[0].accuracyPercent, 0.01)
        assertEquals(0.0, stats[1].accuracyPercent, 0.01)
        assertEquals(2, stats[1].wrongCount)
    }

    @Test
    fun topicMappingAndStats_computePerTopicAccuracyAndWeakFlags() {
        val mapping = "1-2: Matematik - Sayılar, 3-4: Fen - Kuvvet"
        val parsed = ReportExportMapper.parseTopicMapping(mapping)
        assertEquals("Matematik - Sayılar", parsed[1])
        assertEquals("Matematik - Sayılar", parsed[2])
        assertEquals("Fen - Kuvvet", parsed[3])
        assertEquals("Fen - Kuvvet", parsed[4])

        val results = listOf(
            ReportExportData(
                id = "1", examId = "e1", examTitle = "LGS", subject = "Genel",
                examDate = "30.11.2026", studentName = "Zeynep", studentNumber = "104", className = "8-A",
                score = 50.0, correctCount = 2, incorrectCount = 2, emptyCount = 0,
                studentAnswers = "A,B,C,D", answerKey = "A,B,A,A",
                bookletType = "B",
                topicMapping = mapping
            )
        )
        val stats = ReportExportMapper.computeTopicStats(results)
        assertEquals(2, stats.size)
        assertEquals("Matematik - Sayılar", stats[0].topicName)
        assertEquals(100.0, stats[0].accuracyPercent, 0.01)
        assertTrue(!stats[0].needsImprovement)
        assertEquals("Fen - Kuvvet", stats[1].topicName)
        assertEquals(0.0, stats[1].accuracyPercent, 0.01)
        assertTrue(stats[1].needsImprovement)
    }

    @Test
    fun studentRosterImporter_parsesCsvHeadersAndDelimitedRows() {
        val pasted = """
            Numara;Ad Soyad;Sınıf
            1042;Ayşe Yılmaz;11-A
            1043;Mehmet Demir;11-A
        """.trimIndent()
        val students = StudentRosterImporter.parsePastedText(pasted)
        assertEquals(2, students.size)
        assertEquals("1042", students[0].studentNumber)
        assertEquals("Ayşe Yılmaz", students[0].name)
        assertEquals("11-A", students[0].className)
        assertEquals("1043", students[1].studentNumber)
        assertEquals("Mehmet Demir", students[1].name)
    }
}
