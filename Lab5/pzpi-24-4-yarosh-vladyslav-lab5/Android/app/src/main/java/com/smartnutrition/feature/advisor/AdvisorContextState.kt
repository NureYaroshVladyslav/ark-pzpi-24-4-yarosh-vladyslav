package com.smartnutrition.feature.advisor

import androidx.compose.runtime.mutableStateOf
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.ServerAdvisorContext
import com.smartnutrition.domain.model.Product
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Volatile state only. Owned by AdvisorChatViewModel, never saved to disk or a Bundle. */
class AdvisorContextState(private val scope: CoroutineScope) {
    val date = mutableStateOf(LocalDate.now().toString())
    val query = mutableStateOf("")
    val selected = mutableStateOf<Set<String>>(emptySet())
    val cuisine = mutableStateOf("any")
    val products = mutableStateOf<List<Product>>(emptyList())
    val lease = mutableStateOf<NutritionApi.CatalogSession?>(null)
    val loading = mutableStateOf(true)
    val catalogError = mutableStateOf<String?>(null)
    val busy = mutableStateOf(false)
    val result = mutableStateOf<ServerAdvisorContext?>(null)
    val error = mutableStateOf<String?>(null)
    private var epoch = 0L
    private var catalogJob: Job? = null
    private var generationJob: Job? = null

    fun invalidateResult() { result.value = null; error.value = null }

    fun loadCatalog(ownerId: String) {
        if (busy.value || catalogJob?.isActive == true) return
        val requestEpoch = epoch
        loading.value = true
        catalogError.value = null
        lease.value = null
        catalogJob = scope.launch {
            try {
                val session = NutritionApi.requireCatalogSession(ownerId)
                if (session.offlineOnly) {
                    if (epoch == requestEpoch) catalogError.value = "Для ШІ-порадника потрібне підключення до Інтернету."
                } else {
                    val loaded = NutritionApi.getProductsForCatalog(session).filter { isAdvisorProductId(it.id) }
                    if (epoch == requestEpoch && NutritionApi.isCatalogSessionCurrent(session)) {
                        val available = loaded.map { it.id }.toSet()
                        val retained = selected.value.filter { it in available }.toSet()
                        if (retained != selected.value) { selected.value = retained; invalidateResult() }
                        products.value = loaded
                        lease.value = session
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (epoch == requestEpoch) catalogError.value = "Не вдалося завантажити каталог. Перевірте підключення до API."
            } finally { if (epoch == requestEpoch) loading.value = false }
        }
    }

    fun generate(ownerId: String, selection: AdvisorContextSelection): Boolean {
        val session = lease.value ?: return false
        if (busy.value || loading.value || session.ownerId != ownerId || session.offlineOnly ||
            !NutritionApi.isCatalogSessionCurrent(session) || !selection.isValid() ||
            selection.date != date.value || selection.cuisine != cuisine.value ||
            selection.productIds.toSet() != selected.value ||
            !selected.value.all { id -> products.value.any { it.id == id } }) return false
        val requestEpoch = epoch
        busy.value = true
        invalidateResult()
        generationJob = scope.launch {
            try {
                val answer = NutritionApi.getAdvisorContext(session, selection)
                if (epoch == requestEpoch && NutritionApi.isCatalogSessionCurrent(session)) result.value = answer
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (epoch == requestEpoch && NutritionApi.isCatalogSessionCurrent(session)) error.value = "Не вдалося отримати ідеї. Перевірте підключення та спробуйте ще раз."
            } finally { if (epoch == requestEpoch) busy.value = false }
        }
        return true
    }

    fun reset() {
        epoch++
        catalogJob?.cancel(); catalogJob = null
        generationJob?.cancel(); generationJob = null
        date.value = LocalDate.now().toString()
        query.value = ""
        selected.value = emptySet()
        cuisine.value = "any"
        products.value = emptyList()
        lease.value = null
        loading.value = true
        catalogError.value = null
        busy.value = false
        invalidateResult()
    }
}
