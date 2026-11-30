package com.example.utils

import com.example.data.Exam
import com.example.data.ExamResult
import com.example.data.Student
import com.example.data.local.ExamResultEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ReportExportData(
    val id: String,
    val examId: String,
    val examTitle: String,
    val subject: String,
    val examDate: String,
    val studentName: String,
    val studentNumber: String,
    val className: String,
    val score: Double,
    val correctCount: Int,
    val incorrectCount: Int,
    val emptyCount: Int,
    val studentAnswers: String,
    val answerKey: String,
    val wrongPenaltyDivisor: Int = 4,
    val bookletType: String = "A",
    val topicMapping: String = ""
) {
    val netScore: Double
        get() = if (wrongPenaltyDivisor > 0) {
            correctCount - (incorrectCount.toDouble() / wrongPenaltyDivisor.toDouble())
        } else {
            correctCount.toDouble()
        }

    val totalQuestions: Int
        get() = (correctCount + incorrectCount + emptyCount).coerceAtLeast(
            parseAnswerTokens(answerKey).size.coerceAtLeast(parseAnswerTokens(studentAnswers).size)
        )

    val successPercent: Double
        get() = if (totalQuestions > 0) (correctCount * 100.0) / totalQuestions else score
}

data class ClassExamStats(
    val examTitle: String,
    val participantCount: Int,
    val averageScore: Double,
    val highestScore: Double,
    val lowestScore: Double,
    val passRatePercent: Double
)

data class QuestionMissStat(
    val questionNumber: Int,
    val attemptCount: Int,
    val correctCount: Int,
    val wrongCount: Int,
    val emptyCount: Int,
    val accuracyPercent: Double
)

data class TopicPerformanceStat(
    val topicName: String,
    val questionCount: Int,
    val correctCount: Int,
    val wrongCount: Int,
    val emptyCount: Int,
    val accuracyPercent: Double
) {
    val needsImprovement: Boolean
        get() = accuracyPercent < 60.0
}

enum class AnswerStatus {
    CORRECT,
    INCORRECT,
    EMPTY
}

data class QuestionEvaluation(
    val questionNumber: Int,
    val studentAnswer: String,
    val correctAnswer: String,
    val status: AnswerStatus
)

object ReportExportMapper {
    private val dateFormatter = SimpleDateFormat("dd.MM.yyyy", Locale("tr", "TR"))

    fun fromFirestoreResults(
        results: List<ExamResult>,
        exams: List<Exam>,
        students: List<Student>
    ): List<ReportExportData> {
        val examsById = exams.associateBy { it.id }
        val examsByTitle = exams.associateBy { it.title }
        val studentsById = students.associateBy { it.id }
        val studentsByNumber = students.associateBy { it.studentNumber }

        return results.map { res ->
            val matchedExam = examsById[res.examId] ?: examsByTitle[res.examTitle]
            val matchedStudent = studentsById[res.studentId] ?: studentsByNumber[res.studentNumber]
            val formattedDate = matchedExam?.date?.takeIf { it.isNotBlank() }
                ?: res.gradedAt?.let { dateFormatter.format(it) }
                ?: dateFormatter.format(Date())

            val resolvedKey = if (res.bookletType.equals("B", ignoreCase = true) && !matchedExam?.answerKeyB.isNullOrBlank()) {
                matchedExam!!.answerKeyB
            } else {
                matchedExam?.answerKey ?: ""
            }

            ReportExportData(
                id = res.id.ifBlank { "${res.examTitle}_${res.studentNumber}_${res.studentName}" },
                examId = res.examId,
                examTitle = res.examTitle.ifBlank { matchedExam?.title ?: "Sınav" },
                subject = matchedExam?.subject?.ifBlank { "Genel" } ?: "Genel",
                examDate = formattedDate,
                studentName = res.studentName.ifBlank { matchedStudent?.name ?: "Öğrenci" },
                studentNumber = res.studentNumber.ifBlank { matchedStudent?.studentNumber ?: "-" },
                className = matchedStudent?.className?.ifBlank { "-" } ?: "-",
                score = res.score,
                correctCount = res.correctCount,
                incorrectCount = res.incorrectCount,
                emptyCount = res.emptyCount,
                studentAnswers = res.studentAnswers,
                answerKey = resolvedKey,
                wrongPenaltyDivisor = matchedExam?.wrongPenaltyDivisor ?: res.wrongPenaltyDivisor,
                bookletType = res.bookletType,
                topicMapping = matchedExam?.topicMapping ?: ""
            )
        }
    }

