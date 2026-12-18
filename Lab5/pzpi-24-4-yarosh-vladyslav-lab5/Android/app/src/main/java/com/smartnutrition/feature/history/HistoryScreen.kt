package com.smartnutrition.feature.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartnutrition.core.common.formatUk
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.ServerDiaryEntry
import com.smartnutrition.data.remote.ServerHistory
import com.smartnutrition.data.remote.ServerHistoryDay
import com.smartnutrition.domain.model.Nutrients
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil

private val historyLocale = Locale.forLanguageTag("uk-UA")
private val shortHistoryDate = DateTimeFormatter.ofPattern("dd.MM")
private val fullHistoryDate = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val readableHistoryDate = DateTimeFormatter.ofPattern("d MMMM", historyLocale)
private val historyWeekday = DateTimeFormatter.ofPattern("EEEE", historyLocale)

@Composable
private fun historyPanelColor(): Color {
    val colors = MaterialTheme.colorScheme
    return if (colors.background.luminance() > 0.5f) {
        Color(0xFFF4F6F8)
    } else {
        colors.surfaceVariant
    }
}

private fun historyEntryLabel(count: Number): String {
    val n = count.toLong()
    val word = when {
        n % 100 in 11L..14L -> "записів"
        n % 10 == 1L -> "запис"
        n % 10 in 2L..4L -> "записи"
        else -> "записів"
    }
    return "$n $word"
}

