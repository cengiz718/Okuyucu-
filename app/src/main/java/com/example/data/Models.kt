package com.example.data

import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.util.Date

const val OFFLINE_USER_ID = "offline_local"

@IgnoreExtraProperties
data class Exam(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val subject: String = "",
    val date: String = "",
    val totalQuestions: Int = 20,
    val answerKey: String = "", // Kitapçık A cevap anahtarı
    val answerKeyB: String = "", // İsteğe bağlı Kitapçık B cevap anahtarı
    val topicMapping: String = "", // Örn: "1-10: Matematik - Sayılar, 11-20: Fen - Kuvvet"
    val templateId: String = "optic_20_5",
    val wrongPenaltyDivisor: Int = 4,
    @ServerTimestamp val createdAt: Date? = null
)

@IgnoreExtraProperties
data class Student(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val studentNumber: String = "",
    val className: String = "",
    @ServerTimestamp val createdAt: Date? = null
)

@IgnoreExtraProperties
data class ExamResult(
    @DocumentId val id: String = "",
    val userId: String = "",
    val examId: String = "",
    val examTitle: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val studentNumber: String = "",
    val bookletType: String = "A",
    val score: Double = 0.0,
    val correctCount: Int = 0,
    val incorrectCount: Int = 0,
    val emptyCount: Int = 0,
    val netScore: Double = 0.0,
    val wrongPenaltyDivisor: Int = 4,
    val studentAnswers: String = "",
    @ServerTimestamp val gradedAt: Date? = null
)