    fun fromLocalEntities(
        entities: List<ExamResultEntity>,
        exams: List<Exam> = emptyList(),
        students: List<Student> = emptyList()
    ): List<ReportExportData> {
        val examsByTitle = exams.associateBy { it.title }
        val studentsByNumber = students.associateBy { it.studentNumber }

        return entities.map { entity ->
            val matchedExam = examsByTitle[entity.examTitle]
            val matchedStudent = studentsByNumber[entity.studentNumber]
            val resolvedName = entity.studentName.ifBlank { entity.studentIdentifier }
            val resolvedKey = entity.answerKey.ifBlank {
                if (entity.bookletType.equals("B", ignoreCase = true) && !matchedExam?.answerKeyB.isNullOrBlank()) {
                    matchedExam!!.answerKeyB
                } else {
                    matchedExam?.answerKey ?: ""
                }
            }

            ReportExportData(
                id = "local_${entity.id}",
                examId = entity.examId,
                examTitle = entity.examTitle,
                subject = entity.subject.ifBlank { matchedExam?.subject ?: "Genel" },
                examDate = entity.examDate.ifBlank { dateFormatter.format(Date(entity.gradedTimestamp)) },
                studentName = resolvedName,
                studentNumber = entity.studentNumber.ifBlank { matchedStudent?.studentNumber ?: "-" },
                className = entity.className.ifBlank { matchedStudent?.className ?: "-" },
                score = entity.score,
                correctCount = entity.correctCount,
                incorrectCount = entity.incorrectCount,
                emptyCount = entity.emptyCount,
                studentAnswers = entity.studentAnswers,
                answerKey = resolvedKey,
                wrongPenaltyDivisor = matchedExam?.wrongPenaltyDivisor ?: entity.wrongPenaltyDivisor,
                bookletType = entity.bookletType,
                topicMapping = entity.topicMapping.ifBlank { matchedExam?.topicMapping ?: "" }
            )
        }
    }

    fun computeClassStats(results: List<ReportExportData>): Map<String, ClassExamStats> {
        return results.groupBy { it.examTitle }.mapValues { (title, list) ->
            val scores = list.map { it.score }
            val passCount = scores.count { it >= 50.0 }
            ClassExamStats(
                examTitle = title,
                participantCount = list.size,
                averageScore = if (scores.isNotEmpty()) scores.average() else 0.0,
                highestScore = scores.maxOrNull() ?: 0.0,
                lowestScore = scores.minOrNull() ?: 0.0,
                passRatePercent = if (list.isNotEmpty()) (passCount * 100.0) / list.size else 0.0
            )
        }
    }

    fun computeQuestionStats(results: List<ReportExportData>): List<QuestionMissStat> {
        val byQuestion = mutableMapOf<Int, MutableList<QuestionEvaluation>>()
        results.forEach { res ->
            if (res.answerKey.isNotBlank()) {
                evaluateQuestions(res.studentAnswers, res.answerKey).forEach { eval ->
                    byQuestion.getOrPut(eval.questionNumber) { mutableListOf() }.add(eval)
                }
            }
        }
        return byQuestion.entries.sortedBy { it.key }.map { (qNum, list) ->
            val correct = list.count { it.status == AnswerStatus.CORRECT }
            val wrong = list.count { it.status == AnswerStatus.INCORRECT }
            val empty = list.count { it.status == AnswerStatus.EMPTY }
            val total = list.size.coerceAtLeast(1)
            QuestionMissStat(
                questionNumber = qNum,
                attemptCount = list.size,
                correctCount = correct,
                wrongCount = wrong,
                emptyCount = empty,
                accuracyPercent = (correct * 100.0) / total
            )
        }
    }

    /**
     * Parses topicMapping strings such as:
     * "1-10: Matematik - Sayılar, 11-20: Türkçe - Paragraf" or "1: Üslü Sayılar, 2: Köklü"
     */
    fun parseTopicMapping(topicMapping: String): Map<Int, String> {
        if (topicMapping.isBlank()) return emptyMap()
        val map = linkedMapOf<Int, String>()
        val entries = topicMapping.split(",", "\n", ";")
        for (raw in entries) {
            val part = raw.trim()
            if (part.isEmpty()) continue
            val colonIdx = part.indexOf(':')
            if (colonIdx <= 0) continue
            val rangePart = part.substring(0, colonIdx).trim()
            val topicName = part.substring(colonIdx + 1).trim()
            if (topicName.isEmpty()) continue

            if (rangePart.contains("-")) {
                val bounds = rangePart.split("-").mapNotNull { it.trim().toIntOrNull() }
                if (bounds.size == 2) {
                    val start = minOf(bounds[0], bounds[1]).coerceAtLeast(1)
                    val end = maxOf(bounds[0], bounds[1]).coerceAtMost(200)
                    for (q in start..end) {
                        map[q] = topicName
                    }
                }
            } else {
                rangePart.toIntOrNull()?.let { q ->
                    if (q >= 1) map[q] = topicName
                }
            }
        }
        return map
    }

