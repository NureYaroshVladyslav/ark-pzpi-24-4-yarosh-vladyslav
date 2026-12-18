package com.smartnutrition.app.navigation

object Destinations {
    const val DIARY = "diary"
    const val CATALOG = "catalog"
    const val ADVISOR = "advisor"
    const val PROFILE = "profile"
    const val HISTORY = "history"
    const val SCALE = "scale"
    const val SCANNER = "scanner"
    const val RECIPES = "recipes"
    const val ADD_PRODUCT = "add_product"
    const val MEASUREMENT_CATALOG = "measurement_catalog/{measurementId}/{measurementGrams}/{measurementSource}"
    const val PRODUCT_DETAIL = "product/{productId}?measurementId={measurementId}&measurementGrams={measurementGrams}&measurementSource={measurementSource}"

    fun measurementCatalog(measurement: SelectedScaleMeasurement): String =
        "measurement_catalog/${measurement.id}/${measurement.grams}/${measurement.source}"

    fun productDetail(productId: String, measurement: SelectedScaleMeasurement): String =
        "product/$productId?measurementId=${measurement.id}&measurementGrams=${measurement.grams}&measurementSource=${measurement.source}"

    fun productDetail(productId: String): String = "product/$productId"
}

/** Only confirmed archive rows within the diary's existing mass range are selectable. */
data class SelectedScaleMeasurement private constructor(
    val id: String,
    val grams: Double,
    val source: String
) {
    val previewOnly: Boolean get() = source != "esp32"

    companion object {
        fun parse(id: String?, grams: Double?, source: String?): SelectedScaleMeasurement? {
            if (id == null || !id.matches(Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))) return null
            if (grams == null || !grams.isFinite() || grams <= 0.0 || grams > 10000.0) return null
            if (source != "simulation" && source != "esp32") return null
            return SelectedScaleMeasurement(id, grams, source)
        }
    }
}