@Composable
fun HistoryScreen(onBack: () -> Unit) {
    var period by rememberSaveable { mutableIntStateOf(7) }
    var refresh by remember { mutableIntStateOf(0) }
    val endDate = remember(refresh) { LocalDate.now() }
    val startDate = endDate.minusDays(period.toLong() - 1)
    var history by remember(period, refresh, endDate) { mutableStateOf<ServerHistory?>(null) }
    var loading by remember(period, refresh, endDate) { mutableStateOf(true) }
    var error by remember(period, refresh, endDate) { mutableStateOf<String?>(null) }
    var selectedDate by remember(period, refresh, endDate) { mutableStateOf<String?>(null) }
    var onlyActiveDays by rememberSaveable { mutableStateOf(false) }
    var showPeriodDetails by remember(period, refresh, endDate) { mutableStateOf(false) }

    LaunchedEffect(period, refresh, endDate) {
        try {
            history = NutritionApi.getHistory(startDate.toString(), endDate.toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "Не вдалося завантажити історію. Перевірте підключення до сервера."
        } finally {
            loading = false
        }
    }

    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "Історія та статистика",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    NutritionApi.SOURCE,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                HistoryPeriodSelector(period = period, onSelect = { period = it })
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${startDate.format(fullHistoryDate)} – ${endDate.format(fullHistoryDate)}",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    TextButton(onClick = { refresh++ }, enabled = !loading,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Оновити")
                    }
                }
            }

            when {
                loading -> item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                error != null -> item {
                    HistoryPanel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Info, contentDescription = null, tint = colors.error)
                            Spacer(Modifier.width(8.dp))
                            Text(error.orEmpty(), color = colors.error, modifier = Modifier.weight(1f))
                        }
                        TextButton(onClick = { refresh++ }) { Text("Повторити") }
                    }
                }
                else -> {
                    val result = history
                    if (result != null) {
                        val orderedDays = result.days.sortedByDescending { it.date }
                        val visibleDays = if (onlyActiveDays) orderedDays.filter { it.entryCount > 0 } else orderedDays

                        item {
                            HistorySummaryCard(result, showPeriodDetails, onToggle = {
                                showPeriodDetails = !showPeriodDetails
                            })
                        }
                        item {
                            HistoryPanel {
                                HistoryCardHeading(Icons.Outlined.List, "Активність щоденника", "Кількість записів за днями")
                                if (result.entryCount == 0) {
                                    Text("Немає даних для графіка", style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant)
                                } else {
                                    HistoryChart(result.days)
                                }
                            }
                        }
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Історія за днями", modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text("${visibleDays.size} / ${orderedDays.size}",
                                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                }
                                FilterChip(
                                    selected = onlyActiveDays,
                                    onClick = {
                                        onlyActiveDays = !onlyActiveDays
                                        selectedDate = null
                                    },
                                    label = { Text("Лише дні із записами") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colors.primary.copy(alpha = 0.12f),
                                        selectedLabelColor = colors.onSurface
                                    )
                                )
                            }
                        }
                        if (visibleDays.isEmpty()) {
                            item {
                                HistoryPanel {
                                    Text("За обраний період немає записів", color = colors.onSurfaceVariant)
                                }
                            }
                        }
                        items(visibleDays, key = { it.date }) { day ->
                            HistoryDayCard(day = day, expanded = selectedDate == day.date,
                                onToggle = { selectedDate = if (selectedDate == day.date) null else day.date })
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(16.dp),
                        tint = colors.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text("Історія зважувань ESP32 ще не підключена до API.",
                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun HistoryPeriodSelector(period: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val selectedColor = if (colors.background.luminance() > 0.5f) Color(0xFF047857) else colors.primary
    val selectedText = if (colors.background.luminance() > 0.5f) Color.White else colors.onPrimary
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(7, 30, 90).forEach { days ->
            val selected = period == days
            Surface(
                modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = { onSelect(days) }),
                shape = RoundedCornerShape(12.dp),
                color = if (selected) selectedColor else historyPanelColor(),
                contentColor = if (selected) selectedText else colors.onSurfaceVariant
            ) {
                Box(Modifier.padding(horizontal = 4.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Text("$days днів", style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun HistoryPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        color = historyPanelColor()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun HistoryIconTile(icon: ImageVector, active: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(42.dp).background(
            if (active) colors.primary.copy(alpha = 0.13f) else colors.onSurfaceVariant.copy(alpha = 0.08f),
            RoundedCornerShape(12.dp)
        ), contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp),
            tint = if (active) colors.primary else colors.onSurfaceVariant)
    }
}

@Composable
private fun HistoryCardHeading(icon: ImageVector, title: String, subtitle: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        HistoryIconTile(icon)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HistorySummaryCard(result: ServerHistory, expanded: Boolean, onToggle: () -> Unit) {
    HistoryPanel {
        HistoryCardHeading(Icons.Outlined.List, "Підсумок за період", "Дані з сервера")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HistoryMetric("Усього записів", result.entryCount.toString(), Modifier.weight(1f))
            HistoryMetric("Днів із записами", result.activeDays.toString(), Modifier.weight(1f))
        }
        if (result.entryCount == 0) {
            Text("За цей період немає записів", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClick = onToggle).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Деталі за період", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                Icon(if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription = if (expanded) "Згорнути деталі" else "Розгорнути деталі",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (expanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                HistoryNutrients(result.nutrients)
            }
        }
    }
}

@Composable
private fun HistoryMetric(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier = modifier, shape = RoundedCornerShape(12.dp), color = colors.background) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun HistoryDayCard(day: ServerHistoryDay, expanded: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val date = LocalDate.parse(day.date)
    val active = day.entryCount > 0
    val weekday = date.format(historyWeekday).replaceFirstChar { it.uppercase(historyLocale) }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = historyPanelColor()) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(enabled = active, role = Role.Button, onClick = onToggle)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HistoryIconTile(Icons.Outlined.DateRange, active)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(date.format(readableHistoryDate) + " ${date.year}",
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(if (active) "$weekday · ${historyEntryLabel(day.entryCount)}" else "$weekday · Немає записів",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                if (active) {
                    Icon(if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                        contentDescription = if (expanded) "Приховати записи" else "Переглянути записи",
                        tint = colors.onSurfaceVariant)
                }
            }
            if (active && expanded) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = colors.outline.copy(alpha = 0.2f))
                    Text("Прийомів їжі: ${day.mealCount}", style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                    HistoryNutrients(day.nutrients)
                    Text("Записи дня", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    HistoryDayEntries(day.date)
                }
            }
        }
    }
}

