package com.smartnutrition.feature.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartnutrition.core.common.formatCatalogCacheTime
import com.smartnutrition.core.ui.components.EmptyState
import com.smartnutrition.core.ui.components.ScreenTitle
import com.smartnutrition.data.local.db.SmartNutritionDatabase
import com.smartnutrition.data.repository.CatalogRepository
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.domain.model.Product
import com.smartnutrition.domain.model.ProductCategoryOption
import com.smartnutrition.domain.model.ValueSource
import com.smartnutrition.domain.model.filterCatalog
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(
    ownerId: String,
    onProductSelected: (String) -> Unit,
    onAddProduct: () -> Unit,
    onScanBarcode: () -> Unit,
    onScanLabel: () -> Unit,
    refreshRevision: Int = 0,
    offlineOnly: Boolean = false,
    onPickerBack: (() -> Unit)? = null
) {
    val context = LocalContext.current.applicationContext
    val repository = remember(context) {
        CatalogRepository(SmartNutritionDatabase.getInstance(context).catalogCacheDao())
    }
    var products by remember(ownerId) { mutableStateOf<List<Product>>(emptyList()) }
    var loading by remember(ownerId) { mutableStateOf(true) }
    var error by remember(ownerId) { mutableStateOf<String?>(null) }
    var cachedAt by remember(ownerId) { mutableStateOf<Long?>(null) }
    var cacheWarning by remember(ownerId) { mutableStateOf(false) }
    var refreshKey by remember(ownerId) { mutableStateOf(0) }
    LaunchedEffect(ownerId, refreshKey, refreshRevision, offlineOnly) {
        loading = true
        error = null
        cachedAt = null
        cacheWarning = false
        products = emptyList()
        try {
            val result = repository.load(ownerId)
            products = result.products
            cachedAt = result.cachedAtMillis
            cacheWarning = result.cacheWriteFailed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            products = emptyList()
            error = if (offlineOnly) "Збережений каталог недоступний. Підключіться до сервера."
            else "Не вдалося завантажити каталог. Перевірте підключення та повторіть спробу."
        } finally {
            loading = false
        }
    }
    val onlineActions = !offlineOnly && !loading && error == null && cachedAt == null
    var query by rememberSaveable(ownerId) { mutableStateOf("") }
    var category by rememberSaveable(ownerId) { mutableStateOf<String?>(null) }
    var manual by rememberSaveable(ownerId) { mutableStateOf(false) }
    var ocr by rememberSaveable(ownerId) { mutableStateOf(false) }
    var unknown by rememberSaveable(ownerId) { mutableStateOf(false) }
    val sources = buildSet {
        if (manual) add(ValueSource.MANUAL)
        if (ocr) add(ValueSource.OCR_REVIEWED)
        if (unknown) add(ValueSource.UNKNOWN)
    }
    val categories = rememberProductCategories(online = onlineActions, refreshKey = refreshKey)
    val filtered = filterCatalog(products, query, category, sources)
    val hasFilters = query.isNotEmpty() || category != null || sources.isNotEmpty()
    fun resetFilters() { query = ""; category = null; manual = false; ocr = false; unknown = false }

    var showFilters by rememberSaveable(ownerId) { mutableStateOf(false) }
    val filterCount = (if (category != null) 1 else 0) + sources.size
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                if (onPickerBack == null) {
                    ScreenTitle("Каталог продуктів", "Пошук і перевірка харчової цінності")
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onPickerBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
                        }
                        ScreenTitle("Обрати продукт")
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { if (it.length <= 160) query = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Назва або штрихкод…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Очистити пошук")
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp)
                    )
                    FilledTonalIconButton(
                        onClick = { showFilters = true },
                        modifier = Modifier.size(52.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = colors.primary.copy(alpha = if (filterCount > 0) 0.22f else 0.12f),
                            contentColor = colors.primary
                        )
                    ) {
                        BadgedBox(badge = {
                            if (filterCount > 0) Badge(containerColor = colors.primary, contentColor = colors.onPrimary) {
                                Text(filterCount.toString())
                            }
                        }) {
                            Icon(Icons.Outlined.Tune, contentDescription = "Фільтри ($filterCount активних)")
                        }
                    }
                }
            }
            if (onPickerBack == null) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        QuickActionCard("Штрихкод", Icons.Outlined.QrCodeScanner, onScanBarcode, Modifier.weight(1f), onlineActions)
                        QuickActionCard("Етикетка", Icons.Outlined.PhotoCamera, onScanLabel, Modifier.weight(1f), onlineActions)
                    }
                }
            }
            item { CategoryChips(categories, category) { category = it } }
            if (sources.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Джерела: ${sources.size}", style = MaterialTheme.typography.labelMedium,
                            color = colors.secondary, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showFilters = true }) { Text("Змінити") }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val counter = if (!loading && error == null) " · ${filtered.size}" else ""
                    Text(if (hasFilters) "Знайдено$counter" else "Усі продукти$counter",
                        style = MaterialTheme.typography.labelLarge, color = colors.secondary,
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = { refreshKey++ }, enabled = !loading,
                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (offlineOnly) "Перечитати" else "Оновити")
                    }
                }
            }
            cachedAt?.let { timestamp ->
                item { OfflineCatalogNotice(timestamp) }
            }
            if (cacheWarning) {
                item { Text("Дані з сервера отримано, але локальну копію не оновлено.",
                    color = colors.error, style = MaterialTheme.typography.bodySmall) }
            }
            if (loading) {
                item { Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            } else if (error != null) {
                item {
                    EmptyState("Каталог недоступний", error.orEmpty())
                    Button(onClick = { refreshKey++ }) { Text("Повторити") }
                }
            } else if (products.isEmpty()) {
                item { EmptyState("Каталог порожній", if (cachedAt != null)
                    "Під час останнього успішного оновлення каталог був порожній."
                else if (onPickerBack != null) "Спочатку додайте продукт до каталогу."
                else "Натисніть «+», щоб створити перший продукт, або додайте його у вебверсії та оновіть каталог.") }
            } else if (filtered.isEmpty()) {
                item {
                    EmptyState("Нічого не знайдено", "Спробуйте змінити пошук або скинути фільтри.")
                    TextButton(onClick = { resetFilters() }) { Text("Скинути фільтри") }
                }
            } else {
                items(filtered, key = { it.id }) { product ->
                    CatalogProductRow(product, cachedAt != null, !loading && error == null) { onProductSelected(product.id) }
                }
            }
        }
        if (onlineActions && onPickerBack == null) {
            SmallFloatingActionButton(
                onClick = onAddProduct,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).size(48.dp),
                shape = RoundedCornerShape(14.dp),
                containerColor = colors.primary,
                contentColor = colors.onPrimary
            ) { Icon(Icons.Outlined.Add, contentDescription = "Додати продукт") }
        }
    }
    if (showFilters) {
        ModalBottomSheet(
            onDismissRequest = { showFilters = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surface,
            contentColor = colors.onSurface
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Фільтри", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f))
                    IconButton(onClick = { showFilters = false }) { Icon(Icons.Outlined.Close, "Закрити фільтри") }
                }
                Text("Категорія", style = MaterialTheme.typography.titleSmall)
                CategorySelector(category, { category = it }, categories, allowAll = true)
                Text("Джерело значень", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                SourceFilterRow(ValueSource.MANUAL, manual) { manual = it }
                SourceFilterRow(ValueSource.OCR_REVIEWED, ocr) { ocr = it }
                SourceFilterRow(ValueSource.UNKNOWN, unknown) { unknown = it }
                Text("Фільтри застосовуються одразу.", style = MaterialTheme.typography.bodySmall, color = colors.secondary)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { resetFilters() }, enabled = hasFilters, modifier = Modifier.weight(1f)) { Text("Скинути фільтри") }
                    Button(onClick = { showFilters = false }, modifier = Modifier.weight(1f)) { Text("Готово") }
                }
            }
        }
    }
}

