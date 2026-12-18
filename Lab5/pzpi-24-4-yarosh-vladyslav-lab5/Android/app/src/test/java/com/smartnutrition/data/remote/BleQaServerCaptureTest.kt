package com.smartnutrition.data.remote

import java.io.IOException
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class BleQaServerCaptureTest {
    @Test fun capturesHaveDistinctIdsAndProvenance() {
        val a = BleQaServerCapture.create(250.0, false)
        val b = BleQaServerCapture.create(250.0, true)
        assertNotEquals(a.eventId, b.eventId)
        assertTrue(isMeasurementLinkUuid(a.eventId))
        assertEquals("smartnutrition-android-ble-sensor-sim", a.deviceId)
        assertEquals("smartnutrition-android-ble-qa", b.deviceId)
    }
    @Test fun rejectsInvalidMass() {
        for (mass in listOf(0.0, -1.0, 5000.1, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertTrue(runCatching { BleQaServerCapture.create(mass, false) }.exceptionOrNull() is IllegalArgumentException)
        }
    }
    @Test fun replayMustMatchSnapshot() {
        val a = BleQaServerCapture.create(250.0, false)
        val id = UUID.randomUUID().toString()
        repeat(2) { a.verify(id, a.eventId, a.deviceId, 250.0, "g", "simulation") }
        val invalid = listOf<() -> Unit>(
            { a.verify("invalid", a.eventId, a.deviceId, 250.0, "g", "simulation") },
            { a.verify(id, UUID.randomUUID().toString(), a.deviceId, 250.0, "g", "simulation") },
            { a.verify(id, a.eventId, "other", 250.0, "g", "simulation") },
            { a.verify(id, a.eventId, a.deviceId, 500.0, "g", "simulation") },
            { a.verify(id, a.eventId, a.deviceId, 250.0, "kg", "simulation") },
            { a.verify(id, a.eventId, a.deviceId, 250.0, "g", "esp32") }
        )
        for (attempt in invalid) assertTrue(runCatching(attempt).exceptionOrNull() is IOException)
    }
}
