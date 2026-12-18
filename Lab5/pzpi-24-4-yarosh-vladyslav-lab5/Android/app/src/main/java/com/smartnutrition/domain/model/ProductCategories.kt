package com.smartnutrition.domain.model

/** Stable API codes; the bundled dictionary is also available without a connection. */
data class ProductCategoryOption(val code: String, val label: String)

object ProductCategories {
    const val OTHER = "other"
    val options = listOf(
        ProductCategoryOption("vegetables", "Овочі та зелень"),
        ProductCategoryOption("fruit", "Фрукти та ягоди"),
        ProductCategoryOption("meat", "М’ясо та птиця"),
        ProductCategoryOption("fish", "Риба та морепродукти"),
        ProductCategoryOption("dairy", "Молочні продукти"),
        ProductCategoryOption("grain", "Крупи та макаронні вироби"),
        ProductCategoryOption("bakery", "Хлібобулочні вироби"),
        ProductCategoryOption("drinks", "Напої"),
        ProductCategoryOption("sweets", "Солодощі"),
        ProductCategoryOption(OTHER, "Інше")
    )
    fun isKnown(code: String?): Boolean = options.any { it.code == code }
    fun normalize(code: String?): String = if (code != null && isKnown(code)) code else OTHER
    fun label(code: String?): String = options.first { it.code == normalize(code) }.label
}

/** Apply filters to the complete catalog, never to a partial Room snapshot. */
fun filterCatalog(
    products: List<Product>, query: String, category: String?, sources: Set<ValueSource>
): List<Product> {
    val needle = query.trim()
    return products.filter { product ->
        (category == null || ProductCategories.normalize(product.category) == category) &&
            (sources.isEmpty() || product.valueSource in sources) &&
            (needle.isEmpty() || product.name.contains(needle, ignoreCase = true) ||
                product.barcode?.contains(needle) == true)
    }
}