@Composable
private fun CategoryChips(categories: List<ProductCategoryOption>, selected: String?, onSelect: (String?) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(selected, categories) {
        val index = if (selected == null) 0 else categories.indexOfFirst { it.code == selected } + 1
        if (index !in state.layoutInfo.visibleItemsInfo.map { it.index }) state.scrollToItem(index.coerceAtLeast(0))
    }
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "all") { CategoryChip("Усі", selected == null) { onSelect(null) } }
        items(categories, key = { it.code }) { option ->
            CategoryChip(shortCategoryLabel(option), selected == option.code, option.label) { onSelect(option.code) }
        }
    }
}

private fun shortCategoryLabel(option: ProductCategoryOption): String = when (option.code) {
    "vegetables" -> "Овочі"
    "fruit" -> "Фрукти"
    "meat" -> "М’ясо"
    "fish" -> "Риба"
    "dairy" -> "Молочні"
    "grain" -> "Крупи"
    "bakery" -> "Випічка"
    else -> option.label
}

@Composable
private fun CategoryChip(label: String, selected: Boolean, fullLabel: String = label, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = fullLabel },
        label = { Text(label, maxLines = 1) },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = colors.surfaceVariant,
            labelColor = colors.onSurface,
            selectedContainerColor = colors.primary,
            selectedLabelColor = colors.onPrimary
        ),
        border = null
    )
}

