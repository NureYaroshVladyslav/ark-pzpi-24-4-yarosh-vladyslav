package com.smartnutrition.feature.scale

/** Immutable test snapshot: later BLE packets cannot change a chosen measurement. */
@ConsistentCopyVisibility
internal data class BleQaSnapshot private constructor(val grams: Double, val synthetic: Boolean) {
    companion object {
        fun capture(packet: ScaleBlePacket?, connectedAndSubscribed: Boolean): BleQaSnapshot? {
            if (!connectedAndSubscribed || packet == null || !packet.stable) return null
            val grams = packet.grams ?: return null
            if (!grams.isFinite() || grams <= 0.0 || grams > 5000.0) return null
            return BleQaSnapshot(grams, packet.synthetic)
        }
    }
}

/** Local-only QA link, deliberately not a server measurement ID or diary entry. */
internal data class BleQaProductLink(val snapshot: BleQaSnapshot, val productId: String, val productName: String)
