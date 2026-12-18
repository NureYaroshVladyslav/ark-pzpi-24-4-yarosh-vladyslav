package com.smartnutrition.feature.diary

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smartnutrition.data.local.db.SmartNutritionDatabase
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.repository.DiaryRepository
import com.smartnutrition.data.repository.NoSavedDiaryException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive

class DiaryViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = DiaryRepository(SmartNutritionDatabase.getInstance(application).diaryCacheDao())
    private val _uiState = MutableStateFlow(DiaryUiState())
    val uiState = _uiState.asStateFlow()
    private var loadJob: Job? = null
    private var wantedDate: String = ""

    fun refresh(date: String, session: NutritionApi.CatalogSession) {
        wantedDate = date
        if (_uiState.value.busy && _uiState.value.session === session) return
        loadJob?.cancel()
        _uiState.value = DiaryUiState(date = date, session = session)
        loadJob = viewModelScope.launch {
            try {
                val result = repository.load(session, date)
                val settings = if (result.cachedAtMillis != null) null else try {
                    NutritionApi.getDiarySettingsForSession(session)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { null }
                ensureActive()
                if (!NutritionApi.isCatalogSessionCurrent(session)) return@launch
                _uiState.value = DiaryUiState(date = date, session = session, entries = result.entries,
                    loading = false, loaded = true, settings = settings,
                    cachedAtMillis = result.cachedAtMillis, cacheWriteFailed = result.cacheWriteFailed)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                ensureActive()
                if (!NutritionApi.isCatalogSessionCurrent(session)) return@launch
                _uiState.value = DiaryUiState(date = date, session = session, loading = false,
                    error = if (e is NoSavedDiaryException) "Немає збереженої копії щоденника за цю дату."
                    else "Не вдалося завантажити щоденник. Перевірте Backend.")
            }
        }
    }

}
