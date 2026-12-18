package com.smartnutrition.feature.product

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.smartnutrition.data.remote.serverMeals
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.smartnutrition.app.navigation.SelectedScaleMeasurement
import com.smartnutrition.core.common.formatUk
import com.smartnutrition.core.common.formatCatalogCacheTime
import com.smartnutrition.data.local.db.SmartNutritionDatabase
import com.smartnutrition.data.repository.CatalogRepository
import com.smartnutrition.data.repository.DiaryQueueRepository
import com.smartnutrition.core.ui.components.ScreenTitle
import com.smartnutrition.data.repository.DemoNutritionRepository
import com.smartnutrition.domain.model.Product
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.ProductMutationException
import com.smartnutrition.feature.catalog.AddProductScreen
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductScreen(
    ownerId: String, productId: String, diaryDate: String, initialMeal: String,
    onBack: () -> Unit, onAdded: () -> Unit,
    onProductChanged: () -> Unit, onDeleted: () -> Unit,
    offlineOnly: Boolean = false,
    measurement: SelectedScaleMeasurement? = null
) {
    val products by DemoNutritionRepository.products.collectAsState()
    val demoProduct = if (offlineOnly) null else products.firstOrNull { it.id == productId }
    val remote = demoProduct == null
    val context = LocalContext.current.applicationContext
    val repository = remember(context) {
        CatalogRepository(SmartNutritionDatabase.getInstance(context).catalogCacheDao())
    }
    val queueRepository = remember(context) {
        val db = SmartNutritionDatabase.getInstance(context)
        DiaryQueueRepository(db.pendingDiaryOperationDao(), db.catalogCacheDao(), context)
    }
    var serverProduct by remember(ownerId, productId) { mutableStateOf<Product?>(null) }
    var cachedAt by remember(ownerId, productId) { mutableStateOf<Long?>(null) }
    var loading by remember(ownerId, productId) { mutableStateOf(remote) }
    var error by remember(ownerId, productId) { mutableStateOf<String?>(null) }
    var retry by remember(ownerId, productId) { mutableStateOf(0) }
    LaunchedEffect(ownerId, productId, retry, remote) {
        if (remote) {
            loading = true
            error = null
            serverProduct = null
            cachedAt = null
            try {
                val result = repository.loadProduct(ownerId, productId)
                serverProduct = result.product
                cachedAt = result.cachedAtMillis
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                serverProduct = null
                error = "Не вдалося завантажити продукт. Перевірте Backend або оновіть каталог."
            } finally {
                loading = false
            }
        }
    }
    val product = demoProduct ?: serverProduct
    val offline = remote && cachedAt != null
    val canWrite = remote && !offline && !loading && error == null && product != null
    val testMode by DemoNutritionRepository.scaleTestMode.collectAsState()
    val testMass by DemoNutritionRepository.scaleMassGrams.collectAsState()
    val measurementMassText = measurement?.let {
        java.math.BigDecimal.valueOf(it.grams).stripTrailingZeros().toPlainString()
    } ?: "100"
    val measurementPreview = measurement?.previewOnly == true
    val testLinkController = if (measurement != null && measurementPreview && canWrite && !offlineOnly && product != null) {
        rememberMeasurementTestLink(ownerId, measurement, product.id)
    } else null
    var gramsText by rememberSaveable(ownerId, productId, measurement?.id) {
        mutableStateOf(measurementMassText)
    }
    // A simulated measurement is a preview only, never a real diary entry.
    var manualMassBeforeTest by rememberSaveable(ownerId, productId) { mutableStateOf<String?>(null) }
    val usingTestMass = manualMassBeforeTest != null
    LaunchedEffect(testMode, usingTestMass) {
        if (!testMode && usingTestMass) {
            gramsText = manualMassBeforeTest ?: measurementMassText
            manualMassBeforeTest = null
        }
    }
    var selectedMeal by rememberSaveable(ownerId, productId, initialMeal) { mutableStateOf(initialMeal) }
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var editing by rememberSaveable(ownerId, productId) { mutableStateOf(false) }
    var confirmDelete by rememberSaveable(ownerId, productId) { mutableStateOf(false) }
    var deleteError by remember(ownerId, productId) { mutableStateOf<String?>(null) }
    val busy = saving || deleting
    var saveError by remember { mutableStateOf<String?>(null) }
    val grams = measurement?.grams ?: (gramsText.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..10000.0 } ?: 0.0)

    BackHandler(enabled = busy || editing) {
        if (!busy) editing = false
    }
    if (editing && canWrite && product != null) {
        AddProductScreen(
            initialProduct = product,
            onBack = { editing = false },
            onSaved = { updated ->
                serverProduct = updated
                editing = false
                deleteError = null
                onProductChanged()
            }
        )
        return
    }

    if (confirmDelete && canWrite && product != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Видалити продукт?") },
            text = { Text("Видалити «${product.name}» із каталогу? Раніше збережені записи щоденника залишаться. Дію не можна скасувати.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    if (canWrite && !busy) {
                        deleting = true
                        deleteError = null
                        scope.launch {
                            try {
                                NutritionApi.deleteProduct(product.id)
                                onDeleted()
                            } catch (e: CancellationException) { throw e }
                            catch (e: ProductMutationException) { deleteError = e.message }
                            catch (e: Exception) {
                                deleteError = "Не вдалося підтвердити видалення. Оновіть каталог перед повторною спробою."
                            } finally { deleting = false }
                        }
                    }
                }, enabled = canWrite && !busy, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text("Видалити")
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Скасувати") } }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, enabled = !busy) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад") }
                ScreenTitle("Картка продукту")
            }
        }
        if (remote && loading) {
            item { CircularProgressIndicator() }
        } else if (remote && error != null) {
            item {
                Text(error.orEmpty())
                Button(onClick = { retry++ }) { Text("Повторити") }
            }
        } else if (product == null) {
            item { Text("Продукт не знайдено.") }
        } else {
            item { ProductSummary(product, offline) }
            if (measurement != null) {
                item {
                    Text(
                        if (measurementPreview) "Симуляція · збережене зважування. Запис до щоденника вимкнено."
                        else "Маса зі зважування ESP32 зафіксована. Запис зберігає зв’язок із зважуванням.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
            if (measurementPreview) {
                item {
                    if (testLinkController != null) {
                        MeasurementTestLinkCard(testLinkController, product.id)
                    } else {
                        Text("Для перевірки та збереження тестового зв’язку потрібне підключення до сервера.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
            }
            if (offline) {
                item {
                    ProductInfoCard {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.CloudOff, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Text("Офлайн · Локальна копія", color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.titleSmall)
                        }
                        Text("Останнє оновлення каталогу: ${formatCatalogCacheTime(checkNotNull(cachedAt))}",
                            style = MaterialTheme.typography.bodySmall)
                        Text(if (measurementPreview) "Симуляція не додається до черги щоденника." else "Можна додати запис у чергу щоденника. Редагування та видалення продукту потребують підключення.",
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { retry++ }, enabled = !busy) {
                            Text(if (offlineOnly) "Перечитати копію" else "Оновити дані продукту")
                        }
                    }
                }
                item {
                    ProductInfoCard {
                        Text("Харчова цінність на 100 г", style = MaterialTheme.typography.titleMedium)
                        ProductFact("Білки", "${product.nutrientsPer100g.proteinGrams.formatUk()} г")
                        ProductFact("Жири", "${product.nutrientsPer100g.fatGrams.formatUk()} г")
                        ProductFact("Вуглеводи", "${product.nutrientsPer100g.carbsGrams.formatUk()} г")
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Додати до черги за $diaryDate", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(value = if (measurement != null) measurementMassText else gramsText, onValueChange = { gramsText = it },
                            label = { Text("Маса порції, г") }, singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            enabled = !busy && !usingTestMass && measurement == null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth())
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            serverMeals.forEach { meal ->
                                ProductMealChip(meal, selectedMeal == meal, !busy) { selectedMeal = meal }
                            }
                        }
                        Text("Запис буде надіслано після підключення. До підтвердження сервера він не входить у підсумок дня.",
                            style = MaterialTheme.typography.bodySmall)
                        saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Button(enabled = !busy && !usingTestMass && !measurementPreview && grams > 0.0 && saveError == null,
                            modifier = Modifier.fillMaxWidth(), onClick = {
                                if (!saving && !deleting && !usingTestMass && !measurementPreview && grams > 0.0 && saveError == null) {
                                    saving = true
                                    scope.launch {
                                        try {
                                            val session = NutritionApi.requireCatalogSession(ownerId)
                                            queueRepository.enqueueCreate(session, product.id, diaryDate, selectedMeal, grams, measurement)
                                            if (NutritionApi.isCatalogSessionCurrent(session)) onAdded()
                                        } catch (e: CancellationException) { throw e }
                                        catch (e: Exception) {
                                            saveError = "Не вдалося підтвердити збереження в черзі. Перевірте щоденник перед повтором."
                                        } finally { saving = false }
                                    }
                                }
                            }) { Text(if (saving) "Збереження…" else "Зберегти в черзі") }
                    }
                }
            } else {
                if (remote && measurement == null) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                OutlinedButton(
                                    onClick = { editing = true },
                                    enabled = canWrite && !busy,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text("Редагувати", modifier = Modifier.padding(start = 6.dp))
                                }
                                OutlinedButton(
                                    onClick = { confirmDelete = true },
                                    enabled = canWrite && !busy && deleteError == null,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = if (deleting) "Видаляємо…" else "Видалити продукт",
                                        modifier = Modifier.size(20.dp))
                                }
                            }
                            deleteError?.let {
                                Text(it, color = MaterialTheme.colorScheme.error)
                                TextButton(onClick = { deleteError = null; retry++ }) { Text("Оновити дані продукту") }
                            }
                        }
                    }
                }
                item {
                    OutlinedTextField(
                        value = if (measurement != null) measurementMassText else gramsText,
                        onValueChange = { gramsText = it.filter { ch -> ch.isDigit() || ch == ',' || ch == '.' } },
                        label = { Text("Маса порції, г") },
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy && !usingTestMass && measurement == null,
                        singleLine = true
                    )
                }
                if (measurement == null && (testMode || usingTestMass)) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (usingTestMass) {
                                Text("Тестова маса. Запис до щоденника вимкнено.", color = MaterialTheme.colorScheme.secondary)
                                TextButton(onClick = {
                                    gramsText = manualMassBeforeTest ?: "100"
                                    manualMassBeforeTest = null
                                }, enabled = !busy) { Text("Повернути ручну масу") }
                            } else {
                                Text("Тестовий режим ваг: ${testMass.formatUk()} г", color = MaterialTheme.colorScheme.secondary)
                                TextButton(onClick = {
                                    manualMassBeforeTest = gramsText
                                    gramsText = java.math.BigDecimal.valueOf(testMass).stripTrailingZeros().toPlainString()
                                }, enabled = !busy && testMass > 0.0 && testMass <= 10000.0) {
                                    Text("Підставити тестову масу")
                                }
                            }
                        }
                    }
                }
                item {
                    val values = product.nutrientsFor(grams)
                    ProductInfoCard {
                        Text("Розрахунок для ${grams.formatUk()} г", style = MaterialTheme.typography.titleMedium)
                        ProductFact("Енергетична цінність", "${values.caloriesKcal.toInt()} ккал")
                        ProductFact("Білки", "${values.proteinGrams.formatUk()} г")
                        ProductFact("Жири", "${values.fatGrams.formatUk()} г")
                        ProductFact("Вуглеводи", "${values.carbsGrams.formatUk()} г")
                        ProductFact("Клітковина", if (remote) "Немає даних" else "${values.fiberGrams.formatUk()} г")
                    }
                }
                if (remote) {
                    item { Text("Додати до щоденника за $diaryDate", style = MaterialTheme.typography.titleMedium) }
                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            serverMeals.forEach { meal ->
                                ProductMealChip(meal, selectedMeal == meal, !busy) { selectedMeal = meal }
                            }
                        }
                    }
                    item {
                        saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Button(onClick = {
                            if (canWrite && !saving && !deleting && !usingTestMass && !measurementPreview && grams > 0.0 && saveError == null) {
                                saving = true
                                saveError = null
                                scope.launch {
                                    try {
                                        if (measurement != null) {
                                            val session = NutritionApi.requireCatalogSession(ownerId)
                                            queueRepository.enqueueCreate(session, product.id, diaryDate, selectedMeal, grams, measurement)
                                            if (NutritionApi.isCatalogSessionCurrent(session)) onAdded()
                                        } else {
                                            NutritionApi.addDiaryEntry(product.id, diaryDate, selectedMeal, grams)
                                            onAdded()
                                        }
                                    } catch (e: CancellationException) { throw e }
                                    catch (e: Exception) {
                                        saveError = "Не вдалося підтвердити збереження. Перевірте щоденник перед повторною спробою."
                                    } finally { saving = false }
                                }
                            }
                        }, enabled = canWrite && grams > 0.0 && !usingTestMass && !measurementPreview && !busy && saveError == null, modifier = Modifier.fillMaxWidth()) {
                            Text(if (saving) "Збереження…" else "Додати до щоденника")
                        }
                        if (saveError != null) TextButton(onClick = onBack) { Text("Повернутися до каталогу") }
                    }
                } else {
                    item { Text("Демо-продукт. Для запису в серверний щоденник оберіть продукт із каталогу API.") }
                }
            } // Online or existing demo path; the cached card is strictly read-only.
        }
    }
}

