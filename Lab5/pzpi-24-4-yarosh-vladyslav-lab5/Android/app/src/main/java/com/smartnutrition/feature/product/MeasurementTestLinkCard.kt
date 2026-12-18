package com.smartnutrition.feature.product

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.smartnutrition.app.navigation.SelectedScaleMeasurement
import com.smartnutrition.core.common.formatUk
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.ServerMeasurementTestLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal sealed interface TestLinkState {
    data object Loading : TestLinkState
    data object Missing : TestLinkState
    data object Saving : TestLinkState
    data class Saved(val link: ServerMeasurementTestLink) : TestLinkState
    data class Failed(val message: String) : TestLinkState
}

internal class TestLinkController(
    val state: TestLinkState,
    val onRefresh: () -> Unit,
    val onSave: () -> Unit
)

/** Scope both the state and in-flight requests to the account and selected route. */
@Composable
internal fun rememberMeasurementTestLink(
    ownerId: String, measurement: SelectedScaleMeasurement, productId: String
): TestLinkController = key(ownerId, measurement.id, measurement.grams, measurement.source, productId) {
    var state by remember { mutableStateOf<TestLinkState>(TestLinkState.Loading) }
    var revision by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(revision) {
        state = TestLinkState.Loading
        try {
            val session = NutritionApi.requireCatalogSession(ownerId)
            val link = NutritionApi.getMeasurementTestLinkForSession(session, measurement.id, measurement.grams)
            if (NutritionApi.isCatalogSessionCurrent(session)) {
                state = if (link == null) TestLinkState.Missing else TestLinkState.Saved(link)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state = TestLinkState.Failed("Не вдалося перевірити тестовий зв’язок. Оновіть дані.")
        }
    }

    TestLinkController(
        state = state,
        onRefresh = {
            if (state !is TestLinkState.Loading && state !is TestLinkState.Saving) {
                state = TestLinkState.Loading
                revision++
            }
        },
        onSave = {
            // A synchronous state transition prevents double taps before launch.
            if (state == TestLinkState.Missing && measurement.previewOnly) {
                state = TestLinkState.Saving
                scope.launch {
                    try {
                        val session = NutritionApi.requireCatalogSession(ownerId)
                        val link = NutritionApi.createMeasurementTestLinkForSession(
                            session, measurement.id, productId, measurement.grams
                        )
                        if (NutritionApi.isCatalogSessionCurrent(session)) state = TestLinkState.Saved(link)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: NutritionApi.HttpStatusException) {
                        state = TestLinkState.Failed(if (e.statusCode == 409)
                            "Зважування вже пов’язане з іншим продуктом. Оновіть дані."
                        else "Не вдалося підтвердити збереження. Оновіть дані перед повторною спробою.")
                    } catch (_: Exception) {
                        // The server could have committed before a network error. Read first.
                        state = TestLinkState.Failed("Не вдалося підтвердити збереження. Оновіть дані перед повторною спробою.")
                    }
                }
            }
        }
    )
}

@Composable
internal fun MeasurementTestLinkCard(controller: TestLinkController, selectedProductId: String) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant, contentColor = colors.onSurface)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Тестовий зв’язок", style = MaterialTheme.typography.titleMedium)
            Text("Зберігається окремо від щоденника. Джерело: симуляція.",
                style = MaterialTheme.typography.bodySmall, color = colors.secondary)
            when (val state = controller.state) {
                TestLinkState.Loading -> Text("Перевірка зв’язку…")
                TestLinkState.Missing -> Button(onClick = controller.onSave, modifier = Modifier.fillMaxWidth()) {
                    Text("Зберегти тестовий зв’язок")
                }
                TestLinkState.Saving -> Button(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) {
                    Text("Збереження…")
                }
                is TestLinkState.Saved -> {
                    Text("Зв’язок збережено", color = colors.primary, style = MaterialTheme.typography.titleSmall)
                    Text("Продукт: ${state.link.productName}")
                    Text("Маса: ${state.link.grams.formatUk()} г")
                    if (state.link.productId != selectedProductId) {
                        Text("Це зважування вже пов’язане з іншим продуктом. Змінити зв’язок не можна.",
                            style = MaterialTheme.typography.bodySmall, color = colors.secondary)
                    }
                    TextButton(onClick = controller.onRefresh) { Text("Оновити зв’язок") }
                }
                is TestLinkState.Failed -> {
                    Text(state.message, color = colors.error, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = controller.onRefresh) { Text("Оновити зв’язок") }
                }
            }
        }
    }
}
