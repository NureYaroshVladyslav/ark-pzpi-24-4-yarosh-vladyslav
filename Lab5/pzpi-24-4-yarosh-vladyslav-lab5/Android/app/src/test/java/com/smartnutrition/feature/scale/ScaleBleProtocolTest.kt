package com.smartnutrition.feature.scale

import org.junit.Assert.*
import org.junit.Test

class ScaleBleProtocolTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test fun received500And750MatchFirmware() {
        for ((packet, grams) in listOf(bytes(1,15,0x88,0x13,0,0) to 500.0, bytes(1,15,0x4c,0x1d,0,0) to 750.0)) {
            val reading = requireNotNull(ScaleBleProtocol.decode(packet))
            assertEquals(grams, requireNotNull(reading.grams), 0.0)
            assertTrue(reading.stable)
            assertTrue(reading.synthetic)
        }
    }
    @Test fun invalidSensorPacketHasNoMass() {
        val reading = requireNotNull(ScaleBleProtocol.decode(bytes(1,4,0,0,0,0)))
        assertNull(reading.grams)
        assertFalse(reading.stable)
        assertFalse(reading.synthetic)
    }
    @Test fun signedTenthsAndUnstableReading() {
        val reading = requireNotNull(ScaleBleProtocol.decode(bytes(1,5,0xf1,0xff,0xff,0xff)))
        assertEquals(-1.5, requireNotNull(reading.grams), 0.0)
        assertFalse(reading.stable)
        assertFalse(reading.synthetic)
    }
    @Test fun zeroCanBeValid() {
        assertEquals(0.0, requireNotNull(ScaleBleProtocol.decode(bytes(1,7,0,0,0,0))?.grams), 0.0)
    }
    @Test fun malformedPacketsRejected() {
        listOf(bytes(1,15), bytes(2,15,0x88,0x13,0,0), bytes(1,0x85,0,0,0,0),
            bytes(1,6,0,0,0,0), bytes(1,4,1,0,0,0), bytes(1,7,0x51,0xc3,0,0),
            bytes(1,13,0x88,0x13,0,0), bytes(1,15,0,0,0,0), bytes(1,3,0x88,0x13,0,0))
            .forEach { assertNull(ScaleBleProtocol.decode(it)) }
    }
}
