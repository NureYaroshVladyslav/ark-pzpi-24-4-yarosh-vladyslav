package com.smartnutrition.data.local.entity

import androidx.room.Entity

/** A successful empty day has a state row too. */
@Entity(tableName = "diary_cache_state", primaryKeys = ["ownerId", "date"])
data class DiaryCacheStateEntity(val ownerId: String, val date: String, val fetchedAtMillis: Long)
