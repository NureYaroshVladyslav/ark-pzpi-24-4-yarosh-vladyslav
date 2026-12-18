package com.smartnutrition.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.smartnutrition.data.local.entity.CachedDiaryEntryEntity
import com.smartnutrition.data.local.entity.DiaryCacheStateEntity

data class DiaryCacheSnapshot(val entries: List<CachedDiaryEntryEntity>, val fetchedAtMillis: Long)

@Dao
abstract class DiaryCacheDao {
    @Query("SELECT * FROM cached_diary_entries WHERE ownerId = :ownerId AND date = :date ORDER BY position, entryId")
    protected abstract suspend fun readEntries(ownerId: String, date: String): List<CachedDiaryEntryEntity>

    @Query("SELECT * FROM diary_cache_state WHERE ownerId = :ownerId AND date = :date LIMIT 1")
    protected abstract suspend fun readState(ownerId: String, date: String): DiaryCacheStateEntity?

    @Query("DELETE FROM cached_diary_entries WHERE ownerId = :ownerId AND date = :date")
    protected abstract suspend fun deleteEntries(ownerId: String, date: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insertEntries(entries: List<CachedDiaryEntryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun writeState(state: DiaryCacheStateEntity)

    @Transaction
    open suspend fun readSnapshot(ownerId: String, date: String): DiaryCacheSnapshot? {
        require(ownerId.isNotBlank())
        val state = readState(ownerId, date) ?: return null
        return DiaryCacheSnapshot(readEntries(ownerId, date), state.fetchedAtMillis)
    }

    @Transaction
    open suspend fun replaceSnapshot(ownerId: String, date: String,
        entries: List<CachedDiaryEntryEntity>, fetchedAtMillis: Long) {
        require(ownerId.isNotBlank() && fetchedAtMillis > 0)
        require(entries.all { it.ownerId == ownerId && it.date == date && it.entryId.isNotBlank() })
        require(entries.map { it.entryId }.distinct().size == entries.size)
        deleteEntries(ownerId, date)
        if (entries.isNotEmpty()) insertEntries(entries)
        writeState(DiaryCacheStateEntity(ownerId, date, fetchedAtMillis))
    }
}
