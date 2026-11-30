package com.example.ui.scanner

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.Exam
import com.example.data.ExamResult
import com.example.data.Student
import com.example.data.TestRepository
import com.example.omr.BubbleReadPosition
import com.example.omr.OmrBubbleReader
import com.example.omr.OmrGradingEngine
import com.example.omr.OmrPerspectiveProcessor
import com.example.omr.OmrTemplateCatalog
import com.example.utils.QuestionEvaluation
import com.example.utils.ReportExportData
import com.example.utils.ReportExportMapper
import com.example.utils.TopicPerformanceStat
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiScannerViewModel"

enum class ScanEngineMode(val label: String, val subtitle: String) {
    OFFLINE_LOCAL_OMR(
        label = "Çevrimdışı Hızlı OMR",
        subtitle = "İnternetsiz telefon içi perspektif düzeltme ve baloncuk okuma"
    ),
    HYBRID_AI_FALLBACK(
        label = "Akıllı Hibrit (AI + Çevrimdışı)",
        subtitle = "Çevrimiçiyken Gemini AI destekli, internetsizken otomatik yerel OMR"
    )
}

sealed interface ScanUiState {
    data object Idle : ScanUiState
    data class Scanning(val stageMessage: String) : ScanUiState
    data class Success(
        val result: ExamResult,
        val rectifiedBitmap: Bitmap? = null,
        val bubbleOverlays: List<BubbleReadPosition> = emptyList(),
        val evaluations: List<QuestionEvaluation> = emptyList(),
        val topicStats: List<TopicPerformanceStat> = emptyList(),
        val successPercentage: Double = 0.0,
        val doubleMarkedCount: Int = 0,
        val perspectiveApplied: Boolean = false,
        val lowLightEnhanced: Boolean = false,
        val usedOfflineEngine: Boolean = true,
        val autoMatchedStudent: Boolean = false,
        val detectedBookletType: String = "A",
        val examSnapshot: Exam? = null
    ) : ScanUiState
    data class Error(val message: String) : ScanUiState
}

class AiScannerViewModel : ViewModel() {
    private val _uiState = MutableStateFlow<ScanUiState>(ScanUiState.Idle)
    val uiState: StateFlow<ScanUiState> = _uiState.asStateFlow()

    private val aiReadSchema = Schema.obj(
        properties = mapOf(
            "studentAnswers" to Schema.string(
                description = "Comma separated student answers in order, using A,B,C,D,E, - for blank, * for double-marked"
            )
        )
    )

