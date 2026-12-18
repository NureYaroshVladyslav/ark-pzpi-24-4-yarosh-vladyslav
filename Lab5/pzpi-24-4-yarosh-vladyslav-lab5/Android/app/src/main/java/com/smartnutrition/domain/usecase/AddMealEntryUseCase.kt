package com.smartnutrition.domain.usecase

import com.smartnutrition.domain.repository.NutritionRepository

class AddMealEntryUseCase(private val repository: NutritionRepository) {
    operator fun invoke(productId: String, grams: Double, mealType: String) {
        require(grams > 0.0) { "Маса порції має бути більшою за нуль." }
        repository.addMealEntry(productId, grams, mealType)
    }
}
