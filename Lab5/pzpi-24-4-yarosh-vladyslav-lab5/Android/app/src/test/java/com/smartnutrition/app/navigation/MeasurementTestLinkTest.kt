package com.smartnutrition.app.navigation

import com.smartnutrition.data.remote.ServerMeasurementTestLink
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class MeasurementTestLinkTest {
    private val id = "550e8400-e29b-41d4-a716-446655440000"
    private val product = "550e8400-e29b-41d4-a716-446655440001"
    private val other = "550e8400-e29b-41d4-a716-446655440002"

    private fun response(measurement: String = id, productId: String = product,
                         grams: Double = 500.0, source: String = "simulation",
                         timestamp: String = "2026-12-11T18:31:47.520487+02:00",
                         expectedProduct: String? = null) = ServerMeasurementTestLink.checked(
        measurement, productId, "QA Product", grams, source, timestamp, id, 500.0, expectedProduct
    )

    @Test fun validResponsePreservesServerData() {
        val link = response(expectedProduct = product)
        assertEquals(id, link.measurementId)
        assertEquals(product, link.productId)
        assertEquals("QA Product", link.productName)
        assertEquals(500.0, link.grams, 0.0)
        assertEquals("simulation", link.source)
    }
    @Test fun getAllowsPreviouslyLinkedDifferentProduct() {
        assertEquals(other, response(productId = other).productId)
    }
    @Test(expected = IOException::class) fun postRejectsUnexpectedProduct() {
        response(productId = other, expectedProduct = product)
    }
    @Test(expected = IOException::class) fun rejectsUnexpectedMeasurement() {
        response(measurement = other)
    }
    @Test fun rejectsInvalidMassAndSource() {
        for (mass in listOf(250.0, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, 10001.0)) {
            assertTrue(runCatching { response(grams = mass) }.exceptionOrNull() is IOException)
        }
        assertTrue(runCatching { response(source = "esp32") }.exceptionOrNull() is IOException)
    }
    @Test fun supportsBothDatabaseTimestampFormats() {
        assertEquals("2026-12-11T16:31:47.520487", response(timestamp = "2026-12-11T16:31:47.520487").createdAt)
        assertNotNull(response(timestamp = "2026-12-11T16:31:47Z"))
        assertTrue(runCatching { response(timestamp = "bad") }.exceptionOrNull() is IOException)
    }
}
