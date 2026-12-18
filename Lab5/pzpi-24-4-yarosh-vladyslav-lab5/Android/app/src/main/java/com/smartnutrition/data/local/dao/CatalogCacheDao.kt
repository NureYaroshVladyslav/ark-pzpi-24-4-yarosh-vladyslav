package com.smartnutrition.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.smartnutrition.data.local.entity.CachedProductEntity
import com.smartnutrition.data.local.entity.CatalogCacheStateEntity

data class CatalogCacheSnapshot(
    val products: List<CachedProductEntity>,
    val fetchedAtMillis: Long
)

@Dao
abstract class CatalogCacheDao {
    @Query("SELECT * FROM cached_products WHERE ownerId = :ownerId ORDER BY position, productId")
    protected abstract suspend fun readProducts(ownerId: String): List<CachedProductEntity>

    @Query("SELECT * FROM cached_products WHERE ownerId = :ownerId AND productId = :productId LIMIT 1")
    abstract suspend fun findProduct(ownerId: String, productId: String): CachedProductEntity?

    @Query("SELECT * FROM catalog_cache_state WHERE ownerId = :ownerId LIMIT 1")
    protected abstract suspend fun readState(ownerId: String): CatalogCacheStateEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insertProducts(products: List<CachedProductEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun writeState(state: CatalogCacheStateEntity)

    @Query("DELETE FROM cached_products WHERE ownerId = :ownerId")
    protected abstract suspend fun deleteProducts(ownerId: String)

    @Query("DELETE FROM catalog_cache_state WHERE ownerId = :ownerId")
    protected abstract suspend fun deleteState(ownerId: String)

    @Transaction
    open suspend fun readSnapshot(ownerId: String): CatalogCacheSnapshot? {
        require(ownerId.isNotBlank())
        val state = readState(ownerId) ?: return null
        return CatalogCacheSnapshot(readProducts(ownerId), state.fetchedAtMillis)
    }

    /** Use only with a complete, successful response for this exact account. */
    @Transaction
    open suspend fun replaceSnapshot(
        ownerId: String,
        products: List<CachedProductEntity>,
        fetchedAtMillis: Long
    ) {
        require(ownerId.isNotBlank())
        require(fetchedAtMillis > 0)
        require(products.all { it.ownerId == ownerId && it.productId.isNotBlank() })
        require(products.map { it.productId }.distinct().size == products.size)
        deleteProducts(ownerId)
        if (products.isNotEmpty()) insertProducts(products)
        writeState(CatalogCacheStateEntity(ownerId, fetchedAtMillis))
    }

    @Transaction
    open suspend fun clearAccount(ownerId: String) {
        require(ownerId.isNotBlank())
        deleteProducts(ownerId)
        deleteState(ownerId)
    }
}
