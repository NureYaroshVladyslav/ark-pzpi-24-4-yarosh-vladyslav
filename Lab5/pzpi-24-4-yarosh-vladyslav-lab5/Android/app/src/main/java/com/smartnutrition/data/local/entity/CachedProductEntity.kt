package com.smartnutrition.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import com.smartnutrition.domain.model.Nutrients
import com.smartnutrition.domain.model.Product
import com.smartnutrition.domain.model.ProductCategories
import com.smartnutrition.domain.model.ValueSource

/** Server catalog snapshot, isolated by the authenticated user's server ID. */
@Entity(tableName = "cached_products", primaryKeys = ["ownerId", "productId"])
data class CachedProductEntity(
    val ownerId: String,
    val productId: String,
    val name: String,
    val category: String,
    val brand: String?,
    val barcode: String?,
    val caloriesKcal: Double,
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double,
    val fiberGrams: Double,
    val source: String,
    val verified: Boolean,
    val position: Int,
    @ColumnInfo(defaultValue = "'unknown'") val valueSource: String = "unknown"
) {
    fun toProduct(): Product = Product(
        id = productId,
        name = name,
        // Pre-category snapshots stored a brand description here, not a category code.
        category = ProductCategories.normalize(category),
        nutrientsPer100g = Nutrients(
            caloriesKcal = caloriesKcal,
            proteinGrams = proteinGrams,
            fatGrams = fatGrams,
            carbsGrams = carbsGrams,
            fiberGrams = fiberGrams
        ),
        source = source,
        verified = verified,
        barcode = barcode,
        brand = brand,
        valueSource = ValueSource.fromWire(valueSource)
    )

    companion object {
        fun fromProduct(ownerId: String, product: Product, position: Int): CachedProductEntity =
            CachedProductEntity(
                ownerId = ownerId,
                productId = product.id,
                name = product.name,
                category = ProductCategories.normalize(product.category),
                brand = product.brand,
                barcode = product.barcode,
                caloriesKcal = product.nutrientsPer100g.caloriesKcal,
                proteinGrams = product.nutrientsPer100g.proteinGrams,
                fatGrams = product.nutrientsPer100g.fatGrams,
                carbsGrams = product.nutrientsPer100g.carbsGrams,
                fiberGrams = product.nutrientsPer100g.fiberGrams,
                source = product.source,
                verified = product.verified,
                position = position,
                valueSource = product.valueSource.wire
            )
    }
}
