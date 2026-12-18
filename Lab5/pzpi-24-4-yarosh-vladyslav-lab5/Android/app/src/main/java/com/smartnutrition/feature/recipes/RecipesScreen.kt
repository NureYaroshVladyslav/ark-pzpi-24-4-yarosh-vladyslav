package com.smartnutrition.feature.recipes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.smartnutrition.core.common.formatUk
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.ServerRecipe
import com.smartnutrition.data.remote.ServerRecipeIngredient
import com.smartnutrition.data.remote.serverMeals
import com.smartnutrition.domain.model.Product
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun RecipesScreen(diaryDate: String, onBack: () -> Unit, onOpenScale: () -> Unit) {
    val scope = rememberCoroutineScope()
    var recipes by remember { mutableStateOf<List<ServerRecipe>>(emptyList()) }
    var products by remember { mutableStateOf<List<Product>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var expandedRecipeId by rememberSaveable { mutableStateOf<String?>(null) }
    var meal by rememberSaveable { mutableStateOf("Обід") }
    var editorOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ServerRecipe?>(null) }
    var deleting by remember { mutableStateOf<ServerRecipe?>(null) }
    var adding by remember { mutableStateOf<ServerRecipe?>(null) }
    val ready = !loading && !busy && error == null
    val listState = rememberLazyListState()

    // Success messages are temporary; errors remain visible until handled.
    LaunchedEffect(message, refresh) {
        if (message != null) {
            delay(3_000L)
            message = null
        }
    }

    LaunchedEffect(refresh) {
        loading = true
        error = null
        try {
            recipes = NutritionApi.getRecipes()
            products = NutritionApi.getProducts()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            error = "Не вдалося завантажити рецепти або каталог. Перевірте Backend."
        } finally { loading = false }
    }

    // Disable duplicate submissions and navigation while a write is in progress.
    BackHandler(enabled = busy) { }
    fun change(success: String, operation: suspend () -> Unit) {
        if (!ready || busy) return
        busy = true
        message = null
        scope.launch {
            try {
                operation()
                message = success
                loading = true
                refresh++
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error = "Не вдалося підтвердити операцію (${e.message ?: "помилка зв’язку"}). Перевірте дані на сервері перед повторною спробою."
                editorOpen = false
            } finally { busy = false }
        }
    }

    if (editorOpen) {
        RecipeEditor(editing, products, busy, onClose = { if (!busy) editorOpen = false }) { name, description, minutes, servings, ingredients ->
            val id = editing?.id
            change(if (id == null) "Рецепт створено" else "Рецепт оновлено") {
                NutritionApi.saveRecipe(id, name, description, minutes, servings, ingredients)
                editorOpen = false
            }
        }
        return
    }
    deleting?.let { recipe ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Видалити рецепт?") },
            text = { Text("«${recipe.name}» буде видалено. Раніше збережені записи щоденника залишаться.") },
            confirmButton = { TextButton(enabled = ready, onClick = {
                deleting = null
                change("Рецепт видалено") { NutritionApi.deleteRecipe(recipe.id) }
            }) { Text("Видалити", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Скасувати") } })
    }
    adding?.let { recipe ->
        AlertDialog(onDismissRequest = { adding = null }, title = { Text("Додати до щоденника?") },
            text = { Text("${recipe.name} · 1 порція\nДата: $diaryDate\nПрийом їжі: $meal") },
            confirmButton = { TextButton(enabled = ready, onClick = {
                adding = null
                change("Порцію додано до щоденника") {
                    // Do not silently use a recipe that has changed in the web client.
                    val latest = NutritionApi.getRecipe(recipe.id)
                    check(latest == recipe) { "Рецепт змінився. Оновіть список" }
                    NutritionApi.addRecipeToDiary(latest, diaryDate, meal)
                }
            }) { Text("Додати") } },
            dismissButton = { TextButton(onClick = { adding = null }) { Text("Скасувати") } })
    }

    val colors = MaterialTheme.colorScheme
    val filtered = recipes.filter { recipe ->
        val q = query.trim()
        recipe.name.contains(q, ignoreCase = true) ||
                recipe.description.contains(q, ignoreCase = true) ||
                recipe.ingredients.any { it.name.contains(q, ignoreCase = true) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(enabled = !busy, onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
            }
            Column(Modifier.weight(1f)) {
                Text("Рецепти", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("SmartNutrition API", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            IconButton(enabled = !loading && !busy, onClick = { message = null; refresh++ }) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Оновити рецепти", tint = colors.primary)
            }
        }
        if (loading || busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            message?.let { status ->
                item {
                    Surface(shape = RoundedCornerShape(12.dp), color = colors.primary.copy(alpha = 0.10f)) {
                        Text(status, Modifier.fillMaxWidth().padding(12.dp), color = colors.primary)
                    }
                }
            }
            if (error != null) {
                item {
                    Surface(shape = RoundedCornerShape(16.dp), color = recipePanelColor()) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(error.orEmpty(), color = colors.error)
                            Text("Якщо не підтверджено додавання до щоденника, перевірте його перед повторною спробою.", style = MaterialTheme.typography.bodySmall)
                            Button(enabled = !busy, onClick = { message = null; refresh++ }) { Text("Повторити") }
                        }
                    }
                }
            } else if (!loading) {
                item {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        placeholder = { Text("Назва або інгредієнт…") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Очистити пошук")
                            }
                        }
                    )
                }
                item {
                    Button(
                        enabled = ready && products.isNotEmpty(),
                        onClick = { editing = null; editorOpen = true },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Створити рецепт")
                    }
                    if (products.isEmpty()) Text("Спочатку створіть продукт у каталозі.", style = MaterialTheme.typography.bodySmall)
                }
                item {
                    Surface(shape = RoundedCornerShape(16.dp), color = recipePanelColor()) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.DateRange, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Дата щоденника: $diaryDate", style = MaterialTheme.typography.bodyMedium)
                            }
                            Text("Прийом їжі", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                            ChoiceMenu(meal, serverMeals.map { it to it }, ready) { meal = it }
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Мої рецепти", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("${filtered.size} / ${recipes.size}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                if (filtered.isEmpty()) item {
                    Surface(shape = RoundedCornerShape(16.dp), color = recipePanelColor()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Restaurant, contentDescription = null, tint = colors.primary)
                            Text(if (query.isBlank()) "Рецептів поки немає" else "Нічого не знайдено")
                            Text(if (query.isBlank()) "Створіть свій перший рецепт." else "Спробуйте інший пошуковий запит.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
                items(filtered, key = { it.id }) { recipe ->
                    RecipeListCard(
                        recipe = recipe, expanded = expandedRecipeId == recipe.id, ready = ready,
                        onExpand = { expandedRecipeId = if (expandedRecipeId == recipe.id) null else recipe.id },
                        onAdd = { adding = recipe },
                        onEdit = { editing = recipe; editorOpen = true },
                        onDelete = { deleting = recipe },
                        onOpenScale = onOpenScale
                    )
                }
            }
        }
    }
}

@Composable
private fun recipePanelColor(): Color {
    val colors = MaterialTheme.colorScheme
    return if (colors.background.luminance() > 0.5f) Color(0xFFF4F6F8) else colors.surfaceVariant
}

@Composable
private fun RecipeListCard(
    recipe: ServerRecipe,
    expanded: Boolean,
    ready: Boolean,
    onExpand: () -> Unit,
    onAdd: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onOpenScale: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = recipePanelColor(), contentColor = colors.onSurface
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = if (expanded) "Згорнути рецепт" else "Переглянути рецепт", onClick = onExpand).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(Modifier.size(44.dp).background(colors.primary.copy(alpha = 0.13f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Restaurant, contentDescription = null, tint = colors.primary)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(recipe.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                    Text("${recipe.prepMinutes} хв · ${recipe.servings} порц. · Склад: ${recipe.ingredients.size}",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (!expanded && recipe.description.isNotBlank()) {
                        Text(recipe.description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null, tint = colors.onSurfaceVariant)
            }
            if (expanded) {
                Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = colors.outline.copy(alpha = 0.20f))
                    if (recipe.description.isNotBlank()) Text(recipe.description, style = MaterialTheme.typography.bodyMedium)
                    Text("Інгредієнти (увесь рецепт)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    recipe.ingredients.forEach { ingredient ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(ingredient.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text("${ingredient.grams.formatUk()} г", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(color = colors.outline.copy(alpha = 0.20f))
                    Text("1 порція: ${recipe.grams.formatUk()} г", style = MaterialTheme.typography.titleSmall)
                    Text("Дані API: ${recipe.nutrients.caloriesKcal.formatUk()} ккал · Б ${recipe.nutrients.proteinGrams.formatUk()} г · Ж ${recipe.nutrients.fatGrams.formatUk()} г · В ${recipe.nutrients.carbsGrams.formatUk()} г", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Button(enabled = ready && recipe.grams > 0.0 && recipe.grams <= 10000.0,
                        onClick = onAdd, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Додати до щоденника")
                    }
                    OutlinedButton(enabled = ready, onClick = onOpenScale, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                        Text("Ваги ESP32 (тестовий режим)")
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = ready, onClick = onEdit) {
                            Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Редагувати")
                        }
                        TextButton(enabled = ready, onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = colors.error)) {
                            Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Видалити")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceMenu(label: String, choices: List<Pair<String, String>>, enabled: Boolean, onChoice: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(enabled = enabled && choices.isNotEmpty(), onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
            Text(label, Modifier.weight(1f))
            Icon(Icons.Outlined.ExpandMore, contentDescription = null, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 320.dp)) {
            choices.forEach { (id, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { expanded = false; onChoice(id) })
            }
        }
    }
}

private data class IngredientDraft(val productId: String?, val name: String, val mass: String)

@Composable
private fun RecipeEditor(recipe: ServerRecipe?, products: List<Product>, busy: Boolean, onClose: () -> Unit,
                         onSave: (String, String, Int, Int, List<ServerRecipeIngredient>?) -> Unit) {
    var name by remember { mutableStateOf(recipe?.name.orEmpty()) }
    var description by remember { mutableStateOf(recipe?.description.orEmpty()) }
    var minutes by remember { mutableStateOf((recipe?.prepMinutes ?: 15).toString()) }
    var servings by remember { mutableStateOf((recipe?.servings ?: 1).toString()) }
    val original = remember(recipe?.id) { recipe?.ingredients.orEmpty().map { IngredientDraft(it.productId, it.name, it.grams.toString()) } }
    var rows by remember { mutableStateOf(original) }
    var changed by remember { mutableStateOf(false) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    val editorScroll = rememberScrollState()
    val focusManager = LocalFocusManager.current
    val prep = minutes.toIntOrNull()
    val count = servings.toIntOrNull()
    val validIds = products.map { it.id }.toSet()
    val masses = rows.map { it.mass.replace(',', '.').toDoubleOrNull() }
    val validIngredients = rows.size in 1..20 && rows.all { it.productId != null && it.productId in validIds } &&
            rows.map { it.productId }.distinct().size == rows.size && masses.all { it != null && it.isFinite() && it > 0 && it <= 10000 }
    // Metadata-only changes must preserve server ingredient snapshots (including deleted products).
    val sendIngredients = recipe == null || (changed && rows != original)
    val valid = name.trim().length in 1..160 && description.length <= 1000 && prep != null && prep in 1..1440 &&
            count != null && count in 1..30 && (!sendIngredients || validIngredients)
    val available = products.filter { p -> rows.none { it.productId == p.id } }
    val colors = MaterialTheme.colorScheme

    BackHandler {
        if (!busy) {
            if (pickerOpen) pickerOpen = false else onClose()
        }
    }
    if (pickerOpen) {
        RecipeIngredientPicker(available, onBack = { pickerOpen = false }) { product ->
            if (!busy && rows.size < 20 && rows.none { it.productId == product.id }) {
                rows = rows + IngredientDraft(product.id, product.name, "100")
                changed = true
            }
            pickerOpen = false
        }
        return
    }

    Column(Modifier.fillMaxSize().background(colors.background).imePadding()) {
        RecipeEditorHeader(
            title = if (recipe == null) "Новий рецепт" else "Редагувати рецепт",
            subtitle = "Назва, опис та інгредієнти",
            enabled = !busy,
            onBack = onClose
        )
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(editorScroll).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Основна інформація", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            RecipeEditorField(name, { name = it }, "Назва рецепта", !busy,
                modifier = Modifier.fillMaxWidth(), isError = name.length > 160)
            RecipeEditorField(description, { description = it }, "Опис / спосіб приготування", !busy,
                modifier = Modifier.fillMaxWidth(), singleLine = false, isError = description.length > 1000)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RecipeEditorField(minutes, { minutes = it }, "Час, хв", !busy, Modifier.weight(1f),
                    keyboardType = KeyboardType.Number, isError = prep == null || prep !in 1..1440)
                RecipeEditorField(servings, { servings = it }, "Кількість порцій", !busy, Modifier.weight(1f),
                    keyboardType = KeyboardType.Number, isError = count == null || count !in 1..30)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Інгредієнти", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("${rows.size} / 20", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (rows.isEmpty()) {
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = recipePanelColor()) {
                    Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Restaurant, contentDescription = null, tint = colors.primary)
                        Text("Інгредієнтів поки немає", style = MaterialTheme.typography.titleSmall)
                        Text("Оберіть продукти з каталогу.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
            rows.forEachIndexed { index, row ->
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = recipePanelColor(), contentColor = colors.onSurface) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(row.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                if (row.productId !in validIds) Text("Немає в каталозі", style = MaterialTheme.typography.bodySmall, color = colors.error)
                            }
                            IconButton(enabled = !busy, onClick = {
                                rows = rows.filterIndexed { i, _ -> i != index }; changed = true
                            }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Прибрати ${row.name}", tint = colors.error)
                            }
                        }
                        val mass = masses[index]
                        RecipeEditorField(row.mass, { value ->
                            rows = rows.mapIndexed { i, old -> if (i == index) old.copy(mass = value) else old }
                            changed = true
                        }, "Маса, г", !busy, Modifier.fillMaxWidth(), keyboardType = KeyboardType.Decimal,
                            isError = mass == null || !mass.isFinite() || mass <= 0 || mass > 10000)
                    }
                }
            }
            OutlinedButton(
                enabled = !busy && rows.size < 20 && available.isNotEmpty(),
                onClick = { focusManager.clearFocus(); pickerOpen = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Додати інгредієнт")
            }
            if (available.isEmpty() && rows.size < 20) Text("Немає інших доступних продуктів у каталозі.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (!valid) Text("Заповніть назву (1–160 символів), опис (до 1000), час (1–1440 хв), кількість порцій (1–30) та склад (1–20 різних продуктів, маса понад 0 і до 10000 г).",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        HorizontalDivider(color = colors.outline.copy(alpha = 0.2f))
        Surface(color = colors.background) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(enabled = !busy, onClick = onClose, modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)) {
                    Text("Скасувати")
                }
                Button(enabled = valid && !busy, onClick = {
                    focusManager.clearFocus()
                    val ingredients = if (sendIngredients) rows.mapIndexed { index, row -> ServerRecipeIngredient(row.productId, row.name, masses[index]!!) } else null
                    onSave(name.trim(), description, prep!!, count!!, ingredients)
                }, modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)) {
                    Text("Зберегти")
                }
            }
        }
    }
}

@Composable
private fun RecipeEditorHeader(title: String, subtitle: String, enabled: Boolean = true, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(enabled = enabled, onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun RecipeEditorField(value: String, onValueChange: (String) -> Unit, label: String, enabled: Boolean,
                              modifier: Modifier = Modifier, singleLine: Boolean = true,
                              keyboardType: KeyboardType = KeyboardType.Text, isError: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value, onValueChange = onValueChange, label = { Text(label) }, enabled = enabled,
        modifier = modifier, singleLine = singleLine, minLines = if (singleLine) 1 else 3,
        maxLines = if (singleLine) 1 else 5, isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType), shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.primary,
            unfocusedBorderColor = colors.onSurfaceVariant.copy(alpha = 0.45f)
        )
    )
}

