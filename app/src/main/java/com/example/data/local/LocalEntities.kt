package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Entity(tableName = "local_exams")
data class ExamEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String,
    val subject: String,
    val date: String,
    val totalQuestions: Int,
    val answerKey: String,
    val answerKeyB: String = "",
    val topicMapping: String = "",
    val templateId: String = "optic_20_5",
    val wrongPenaltyDivisor: Int = 4,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val isSynced: Boolean = false
)

@Entity(tableName = "local_students")
data class StudentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val studentNumber: String,
    val className: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val isSynced: Boolean = false
)

@Dao
interface ExamDao {
    @Query("SELECT * FROM local_exams ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<ExamEntity>>

    @Query("SELECT * FROM local_exams WHERE isSynced = 0")
    suspend fun getUnsynced(): List<ExamEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(exam: ExamEntity)

    @Query("UPDATE local_exams SET isSynced = 1 WHERE id = :id")
    suspend fun markSynced(id: String)

    @Query("DELETE FROM local_exams WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface StudentDao {
    @Query("SELECT * FROM local_students ORDER BY name ASC")
    fun observeAll(): Flow<List<StudentEntity>>

    @Query("SELECT * FROM local_students WHERE isSynced = 0")
    suspend fun getUnsynced(): List<StudentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(student: StudentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(students: List<StudentEntity>)

    @Query("UPDATE local_students SET isSynced = 1 WHERE id = :id")
    suspend fun markSynced(id: String)

    @Query("DELETE FROM local_students WHERE id = :id")
    suspend fun deleteById(id: String)
}