    private val model by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = aiReadSchema
            }
        )
    }

    fun gradeExamPaper(
        userId: String,
        exam: Exam,
        student: Student,
        allStudents: List<Student> = emptyList(),
        bitmap: Bitmap?,
        manualAnswers: String?,
        preferredBookletType: String = "A",
        engineMode: ScanEngineMode = ScanEngineMode.OFFLINE_LOCAL_OMR,
        repository: TestRepository,
        onSaved: (ExamResult) -> Unit = {}
    ) {
        viewModelScope.launch {
            _uiState.value = ScanUiState.Scanning("Optik form hizalanıyor ve perspektif düzeltiliyor...")
            try {
                val template = OmrTemplateCatalog.resolve(exam.templateId, exam.totalQuestions)
                var rectifiedBitmap: Bitmap? = null
                var perspectiveApplied = false
                var lowLightEnhanced = false
                var bubbleOverlays: List<BubbleReadPosition> = emptyList()
                var usedOfflineEngine = true
                var resolvedStudent = student
                var autoMatchedStudent = false
                var resolvedBooklet = preferredBookletType

                val rawStudentAnswers: String = if (!manualAnswers.isNullOrBlank()) {
                    if (bitmap != null) {
                        val rect = withContext(Dispatchers.Default) {
                            OmrPerspectiveProcessor.rectifyOpticalForm(bitmap)
                        }
                        rectifiedBitmap = rect.bitmap
                        perspectiveApplied = rect.perspectiveApplied
                        lowLightEnhanced = rect.lowLightEnhanced
                    }
                    manualAnswers
                } else if (bitmap != null) {
                    val rect = withContext(Dispatchers.Default) {
                        OmrPerspectiveProcessor.rectifyOpticalForm(bitmap)
                    }
                    rectifiedBitmap = rect.bitmap
                    perspectiveApplied = rect.perspectiveApplied
                    lowLightEnhanced = rect.lowLightEnhanced

                    _uiState.value = ScanUiState.Scanning("Öğrenci No, Kitapçık ve A/B/C/D/E baloncukları okunuyor...")

                    val localRead = withContext(Dispatchers.Default) {
                        OmrBubbleReader.readOpticalForm(rect.bitmap, template, exam.totalQuestions)
                    }
                    bubbleOverlays = localRead.bubbles

                    // Auto-match student by coded 4-digit student number if marked on form
                    if (!localRead.detectedStudentNumber.isNullOrBlank() && allStudents.isNotEmpty()) {
                        val code = localRead.detectedStudentNumber
                        val matched = allStudents.firstOrNull {
                            it.studentNumber == code || it.studentNumber.endsWith(code) || code.endsWith(it.studentNumber)
                        }
                        if (matched != null) {
                            resolvedStudent = matched
                            autoMatchedStudent = true
                        }
                    }

                    // Auto-select booklet A/B if coded on form
                    if (!localRead.detectedBookletType.isNullOrBlank()) {
                        resolvedBooklet = localRead.detectedBookletType
                    }

                    if (engineMode == ScanEngineMode.HYBRID_AI_FALLBACK) {
                        _uiState.value = ScanUiState.Scanning("Gemini AI doğrulaması yapılıyor...")
                        val aiAnswers = tryReadWithGeminiAi(rect.bitmap, exam, template.optionsCount)
                        if (!aiAnswers.isNullOrBlank()) {
                            usedOfflineEngine = false
                            aiAnswers
                        } else {
                            usedOfflineEngine = true
                            localRead.formattedAnswers
                        }
                    } else {
                        usedOfflineEngine = true
                        localRead.formattedAnswers
                    }
                } else {
                    throw IllegalArgumentException("Lütfen kamera ile bir optik form çekin veya cevapları girin.")
                }

                val activeAnswerKey = if (resolvedBooklet.equals("B", ignoreCase = true) && exam.answerKeyB.isNotBlank()) {
                    exam.answerKeyB
                } else {
                    exam.answerKey
                }

                val summary = OmrGradingEngine.gradeAnswers(
                    studentAnswersRaw = rawStudentAnswers,
                    answerKeyRaw = activeAnswerKey,
                    totalQuestions = exam.totalQuestions,
                    wrongPenaltyDivisor = exam.wrongPenaltyDivisor
                )

                val examResult = ExamResult(
                    userId = userId,
                    examId = exam.id,
                    examTitle = exam.title,
                    studentId = resolvedStudent.id,
                    studentName = resolvedStudent.name,
                    studentNumber = resolvedStudent.studentNumber,
                    bookletType = resolvedBooklet,
                    score = summary.score,
                    correctCount = summary.correctCount,
                    incorrectCount = summary.incorrectCount,
                    emptyCount = summary.emptyCount,
                    netScore = summary.netScore,
                    wrongPenaltyDivisor = exam.wrongPenaltyDivisor,
                    studentAnswers = summary.formattedStudentAnswers
                )

                val saveResult = repository.saveResult(
                    userId = userId,
                    result = examResult,
                    exam = exam,
                    student = resolvedStudent
                )
                val persisted = saveResult.getOrDefault(examResult)

                val topicStats = computeTopicStatsForResult(persisted, exam, activeAnswerKey)

                _uiState.value = ScanUiState.Success(
                    result = persisted,
                    rectifiedBitmap = rectifiedBitmap,
                    bubbleOverlays = bubbleOverlays,
                    evaluations = summary.evaluations,
                    topicStats = topicStats,
                    successPercentage = summary.successPercentage,
                    doubleMarkedCount = summary.doubleMarkedCount,
                    perspectiveApplied = perspectiveApplied,
                    lowLightEnhanced = lowLightEnhanced,
                    usedOfflineEngine = usedOfflineEngine,
                    autoMatchedStudent = autoMatchedStudent,
                    detectedBookletType = resolvedBooklet,
                    examSnapshot = exam
                )
                onSaved(persisted)
            } catch (e: Exception) {
                Log.e(TAG, "Grading failed", e)
                _uiState.value = ScanUiState.Error(e.localizedMessage ?: "Sınav değerlendirilemedi.")
            }
        }
    }

    fun updateAnswerFromErrorCorrection(
        userId: String,
        questionIndexZeroBased: Int,
        newAnswer: String,
        repository: TestRepository
    ) {
        val current = _uiState.value as? ScanUiState.Success ?: return
        val exam = current.examSnapshot ?: return

        viewModelScope.launch {
            val currentTokens = com.example.utils.parseAnswerTokens(current.result.studentAnswers).toMutableList()
            while (currentTokens.size < exam.totalQuestions) {
                currentTokens.add("-")
            }
            if (questionIndexZeroBased in currentTokens.indices) {
                currentTokens[questionIndexZeroBased] = newAnswer
            }

            val activeAnswerKey = if (current.detectedBookletType.equals("B", ignoreCase = true) && exam.answerKeyB.isNotBlank()) {
                exam.answerKeyB
            } else {
                exam.answerKey
            }

            val updatedRaw = currentTokens.joinToString(",")
            val summary = OmrGradingEngine.gradeAnswers(
                studentAnswersRaw = updatedRaw,
                answerKeyRaw = activeAnswerKey,
                totalQuestions = exam.totalQuestions,
                wrongPenaltyDivisor = exam.wrongPenaltyDivisor
            )

            val updatedResult = current.result.copy(
                score = summary.score,
                correctCount = summary.correctCount,
                incorrectCount = summary.incorrectCount,
                emptyCount = summary.emptyCount,
                netScore = summary.netScore,
                studentAnswers = summary.formattedStudentAnswers
            )

            val updatedOverlays = current.bubbleOverlays.map { bubble ->
                if (bubble.questionNumber == questionIndexZeroBased + 1) {
                    bubble.copy(
                        isSelected = bubble.optionLabel.equals(newAnswer, ignoreCase = true),
                        isDoubleMarked = false
                    )
                } else {
                    bubble
                }
            }

            repository.updateExistingResult(userId, updatedResult, exam)
            val topicStats = computeTopicStatsForResult(updatedResult, exam, activeAnswerKey)

            _uiState.value = current.copy(
                result = updatedResult,
                bubbleOverlays = updatedOverlays,
                evaluations = summary.evaluations,
                topicStats = topicStats,
                successPercentage = summary.successPercentage,
                doubleMarkedCount = summary.doubleMarkedCount
            )
        }
    }

    private fun computeTopicStatsForResult(
        result: ExamResult,
        exam: Exam,
        activeAnswerKey: String
    ): List<TopicPerformanceStat> {
        if (exam.topicMapping.isBlank()) return emptyList()
        val exportItem = ReportExportData(
            id = result.id,
            examId = result.examId,
            examTitle = result.examTitle,
            subject = exam.subject,
            examDate = exam.date,
            studentName = result.studentName,
            studentNumber = result.studentNumber,
            className = "-",
            score = result.score,
            correctCount = result.correctCount,
            incorrectCount = result.incorrectCount,
            emptyCount = result.emptyCount,
            studentAnswers = result.studentAnswers,
            answerKey = activeAnswerKey,
            wrongPenaltyDivisor = exam.wrongPenaltyDivisor,
            bookletType = result.bookletType,
            topicMapping = exam.topicMapping
        )
        return ReportExportMapper.computeTopicStats(listOf(exportItem))
    }

    private suspend fun tryReadWithGeminiAi(bitmap: Bitmap, exam: Exam, optionsCount: Int): String? {
        return runCatching {
            val maxOpt = if (optionsCount <= 4) "A,B,C,D" else "A,B,C,D,E"
            val prompt = "Read the marked bubbles on this optical answer sheet for ${exam.totalQuestions} questions " +
                "(options $maxOpt). Return comma-separated studentAnswers in exact question order 1..${exam.totalQuestions}. " +
                "Use '-' for blank and '*' if multiple bubbles are marked on the same question."
            val response = withTimeout(25_000L) {
                model.generateContent(
                    content {
                        text(prompt)
                        image(bitmap)
                    }
                )
            }
            val jsonText = response.text ?: return@runCatching null
            JSONObject(jsonText).optString("studentAnswers").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun resetState() {
        _uiState.value = ScanUiState.Idle
    }
}