    fun computeTopicStats(results: List<ReportExportData>): List<TopicPerformanceStat> {
        val grouped = linkedMapOf<String, MutableList<QuestionEvaluation>>()
        results.forEach { res ->
            val topicMap = parseTopicMapping(res.topicMapping)
            if (topicMap.isNotEmpty() && res.answerKey.isNotBlank()) {
                evaluateQuestions(res.studentAnswers, res.answerKey).forEach { eval ->
                    val topic = topicMap[eval.questionNumber] ?: return@forEach
                    grouped.getOrPut(topic) { mutableListOf() }.add(eval)
                }
            }
        }
        return grouped.entries.map { (topic, list) ->
            val correct = list.count { it.status == AnswerStatus.CORRECT }
            val wrong = list.count { it.status == AnswerStatus.INCORRECT }
            val empty = list.count { it.status == AnswerStatus.EMPTY }
            val total = list.size.coerceAtLeast(1)
            TopicPerformanceStat(
                topicName = topic,
                questionCount = list.size,
                correctCount = correct,
                wrongCount = wrong,
                emptyCount = empty,
                accuracyPercent = (correct * 100.0) / total
            )
        }
    }

    fun computeRankInExam(target: ReportExportData, allResults: List<ReportExportData>): Pair<Int, Int> {
        val examGroup = allResults
            .filter { it.examTitle == target.examTitle }
            .sortedByDescending { it.score }
        val index = examGroup.indexOfFirst {
            it.id == target.id || (it.studentName == target.studentName && it.studentNumber == target.studentNumber && it.score == target.score)
        }
        val rank = if (index >= 0) index + 1 else 1
        return rank to examGroup.size.coerceAtLeast(1)
    }

    fun evaluateQuestions(studentAnswersRaw: String, answerKeyRaw: String): List<QuestionEvaluation> {
        val studentTokens = parseAnswerTokens(studentAnswersRaw)
        val keyTokens = parseAnswerTokens(answerKeyRaw)
        val total = maxOf(studentTokens.size, keyTokens.size)
        if (total == 0) return emptyList()

        return (0 until total).map { idx ->
            val rawStudent = studentTokens.getOrElse(idx) { "-" }.uppercase(Locale.ROOT)
            val studentAns = if (rawStudent in listOf("", "-", "X", "BOS", "BOŞ", "_")) "-" else rawStudent
            val keyAns = keyTokens.getOrElse(idx) { "-" }.uppercase(Locale.ROOT)
            val status = when {
                studentAns == "-" -> AnswerStatus.EMPTY
                studentAns == "*" -> AnswerStatus.INCORRECT
                keyAns != "-" && studentAns == keyAns -> AnswerStatus.CORRECT
                keyAns == "-" -> AnswerStatus.EMPTY
                else -> AnswerStatus.INCORRECT
            }
            QuestionEvaluation(
                questionNumber = idx + 1,
                studentAnswer = studentAns,
                correctAnswer = keyAns,
                status = status
            )
        }
    }
}

private val numberedTokenPrefixRegex = Regex("^\\d+\\s*[-:.)]\\s*")

fun parseAnswerTokens(raw: String): List<String> {
    if (raw.isBlank()) return emptyList()
    val trimmed = raw.trim()
    val rawTokens = when {
        trimmed.contains(",") -> trimmed.split(",")
        trimmed.contains("\n") -> trimmed.split("\n")
        trimmed.contains(" ") -> trimmed.split(Regex("\\s+"))
        else -> trimmed.map { it.toString() }
    }
    return rawTokens.mapNotNull { token ->
        val cleaned = token.trim()
            .replace(numberedTokenPrefixRegex, "")
            .trim()
            .uppercase(Locale.ROOT)
        cleaned.takeIf { it.isNotEmpty() }
    }
}

fun formatNumberedAnswerKey(raw: String): String {
    val tokens = parseAnswerTokens(raw)
    return tokens.mapIndexed { idx, ans -> "${idx + 1}-$ans" }.joinToString(", ")
}
