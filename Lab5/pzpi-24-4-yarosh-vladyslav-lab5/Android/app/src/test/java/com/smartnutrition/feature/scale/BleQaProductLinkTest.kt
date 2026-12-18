package com.smartnutrition.feature.scale

import org.junit.Assert.*
import org.junit.Test

class BleQaProductLinkTest {
    @Test fun capturesPositiveStablePacket() {
        val packet = ScaleBleProtocol.decode(byteArrayOf(1, 15, 0x4c, 0x1d, 0, 0))
        val snapshot = requireNotNull(BleQaSnapshot.capture(packet, true))
        assertEquals(750.0, snapshot.grams, 0.0)
        assertTrue(snapshot.synthetic)
    }
    @Test fun rejectsUnavailableAndUnstableValues() {
        assertNull(BleQaSnapshot.capture(null, true))
        assertNull(BleQaSnapshot.capture(ScaleBlePacket(null, false, false), true))
        assertNull(BleQaSnapshot.capture(ScaleBlePacket(750.0, false, false), true))
        assertNull(BleQaSnapshot.capture(ScaleBlePacket(750.0, true, true), false))
    }
    @Test fun rejectsInvalidMass() {
        for (grams in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, 5000.1)) {
            assertNull(BleQaSnapshot.capture(ScaleBlePacket(grams, true, false), true))
        }
    }
    @Test fun keepsSnapshotWhenNextPacketArrives() {
        val snapshot = requireNotNull(BleQaSnapshot.capture(ScaleBlePacket(500.0, true, true), true))
        val link = BleQaProductLink(snapshot, "qa-id", "QA User 1 Product")
        val next = requireNotNull(BleQaSnapshot.capture(ScaleBlePacket(750.0, true, true), true))
        assertEquals(500.0, link.snapshot.grams, 0.0)
        assertEquals(750.0, next.grams, 0.0)
        assertEquals("qa-id", link.productId)
    }
}