@Composable
private fun ProductSummary(product: Product, offline: Boolean) {
    val colors = MaterialTheme.colorScheme
    val sourceLabel = if (offline) "Локальна копія"
    else if (product.source == NutritionApi.SOURCE) "Дані з сервера"
    else if (product.verified) "Перевірено в каталозі" else "Власний запис"
    ProductInfoCard {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(60.dp).clip(RoundedCornerShape(18.dp))
                .background(colors.primary.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                Icon(productCategoryIcon(product.category), contentDescription = null,
                    tint = colors.primary, modifier = Modifier.size(32.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(product.categoryLabel, style = MaterialTheme.typography.labelMedium, color = colors.secondary)
                Text(product.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                product.brand?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = colors.secondary)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(7.dp).clip(RoundedCornerShape(4.dp)).background(colors.primary))
            Text(sourceLabel, style = MaterialTheme.typography.labelMedium, color = colors.primary)
        }
        ProductFact("Джерело", product.source)
        ProductFact("Джерело значень", product.valueSource.label)
        product.barcode?.takeIf { it.isNotBlank() }?.let { ProductFact("Штрихкод", it) }
        ProductFact("На 100 г", "${product.nutrientsPer100g.caloriesKcal.toInt()} ккал")
    }
}

@Composable
private fun ProductInfoCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant, contentColor = colors.onSurface)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content)
    }
}

@Composable
private fun ProductFact(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary)
        Text(value, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
private fun ProductMealChip(meal: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FilterChip(selected = selected, onClick = onClick, enabled = enabled,
        label = { Text(meal) },
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = colors.primary.copy(alpha = 0.15f),
            selectedLabelColor = colors.onSurface))
}

// Local vector: no additional icon library or drawable resource is required.
private val ProductFruitAppleIcon: ImageVector by lazy {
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

private fun productCategoryIcon(category: String): ImageVector = when (category) {
    "vegetables" -> Icons.Outlined.Eco
    "fruit" -> ProductFruitAppleIcon
    "meat" -> Icons.Outlined.Restaurant
    "fish" -> Icons.Outlined.SetMeal
    "dairy" -> Icons.Outlined.LocalDrink
    "grain" -> Icons.Outlined.Grass
    "bakery" -> Icons.Outlined.BakeryDining
    "drinks" -> Icons.Outlined.LocalCafe
    "sweets" -> Icons.Outlined.Cookie
    else -> Icons.Outlined.Inventory2
}
