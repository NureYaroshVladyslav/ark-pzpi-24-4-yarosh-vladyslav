package com.smartnutrition.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** A row exists even when a successfully fetched catalog contains no products. */
@Entity(tableName = "catalog_cache_state")
data class CatalogCacheStateEntity(
    @PrimaryKey val ownerId: String,
    val fetchedAtMillis: Long
)
