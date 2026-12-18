package com.smartnutrition.feature.scale

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/** Wire format shared with SmartNutrition IoT v4.0/v4.1. */
internal object ScaleBleProtocol {
    val serviceUuid: UUID = UUID.fromString("3c3c4000-7a2a-4e90-a9d8-9e59a924a021")
    val massUuid: UUID = UUID.fromString("3c3c4001-7a2a-4e90-a9d8-9e59a924a021")
    val cccdUuid: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    fun decode(bytes: ByteArray): ScaleBlePacket? {
        if (bytes.size != 6 || bytes[0].toInt() != 1) return null
        val flags = bytes[1].toInt() and 0xff
        if (flags and 0xf0 != 0) return null
        val valid = flags and 1 != 0
        val stable = flags and 2 != 0
        val simulation = flags and 4 != 0
        val synthetic = flags and 8 != 0
        val tenths = ByteBuffer.wrap(bytes, 2, 4).order(ByteOrder.LITTLE_ENDIAN).int
        if (tenths !in -50000..50000 || (!valid && (stable || tenths != 0))) return null
        if (synthetic && (!simulation || !valid || !stable || tenths <= 0)) return null
        // v4.x is a simulation-only protocol deployment; do not accept a claim of physical provenance.
        if (!simulation) return null
        return ScaleBlePacket(if (valid) tenths / 10.0 else null, stable, synthetic)
    }
}

internal data class ScaleBlePacket(val grams: Double?, val stable: Boolean, val synthetic: Boolean)