@Composable
private fun HistoryNutrients(n: Nutrients) {
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("Енергія: ${n.caloriesKcal.formatUk()} ккал", style = style, color = color)
        Text("Білки: ${n.proteinGrams.formatUk()} г · Жири: ${n.fatGrams.formatUk()} г", style = style, color = color)
        Text("Вуглеводи: ${n.carbsGrams.formatUk()} г", style = style, color = color)
    }
}

@Composable
private fun HistoryChart(days: List<ServerHistoryDay>) {
    if (days.isEmpty()) return
    val ordered = days.sortedBy { it.date }
    val maxCount = (ordered.maxOfOrNull { it.entryCount } ?: 0).coerceAtLeast(1)
    val tickStep = ceil(maxCount.toDouble() / 3.0).toInt().coerceAtLeast(1)
    val axisMax = tickStep * 3
    val colors = MaterialTheme.colorScheme
    val barColor = colors.primary
    val gridColor = colors.outline.copy(alpha = 0.22f)
    val zeroColor = colors.outline.copy(alpha = 0.16f)

    Text("Максимум записів за день: $maxCount", style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(36.dp).height(132.dp), verticalArrangement = Arrangement.SpaceBetween) {
            for (i in 3 downTo 0) {
                Text((i * tickStep).toString(), style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant)
            }
        }
        Canvas(Modifier.weight(1f).height(132.dp).semantics {
            contentDescription = "Графік кількості записів. Максимум $maxCount. Точні значення доступні в історії за днями."
        }) {
            val inset = 7.dp.toPx()
            val bottom = size.height - inset
            val plotHeight = (size.height - inset * 2).coerceAtLeast(1f)
            for (i in 0..3) {
                val y = bottom - plotHeight * i / 3f
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            val step = size.width / ordered.size
            val barWidth = minOf(step * 0.72f, 28.dp.toPx()).coerceAtLeast(0.5f)
            val radius = minOf(4.dp.toPx(), barWidth / 2f)
            ordered.forEachIndexed { index, day ->
                val fraction = (day.entryCount.toFloat() / axisMax).coerceIn(0f, 1f)
                val h = if (day.entryCount > 0) (plotHeight * fraction).coerceAtLeast(1f) else 1.dp.toPx()
                drawRoundRect(
                    color = if (day.entryCount > 0) barColor else zeroColor,
                    topLeft = Offset(index * step + (step - barWidth) / 2f, bottom - h),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(radius, minOf(radius, h / 2f))
                )
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 36.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        val indices = if (ordered.size <= 7) ordered.indices.toList()
        else listOf(0, ordered.lastIndex / 2, ordered.lastIndex).distinct()
        indices.forEach { index ->
            Text(LocalDate.parse(ordered[index].date).format(shortHistoryDate),
                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun HistoryDayEntries(date: String) {
    var retry by remember(date) { mutableIntStateOf(0) }
    var entries by remember(date, retry) { mutableStateOf<List<ServerDiaryEntry>?>(null) }
    var error by remember(date, retry) { mutableStateOf(false) }
    LaunchedEffect(date, retry) {
        try {
            entries = NutritionApi.getDiaryEntries(date)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = true
        }
    }
    val colors = MaterialTheme.colorScheme
    when {
        error -> {
            Text("Не вдалося завантажити записи дня.", color = colors.error)
            TextButton(onClick = { retry++ }) { Text("Повторити") }
        }
        entries == null -> Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        entries.orEmpty().isEmpty() -> Text("Немає записів. За потреби оновіть історію.",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        else -> entries.orEmpty().forEach { entry ->
            Surface(Modifier.fillMaxWidth(), color = colors.background, shape = RoundedCornerShape(10.dp)) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(entry.name, style = MaterialTheme.typography.titleSmall)
                    Text("${entry.meal} · ${entry.grams.formatUk()} г · ${entry.nutrients.caloriesKcal.formatUk()} ккал",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}
