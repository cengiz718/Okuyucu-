package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.local.AppDatabase
import com.example.data.local.ExamEntity
import com.example.data.local.ExamResultEntity
import com.example.data.local.StudentEntity
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class TestRepository(context: Context) {
    private val dbId = context.getString(R.string.firestore_database_id)
    // Cloud sync is optional. Without google-services.json there is no default FirebaseApp;
    // keep all core exam, student and result features available through the local Room database.
    private val firestore: FirebaseFirestore? = runCatching {
        if (FirebaseApp.getApps(context).isEmpty()) null else FirebaseFirestore.getInstance(dbId)
    }.onFailure { Log.w("TestRepository", "Firebase unavailable; using local database only", it) }
        .getOrNull()
    private val localDb = AppDatabase.getDatabase(context)
    private val examDao = localDb.examDao()
    private val studentDao = localDb.studentDao()
    private val resultDao = localDb.examResultDao()
    private val dateFormatter = SimpleDateFormat("dd.MM.yyyy", Locale("tr", "TR"))

    fun observeExams(userId: String): Flow<List<Exam>> {
        val localFlow = examDao.observeAll().map { entities ->
            entities.map { entity ->
                Exam(
                    id = entity.id,
                    userId = userId,
                    title = entity.title,
                    subject = entity.subject,
                    date = entity.date,
                    totalQuestions = entity.totalQuestions,
                    answerKey = entity.answerKey,
                    answerKeyB = entity.answerKeyB,
                    topicMapping = entity.topicMapping,
                    templateId = entity.templateId,
                    wrongPenaltyDivisor = entity.wrongPenaltyDivisor,
                    createdAt = Date(entity.createdAtMillis)
                )
            }
        }
        if (firestore == null || userId.isBlank() || userId == OFFLINE_USER_ID) {
            return localFlow
        }

        val cloudFlow = callbackFlow {
            val listener = firestore!!.collection("users")
                .document(userId)
                .collection("exams")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.w("TestRepository", "Firestore observeExams fallback to local", error)
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val exams = snapshot?.documents?.mapNotNull { doc ->
                        doc.toObject(Exam::class.java)?.copy(id = doc.id)
                    } ?: emptyList()
                    trySend(exams)
                }
            awaitClose { listener.remove() }
        }

        return combine(cloudFlow, localFlow) { cloudList, localList ->
            val cloudIds = cloudList.map { it.id }.toSet()
            cloudList + localList.filter { it.id !in cloudIds }
        }
    }

    suspend fun addExam(userId: String, exam: Exam): Result<Unit> {
        val examId = exam.id.ifBlank { UUID.randomUUID().toString() }
        val today = exam.date.ifBlank { dateFormatter.format(Date()) }
        val resolvedExam = exam.copy(id = examId, userId = userId, date = today)

        examDao.upsert(
            ExamEntity(
                id = examId,
                title = resolvedExam.title,
                subject = resolvedExam.subject,
                date = today,
                totalQuestions = resolvedExam.totalQuestions,
                answerKey = resolvedExam.answerKey,
                answerKeyB = resolvedExam.answerKeyB,
                topicMapping = resolvedExam.topicMapping,
                templateId = resolvedExam.templateId,
                wrongPenaltyDivisor = resolvedExam.wrongPenaltyDivisor,
                createdAtMillis = resolvedExam.createdAt?.time ?: System.currentTimeMillis(),
                isSynced = false
            )
        )

        if (firestore != null && userId.isNotBlank() && userId != OFFLINE_USER_ID) {
            runCatching {
                withTimeoutOrNull(4_000L) {
                    firestore!!.collection("users").document(userId)
                        .collection("exams").document(examId)
                        .set(resolvedExam)
                        .await()
                    examDao.markSynced(examId)
                }
            }.onFailure { e ->
                Log.w("TestRepository", "Saved exam locally (offline sync pending)", e)
            }
        }
        return Result.success(Unit)
    }

    suspend fun deleteExam(userId: String, examId: String): Result<Unit> {
        examDao.deleteById(examId)
        if (firestore != null && userId.isNotBlank() && userId != OFFLINE_USER_ID) {
            runCatching {
                withTimeoutOrNull(4_000L) {
                    firestore!!.collection("users").document(userId)
                        .collection("exams").document(examId)
                        .delete()
                        .await()
                }
            }.onFailure { e ->
                Log.w("TestRepository", "Deleted exam locally; cloud delete failed", e)
            }
        }
        return Result.success(Unit)
    }

    fun observeStudents(userId: String): Flow<List<Student>> {
        val localFlow = studentDao.observeAll().map { entities ->
            entities.map { entity ->
                Student(
                    id = entity.id,
                    userId = userId,
                    name = entity.name,
                    studentNumber = entity.studentNumber,
                    className = entity.className,
                    createdAt = Date(entity.createdAtMillis)
                )
            }
        }
        if (firestore == null || userId.isBlank() || userId == OFFLINE_USER_ID) {
            return localFlow
        }

        val cloudFlow = callbackFlow {
            val listener = firestore!!.collection("users")
                .document(userId)
                .collection("students")
                .orderBy("name")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.w("TestRepository", "Firestore observeStudents fallback to local", error)
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val students = snapshot?.documents?.mapNotNull { doc ->
                        doc.toObject(Student::class.java)?.copy(id = doc.id)
                    } ?: emptyList()
                    trySend(students)
                }
            awaitClose { listener.remove() }
        }

        return combine(cloudFlow, localFlow) { cloudList, localList ->
            val cloudIds = cloudList.map { it.id }.toSet()
            (cloudList + localList.filter { it.id !in cloudIds }).sortedBy { it.name.lowercase(Locale.ROOT) }
        }
    }

    suspend fun addStudent(userId: String, student: Student): Result<Student> {
        val studentId = student.id.ifBlank { UUID.randomUUID().toString() }
        val resolvedStudent = student.copy(id = studentId, userId = userId)

        studentDao.upsert(
            StudentEntity(
                id = studentId,
                name = resolvedStudent.name,
                studentNumber = resolvedStudent.studentNumber,
                className = resolvedStudent.className,
                createdAtMillis = resolvedStudent.createdAt?.time ?: System.currentTimeMillis(),
                isSynced = false
            )
        )

        if (firestore != null && userId.isNotBlank() && userId != OFFLINE_USER_ID) {
            runCatching {
                withTimeoutOrNull(4_000L) {
                    firestore!!.collection("users").document(userId)
                        .collection("students").document(studentId)
                        .set(resolvedStudent)
                        .await()
                    studentDao.markSynced(studentId)
                }
            }.onFailure { e ->
                Log.w("TestRepository", "Saved student locally (offline sync pending)", e)
            }
        }
        return Result.success(resolvedStudent)
    }

    suspend fun addStudentsBatch(userId: String, students: List<Student>): Result<Int> {
        if (students.isEmpty()) return Result.success(0)
        val now = System.currentTimeMillis()
        val resolvedList = students.map { st ->
            st.copy(id = st.id.ifBlank { UUID.randomUUID().toString() }, userId = userId)
        }
        studentDao.upsertAll(
            resolvedList.map { st ->
                StudentEntity(
                    id = st.id,
                    name = st.name,
                    studentNumber = st.studentNumber,
                    className = st.className,
                    createdAtMillis = now,
                    isSynced = false
                )
            }
        )
        if (firestore != null && userId.isNotBlank() && userId != OFFLINE_USER_ID) {
            runCatching {
                withTimeoutOrNull(8_000L) {
                    val col = firestore!!.collection("users").document(userId).collection("students")
                    resolvedList.forEach { st ->
                        col.document(st.id).set(st).await()
                        studentDao.markSynced(st.id)
                    }
                }
            }.onFailure { e ->
                Log.w("TestRepository", "Batch students saved locally (offline sync pending)", e)
            }
        }
        return Result.success(resolvedList.size)
    }

    suspend fun deleteStudent(userId: String, studentId: String): Result<Unit> {
        studentDao.deleteById(studentId)
        if (firestore != null && userId.isNotBlank() && userId != OFFLINE_USER_ID) {
            runCatching {
                withTimeoutOrNull(4_000L) {
                    firestore!!.collection("users").document(userId)
                        .collection("students").document(studentId)
                        .delete()
                        .await()
                }
            }.onFailure { e ->
                Log.w("TestRepository", "Deleted student locally; cloud delete failed", e)
            }
        }
        return Result.success(Unit)
    }

    fun observeResults(userId: String): Flow<List<ExamResult>> {
        val localFlow = resultDao.getAllResults().map { entities ->
            entities.map { entity ->
                ExamResult(
                    id = entity.cloudDocId.ifBlank { "local_${entity.id}" },
                    userId = userId,
                    examId = entity.examId,
                    examTitle = entity.examTitle,
                    studentId = "",
                    studentName = entity.studentName.ifBlank { entity.studentIdentifier },
                    studentNumber = entity.studentNumber,
                    bookletType = entity.bookletType,
                    score = entity.score,
                    correctCount = entity.correctCount,
                    incorrectCount = entity.incorrectCount,
                    emptyCount = entity.emptyCount,
                    netScore = entity.netScore,
                    wrongPenaltyDivisor = entity.wrongPenaltyDivisor,
                    studentAnswers = entity.studentAnswers,
                    gradedAt = Date(entity.gradedTimestamp)
                )
            }
        }
        if (firestore == null || userId.isBlank() || userId == OFFLINE_USER_ID) {
            return localFlow
        }

        val cloudFlow = callbackFlow {
            val listener = firestore!!.collection("users")
                .document(userId)
                .collection("results")
                .orderBy("gradedAt", Query.Direction.DESCENDING)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.w("TestRepository", "Firestore observeResults fallback to local", error)
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val results = snapshot?.documents?.mapNotNull { doc ->
                        doc.toObject(ExamResult::class.java)?.copy(id = doc.id)
                    } ?: emptyList()
                    trySend(results)
                }
            awaitClose { listener.remove() }
        }

        return combine(cloudFlow, localFlow) { cloudList, localList ->
            val cloudKeys = cloudList.map { "${it.examTitle}|${it.studentNumber}|${it.studentName}" }.toSet()
            val pendingLocal = localList.filter {
                val key = "${it.examTitle}|${it.studentNumber}|${it.studentName}"
                key !in cloudKeys
            }
            cloudList + pendingLocal
        }
    }

    suspend fun saveResult(userId: String, result: ExamResult, exam: Exam? = null, student: Student? = null): Result<ExamResult> {
        val docId = result.id.takeIf { it.isNotBlank() && !it.startsWith("local_") } ?: UUID.randomUUID().toString()
        val resolvedResult = result.copy(id = docId, userId = userId)
        val dateString = exam?.date?.takeIf { it.isNotBlank() } ?: dateFormatter.format(resolvedResult.gradedAt ?: Date())
        val activeKey = if (resolvedResult.bookletType.equals("B", ignoreCase = true) && !exam?.answerKeyB.isNullOrBlank()) {
            exam!!.answerKeyB
        } else {
            exam?.answerKey.orEmpty()
        }

        val localId = resultDao.insertResult(
            ExamResultEntity(
                examTitle = resolvedResult.examTitle,
                examDate = dateString,
                score = resolvedResult.score,
                studentIdentifier = "${resolvedResult.studentName} (${resolvedResult.studentNumber})",
                gradedTimestamp = resolvedResult.gradedAt?.time ?: System.currentTimeMillis(),
                examId = resolvedResult.examId,
                subject = exam?.subject.orEmpty(),
                studentName = resolvedResult.studentName,
                studentNumber = resolvedResult.studentNumber,
                className = student?.className.orEmpty(),
                bookletType = resolvedResult.bookletType,
                correctCount = resolvedResult.correctCount,
                incorrectCount = resolvedResult.incorrectCount,
                emptyCount = resolvedResult.emptyCount,
                netScore = resolvedResult.netScore,
                wrongPenaltyDivisor = resolvedResult.wrongPenaltyDivisor,
                studentAnswers = resolvedResult.studentAnswers,
                answerKey = activeKey,
                topicMapping = exam?.topicMapping.orEmpty(),
                isSynced = false,
                cloudDocId = docId
            )
        )

        if (firestore != null && userId.isNotBlank() && userId != OFFLINE_USER_ID) {
            runCatching {
                withTimeoutOrNull(4_000L) {
                    firestore!!.collection("users").document(userId)
                        .collection("results").document(docId)
                        .set(resolvedResult)
                        .await()
                    resultDao.markResultSynced(localId, docId)
                }
            }.onFailure { e ->
                Log.w("TestRepository", "Result saved offline in Room; Firestore sync pending", e)
            }
        }
        return Result.success(resolvedResult)
    }

    suspend fun updateExistingResult(userId: String, updated: ExamResult, exam: Exam? = null, localEntityId: Long? = null): Result<Unit> {
        if (localEntityId != null && localEntityId > 0L) {
            resultDao.insertResult(
                ExamResultEntity(
                    id = localEntityId,
                    examTitle = updated.examTitle,
                    examDate = dateFormatter.format(updated.gradedAt ?: Date()),
                    score = updated.score,
                    studentIdentifier = "${updated.studentName} (${updated.studentNumber})",
                    gradedTimestamp = updated.gradedAt?.time ?: System.currentTimeMillis(),
                    examId = updated.examId,
                    subject = exam?.subject.orEmpty(),
                    studentName = updated.studentName,
                    studentNumber = updated.studentNumber,
                    bookletType = updated.bookletType,
                    correctCount = updated.correctCount,
                    incorrectCount = updated.incorrectCount,
                    emptyCount = updated.emptyCount,
                    netScore = updated.netScore,
                    wrongPenaltyDivisor = updated.wrongPenaltyDivisor,
                    studentAnswers = updated.studentAnswers,
                    answerKey = exam?.answerKey.orEmpty(),
                    topicMapping = exam?.topicMapping.orEmpty(),
                    isSynced = false,
                    cloudDocId = updated.id
                )
            )
        }
        if (firestore != null && userId.isNotBlank() && userId != OFFLINE_USER_ID && updated.id.isNotBlank() && !updated.id.startsWith("local_")) {
            runCatching {
                withTimeoutOrNull(4_000L) {
                    firestore!!.collection("users").document(userId)
                        .collection("results").document(updated.id)
                        .set(updated.copy(userId = userId))
                        .await()
                }
            }
        }
        return Result.success(Unit)
    }
}