@Composable
private fun SourceFilterRow(source: ValueSource, selected: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = selected, onCheckedChange = onChange)
        Text(source.label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun OfflineCatalogNotice(timestamp: Long) {
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable(timestamp) { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Офлайн · Збережений каталог", style = MaterialTheme.typography.labelLarge,
                    color = colors.primary, modifier = Modifier.weight(1f))
                IconButton(onClick = { expanded = !expanded }, modifier = Modifier.size(40.dp)) {
                    Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = if (expanded) "Приховати подробиці" else "Подробиці офлайн-режиму")
                }
            }
            Text("Оновлено: ${formatCatalogCacheTime(timestamp)}", style = MaterialTheme.typography.bodySmall, color = colors.secondary)
            if (expanded) Text("Доступні список, пошук, фільтри, збережені деталі та додавання записів у чергу. Зміни каталогу й сканування потребують підключення.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
        }
    }
}

@Composable
private fun QuickActionCard(title: String, icon: ImageVector, onClick: () -> Unit,
                            modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Card(onClick = onClick, enabled = enabled, modifier = modifier.height(76.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant,
            disabledContainerColor = colors.surfaceVariant.copy(alpha = 0.65f))) {
        Column(Modifier.fillMaxSize().padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
            Icon(icon, contentDescription = null, tint = colors.primary.copy(alpha = if (enabled) 1f else 0.4f))
            Text(title, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                color = colors.onSurface.copy(alpha = if (enabled) 1f else 0.4f), maxLines = 2)
        }
    }
}

// Local vector: no additional icon library or drawable resource is required.
private val FruitAppleIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "FruitApple",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M12 7 C9.5 7 8.8 5.7 6.5 6.4 " +
                    "C2.3 7.5 2.4 13.2 4.5 17.3 " +
                    "C6 20.3 7.8 22 10 20.7 " +
                    "Q12 19.5 14 20.7 C16.2 22 18 20.3 19.5 17.3 " +
                    "C21.6 13.2 21.7 7.5 17.5 6.4 C15.2 5.7 14.5 7 12 7 Z " +
                    "M12 7 C12 4.8 11 3.2 9.5 2.5 " +
                    "M12.5 5.5 C13 2.7 15.4 1.8 18 2.2 " +
                    "C17.4 4.8 15.3 6 12.5 5.5 Z"
        ).toNodes(),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.7f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ).build()
}

private fun categoryIcon(category: String): ImageVector = when (category) {
    "vegetables" -> Icons.Outlined.Eco
    "fruit" -> FruitAppleIcon
    "meat" -> Icons.Outlined.Restaurant
    "fish" -> Icons.Outlined.SetMeal
    "dairy" -> Icons.Outlined.LocalDrink
    "grain" -> Icons.Outlined.Grass
    "bakery" -> Icons.Outlined.BakeryDining
    "drinks" -> Icons.Outlined.LocalCafe
    "sweets" -> Icons.Outlined.Cookie
    else -> Icons.Outlined.Inventory2
}

@Composable
private fun CatalogProductRow(product: Product, cached: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val sourceLabel = if (cached) "Локальна копія"
    else if (product.source == NutritionApi.SOURCE) "Дані з сервера"
    else if (product.verified) "Перевірено в каталозі" else "Власний запис"
    Card(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).background(colors.primary.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center) {
                Icon(categoryIcon(product.category), contentDescription = null, tint = colors.primary, modifier = Modifier.size(23.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(product.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(product.brand?.takeIf { it.isNotBlank() }, product.categoryLabel).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(product.valueSource.label, style = MaterialTheme.typography.bodySmall, color = colors.secondary)
                Text(sourceLabel, style = MaterialTheme.typography.labelSmall, color = colors.primary)
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = colors.secondary, modifier = Modifier.size(20.dp))
        }
    }
}
