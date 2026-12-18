package com.smartnutrition.core.common

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

private val ukrainianSymbols = DecimalFormatSymbols(Locale("uk", "UA")).apply {
    decimalSeparator = ','
    groupingSeparator = ' '
}
private val decimalFormat = DecimalFormat("#,##0.#", ukrainianSymbols)

fun Double.formatUk(): String = decimalFormat.format(this)
fun Double.formatKcal(): String = "${decimalFormat.format(this)} ккал"
fun Double.formatGrams(): String = "${decimalFormat.format(this)} г"
