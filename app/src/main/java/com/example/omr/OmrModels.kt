package com.example.omr

import com.example.utils.AnswerStatus
import com.example.utils.QuestionEvaluation
import com.example.utils.parseAnswerTokens
import java.util.Locale

data class OmrTemplate(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val description: String,
    val questionCount: Int,
    val optionsCount: Int,
    val columns: Int,
    val questionsPerColumn: Int
) {
    val optionLabels: List<String>
        get() = listOf("A", "B", "C", "D", "E").take(optionsCount)
}

object OmrTemplateCatalog {
    val templates: List<OmrTemplate> = listOf(
        OmrTemplate(
            id = "optic_20_5",
            displayName = "20 Soru • 5 Şıklı (A-E)",
            shortLabel = "20 Soru (A-E)",
            description = "Standart 5 seçenekli 2 sütunlu hızlı sınav formu.",
            questionCount = 20,
            optionsCount = 5,
            columns = 2,
            questionsPerColumn = 10
        ),
        OmrTemplate(
            id = "optic_20_4",
            displayName = "20 Soru • 4 Şıklı (A-D)",
            shortLabel = "20 Soru (A-D)",
            description = "İlkokul ve ortaokul düzeyinde 4 seçenekli 2 sütunlu form.",
            questionCount = 20,
            optionsCount = 4,
            columns = 2,
            questionsPerColumn = 10
        ),
        OmrTemplate(
            id = "optic_40_5",
            displayName = "40 Soru • 5 Şıklı (A-E)",
            shortLabel = "40 Soru (A-E)",
            description = "Deneme sınavları ve ünite değerlendirmeleri için 2 sütunlu 40 soruluk optik form.",
            questionCount = 40,
            optionsCount = 5,
            columns = 2,
            questionsPerColumn = 20
        ),
        OmrTemplate(
            id = "optic_50_5",
            displayName = "50 Soru • 5 Şıklı (A-E)",
            shortLabel = "50 Soru (A-E)",
            description = "Kurum ve dönem sınavları için 2 sütunlu 50 soruluk optik form.",
            questionCount = 50,
            optionsCount = 5,
            columns = 2,
            questionsPerColumn = 25
        ),
        OmrTemplate(
            id = "optic_60_5",
            displayName = "60 Soru • 5 Şıklı (A-E)",
            shortLabel = "60 Soru (A-E)",
            description = "Kapsamlı genel deneme sınavları için 3 sütunlu (3x20) 60 soruluk optik form.",
            questionCount = 60,
            optionsCount = 5,
            columns = 3,
            questionsPerColumn = 20
        ),
        OmrTemplate(
            id = "optic_10_4",
            displayName = "10 Soru • Hızlı Quiz (A-D)",
            shortLabel = "10 Soru (A-D)",
            description = "Tek sütunlu kısa değerlendirme ve kazanım izleme formu.",
            questionCount = 10,
            optionsCount = 4,
            columns = 1,
            questionsPerColumn = 10
        )
    )

    val defaultTemplate: OmrTemplate = templates.first()

    fun findById(id: String?): OmrTemplate? {
        if (id.isNullOrBlank()) return null
        return templates.firstOrNull { it.id == id }
    }

    fun resolve(templateId: String?, totalQuestions: Int): OmrTemplate {
        findById(templateId)?.let { return it }
        return when {
            totalQuestions <= 10 -> findById("optic_10_4")!!
            totalQuestions <= 20 -> defaultTemplate
            totalQuestions <= 40 -> findById("optic_40_5")!!
            totalQuestions <= 50 -> findById("optic_50_5")!!
            else -> findById("optic_60_5")!!
        }
    }
}

enum class NetPenaltyRule(val divisor: Int, val label: String, val shortLabel: String) {
    FOUR_WRONG_ONE_RIGHT(4, "4 Yanlış 1 Doğruyu Götürür", "4Y = 1D"),
    THREE_WRONG_ONE_RIGHT(3, "3 Yanlış 1 Doğruyu Götürür", "3Y = 1D"),
    NO_PENALTY(0, "Yanlış Doğruyu Götürmez", "Net = Doğru");

