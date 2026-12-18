package com.smartnutrition.data.repository

import com.smartnutrition.domain.model.MealEntry
import com.smartnutrition.domain.model.Nutrients
import com.smartnutrition.domain.model.Product
import com.smartnutrition.domain.model.Recipe
import com.smartnutrition.domain.model.RecipeIngredient
import com.smartnutrition.domain.model.WeightMeasurement
import com.smartnutrition.domain.repository.NutritionRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * In-memory repository for the UI scaffold.
 * Replace this implementation with Room + Web API repositories in later development.
 */
object DemoNutritionRepository : NutritionRepository {
    private val initialProducts = listOf(
        Product("oats", "Вівсяні пластівці", "Крупи", Nutrients(370.0, 13.0, 7.0, 59.0, 10.0), barcode = "482000000001"),
        Product("yogurt", "Грецький йогурт", "Молочні продукти", Nutrients(60.0, 10.0, 2.0, 3.0, 0.0)),
        Product("banana", "Банан", "Фрукти", Nutrients(89.0, 1.1, 0.3, 22.8, 2.6)),
        Product("chicken", "Куряче філе", "М'ясо", Nutrients(165.0, 31.0, 3.6, 0.0, 0.0)),
        Product("rice", "Рис варений", "Крупи", Nutrients(130.0, 2.7, 0.3, 28.0, 0.4)),
        Product("salad", "Овочевий салат", "Овочі", Nutrients(30.0, 1.4, 0.2, 6.0, 2.2)),
        Product("almonds", "Мигдаль", "Горіхи", Nutrients(579.0, 21.2, 49.9, 21.6, 12.5)),
        Product("egg", "Яйце куряче", "Яйця", Nutrients(143.0, 12.6, 9.5, 0.7, 0.0)),
        Product("apple", "Яблуко", "Фрукти", Nutrients(52.0, 0.3, 0.2, 13.8, 2.4)),
        Product("lentils", "Сочевиця варена", "Бобові", Nutrients(116.0, 9.0, 0.4, 20.1, 7.9)),
        Product("spinach", "Шпинат", "Овочі", Nutrients(23.0, 2.9, 0.4, 3.6, 2.2)),
        Product("olive-oil", "Оливкова олія", "Олії", Nutrients(884.0, 0.0, 100.0, 0.0, 0.0))
    )

    private val _products = MutableStateFlow(initialProducts)
    override val products: StateFlow<List<Product>> = _products.asStateFlow()

    private val _diaryEntries = MutableStateFlow(
        listOf(
            MealEntry("meal-1", initialProducts.first { it.id == "oats" }, 80.0, "Сніданок"),
            MealEntry("meal-2", initialProducts.first { it.id == "yogurt" }, 150.0, "Сніданок"),
            MealEntry("meal-3", initialProducts.first { it.id == "banana" }, 120.0, "Сніданок"),
            MealEntry("meal-4", initialProducts.first { it.id == "chicken" }, 180.0, "Обід"),
            MealEntry("meal-5", initialProducts.first { it.id == "rice" }, 200.0, "Обід"),
            MealEntry("meal-6", initialProducts.first { it.id == "salad" }, 150.0, "Обід"),
            MealEntry("meal-7", initialProducts.first { it.id == "almonds" }, 20.0, "Перекуси")
        )
    )
    override val diaryEntries: StateFlow<List<MealEntry>> = _diaryEntries.asStateFlow()

    private val _recipes = MutableStateFlow(
        listOf(
            Recipe("omelet", "Омлет зі шпинатом", "Поживний сніданок із простих інгредієнтів.", 15,
                listOf(RecipeIngredient("egg", 100.0), RecipeIngredient("spinach", 50.0), RecipeIngredient("olive-oil", 5.0))),
            Recipe("chicken-rice", "Курка з рисом", "Збалансована страва для обіду.", 30,
                listOf(RecipeIngredient("chicken", 150.0), RecipeIngredient("rice", 180.0), RecipeIngredient("salad", 100.0))),
            Recipe("yogurt-berries", "Йогурт із фруктами", "Швидкий перекус із йогуртом та фруктами.", 5,
                listOf(RecipeIngredient("yogurt", 170.0), RecipeIngredient("banana", 80.0), RecipeIngredient("almonds", 10.0))),
            Recipe("lentil-soup", "Сочевичний суп", "Тепла страва з рослинним білком.", 35,
                listOf(RecipeIngredient("lentils", 180.0), RecipeIngredient("spinach", 40.0), RecipeIngredient("olive-oil", 5.0)))
        )
    )
    override val recipes: StateFlow<List<Recipe>> = _recipes.asStateFlow()

    private val _weighings = MutableStateFlow<List<WeightMeasurement>>(emptyList())
    override val weighings: StateFlow<List<WeightMeasurement>> = _weighings.asStateFlow()

    // Simulated gross mass before subtracting the tare.
    private var rawScaleMassGrams = 0.0
    private val _tareMassGrams = MutableStateFlow(0.0)
    val tareMassGrams: StateFlow<Double> = _tareMassGrams.asStateFlow()

    private val _scaleMassGrams = MutableStateFlow(0.0)
    override val scaleMassGrams: StateFlow<Double> = _scaleMassGrams.asStateFlow()

    private val _scaleTestMode = MutableStateFlow(false)
    val scaleTestMode: StateFlow<Boolean> = _scaleTestMode.asStateFlow()

    fun setScaleTestMode(enabled: Boolean) {
        if (_scaleTestMode.value == enabled) return
        rawScaleMassGrams = 0.0
        _tareMassGrams.value = 0.0
        _scaleMassGrams.value = 0.0
        _scaleTestMode.value = enabled
    }

    fun clearTestWeighings() {
        _weighings.value = emptyList()
    }

    override fun addMealEntry(productId: String, grams: Double, mealType: String) {
        if (grams <= 0.0) return
        val product = _products.value.firstOrNull { it.id == productId } ?: return
        _diaryEntries.value = _diaryEntries.value + MealEntry(
            id = UUID.randomUUID().toString(),
            product = product,
            grams = grams,
            mealType = mealType
        )
    }

    override fun removeMealEntry(entryId: String) {
        _diaryEntries.value = _diaryEntries.value.filterNot { it.id == entryId }
    }

    override fun setScaleMass(grams: Double) {
        if (!_scaleTestMode.value || !grams.isFinite() || grams !in 0.0..10000.0) return
        rawScaleMassGrams = grams
        _scaleMassGrams.value = (rawScaleMassGrams - _tareMassGrams.value).coerceAtLeast(0.0)
    }

    override fun tareScale() {
        if (!_scaleTestMode.value) return
        _tareMassGrams.value = rawScaleMassGrams
        _scaleMassGrams.value = 0.0
    }

    override fun saveCurrentWeighing(label: String) {
        if (!_scaleTestMode.value || _scaleMassGrams.value <= 0.0) return
        _weighings.value = listOf(
            WeightMeasurement(UUID.randomUUID().toString(), _scaleMassGrams.value, label)
        ) + _weighings.value
    }
}
