package com.smartnutrition.domain.usecase

import com.smartnutrition.domain.model.Nutrients
import com.smartnutrition.domain.model.Product

class CalculateNutritionUseCase {
    operator fun invoke(product: Product, grams: Double): Nutrients = product.nutrientsFor(grams)
}
