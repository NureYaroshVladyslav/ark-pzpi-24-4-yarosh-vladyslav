package com.smartnutrition.data.remote

/** Keep linked measurements immutable in the client, including cached entries. */
internal val ServerDiaryEntry.isMeasuredMassLocked: Boolean
    get() = !measurementId.isNullOrBlank() || measurementSource == "esp32"

internal fun ServerDiaryEntry.acceptsDiaryEditMass(candidate: Double): Boolean =
    candidate.isFinite() && candidate > 0.0 && candidate <= 10000.0 &&
        (!isMeasuredMassLocked || candidate == grams)
