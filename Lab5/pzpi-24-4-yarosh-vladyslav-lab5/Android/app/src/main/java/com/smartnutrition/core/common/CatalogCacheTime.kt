package com.smartnutrition.core.common

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Fixed Ukrainian UI date order and 24-hour time, using the device time zone. */
fun formatCatalogCacheTime(timestamp: Long): String =
    SimpleDateFormat("dd.MM.yyyy, HH:mm:ss", Locale.forLanguageTag("uk-UA")).format(Date(timestamp))
