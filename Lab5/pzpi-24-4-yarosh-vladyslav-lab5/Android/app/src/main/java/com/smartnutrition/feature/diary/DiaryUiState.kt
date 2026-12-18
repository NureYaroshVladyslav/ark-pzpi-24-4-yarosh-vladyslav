package com.smartnutrition.feature.diary

import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.ServerDiaryEntry
import com.smartnutrition.data.remote.ServerSettings
import com.smartnutrition.domain.model.Nutrients

data class DiaryUiState(
    val date: String = "",
    val entries: List<ServerDiaryEntry> = emptyList(),
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
    val loaded: Boolean = false,
    val settings: ServerSettings? = null,
    val session: NutritionApi.CatalogSession? = null,
    val cachedAtMillis: Long? = null,
    val cacheWriteFailed: Boolean = false
) {
    val totalNutrients: Nutrients
        get() = entries.fold(Nutrients()) { total, entry -> total + entry.nutrients }
}
