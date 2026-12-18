package com.smartnutrition.data.remote

import java.io.IOException
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

private val measurementLinkUuidPattern = Regex(
    "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
)

internal fun isMeasurementLinkUuid(value: String): Boolean = measurementLinkUuidPattern.matches(value)

/** The server supplies the saved product snapshot and mass, not the navigation arguments. */
data class ServerMeasurementTestLink(
    val measurementId: String,
    val productId: String,
    val productName: String,
    val grams: Double,
    val source: String,
    val createdAt: String
) {
    companion object {
        internal fun checked(
            measurementId: String, productId: String, productName: String,
            grams: Double, source: String, createdAt: String,
            expectedMeasurementId: String, expectedGrams: Double,
            expectedProductId: String? = null
        ): ServerMeasurementTestLink {
            if (!isMeasurementLinkUuid(measurementId) || !isMeasurementLinkUuid(productId) ||
                measurementId != expectedMeasurementId ||
                (expectedProductId != null && productId != expectedProductId) ||
                !grams.isFinite() || grams <= 0.0 || grams > 10000.0 || grams != expectedGrams ||
                source != "simulation" || productName.isBlank() || !validLinkTimestamp(createdAt)) {
                throw IOException("Invalid test link response")
            }
            return ServerMeasurementTestLink(measurementId, productId, productName, grams, source, createdAt)
        }
    }
}

// PostgreSQL uses offsets; a legacy SQLite timestamp can be offset-free.
private fun validLinkTimestamp(value: String): Boolean = try {
    OffsetDateTime.parse(value)
    true
} catch (_: DateTimeParseException) {
    try {
        LocalDateTime.parse(value)
        true
    } catch (_: DateTimeParseException) {
        false
    }
}
