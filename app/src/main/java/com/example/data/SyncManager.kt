package com.example.data

import android.content.Context
import com.example.R
import com.example.data.local.AppDatabase
import com.example.data.local.ExamResultEntity
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.UUID

data class SyncSummary(
    val syncedExams: Int,
    val syncedStudents: Int,
    val syncedResults: Int
)

class SyncManager(private val context: Context, private val testRepository: TestRepository) {
    private val db = AppDatabase.getDatabase(context)
    private val roomDao = db.examResultDao()
    private val examDao = db.examDao()
    private val studentDao = db.studentDao()
    private val firestore = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))

    suspend fun syncLocalToCloud(userId: String): Result<SyncSummary> {
        if (userId.isBlank() || userId == OFFLINE_USER_ID) {
            return Result.failure(IllegalStateException("Bulut yedeklemesi için önce Google hesabıyla giriş yapın."))
        }

        return try {
            var examsCount = 0
            var studentsCount = 0
            var resultsCount = 0

            val unsyncedExams = examDao.getUnsynced()
            for (examEntity in unsyncedExams) {
                val exam = Exam(
                    id = examEntity.id,
                    userId = userId,
                    title = examEntity.title,
                    subject = examEntity.subject,
                    date = examEntity.date,
                    totalQuestions = examEntity.totalQuestions,
                    answerKey = examEntity.answerKey,
                    answerKeyB = examEntity.answerKeyB,
                    topicMapping = examEntity.topicMapping,
                    templateId = examEntity.templateId,
                    wrongPenaltyDivisor = examEntity.wrongPenaltyDivisor,
                    createdAt = Date(examEntity.createdAtMillis)
                )
                firestore.collection("users").document(userId)
                    .collection("exams").document(exam.id)
                    .set(exam).await()
                examDao.markSynced(examEntity.id)
                examsCount++
            }

            val unsyncedStudents = studentDao.getUnsynced()
            for (studentEntity in unsyncedStudents) {
                val student = Student(
                    id = studentEntity.id,
                    userId = userId,
                    name = studentEntity.name,
                    studentNumber = studentEntity.studentNumber,
                    className = studentEntity.className,
                    createdAt = Date(studentEntity.createdAtMillis)
                )
                firestore.collection("users").document(userId)
                    .collection("students").document(student.id)
                    .set(student).await()
                studentDao.markSynced(studentEntity.id)
                studentsCount++
            }

            val unsyncedResults = roomDao.getUnsyncedResults()
            for (local in unsyncedResults) {
                val docId = local.cloudDocId.ifBlank { UUID.randomUUID().toString() }
                val examResult = ExamResult(
                    id = docId,
                    userId = userId,
                    examId = local.examId,
                    examTitle = local.examTitle,
                    studentName = local.studentName.ifBlank { local.studentIdentifier },
                    studentNumber = local.studentNumber,
                    bookletType = local.bookletType,
                    score = local.score,
                    correctCount = local.correctCount,
                    incorrectCount = local.incorrectCount,
                    emptyCount = local.emptyCount,
                    netScore = local.netScore,
                    wrongPenaltyDivisor = local.wrongPenaltyDivisor,
                    studentAnswers = local.studentAnswers,
                    gradedAt = Date(local.gradedTimestamp)
                )
                firestore.collection("users").document(userId)
                    .collection("results").document(docId)
                    .set(examResult).await()
                roomDao.markResultSynced(local.id, docId)
                resultsCount++
            }

            Result.success(SyncSummary(examsCount, studentsCount, resultsCount))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveLocalResult(
        examTitle: String,
        examDate: String,
        score: Double,
        studentIdentifier: String,
        examId: String = "",
        subject: String = "",
        studentName: String = "",
        studentNumber: String = "",
        className: String = "",
        bookletType: String = "A",
        correctCount: Int = 0,
        incorrectCount: Int = 0,
        emptyCount: Int = 0,
        netScore: Double = 0.0,
        wrongPenaltyDivisor: Int = 4,
        studentAnswers: String = "",
        answerKey: String = "",
        topicMapping: String = ""
    ) {
        val entity = ExamResultEntity(
            examTitle = examTitle,
            examDate = examDate,
            score = score,
            studentIdentifier = studentIdentifier,
            examId = examId,
            subject = subject,
            studentName = studentName,
            studentNumber = studentNumber,
            className = className,
            bookletType = bookletType,
            correctCount = correctCount,
            incorrectCount = incorrectCount,
            emptyCount = emptyCount,
            netScore = netScore,
            wrongPenaltyDivisor = wrongPenaltyDivisor,
            studentAnswers = studentAnswers,
            answerKey = answerKey,
            topicMapping = topicMapping,
            isSynced = false
        )
        roomDao.insertResult(entity)
    }
}
