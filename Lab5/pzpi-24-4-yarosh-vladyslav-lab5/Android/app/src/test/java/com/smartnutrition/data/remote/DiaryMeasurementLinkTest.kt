package com.smartnutrition.data.remote

import com.smartnutrition.app.navigation.SelectedScaleMeasurement
import com.smartnutrition.data.local.entity.CachedDiaryEntryEntity
import com.smartnutrition.domain.model.Nutrients
import org.junit.Assert.*
import org.junit.Test

class DiaryMeasurementLinkTest {
    private val id = "550e8400-e29b-41d4-a716-446655440000"
    private val keys = setOf("product_id", "date", "meal", "grams")

    @Test fun manualEntryHasNoMeasurementId() {
        assertNull(diaryMeasurementId(null, 350.0))
        assertTrue(validDiaryCreateKeys(keys, null))
    }

    @Test fun physicalEntryKeepsArchiveIdAndExactMass() {
        val measurement = requireNotNull(SelectedScaleMeasurement.parse(id, 350.0, "esp32"))
        assertEquals(id, diaryMeasurementId(measurement, 350.0))
        assertTrue(validDiaryCreateKeys(keys + "measurement_id", id))
    }

    @Test fun simulationsAndChangedMassAreRejected() {
        val sim = requireNotNull(SelectedScaleMeasurement.parse(id, 350.0, "simulation"))
        val real = requireNotNull(SelectedScaleMeasurement.parse(id, 350.0, "esp32"))
        assertTrue(runCatching { diaryMeasurementId(sim, 350.0) }.isFailure)
        assertTrue(runCatching { diaryMeasurementId(real, 450.0) }.isFailure)
        assertTrue(runCatching { diaryMeasurementId(real, Double.NaN) }.isFailure)
    }

    @Test fun queueRejectsMalformedOrUnexpectedFields() {
        assertFalse(validDiaryCreateKeys(keys + "measurement_id", null))
        assertFalse(validDiaryCreateKeys(keys + "measurement_id", 123))
        assertFalse(validDiaryCreateKeys(keys + "measurement_id", "bad-id"))
        assertFalse(validDiaryCreateKeys(keys + "measurement_id" + "source", id))
        assertFalse(validDiaryCreateKeys(keys - "grams", null))
    }

    @Test fun responseMustPreserveMeasurement() {
        assertTrue(matchesDiaryMeasurement(id, 350.0, id, "esp32", 350.0))
        assertFalse(matchesDiaryMeasurement(id, 350.0, null, null, 350.0))
        assertFalse(matchesDiaryMeasurement(id, 350.0, id, "simulation", 350.0))
        assertFalse(matchesDiaryMeasurement(id, 350.0, id, "esp32", 450.0))
    }

    @Test fun cacheRoundTripPreservesProvenanceAndManualEntries() {
        val measured = ServerDiaryEntry("entry", "product", "QA", "2026-12-12", "Обід", 350.0,
            Nutrients(0.0, 0.0, 0.0, 0.0), 1, id, "esp32")
        assertEquals(measured, CachedDiaryEntryEntity.fromEntry("owner", measured, 0).toEntry())
        val manual = measured.copy(measurementId = null, measurementSource = null)
        assertEquals(manual, CachedDiaryEntryEntity.fromEntry("owner", manual, 0).toEntry())
    }
}
