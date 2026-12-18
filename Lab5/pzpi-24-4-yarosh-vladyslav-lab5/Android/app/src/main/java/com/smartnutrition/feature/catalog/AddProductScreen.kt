package com.smartnutrition.feature.catalog

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.OcrRequestException
import com.smartnutrition.data.remote.ServerLabelDraft
import com.smartnutrition.data.remote.ProductMutationException
import com.smartnutrition.domain.model.Product
import com.smartnutrition.domain.model.ProductCategories
import com.smartnutrition.domain.model.ValueSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Shared form for manual creation and editing an existing server product. */
@Composable
fun AddProductScreen(
    onBack: () -> Unit,
    onSaved: (Product) -> Unit,
    initialProduct: Product? = null
) {
    val editing = initialProduct != null
    val formKey = initialProduct?.id
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    var name by rememberSaveable(formKey) { mutableStateOf(initialProduct?.name.orEmpty()) }
    var brand by rememberSaveable(formKey) { mutableStateOf(initialProduct?.brand.orEmpty()) }
    var barcode by rememberSaveable(formKey) { mutableStateOf(initialProduct?.barcode.orEmpty()) }
    val categories = rememberProductCategories()
    var category by rememberSaveable(formKey) { mutableStateOf(ProductCategories.normalize(initialProduct?.category)) }
    var calories by rememberSaveable(formKey) { mutableStateOf(initialProduct?.nutrientsPer100g?.caloriesKcal.asFormText()) }
    var protein by rememberSaveable(formKey) { mutableStateOf(initialProduct?.nutrientsPer100g?.proteinGrams.asFormText()) }
    var fat by rememberSaveable(formKey) { mutableStateOf(initialProduct?.nutrientsPer100g?.fatGrams.asFormText()) }
    var carbs by rememberSaveable(formKey) { mutableStateOf(initialProduct?.nutrientsPer100g?.carbsGrams.asFormText()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = saving) { /* Keep the form open while a write is in flight. */ }

    fun save() {
        if (saving) return
        val draft = ServerLabelDraft(name, brand, barcode, calories, protein, fat, carbs, category = category)
        val problem = if (editing) draft.editValidationError() else draft.validationError()
        error = problem
        if (problem != null) return
        focusManager.clearFocus()
        saving = true
        scope.launch {
            try {
                val saved = if (initialProduct != null) NutritionApi.updateProduct(initialProduct, draft)
                else NutritionApi.createLabelProduct(draft, ValueSource.MANUAL)
                onSaved(saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProductMutationException) {
                error = e.message
            } catch (e: OcrRequestException) {
                error = e.message
            } catch (e: Exception) {
                error = "Не вдалося зберегти продукт. Перевірте підключення до сервера."
            } finally {
                saving = false
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize().background(colors.background).imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = !saving) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
            }
            Text(if (editing) "Редагувати продукт" else "Новий продукт",
                style = MaterialTheme.typography.titleLarge, color = colors.onBackground)
        }
        Text(
            if (editing) "Оновіть інформацію про продукт у каталозі."
            else "Додайте продукт до свого каталогу.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondary
        )
        ProductFormSection("Основна інформація") {
            ProductFormField("Назва *", name, { if (it.length <= 160) name = it }, !saving)
            ProductFormField("Бренд (необов’язково)", brand,
                { if (it.length <= 160) brand = it }, !saving)
            ProductFormField("Штрихкод (необов’язково)", barcode,
                { value -> if (value.length <= 14 && value.all { it.isDigit() }) barcode = value },
                !saving, keyboardType = KeyboardType.Number)
            Text("Категорія", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
            CategorySelector(category, { if (it != null) category = it }, categories, enabled = !saving)
        }
        ProductFormSection("Харчова цінність на 100 г") {
            if (initialProduct != null) {
                Text("Джерело значень: ${initialProduct.valueSource.label}",
                    style = MaterialTheme.typography.bodySmall, color = colors.secondary)
            }
            Text("Заповніть значення з етикетки або іншого достовірного джерела.",
                style = MaterialTheme.typography.bodySmall, color = colors.secondary)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField("Калорії, ккал *", calories, { calories = it }, !saving, Modifier.weight(1f))
                NumberField("Білки, г *", protein, { protein = it }, !saving, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField("Жири, г *", fat, { fat = it }, !saving, Modifier.weight(1f))
                NumberField("Вуглеводи, г *", carbs, { carbs = it }, !saving, Modifier.weight(1f))
            }
        }
        Text("* Обов’язкові поля", style = MaterialTheme.typography.bodySmall, color = colors.secondary)
        if (error != null) {
            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                color = colors.error.copy(alpha = 0.09f), contentColor = colors.error) {
                Text(error.orEmpty(), modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        Button(
            onClick = { save() },
            enabled = !saving,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary)
        ) {
            if (saving) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp,
                    color = colors.onSurface.copy(alpha = 0.65f))
            }
            Text(
                if (saving) "Зберігаємо…" else if (editing) "Зберегти зміни" else "Зберегти продукт",
                modifier = Modifier.padding(start = if (saving) 8.dp else 0.dp),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun ProductFormSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant, contentColor = colors.onSurface)) {
        Column(Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            content()
        }
    }
}

@Composable
private fun ProductFormField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surface,
            unfocusedContainerColor = colors.surface,
            disabledContainerColor = colors.surface.copy(alpha = 0.6f),
            focusedBorderColor = colors.primary,
            unfocusedBorderColor = colors.outline,
            focusedLabelColor = colors.primary,
            unfocusedLabelColor = colors.secondary,
            focusedTextColor = colors.onSurface,
            unfocusedTextColor = colors.onSurface
        )
    )
}

@Composable
private fun NumberField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    ProductFormField(label, value,
        { if (it.length <= maxOf(32, value.length)) onChange(it) }, enabled,
        modifier, KeyboardType.Decimal)
}

private fun Double?.asFormText(): String = this?.let {
    java.math.BigDecimal.valueOf(it).stripTrailingZeros().toPlainString()
}.orEmpty()
