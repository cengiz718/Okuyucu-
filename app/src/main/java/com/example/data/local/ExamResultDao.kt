package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ExamResultDao {
    @Query("SELECT * FROM past_exam_results ORDER BY gradedTimestamp DESC")
    fun getAllResults(): Flow<List<ExamResultEntity>>

    @Query("SELECT * FROM past_exam_results WHERE isSynced = 0 ORDER BY gradedTimestamp DESC")
    suspend fun getUnsyncedResults(): List<ExamResultEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertResult(result: ExamResultEntity): Long

    @Query("UPDATE past_exam_results SET isSynced = 1, cloudDocId = :cloudDocId WHERE id = :localId")
    suspend fun markResultSynced(localId: Long, cloudDocId: String)

    @Query("DELETE FROM past_exam_results WHERE id = :resultId")
    suspend fun deleteResult(resultId: Long)
}
