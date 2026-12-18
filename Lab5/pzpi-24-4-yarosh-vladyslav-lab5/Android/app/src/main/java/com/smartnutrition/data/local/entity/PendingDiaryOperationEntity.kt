package com.smartnutrition.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Immutable request data; only the blocked reason may be changed after enqueue. */
@Entity(
    tableName = "pending_diary_operations",
    indices = [
        Index(value = ["ownerId", "operationId"], unique = true),
        Index(value = ["ownerId", "sequence"])
    ]
)
data class PendingDiaryOperationEntity(
    @PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val ownerId: String,
    val operationId: String,
    val method: String,
    val diaryDate: String,
    val entryId: String?,
    val bodyJson: String?,
    val createdAtMillis: Long,
    val blockedReason: String? = null,
    val expectedVersion: Int? = null
)
