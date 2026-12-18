package com.smartnutrition.feature.advisor

import androidx.compose.ui.graphics.luminance
import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.ShoppingBasket
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartnutrition.core.ui.components.AppCard
import com.smartnutrition.data.remote.NutritionApi
import java.time.LocalDate

/** Only explicit, online, account-owned selections may be sent to the server. */
@Composable
fun AdvisorContextScreen(ownerId: String, onOpenRecipes: () -> Unit, onOpenScale: () -> Unit, state: AdvisorContextState) {
    val androidContext = LocalContext.current
    var date by state.date
    var query by state.query
    var selected by state.selected
    var cuisine by state.cuisine
    var menuOpen by remember(ownerId) { mutableStateOf(false) }
    var consent by remember(ownerId) { mutableStateOf(false) }
    val products by state.products
    val lease by state.lease
    val loading by state.loading
    val catalogError by state.catalogError
    val busy by state.busy
    val result by state.result
    val error by state.error

    fun invalidateResult() { consent = false; state.invalidateResult() }
    LaunchedEffect(ownerId, state) { state.loadCatalog(ownerId) }
    LaunchedEffect(date, selected, cuisine, lease) { consent = false }

    val filtered = products.filter { (it.name + " " + it.brand.orEmpty()).contains(query.trim(), ignoreCase = true) }
    val selection = AdvisorContextSelection(date, selected.toList(), cuisine, consent)
    val canGenerate = !busy && !loading && lease != null && selection.isValid() &&
        selected.all { id -> products.any { it.id == id } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            AdvisorSection {
                AdvisorSectionTitle(Icons.Outlined.DateRange, "Огляд щоденника")
                Text("Оберіть дату для огляду записів", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = {
                    val current = LocalDate.parse(date)
                    DatePickerDialog(androidContext, { _, year, month, day ->
                        date = LocalDate.of(year, month + 1, day).toString()
                        invalidateResult()
                    }, current.year, current.monthValue - 1, current.dayOfMonth).show()
                }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp)) {
                    Text(formatAdvisorDate(date), modifier = Modifier.weight(1f))
                    Icon(Icons.Outlined.DateRange, contentDescription = null, modifier = Modifier.size(20.dp))
                }
            }
        }
        item {
            AdvisorSection {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.ShoppingBasket, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Оберіть продукти", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = { consent = false; state.loadCatalog(ownerId) }, enabled = !busy && !loading) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Оновити каталог", tint = if (!busy && !loading) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Пошук у каталозі…") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(), enabled = !busy)
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()) {
                    if (loading) {
                        Box(Modifier.padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    } else if (catalogError != null) {
                        Text(catalogError.orEmpty(), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
                    } else if (filtered.isEmpty()) {
                        Text("Продуктів не знайдено.", modifier = Modifier.padding(12.dp))
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
                            items(filtered, key = { it.id }) { product ->
                                val checked = product.id in selected
                                val enabled = !busy && (checked || selected.size < ADVISOR_MAX_PRODUCTS)
                                Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = checked, enabled = enabled, onCheckedChange = {
                                        selected = toggleAdvisorProduct(selected, product.id); invalidateResult()
                                    })
                                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                        Text(product.name, fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal)
                                        product.brand?.takeIf { it.isNotBlank() }?.let {
                                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                                if (product.id != filtered.last().id) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Обрано: ${selected.size} з $ADVISOR_MAX_PRODUCTS", modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { selected = emptySet(); invalidateResult() }, enabled = !busy && selected.isNotEmpty()) { Text("Очистити") }
                }
            }
        }
        item {
            AdvisorSection {
                AdvisorSectionTitle(Icons.Outlined.Restaurant, "Кулінарні вподобання")
                Box(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { menuOpen = true }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)) {
                        Text(advisorCuisines.getValue(cuisine), modifier = Modifier.weight(1f))
                        Icon(Icons.Outlined.ExpandMore, contentDescription = null)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        advisorCuisines.forEach { (value, label) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { cuisine = value; menuOpen = false; invalidateResult() })
                        }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Checkbox(checked = consent, onCheckedChange = { consent = it }, enabled = !busy && !loading && lease != null)
                Text("Погоджуюся на передавання вибраних даних (назв продуктів, кухні та узагальненої інформації про щоденник за датою) до Google Gemini.",
                    modifier = Modifier.weight(1f).padding(top = 10.dp), style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = {
                if (state.generate(ownerId, selection)) consent = false
            }, enabled = canGenerate, modifier = Modifier.fillMaxWidth()) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                } else { Icon(AdvisorStar, contentDescription = null, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
                Text(if (busy) "Генеруємо ідеї…" else "Згенерувати ідеї страв")
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        result?.let { data ->
            item {
                AppCard {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AdvisorSectionTitle(Icons.Outlined.DateRange, "Огляд щоденника")
                        Text(data.summary)
                        if (data.source == "local") {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text("ШІ-порадник тимчасово недоступний. Спробуйте пізніше.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            if (data.source == "gemini") {
                item { AdvisorSectionTitle(AdvisorStar, "Ідеї страв") }
                items(data.ideas) { idea ->
                    AppCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(idea.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(idea.description, style = MaterialTheme.typography.bodyMedium)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Text("Обрані інгредієнти", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            AdvisorIngredientTags(idea.ingredients)
                        }
                    }
                }
                item { Text("В описах можуть бути додаткові інгредієнти, яких немає у вибраному списку. ШІ може помилятися; враховуйте алергії.", style = MaterialTheme.typography.bodySmall) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpenRecipes, modifier = Modifier.weight(1f), enabled = !busy, shape = RoundedCornerShape(12.dp)) { Text("Усі рецепти") }
                OutlinedButton(onClick = onOpenScale, modifier = Modifier.weight(1f), enabled = !busy, shape = RoundedCornerShape(12.dp)) { Text("Ваги") }
            }
        }
    }
}


@Composable
private fun AdvisorSection(content: @Composable ColumnScope.() -> Unit) {
    AppCard {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun AdvisorSectionTitle(icon: ImageVector, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(21.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdvisorIngredientTags(ingredients: List<String>) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    val tagBackground = if (isDark)
        androidx.compose.ui.graphics.Color(0xFF153E35)
    else
        androidx.compose.ui.graphics.Color(0xFFD1FAE5)

    val tagText = if (isDark)
        androidx.compose.ui.graphics.Color(0xFF6EE7B7)
    else
        androidx.compose.ui.graphics.Color(0xFF047857)

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ingredients.forEach { ingredient ->
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = tagBackground
            ) {
                Text(
                    text = ingredient,
                    modifier = Modifier.padding(
                        horizontal = 9.dp,
                        vertical = 5.dp
                    ),
                    color = tagText,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}