@Composable
private fun RecipeIngredientPicker(products: List<Product>, onBack: () -> Unit, onSelect: (Product) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val q = query.trim()
    val filtered = products.filter { product ->
        product.name.contains(q, ignoreCase = true) || product.brand.orEmpty().contains(q, ignoreCase = true) ||
                product.categoryLabel.contains(q, ignoreCase = true)
    }
    Column(Modifier.fillMaxSize().background(colors.background).imePadding()) {
        RecipeEditorHeader("Додати інгредієнт", "Оберіть продукт із каталогу", onBack = onBack)
        OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            singleLine = true, shape = RoundedCornerShape(14.dp), placeholder = { Text("Назва продукту…") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    Icon(Icons.Outlined.Close, contentDescription = "Очистити пошук")
                }
            })
        Text("Доступні продукти · ${filtered.size}", Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (filtered.isEmpty()) item {
                Surface(Modifier.fillMaxWidth(), color = recipePanelColor(), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (products.isEmpty()) "Немає доступних продуктів" else "Нічого не знайдено")
                        if (products.isNotEmpty()) Text("Спробуйте інший пошуковий запит.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
            items(filtered, key = { it.id }) { product ->
                Surface(Modifier.fillMaxWidth(), color = recipePanelColor(), shape = RoundedCornerShape(14.dp), contentColor = colors.onSurface) {
                    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Додати ${product.name}") { onSelect(product) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(shape = RoundedCornerShape(10.dp), color = colors.primary.copy(alpha = 0.12f)) {
                            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.Restaurant, contentDescription = null, tint = colors.primary)
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(product.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(listOfNotNull(product.brand?.takeIf { it.isNotBlank() }, product.categoryLabel).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        Icon(Icons.Outlined.Add, contentDescription = null, tint = colors.primary)
                    }
                }
            }
        }
    }
}
