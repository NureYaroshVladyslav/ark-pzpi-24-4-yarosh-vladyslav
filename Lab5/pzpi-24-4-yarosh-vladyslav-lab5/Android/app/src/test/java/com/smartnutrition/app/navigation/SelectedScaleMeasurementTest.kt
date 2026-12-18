package com.smartnutrition.app.navigation

import org.junit.Assert.*
import org.junit.Test

class SelectedScaleMeasurementTest {
    private val id = "550e8400-e29b-41d4-a716-446655440000"

    @Test fun simulationIsPreviewOnly() {
        val m = requireNotNull(SelectedScaleMeasurement.parse(id, 250.0, "simulation"))
        assertTrue(m.previewOnly)
        assertEquals(250.0, m.grams, 0.0)
        assertEquals("measurement_catalog/$id/250.0/simulation", Destinations.measurementCatalog(m))
        assertEquals("product/p?measurementId=$id&measurementGrams=250.0&measurementSource=simulation", Destinations.productDetail("p", m))
    }

    @Test fun physicalMeasurementCanBeUsed() {
        assertFalse(requireNotNull(SelectedScaleMeasurement.parse(id, 500.0, "esp32")).previewOnly)
    }

    @Test fun invalidValuesAreRejected() {
        listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, 10000.1).forEach {
            assertNull(SelectedScaleMeasurement.parse(id, it, "simulation"))
        }
        assertNull(SelectedScaleMeasurement.parse(id, 250.0, "unknown"))
        assertNull(SelectedScaleMeasurement.parse("bad/id", 250.0, "esp32"))
        assertNull(SelectedScaleMeasurement.parse(null, 250.0, "esp32"))
        assertNull(SelectedScaleMeasurement.parse(id, null, "esp32"))
        assertNotNull(SelectedScaleMeasurement.parse(id, 10000.0, "esp32"))
    }

    @Test fun normalProductRouteUnchanged() {
        assertEquals("product/p", Destinations.productDetail("p"))
    }
}
