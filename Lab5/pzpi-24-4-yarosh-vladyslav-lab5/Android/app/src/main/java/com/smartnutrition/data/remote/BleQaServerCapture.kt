package com.smartnutrition.data.remote

import java.io.IOException
import java.util.UUID

/** An explicit, immutable QA capture. Reuse the same event ID for every retry. */
internal class BleQaServerCapture private constructor(
    val eventId: String, val grams: Double, val synthetic: Boolean
) {
    val deviceId: String get() = if (synthetic) "smartnutrition-android-ble-qa"
        else "smartnutrition-android-ble-sensor-sim"

    fun verify(id: String, event: String, device: String, mass: Double, unit: String, source: String) {
        if (!isMeasurementLinkUuid(id) || event != eventId || device != deviceId ||
            mass != grams || unit != "g" || source != "simulation") {
            throw IOException("Invalid BLE QA measurement response")
        }
    }

    companion object {
        fun create(grams: Double, synthetic: Boolean): BleQaServerCapture {
            require(grams.isFinite() && grams > 0.0 && grams <= 5000.0)
            return BleQaServerCapture(UUID.randomUUID().toString(), grams, synthetic)
        }
    }
}
