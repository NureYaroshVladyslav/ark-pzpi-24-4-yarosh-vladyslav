package com.smartnutrition.feature.advisor

import java.time.LocalDate

const val ADVISOR_MAX_PRODUCTS = 12
val advisorCuisines = linkedMapOf(
    "any" to "Без переваг", "ukrainian" to "Українська кухня",
    "italian" to "Італійська кухня", "asian" to "Азійська кухня",
    "mediterranean" to "Середземноморська кухня"
)
private val advisorUuid = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
fun isAdvisorProductId(id: String) = advisorUuid.matches(id)

data class AdvisorContextSelection(val date: String, val productIds: List<String>, val cuisine: String, val consent: Boolean) {
    fun isValid(): Boolean = consent && cuisine in advisorCuisines &&
        productIds.size in 1..ADVISOR_MAX_PRODUCTS && productIds.distinct().size == productIds.size &&
        productIds.all(::isAdvisorProductId) && date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) &&
        runCatching { LocalDate.parse(date) }.isSuccess
}

fun toggleAdvisorProduct(ids: Set<String>, id: String): Set<String> = when {
    id in ids -> ids - id
    ids.size < ADVISOR_MAX_PRODUCTS && isAdvisorProductId(id) -> ids + id
    else -> ids
}


private val advisorDateFormatter = java.time.format.DateTimeFormatter.ofPattern("d MMMM uuuu", java.util.Locale.forLanguageTag("uk-UA"))
fun formatAdvisorDate(isoDate: String): String = runCatching {
    LocalDate.parse(isoDate).format(advisorDateFormatter)
}.getOrDefault(isoDate)
