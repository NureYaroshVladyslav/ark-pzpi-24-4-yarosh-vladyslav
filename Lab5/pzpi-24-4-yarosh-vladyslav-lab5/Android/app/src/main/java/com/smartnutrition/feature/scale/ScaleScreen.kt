package com.smartnutrition.feature.scale

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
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
import com.smartnutrition.core.ui.components.AppCard
import com.smartnutrition.core.ui.components.ScreenTitle
import com.smartnutrition.core.ui.components.SectionHeader
import com.smartnutrition.data.local.db.SmartNutritionDatabase
import com.smartnutrition.data.repository.CatalogRepository
import com.smartnutrition.domain.model.Product
import com.smartnutrition.data.repository.DemoNutritionRepository
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.BleQaServerCapture
import com.smartnutrition.data.remote.ServerMeasurementTestLink
import kotlinx.coroutines.launch
import com.smartnutrition.data.remote.ServerWeightMeasurement
import kotlinx.coroutines.CancellationException
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun ScaleScreen(
    ownerId: String,
    onBack: () -> Unit,
    onMeasurementSelected: (SelectedScaleMeasurement) -> Unit = {}
) = key(ownerId) {
    ScaleScreenContent(ownerId, onBack, onMeasurementSelected)
}

@Composable
private fun ScaleScreenContent(
    ownerId: String,
    onBack: () -> Unit,
    onMeasurementSelected: (SelectedScaleMeasurement) -> Unit
) {
    val ble = rememberScaleBleController(ownerId)
    val bleReading = ble.reading
    val repository = DemoNutritionRepository
    val testMode by repository.scaleTestMode.collectAsState()
    val mass by repository.scaleMassGrams.collectAsState()
    val tareMass by repository.tareMassGrams.collectAsState()
    val measurements by repository.weighings.collectAsState()
    var pendingBleSnapshot by remember(ownerId) { mutableStateOf<BleQaSnapshot?>(null) }
    var bleTestLink by remember(ownerId) { mutableStateOf<BleQaProductLink?>(null) }
    var serverCapture by remember(ownerId) { mutableStateOf<BleQaServerCapture?>(null) }
    var savedLink by remember(ownerId) { mutableStateOf<ServerMeasurementTestLink?>(null) }
    var savingLink by remember(ownerId) { mutableStateOf(false) }
    var saveError by remember(ownerId) { mutableStateOf<String?>(null) }
    var archiveRevision by remember(ownerId) { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val canCapture = ble.connected && ble.subscribed && !testMode
    val candidate = BleQaSnapshot.capture(bleReading, canCapture)
    LaunchedEffect(canCapture) {
        if (!canCapture) pendingBleSnapshot = null
    }
    pendingBleSnapshot?.takeIf { canCapture }?.let { snapshot ->
        BleQaProductPicker(
            ownerId = ownerId,
            snapshot = snapshot,
            onDismiss = { pendingBleSnapshot = null },
            onConfirmed = { link ->
                if (ble.connected && ble.subscribed && !repository.scaleTestMode.value) {
                    bleTestLink = link
                    serverCapture = BleQaServerCapture.create(link.snapshot.grams, link.snapshot.synthetic)
                    savedLink = null
                    saveError = null
                }
                pendingBleSnapshot = null
            }
        )
    }
    var input by rememberSaveable { mutableStateOf("") }
    val inputMass = input.takeIf { it.matches(Regex("[0-9]+([.,][0-9]+)?")) }?.replace(',', '.')?.toDoubleOrNull()
        ?.takeIf { it.isFinite() && it in 0.0..10000.0 }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
                }
                ScreenTitle("Розумні ваги ESP32")
            }
        }
        item { BleDiscoveryCard(ble) }
        item { ServerMeasurementsCard(ownerId, onMeasurementSelected, archiveRevision) }
        item {
            AppCard {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Поточна маса (нетто)", style = MaterialTheme.typography.titleMedium)
                    Text(if (testMode) "${mass.formatUk()} г" else bleReading?.grams?.let { "${it.formatUk()} г" } ?: "— г",
                        style = MaterialTheme.typography.headlineLarge)
                    Text(
                        if (testMode) "Тестові показання • не отримано з BLE"
                        else if (ble.subscribed) {
                            val source = if (bleReading?.synthetic == true) "Синтетичні дані BLE" else "Симуляція BLE"
                            "$source • ${ble.readingStatus}"
                        }
                        else if (ble.connected) "BLE-пристрій підключено. Показання маси недоступні."
                        else "Ваги не підключено. Реальні показання недоступні.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    if (!testMode && ble.subscribed) {
                        Text("Симуляція не додається до щоденника. На сервер можна зберегти лише явно підтверджений тестовий зв’язок.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    if (!testMode) {
                        Button(
                            onClick = {
                                // Capture the latest reading at click time, not on a later screen.
                                pendingBleSnapshot = BleQaSnapshot.capture(
                                    ble.reading, ble.connected && ble.subscribed && !repository.scaleTestMode.value
                                )
                            },
                            enabled = candidate != null && !savingLink && saveError == null,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Обрати продукт для BLE-зважування") }
                    }
                    if (testMode) {
                        Text("Маса тари: ${tareMass.formatUk()} г",
                            style = MaterialTheme.typography.bodyMedium)
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it.take(20) },
                            label = { Text("Загальна маса, г") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            isError = input.isNotBlank() && inputMass == null
                        )
                        if (input.isNotBlank() && inputMass == null) {
                            Text("Введіть коректну масу від 0 до 10000 г.", color = MaterialTheme.colorScheme.error)
                        }
                        Text("Введіть загальну масу тари та продукту. Маса тари віднімається автоматично.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary)
                        Button(
                            onClick = { inputMass?.let(repository::setScaleMass) },
                            enabled = inputMass != null,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Встановити тестову масу") }
                    }
                    OutlinedButton(
                        onClick = { repository.tareScale() },
                        enabled = testMode,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Тарувати") }
                    OutlinedButton(
                        onClick = { repository.saveCurrentWeighing("Тестове зважування") },
                        enabled = testMode && mass > 0.0,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Зберегти тестове зважування") }
                }
            }
        }
        bleTestLink?.let { link ->
            item {
                AppCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Тестовий зв’язок BLE", style = MaterialTheme.typography.titleMedium)
                        Text("Продукт: ${link.productName}")
                        Text("Зафіксована маса: ${link.snapshot.grams.formatUk()} г")
                        Text(if (link.snapshot.synthetic) "Джерело: синтетичні дані BLE" else "Джерело: симуляція BLE",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        Text("Тестові дані зберігаються окремо від щоденника. Це новий BLE-знімок, а не зв’язок із попереднім записом ESP32. Не закривайте екран під час збереження.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        val confirmed = savedLink
                        if (confirmed != null) {
                            Text("Тестовий зв’язок збережено на сервері", color = MaterialTheme.colorScheme.primary)
                            Text("Продукт: ${confirmed.productName} • ${confirmed.grams.formatUk()} г")
                        } else {
                            saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            Button(
                                enabled = !savingLink && serverCapture != null,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    val capture = serverCapture
                                    if (!savingLink && savedLink == null && capture != null && bleTestLink === link) {
                                        savingLink = true
                                        saveError = null
                                        scope.launch {
                                            try {
                                                val session = NutritionApi.requireCatalogSession(ownerId)
                                                val record = NutritionApi.saveBleQaMeasurementForSession(session, capture)
                                                if (!NutritionApi.isCatalogSessionCurrent(session)) return@launch
                                                archiveRevision++
                                                val result = NutritionApi.createMeasurementTestLinkForSession(
                                                    session, record.id, link.productId, capture.grams
                                                )
                                                if (NutritionApi.isCatalogSessionCurrent(session)) savedLink = result
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                                saveError = "Не вдалося підтвердити збереження. Повторіть для цього ж знімка; запис вимірювання міг уже зберегтися."
                                            } finally {
                                                savingLink = false
                                            }
                                        }
                                    }
                                }
                            ) { Text(if (savingLink) "Збереження…" else if (saveError != null) "Повторити збереження" else "Зберегти тестовий зв’язок на сервері") }
                        }
                        TextButton(enabled = !savingLink, onClick = {
                            bleTestLink = null
                            serverCapture = null
                            savedLink = null
                            saveError = null
                        }) { Text(if (confirmed != null || saveError != null) "Прибрати з екрана (не видаляє з сервера)" else "Очистити зв’язок") }
                    }
                }
            }
        }
        item {
            AppCard {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Тестовий режим", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Switch(checked = testMode, onCheckedChange = {
                            repository.setScaleTestMode(it)
                            input = ""
                        })
                    }
                    Text("Перевірка без фізичних ваг. Тестові зважування зберігаються лише в пам’яті застосунку.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                }
            }
        }
        item { SectionHeader("Історія тестових зважувань") }
        if (measurements.isEmpty()) {
            item { Text("Зважувань поки немає", color = MaterialTheme.colorScheme.secondary) }
        } else {
            item { TextButton(onClick = { repository.clearTestWeighings() }) { Text("Очистити тестову історію") } }
            items(items = measurements, key = { it.id }) { measurement ->
                Card {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(measurement.label, style = MaterialTheme.typography.titleMedium)
                            Text("Тестовий запис", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary)
                        }
                        Text("${measurement.grams.formatUk()} г", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}


/** Server archive is separate from local test input and never changes the current mass. */
@Composable
private fun ServerMeasurementsCard(
    ownerId: String,
    onMeasurementSelected: (SelectedScaleMeasurement) -> Unit,
    archiveRevision: Int
) {
    var records by remember(ownerId) { mutableStateOf<List<ServerWeightMeasurement>>(emptyList()) }
    var loading by remember(ownerId) { mutableStateOf(true) }
    var error by remember(ownerId) { mutableStateOf(false) }
    var revision by remember(ownerId) { mutableStateOf(0) }
    val formatter = remember {
        DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault())
    }

    LaunchedEffect(ownerId, revision, archiveRevision) {
        loading = true
        error = false
        records = emptyList()
        try {
            val session = NutritionApi.requireCatalogSession(ownerId)
            val result = NutritionApi.getMeasurementsForSession(session)
            if (NutritionApi.isCatalogSessionCurrent(session)) {
                records = result
            } else {
                error = true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            records = emptyList()
            error = true
        } finally {
            loading = false
        }
    }

    AppCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Зважування з сервера", modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = {
                    loading = true
                    error = false
                    records = emptyList()
                    revision++
                }, enabled = !loading) { Text("Оновити") }
            }
            Text("Останні 20 зважувань облікового запису", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary)
            when {
                loading -> Text("Завантаження…", style = MaterialTheme.typography.bodyMedium)
                error -> Text("Не вдалося отримати зважування. Перевірте підключення до сервера та повторіть спробу.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                records.isEmpty() -> Text("Збережених зважувань поки немає",
                    color = MaterialTheme.colorScheme.secondary)
                else -> records.forEach { measurement ->
                    val selection = SelectedScaleMeasurement.parse(measurement.id, measurement.grams, measurement.source)
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable(enabled = selection != null) {
                                selection?.let(onMeasurementSelected)
                            }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(measurement.deviceId, style = MaterialTheme.typography.bodyMedium)
                            Text(if (measurement.source == "simulation") "Симуляція" else "ESP32",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            Text(formatter.format(measurement.createdAt),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Text("${measurement.grams.formatUk()} г", style = MaterialTheme.typography.titleMedium)
                        if (selection != null) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = "Обрати продукт")
                        }
                    }
                }
            }
        }
    }
}


