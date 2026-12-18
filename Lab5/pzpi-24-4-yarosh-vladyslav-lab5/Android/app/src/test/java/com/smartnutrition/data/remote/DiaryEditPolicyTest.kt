package com.smartnutrition.data.remote

import com.smartnutrition.domain.model.Nutrients
import org.junit.Assert.*
import org.junit.Test

class DiaryEditPolicyTest {
    private val manual = ServerDiaryEntry("entry", "product", "QA", "2026-12-12", "Обід",
        250.0, Nutrients(), 1)
    private val measured = manual.copy(measurementId = "550e8400-e29b-41d4-a716-446655440000",
        measurementSource = "esp32")

    @Test fun manualMassRemainsEditable() {
        assertFalse(manual.isMeasuredMassLocked)
        assertTrue(manual.acceptsDiaryEditMass(150.0))
    }
    @Test fun measuredMassCannotChange() {
        assertTrue(measured.isMeasuredMassLocked)
        assertFalse(measured.acceptsDiaryEditMass(150.0))
        assertTrue(measured.acceptsDiaryEditMass(250.0))
    }
    @Test fun incompleteProvenanceIsLockedConservatively() {
        assertTrue(measured.copy(measurementId = null).isMeasuredMassLocked)
        assertTrue(measured.copy(measurementSource = null).isMeasuredMassLocked)
    }
    @Test fun invalidMassRejectedForBothSources() {
        for (entry in listOf(manual, measured)) {
            for (mass in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, 10001.0)) {
                assertFalse(entry.acceptsDiaryEditMass(mass))
            }
        }
    }
    @Test fun decimalMeasurementMustRemainExact() {
        val decimal = measured.copy(grams = 123.45)
        assertTrue(decimal.acceptsDiaryEditMass(123.45))
        assertFalse(decimal.acceptsDiaryEditMass(123.5))
    }
}
