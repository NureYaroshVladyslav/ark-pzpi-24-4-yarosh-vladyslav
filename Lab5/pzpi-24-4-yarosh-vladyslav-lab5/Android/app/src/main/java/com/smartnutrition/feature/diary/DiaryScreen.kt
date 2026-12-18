package com.smartnutrition.feature.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import com.smartnutrition.data.local.db.SmartNutritionDatabase
import com.smartnutrition.data.repository.DiaryRepository
import com.smartnutrition.data.repository.DiaryQueueRepository
import com.smartnutrition.data.local.entity.PendingDiaryOperationEntity
import com.smartnutrition.data.sync.SyncManager
import com.smartnutrition.data.sync.DiaryConflictPreview
import com.smartnutrition.data.sync.SyncScheduler
import org.json.JSONObject
import com.smartnutrition.data.sync.SyncResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.smartnutrition.app.navigation.Destinations
import com.smartnutrition.core.common.formatUk
import com.smartnutrition.core.common.formatCatalogCacheTime
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.ServerDiaryEntry
import com.smartnutrition.data.remote.isMeasuredMassLocked
import com.smartnutrition.data.remote.acceptsDiaryEditMass
import com.smartnutrition.data.remote.serverMeals
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DiaryScreen(
    ownerId: String,
    date: String,
    onDateChange: (String) -> Unit,
    onAddMeal: (String) -> Unit,
    onNavigate: (String) -> Unit,
    offlineOnly: Boolean = false,
    viewModel: DiaryViewModel = viewModel(key = "diary-$ownerId-$offlineOnly")
) {
    val state by viewModel.uiState.collectAsState()
    val session = remember(ownerId, offlineOnly) {
        runCatching { NutritionApi.requireCatalogSession(ownerId) }.getOrNull()
    }
    if (session == null || !NutritionApi.isCatalogSessionCurrent(session)) {
        Text("Сеанс недоступний. Перевірте підключення.")
        return
    }
    val context = LocalContext.current.applicationContext
    val db = remember(context) { SmartNutritionDatabase.getInstance(context) }
    val queueDao = remember(db) { db.pendingDiaryOperationDao() }
    val operationsFlow = remember(queueDao, session) { queueDao.observeOperations(session.ownerId) }
    val observedOperations by key(session) {
        operationsFlow.collectAsState(initial = null as List<PendingDiaryOperationEntity>?)
    }
    val operations = observedOperations.orEmpty()
    val observedCount = observedOperations?.size ?: -1
    val pendingCount = operations.size
    val pendingByEntry = operations.filter { it.entryId != null }.associateBy { it.entryId }
    val queueRepository = remember(db, context) {
        DiaryQueueRepository(queueDao, db.catalogCacheDao(), context)
    }
    val syncManager = remember(db) { SyncManager(queueDao, DiaryRepository(db.diaryCacheDao())) }
    val scope = rememberCoroutineScope()
    var syncing by remember(session) { mutableStateOf(false) }
    var syncMessage by remember(session) { mutableStateOf<String?>(null) }
    // The worker updates the Room snapshot before removing an acknowledged operation.
    // Re-read when that count changes, including the initial Room emission.
    LaunchedEffect(date, session, observedCount) {
        if (observedCount >= 0) viewModel.refresh(date, session)
    }
    val current = state.session === session && state.date == date
    val ready = current && state.loaded && !state.loading
    val readOnly = offlineOnly || state.cachedAtMillis != null
    var queueSaving by remember(session) { mutableStateOf(false) }
    var queueMessage by remember(session) { mutableStateOf<String?>(null) }
    val canModify = ready && observedOperations != null && !state.busy && !syncing && !queueSaving
    val canWrite = canModify && !readOnly
    LaunchedEffect(observedCount, queueSaving) {
        if (observedCount == 0 && !queueSaving && queueMessage?.startsWith("Зміну збережено") == true) {
            queueMessage = null
        }
    }
    fun enqueueChange(entry: ServerDiaryEntry, meal: String? = null, grams: Double? = null) {
        if (!canModify || pendingByEntry.containsKey(entry.id) ||
            !NutritionApi.isCatalogSessionCurrent(session)) return
        queueSaving = true
        queueMessage = null
        scope.launch {
            try {
                if (meal == null) queueRepository.enqueueDelete(session, entry)
                else queueRepository.enqueueUpdate(session, entry, meal, requireNotNull(grams))
                if (NutritionApi.isCatalogSessionCurrent(session)) {
                    queueMessage = "Зміну збережено в черзі. Очікуйте підтвердження сервера."
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (NutritionApi.isCatalogSessionCurrent(session)) {
                    queueMessage = "Не вдалося додати зміну. Перечитайте щоденник та перевірте чергу."
                }
            } finally { queueSaving = false }
        }
    }
    var pendingDelete by remember(date, session) { mutableStateOf<ServerDiaryEntry?>(null) }
    var pendingEdit by remember(date, session) { mutableStateOf<ServerDiaryEntry?>(null) }

    pendingDelete?.takeIf { canModify && !pendingByEntry.containsKey(it.id) }?.let { entry ->
        AlertDialog(onDismissRequest = { pendingDelete = null }, title = { Text("Видалити запис?") },
            text = { Text(if (readOnly) "Видалення запису ${entry.name} буде збережено в черзі до підтвердження сервером."
            else "Видалення ${entry.name} буде надіслано серверу через чергу.") },
            confirmButton = { TextButton(onClick = {
                pendingDelete = null
                enqueueChange(entry)
            }) { Text(if (readOnly) "До черги" else "Видалити") } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Скасувати") } })
    }
    pendingEdit?.takeIf { canModify && !pendingByEntry.containsKey(it.id) }?.let { entry ->
        var mass by remember(entry.id) { mutableStateOf(entry.grams.toString()) }
        var meal by remember(entry.id) { mutableStateOf(entry.meal) }
        val massLocked = entry.isMeasuredMassLocked
        val grams = if (massLocked) entry.grams else mass.replace(',', '.').toDoubleOrNull()
        val valid = grams != null && entry.acceptsDiaryEditMass(grams)
        AlertDialog(onDismissRequest = { pendingEdit = null }, title = { Text("Редагувати запис") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(entry.name)
                    OutlinedTextField(
                        value = if (massLocked) entry.grams.formatUk() else mass,
                        onValueChange = { if (!massLocked) mass = it },
                        label = { Text("Маса, г") },
                        readOnly = massLocked,
                        trailingIcon = if (massLocked) {
                            { Icon(Icons.Outlined.Lock, contentDescription = "Масу заблоковано",
                                tint = MaterialTheme.colorScheme.secondary) }
                        } else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    if (massLocked) {
                        Text(
                            if (entry.measurementSource == "esp32")
                                "Масу отримано з ESP32. Її не можна змінити, щоб зберегти зв’язок із вимірюванням. Ви можете змінити прийом їжі."
                            else "Масу пов’язано з вимірюванням. Ви можете змінити прийом їжі, але не масу.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    serverMeals.forEach { option ->
                        FilterChip(selected = meal == option, onClick = { meal = option }, label = { Text(option) })
                    }
                }
            }, confirmButton = { TextButton(enabled = valid, onClick = {
                pendingEdit = null
                enqueueChange(entry, meal, grams!!)
            }) { Text(if (readOnly) "До черги" else "Зберегти") } },
            dismissButton = { TextButton(onClick = { pendingEdit = null }) { Text("Скасувати") } })
    }

    val blockedHead = operations.firstOrNull()?.takeIf { it.blockedReason != null }
    var conflictPreview by remember(session) { mutableStateOf<DiaryConflictPreview?>(null) }
    fun resolveConflict(preview: DiaryConflictPreview, applyMine: Boolean) {
        if (syncing || queueSaving || !NutritionApi.isCatalogSessionCurrent(session)) return
        conflictPreview = null
        syncing = true
        syncMessage = null
        scope.launch {
            try {
                syncManager.resolveConflict(session, preview, applyMine)
                SyncScheduler.schedule(context, session.ownerId)
                if (NutritionApi.isCatalogSessionCurrent(session)) {
                    syncMessage = if (applyMine) "Вашу зміну знову додано до черги." else "Збережено серверні дані."
                    viewModel.refresh(date, session)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (NutritionApi.isCatalogSessionCurrent(session)) syncMessage = "Не вдалося вирішити конфлікт. Чергу збережено."
            } finally { syncing = false }
        }
    }
    conflictPreview?.let { preview ->
        val op = preview.operation
        val server = preview.current
        val local = op.bodyJson?.let { runCatching { JSONObject(it) }.getOrNull() }
        AlertDialog(onDismissRequest = { conflictPreview = null },
            title = { Text("Конфлікт синхронізації") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Запис змінився на сервері або його версія невідома. Автоматичне перезаписування вимкнено.")
                    Text("Серверна версія", style = MaterialTheme.typography.titleSmall)
                    Text(if (server == null) "Запис відсутній на сервері."
                    else "${server.name} • ${server.date} • ${server.meal} • ${server.grams.formatUk()} г (версія ${server.version})")
                    Text("Ваша операція", style = MaterialTheme.typography.titleSmall)
                    Text(if (op.method == "DELETE") "Видалити запис" else
                        "${local?.optString("meal").orEmpty()} • ${local?.optString("grams").orEmpty()} г")
                    if (!preview.canApplyMine) Text("Повторне надсилання недоступне. Можна залишити серверні дані або скасувати дію.")
                    if (preview.canApplyMine) Text("Застосувати свою зміну до показаної версії? Якщо запис знову зміниться, конфлікт повториться.")
                    TextButton(onClick = { conflictPreview = null }) { Text("Скасувати") }
                }
            },
            confirmButton = {
                TextButton(onClick = { resolveConflict(preview, false) }) { Text("Залишити серверні дані") }
            },
            dismissButton = {
                if (preview.canApplyMine) TextButton(onClick = { resolveConflict(preview, true) }) {
                    Text(if (op.method == "DELETE") "Видалити запис" else "Застосувати мою зміну")
                }
            })
    }

    val selectedDate = LocalDate.parse(date)
    val today = LocalDate.now()
    val ukLocale = remember { Locale.forLanguageTag("uk-UA") }
    val dateFormat = remember(ukLocale) { DateTimeFormatter.ofPattern("d MMMM", ukLocale) }
    val weekdayFormat = remember(ukLocale) { DateTimeFormatter.ofPattern("EEEE", ukLocale) }
    val dateLabel = if (selectedDate == today) "Сьогодні, ${selectedDate.format(dateFormat)}"
    else if (selectedDate.year == today.year) selectedDate.format(dateFormat)
    else "${selectedDate.format(dateFormat)} ${selectedDate.year}"
    val dateEnabled = !state.busy && !syncing && !queueSaving
    val refreshEnabled = dateEnabled && !state.loading
    var offlineExpanded by remember(session, date) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Щоденник", style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (!readOnly) IconButton(onClick = { onNavigate(Destinations.HISTORY) }) {
                    Icon(Icons.Outlined.History, contentDescription = "Історія", tint = colors.secondary)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DiaryDateArrow(Icons.Outlined.ChevronLeft, "Попередній день", dateEnabled) {
                    onDateChange(selectedDate.minusDays(1).toString())
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(dateLabel, style = MaterialTheme.typography.titleSmall,
                        textAlign = TextAlign.Center)
                    Text(selectedDate.format(weekdayFormat).replaceFirstChar { it.titlecase(ukLocale) },
                        style = MaterialTheme.typography.bodySmall, color = colors.secondary)
                    if (selectedDate != today) TextButton(enabled = dateEnabled,
                        onClick = { onDateChange(today.toString()) }) { Text("Сьогодні") }
                }
                DiaryDateArrow(Icons.Outlined.ChevronRight, "Наступний день", dateEnabled) {
                    onDateChange(selectedDate.plusDays(1).toString())
                }
            }
        }
        if (pendingCount > 0 || syncing || syncMessage != null || queueSaving || queueMessage != null) item {
            DiaryPanel {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DiaryIconTile(Icons.Outlined.Sync)
                        Column(Modifier.weight(1f)) {
                            Text("Черга синхронізації", style = MaterialTheme.typography.titleSmall)
                            Text("Очікують підтвердження: $pendingCount", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary)
                        }
                        if (syncing || queueSaving) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    }
                    if (operations.any { it.blockedReason != null }) {
                        Text("Чергу заблоковано. Записи збережено; потрібна перевірка конфлікту.",
                            color = MaterialTheme.colorScheme.error)
                    }
                    if (blockedHead?.entryId != null && !offlineOnly && !session.offlineOnly) {
                        Button(enabled = !syncing && !queueSaving && !state.loading, onClick = {
                            syncing = true
                            syncMessage = null
                            scope.launch {
                                try {
                                    val preview = syncManager.previewConflict(session, blockedHead.operationId)
                                    if (NutritionApi.isCatalogSessionCurrent(session)) conflictPreview = preview
                                } catch (e: CancellationException) { throw e }
                                catch (_: Exception) {
                                    if (NutritionApi.isCatalogSessionCurrent(session)) syncMessage = "Не вдалося отримати серверну версію. Перевірте підключення."
                                } finally { syncing = false }
                            }
                        }) { Text("Переглянути конфлікт") }
                    }
                    queueMessage?.let { Text(it) }
                    if (session.offlineOnly || offlineOnly) {
                        Text("Для надсилання перевірте підключення до сервера.")
                    } else if (pendingCount > 0 && blockedHead == null) {
                        Button(enabled = !syncing && !state.busy && !state.loading && !queueSaving,
                            onClick = {
                                if (!syncing && NutritionApi.isCatalogSessionCurrent(session)) {
                                    syncing = true
                                    syncMessage = null
                                    scope.launch {
                                        try {
                                            val result = syncManager.synchronize(session)
                                            if (!NutritionApi.isCatalogSessionCurrent(session)) return@launch
                                            syncMessage = when (result) {
                                                is SyncResult.Success -> "Підтверджено операцій: ${result.acknowledged}."
                                                is SyncResult.NeedsConnectionOrLogin -> "Потрібне підключення або повторний вхід."
                                                is SyncResult.Retry -> "Сервер недоступний. Чергу збережено, спробуйте пізніше."
                                                is SyncResult.Blocked -> "Операцію заблоковано. Чергу збережено. Перегляньте конфлікт."
                                                is SyncResult.Failed -> "Не вдалося завершити синхронізацію. Перевірте підключення."
                                            }
                                            viewModel.refresh(date, session)
                                        } catch (e: CancellationException) { throw e }
                                        finally { syncing = false }
                                    }
                                }
                            }) { Text(if (syncing) "Синхронізація…" else "Синхронізувати") }
                    }
                    syncMessage?.let { Text(it) }
                }
            }
        }
        if (!readOnly) item {
            Card(onClick = { onNavigate(Destinations.SCALE) },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DiaryIconTile(Icons.Outlined.MonitorWeight)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Розумні ваги ESP32", style = MaterialTheme.typography.titleSmall)
                        Text("Тестовий режим · BLE не підключено", style = MaterialTheme.typography.bodySmall,
                            color = colors.secondary)
                    }
                    Icon(Icons.Outlined.ChevronRight, contentDescription = "Налаштувати ваги", tint = colors.secondary)
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Записи дня", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(enabled = refreshEnabled, onClick = { viewModel.refresh(date, session) }) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (offlineOnly) "Перечитати копію" else "Оновити")
                }
            }
        }
        if (state.loading || !current) {
            item {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else if (state.error != null) {
            item {
                DiaryPanel {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(state.error.orEmpty(), color = colors.error)
                        Button(enabled = refreshEnabled, onClick = { viewModel.refresh(date, session) }) { Text("Повторити") }
                    }
                }
            }
        } else if (ready) {
            if (readOnly) item {
                DiaryPanel {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth().clickable { offlineExpanded = !offlineExpanded },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = colors.primary,
                                modifier = Modifier.size(20.dp))
                            Text("Офлайн · Збережений щоденник", color = colors.primary,
                                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Icon(if (offlineExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = if (offlineExpanded) "Згорнути" else "Докладніше", tint = colors.secondary)
                        }
                        state.cachedAtMillis?.let {
                            Text("Оновлено: ${formatCatalogCacheTime(it)}", style = MaterialTheme.typography.bodySmall,
                                color = colors.secondary)
                        }
                        if (offlineExpanded) {
                            Text("Редагування й видалення можна додати до черги. Нові записи — з каталогу. Відображається підтверджена копія.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (state.entries.any { it.version == null }) {
                            Text("Для змін старої копії спочатку оновіть щоденник онлайн.",
                                style = MaterialTheme.typography.bodySmall, color = colors.error)
                        }
                    }
                }
            }
            if (state.cacheWriteFailed) item {
                Text("Дані отримано, але локальну копію не вдалося оновити.", color = colors.error)
            }
            item {
                DiaryPanel {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DiaryIconTile(if (readOnly) Icons.Outlined.CloudOff else Icons.Outlined.CloudDone)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(if (readOnly) "Локальна копія" else "Дані з сервера", style = MaterialTheme.typography.titleSmall)
                            Text("Записів за день: ${state.entries.size}", style = MaterialTheme.typography.bodySmall,
                                color = colors.secondary)
                        }
                    }
                }
            }
            item { Text("Прийоми їжі", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            serverMeals.forEach { meal ->
                item(key = meal) {
                    val entries = state.entries.filter { it.meal == meal }
                    DiaryPanel {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                DiaryIconTile(diaryMealIcon(meal))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(meal, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(if (entries.isEmpty()) "Ще немає записів" else "Записів: ${entries.size}",
                                        style = MaterialTheme.typography.bodySmall, color = colors.secondary)
                                }
                                if (!readOnly) {
                                    Surface(color = if (canWrite) colors.primary else colors.onSurface.copy(alpha = 0.10f),
                                        shape = RoundedCornerShape(12.dp)) {
                                        IconButton(enabled = canWrite, onClick = { onAddMeal(meal) }, modifier = Modifier.size(48.dp)) {
                                            Icon(Icons.Outlined.Add, contentDescription = "Додати продукт · $meal",
                                                tint = if (canWrite) colors.onPrimary else colors.onSurface.copy(alpha = 0.38f))
                                        }
                                    }
                                }
                            }
                            entries.forEach { entry ->
                                HorizontalDivider(color = colors.outline.copy(alpha = 0.65f))
                                val operation = pendingByEntry[entry.id]
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(entry.name, style = MaterialTheme.typography.bodyLarge)
                                        Text("${entry.grams.formatUk()} г", style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondary)
                                        if (entry.measurementSource == "esp32" && entry.measurementId != null) {
                                            Text("Зважування ESP32", color = colors.secondary,
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                        if (operation != null) {
                                            Text(when {
                                                operation.blockedReason != null -> "Зміну заблоковано сервером"
                                                operation.method == "DELETE" -> "Видалення очікує підтвердження"
                                                else -> "Редагування очікує підтвердження"
                                            }, color = if (operation.blockedReason != null) colors.error else colors.primary,
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                    if (operation == null) {
                                        IconButton(enabled = canModify && entry.version != null, onClick = { pendingEdit = entry }) {
                                            Icon(Icons.Outlined.Edit, contentDescription = "Редагувати ${entry.name}")
                                        }
                                        IconButton(enabled = canModify && entry.version != null, onClick = { pendingDelete = entry }) {
                                            Icon(Icons.Outlined.Delete, contentDescription = "Видалити ${entry.name}",
                                                tint = if (canModify && entry.version != null) colors.error else colors.onSurface.copy(alpha = 0.38f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (state.busy) item {
            Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
}

@Composable
private fun DiaryPanel(content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        content = content)
}

@Composable
private fun DiaryIconTile(icon: ImageVector) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(44.dp).background(colors.primary.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(23.dp))
    }
}

@Composable
private fun DiaryDateArrow(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceVariant, shape = RoundedCornerShape(12.dp)) {
        IconButton(enabled = enabled, onClick = onClick, modifier = Modifier.size(48.dp)) {
            Icon(icon, contentDescription = description)
        }
    }
}

private fun diaryMealIcon(meal: String): ImageVector = when (meal) {
    "Сніданок" -> Icons.Outlined.FreeBreakfast
    "Обід" -> Icons.Outlined.WbSunny
    "Вечеря" -> Icons.Outlined.NightsStay
    "Перекус" -> Icons.Outlined.Cookie
    else -> Icons.Outlined.Restaurant
}
