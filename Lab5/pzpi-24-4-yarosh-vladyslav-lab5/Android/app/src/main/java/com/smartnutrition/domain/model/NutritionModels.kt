package com.smartnutrition.domain.model

import kotlin.math.roundToInt

data class Nutrients(
    val caloriesKcal: Double = 0.0,
    val proteinGrams: Double = 0.0,
    val fatGrams: Double = 0.0,
    val carbsGrams: Double = 0.0,
    val fiberGrams: Double = 0.0
) {
    operator fun plus(other: Nutrients) = Nutrients(
        caloriesKcal + other.caloriesKcal,
        proteinGrams + other.proteinGrams,
        fatGrams + other.fatGrams,
        carbsGrams + other.carbsGrams,
        fiberGrams + other.fiberGrams
    )

    operator fun times(factor: Double) = Nutrients(
        caloriesKcal * factor,
        proteinGrams * factor,
        fatGrams * factor,
        carbsGrams * factor,
        fiberGrams * factor
    )
}

/** Declared origin of catalog values, not proof of their accuracy. */
enum class ValueSource(val wire: String, val label: String) {
    UNKNOWN("unknown", "Невідоме джерело"),
    MANUAL("manual", "Ручне введення"),
    OCR_REVIEWED("ocr_reviewed", "OCR · перевірено користувачем");

    companion object {
        fun fromWire(value: String?): ValueSource = entries.firstOrNull { it.wire == value } ?: UNKNOWN
        fun reviewedDraft(hasParsedValues: Boolean): ValueSource = if (hasParsedValues) OCR_REVIEWED else MANUAL
    }
}

data class Product(
    val id: String,
    val name: String,
    val category: String,
    val nutrientsPer100g: Nutrients,
    val source: String = "Локальний каталог",
    val verified: Boolean = true,
    val barcode: String? = null,
    val brand: String? = null,
    val valueSource: ValueSource = ValueSource.UNKNOWN
) {
    val categoryLabel: String get() = if (ProductCategories.isKnown(category)) ProductCategories.label(category) else category

    fun nutrientsFor(grams: Double): Nutrients = nutrientsPer100g * (grams.coerceAtLeast(0.0) / 100.0)
}

data class MealEntry(
    val id: String,
    val product: Product,
    val grams: Double,
    val mealType: String,
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    val nutrients: Nutrients get() = product.nutrientsFor(grams)
}

data class RecipeIngredient(val productId: String, val grams: Double)

data class Recipe(
    val id: String,
    val name: String,
    val description: String,
    val preparationMinutes: Int,
    val ingredients: List<RecipeIngredient>
)

data class WeightMeasurement(
    val id: String,
    val grams: Double,
    val label: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class UserSettings(
    val displayName: String = "Користувач",
    val calorieGoal: Int = 2200,
    val proteinGoal: Int = 90,
    val fatGoal: Int = 70,
    val carbsGoal: Int = 275
)