/** Local QA picker. No writes to the diary, measurement API or product API. */
@Composable
private fun BleQaProductPicker(
    ownerId: String,
    snapshot: BleQaSnapshot,
    onDismiss: () -> Unit,
    onConfirmed: (BleQaProductLink) -> Unit
) {
    val context = LocalContext.current.applicationContext
    val catalog = remember(context) {
        CatalogRepository(SmartNutritionDatabase.getInstance(context).catalogCacheDao())
    }
    var products by remember(ownerId, snapshot) { mutableStateOf<List<Product>>(emptyList()) }
    var loading by remember(ownerId, snapshot) { mutableStateOf(true) }
    var error by remember(ownerId, snapshot) { mutableStateOf(false) }
    var session by remember(ownerId, snapshot) { mutableStateOf<NutritionApi.CatalogSession?>(null) }
    var query by remember(ownerId, snapshot) { mutableStateOf("") }
    var selectedId by remember(ownerId, snapshot) { mutableStateOf<String?>(null) }
    var revision by remember(ownerId, snapshot) { mutableStateOf(0) }
    LaunchedEffect(ownerId, snapshot, revision) {
        loading = true
        error = false
        session = null
        products = emptyList()
        selectedId = null
        try {
            val current = NutritionApi.requireCatalogSession(ownerId)
            val result = catalog.load(ownerId)
            if (NutritionApi.isCatalogSessionCurrent(current)) {
                products = result.products
                session = current
            } else error = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = true
        } finally {
            loading = false
        }
    }
    val filtered = products.filter { it.name.contains(query.trim(), ignoreCase = true) }
    val selected = products.firstOrNull { it.id == selectedId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Обрати продукт") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Зафіксована тестова маса BLE: ${snapshot.grams.formatUk()} г")
                Text("Зв’язок лише для перевірки. Дані не додаються до щоденника.",
                    style = MaterialTheme.typography.bodySmall)
                when {
                    loading -> Text("Завантаження каталогу…")
                    error -> {
                        Text("Не вдалося отримати каталог.", color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { revision++ }) { Text("Повторити") }
                    }
                    else -> {
                        OutlinedTextField(value = query, onValueChange = { query = it.take(160); selectedId = null },
                            label = { Text("Пошук продукту") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        if (filtered.isEmpty()) Text("Продуктів не знайдено")
                        else LazyColumn(Modifier.heightIn(max = 240.dp)) {
                            items(filtered, key = { it.id }) { product ->
                                Row(Modifier.fillMaxWidth().clickable { selectedId = product.id }.padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = selectedId == product.id, onClick = null)
                                    Text(product.name, Modifier.padding(start = 8.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = selected != null && !loading && !error && session != null, onClick = {
                val current = session
                val product = selected
                if (current != null && product != null && NutritionApi.isCatalogSessionCurrent(current)) {
                    onConfirmed(BleQaProductLink(snapshot, product.id, product.name))
                } else {
                    products = emptyList()
                    session = null
                    selectedId = null
                    error = true
                }
            }) { Text("Підтвердити тестовий зв’язок") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Скасувати") } }
    )
}
