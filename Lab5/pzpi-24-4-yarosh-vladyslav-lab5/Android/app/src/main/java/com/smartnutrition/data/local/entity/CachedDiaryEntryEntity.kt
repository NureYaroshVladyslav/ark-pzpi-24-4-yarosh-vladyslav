package com.smartnutrition.data.local.entity

import androidx.room.Entity
import com.smartnutrition.data.remote.ServerDiaryEntry
import com.smartnutrition.domain.model.Nutrients

@Entity(tableName = "cached_diary_entries", primaryKeys = ["ownerId", "date", "entryId"])
data class CachedDiaryEntryEntity(
    val ownerId: String,
    val date: String,
    val entryId: String,
    val productId: String?,
    val name: String,
    val meal: String,
    val grams: Double,
    val caloriesKcal: Double,
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double,
    val position: Int,
    val version: Int? = null,
    val measurementId: String? = null,
    val measurementSource: String? = null
) {
    fun toEntry() = ServerDiaryEntry(entryId, productId, name, date, meal, grams,
        Nutrients(caloriesKcal, proteinGrams, fatGrams, carbsGrams), version, measurementId, measurementSource)

    companion object {
        fun fromEntry(ownerId: String, entry: ServerDiaryEntry, position: Int) =
            CachedDiaryEntryEntity(ownerId, entry.date, entry.id, entry.productId, entry.name,
                entry.meal, entry.grams, entry.nutrients.caloriesKcal, entry.nutrients.proteinGrams,
                entry.nutrients.fatGrams, entry.nutrients.carbsGrams, position, entry.version,
                entry.measurementId, entry.measurementSource)
    }
}
