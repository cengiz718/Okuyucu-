package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "past_exam_results")
data class ExamResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val examTitle: String,
    val examDate: String,
    val score: Double,
    val studentIdentifier: String,
    val gradedTimestamp: Long = System.currentTimeMillis(),
    val examId: String = "",
    val subject: String = "",
    val studentName: String = "",
    val studentNumber: String = "",
    val className: String = "",
    val bookletType: String = "A",
    val correctCount: Int = 0,
    val incorrectCount: Int = 0,
    val emptyCount: Int = 0,
    val netScore: Double = 0.0,
    val wrongPenaltyDivisor: Int = 4,
    val studentAnswers: String = "",
    val answerKey: String = "",
    val topicMapping: String = "",
    val isSynced: Boolean = false,
    val cloudDocId: String = ""
)
