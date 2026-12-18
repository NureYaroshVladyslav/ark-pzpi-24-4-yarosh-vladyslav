package com.smartnutrition.data.remote

import com.smartnutrition.app.navigation.SelectedScaleMeasurement

/** Only an explicitly selected physical archive record can be attached to a diary entry. */
internal fun diaryMeasurementId(measurement: SelectedScaleMeasurement?, grams: Double): String? {
    require(grams.isFinite() && grams > 0.0 && grams <= 10000.0)
    if (measurement == null) return null
    require(measurement.source == "esp32" && isMeasurementLinkUuid(measurement.id))
    require(grams == measurement.grams) { "Mass differs from archived measurement" }
    return measurement.id
}

/** The durable queue accepts the original manual shape and the measured shape only. */
internal fun validDiaryCreateKeys(keys: Set<String>, measurementId: Any?): Boolean {
    val manualKeys = setOf("product_id", "date", "meal", "grams")
    return keys == manualKeys || (keys == manualKeys + "measurement_id" &&
        measurementId is String && isMeasurementLinkUuid(measurementId))
}

internal fun matchesDiaryMeasurement(expectedId: String, expectedGrams: Double,
    actualId: String?, actualSource: String?, actualGrams: Double): Boolean =
    expectedId == actualId && actualSource == "esp32" && expectedGrams == actualGrams
