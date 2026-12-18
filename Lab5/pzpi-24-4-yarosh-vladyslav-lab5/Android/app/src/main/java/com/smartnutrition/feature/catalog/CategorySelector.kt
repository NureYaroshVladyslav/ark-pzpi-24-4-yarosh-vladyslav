package com.smartnutrition.feature.catalog

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.domain.model.ProductCategories
import com.smartnutrition.domain.model.ProductCategoryOption
import kotlinx.coroutines.CancellationException

/** Public-in-content dictionary, requested with authentication online. The same
 * fixed codes are bundled for offline use or temporary dictionary failures. */
@Composable
fun rememberProductCategories(online: Boolean = true, refreshKey: Any? = Unit): List<ProductCategoryOption> {
    var options by remember { mutableStateOf(ProductCategories.options) }
    LaunchedEffect(online, refreshKey) {
        if (online) {
            try {
                options = NutritionApi.getProductCategories()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                options = ProductCategories.options
            }
        }
    }
    return options
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategorySelector(
    selected: String?,
    onSelect: (String?) -> Unit,
    options: List<ProductCategoryOption>,
    allowAll: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<String?>(selected) }
    val label = if (selected == null && allowAll) "Усі категорії"
    else options.firstOrNull { it.code == selected }?.label ?: ProductCategories.label(selected)
    val colors = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    LaunchedEffect(enabled) { if (!enabled) expanded = false }

    OutlinedButton(
        onClick = {
            focusManager.clearFocus()
            pending = selected
            expanded = true
        },
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, colors.outline.copy(alpha = if (enabled) 1f else 0.5f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = colors.surface, contentColor = colors.onSurface
        )
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(selectorCategoryIcon(selected), contentDescription = null,
                tint = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.38f),
                modifier = Modifier.size(20.dp))
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null,
                tint = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.38f))
        }
    }

    if (expanded && enabled) {
        val screenHeight = LocalConfiguration.current.screenHeightDp.dp
        ModalBottomSheet(
            onDismissRequest = { expanded = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surface,
            contentColor = colors.onSurface
        ) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(max = screenHeight * 0.80f)
                    .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Оберіть категорію", style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    IconButton(onClick = { expanded = false }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Закрити")
                    }
                }
                Text("Категорія продукту", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (allowAll) {
                        item {
                            CategorySheetRow(null, "Усі категорії", pending == null) { pending = null }
                        }
                    }
                    items(options, key = { it.code }) { category ->
                        CategorySheetRow(category.code, category.label, pending == category.code) {
                            pending = category.code
                        }
                    }
                }
                Button(
                    onClick = {
                        expanded = false
                        onSelect(pending)
                    },
                    enabled = if (pending == null) allowAll else options.any { it.code == pending },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("Готово", fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun CategorySheetRow(code: String?, label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier.fillMaxWidth().clip(shape)
            .background(if (selected) colors.primary.copy(alpha = 0.12f) else colors.surfaceVariant)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 12.dp, vertical = 8.dp).heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
            .background(colors.primary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(selectorCategoryIcon(code), contentDescription = null,
                tint = colors.primary, modifier = Modifier.size(22.dp))
        }
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurface,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        RadioButton(selected = selected, onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = colors.primary,
                unselectedColor = colors.outline))
    }
}

// Local vector: no additional icon library or drawable resource is required.
private val SelectorFruitAppleIcon: ImageVector by lazy {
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

private fun selectorCategoryIcon(category: String?): ImageVector = when (category) {
    null -> Icons.Outlined.Inventory2
    "vegetables" -> Icons.Outlined.Eco
    "fruit" -> SelectorFruitAppleIcon
    "meat" -> Icons.Outlined.Restaurant
    "fish" -> Icons.Outlined.SetMeal
    "dairy" -> Icons.Outlined.LocalDrink
    "grain" -> Icons.Outlined.Grass
    "bakery" -> Icons.Outlined.BakeryDining
    "drinks" -> Icons.Outlined.LocalCafe
    "sweets" -> Icons.Outlined.Cookie
    else -> Icons.Outlined.Inventory2
}

