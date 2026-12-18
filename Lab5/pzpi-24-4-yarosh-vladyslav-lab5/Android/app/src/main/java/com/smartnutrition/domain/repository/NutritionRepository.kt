package com.smartnutrition.domain.repository

import com.smartnutrition.domain.model.MealEntry
import com.smartnutrition.domain.model.Product
import com.smartnutrition.domain.model.Recipe
import com.smartnutrition.domain.model.WeightMeasurement
import kotlinx.coroutines.flow.StateFlow

interface NutritionRepository {
    val products: StateFlow<List<Product>>
    val diaryEntries: StateFlow<List<MealEntry>>
    val recipes: StateFlow<List<Recipe>>
    val weighings: StateFlow<List<WeightMeasurement>>
    val scaleMassGrams: StateFlow<Double>

    fun addMealEntry(productId: String, grams: Double, mealType: String)
    fun removeMealEntry(entryId: String)
    fun setScaleMass(grams: Double)
    fun tareScale()
    fun saveCurrentWeighing(label: String = "Зважування")
}
