package com.smartnutrition.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.smartnutrition.data.local.entity.PendingDiaryOperationEntity
import kotlinx.coroutines.flow.Flow

/** A durable FIFO per account. A blocked head must not be skipped. */
@Dao
interface PendingDiaryOperationDao {
    // Never REPLACE: a queued request must retain its original key and payload.
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun enqueue(operation: PendingDiaryOperationEntity): Long

    @Query("SELECT * FROM pending_diary_operations WHERE ownerId = :ownerId ORDER BY sequence ASC")
    suspend fun list(ownerId: String): List<PendingDiaryOperationEntity>

    @Query("SELECT * FROM pending_diary_operations WHERE ownerId = :ownerId ORDER BY sequence ASC LIMIT 1")
    suspend fun first(ownerId: String): PendingDiaryOperationEntity?

    @Query("SELECT COUNT(*) FROM pending_diary_operations WHERE ownerId = :ownerId")
    fun observeCount(ownerId: String): Flow<Int>

    @Query("SELECT * FROM pending_diary_operations WHERE ownerId = :ownerId ORDER BY sequence ASC")
    fun observeOperations(ownerId: String): Flow<List<PendingDiaryOperationEntity>>

    // Called by the sync coordinator only after a confirmed server result.
    @Query("DELETE FROM pending_diary_operations WHERE ownerId = :ownerId AND operationId = :operationId AND blockedReason IS NULL")
    suspend fun acknowledge(ownerId: String, operationId: String): Int

    @Query("DELETE FROM pending_diary_operations WHERE ownerId = :ownerId AND operationId = :operationId AND blockedReason = :reason")
    suspend fun discardBlocked(ownerId: String, operationId: String, reason: String): Int

    // Explicit user decision: keep the FIFO position, but use a NEW idempotency key.
    @Query("UPDATE pending_diary_operations SET operationId = :newId, expectedVersion = :version, diaryDate = :date, blockedReason = NULL WHERE ownerId = :ownerId AND operationId = :oldId AND blockedReason = :reason")
    suspend fun replaceBlocked(ownerId: String, oldId: String, reason: String, newId: String, version: Int, date: String): Int

    @Query("UPDATE pending_diary_operations SET blockedReason = :reason WHERE ownerId = :ownerId AND operationId = :operationId AND blockedReason IS NULL")
    suspend fun markBlocked(ownerId: String, operationId: String, reason: String): Int
}