    companion object {
        fun fromDivisor(divisor: Int): NetPenaltyRule {
            return entries.firstOrNull { it.divisor == divisor } ?: FOUR_WRONG_ONE_RIGHT
        }
    }
}

data class BubbleReadPosition(
    val questionNumber: Int,
    val optionLabel: String,
    val normX: Float,
    val normY: Float,
    val isSelected: Boolean,
    val isDoubleMarked: Boolean = false
)

data class OmrReadOutput(
    val answers: List<String>,
    val formattedAnswers: String,
    val detectedCount: Int,
    val doubleMarkedCount: Int = 0,
    val confidence: Float,
    val detectedStudentNumber: String? = null,
    val detectedBookletType: String? = null,
    val bubbles: List<BubbleReadPosition> = emptyList()
)

data class OmrGradeSummary(
    val correctCount: Int,
    val incorrectCount: Int,
    val emptyCount: Int,
    val doubleMarkedCount: Int,
    val netScore: Double,
    val score: Double,
    val successPercentage: Double,
    val formattedStudentAnswers: String,
    val evaluations: List<QuestionEvaluation>
)

object OmrGradingEngine {

    fun gradeAnswers(
        studentAnswersRaw: String,
        answerKeyRaw: String,
        totalQuestions: Int,
        wrongPenaltyDivisor: Int = 4
    ): OmrGradeSummary {
        val studentTokens = parseAnswerTokens(studentAnswersRaw)
        val keyTokens = parseAnswerTokens(answerKeyRaw)
        val questionTotal = maxOf(totalQuestions, keyTokens.size).coerceAtLeast(1)

        var correct = 0
        var incorrect = 0
        var empty = 0
        var doubleMarked = 0
        val normalizedStudentList = mutableListOf<String>()
        val evaluations = mutableListOf<QuestionEvaluation>()

        for (idx in 0 until questionTotal) {
            val rawAns = studentTokens.getOrElse(idx) { "-" }.trim().uppercase(Locale.ROOT)
            val studentAns = when {
                rawAns in listOf("", "-", "X", "BOS", "BOŞ", "_") -> "-"
                rawAns == "*" -> "*"
                else -> rawAns.take(1)
            }
            val keyAns = keyTokens.getOrElse(idx) { "-" }.trim().uppercase(Locale.ROOT).let {
                if (it.isBlank()) "-" else it.take(1)
            }

            normalizedStudentList.add(studentAns)

            val status = when {
                studentAns == "-" -> {
                    empty++
                    AnswerStatus.EMPTY
                }
                studentAns == "*" -> {
                    doubleMarked++
                    incorrect++
                    AnswerStatus.INCORRECT
                }
                keyAns == "-" -> {
                    empty++
                    AnswerStatus.EMPTY
                }
                studentAns == keyAns -> {
                    correct++
                    AnswerStatus.CORRECT
                }
                else -> {
                    incorrect++
                    AnswerStatus.INCORRECT
                }
            }

            evaluations.add(
                QuestionEvaluation(
                    questionNumber = idx + 1,
                    studentAnswer = studentAns,
                    correctAnswer = keyAns,
                    status = status
                )
            )
        }

        val net = calculateNet(correct, incorrect, wrongPenaltyDivisor)
        val boundedScore = ((net / questionTotal.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        val successPercentage = ((correct.toDouble() / questionTotal.toDouble()) * 100.0).coerceIn(0.0, 100.0)

        return OmrGradeSummary(
            correctCount = correct,
            incorrectCount = incorrect,
            emptyCount = empty,
            doubleMarkedCount = doubleMarked,
            netScore = net,
            score = boundedScore,
            successPercentage = successPercentage,
            formattedStudentAnswers = normalizedStudentList.joinToString(","),
            evaluations = evaluations
        )
    }

    fun calculateNet(correctCount: Int, incorrectCount: Int, wrongPenaltyDivisor: Int): Double {
        return if (wrongPenaltyDivisor > 0) {
            correctCount - (incorrectCount.toDouble() / wrongPenaltyDivisor.toDouble())
        } else {
            correctCount.toDouble()
        }
    }
}
