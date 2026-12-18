package com.smartnutrition.feature.advisor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartnutrition.data.remote.AdvisorChatException
import com.smartnutrition.data.remote.AdvisorChatMessage
import com.smartnutrition.data.remote.NutritionApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

/**
 * Keeps the AI chat alive while the user switches tabs or opens other screens.
 * A separate instance exists per signed-in user (see AppNavHost), and reset() wipes it on logout.
 */
class AdvisorChatViewModel : ViewModel() {
    val contextState = AdvisorContextState(viewModelScope)

    var messages by mutableStateOf<List<AdvisorChatMessage>>(emptyList())
        private set
    var input by mutableStateOf("")
        private set
    var sending by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var model by mutableStateOf<String?>(null)
        private set
    var showOverview by mutableStateOf(false)

    var showChatConsent by mutableStateOf(false)
        private set
    private var consentSession: NutritionApi.CatalogSession? = null
    private var pendingConsentSession: NutritionApi.CatalogSession? = null
    private var pendingConsentDraft: String? = null
    private var epoch = 0L
    private var job: Job? = null

    init {
        viewModelScope.launch {
            NutritionApi.sessionActive.collect { active -> if (!active) reset() }
        }
    }

    fun updateInput(value: String) {
        if (value.length <= MAX_CHAT_MESSAGE) input = value
    }

    fun send(ownerId: String) {
        val text = input.trim()
        if (sending || showChatConsent || text.isEmpty() || text.length > MAX_CHAT_MESSAGE) return
        val session = try { NutritionApi.requireCatalogSession(ownerId) } catch (_: Exception) {
            error = "Сеанс завершено. Увійдіть повторно."; return
        }
        if (session.offlineOnly) { error = "ШІ-порадник потребує підключення до Інтернету."; return }
        if (consentSession !== session) {
            pendingConsentSession = session
            pendingConsentDraft = text
            showChatConsent = true
            return
        }
        sendConfirmed(session, text)
    }

    fun cancelConsent() {
        showChatConsent = false
        pendingConsentSession = null
        pendingConsentDraft = null
    }

    fun confirmConsent(ownerId: String) {
        val session = pendingConsentSession
        val text = pendingConsentDraft
        cancelConsent()
        if (session == null || session.ownerId != ownerId || text != input.trim() || text.isNullOrBlank() ||
            !NutritionApi.isCatalogSessionCurrent(session) || session.offlineOnly || sending) return
        consentSession = session
        sendConfirmed(session, text)
    }

    private fun sendConfirmed(session: NutritionApi.CatalogSession, text: String) {
        if (sending || consentSession !== session || !NutritionApi.isCatalogSessionCurrent(session)) return
        val requestEpoch = epoch
        val previous = messages
        val pending = previous + AdvisorChatMessage("user", text)
        messages = pending
        input = ""
        error = null
        sending = true
        job = viewModelScope.launch {
            try {
                val answer = NutritionApi.chatWithAdvisor(pending, session)
                if (epoch != requestEpoch || !NutritionApi.isCatalogSessionCurrent(session)) return@launch
                messages = pending + AdvisorChatMessage("assistant", answer.reply)
                model = answer.model
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (epoch != requestEpoch || !NutritionApi.isCatalogSessionCurrent(session)) return@launch
                // Restore the unsent draft so the user can edit or retry it.
                messages = previous
                input = text
                error = if (e is AdvisorChatException) e.message
                else "Не вдалося зв’язатися з ШІ. Перевірте підключення та повторіть запит."
            } finally {
                if (epoch == requestEpoch) sending = false
            }
        }
    }

    fun newChat() {
        if (sending) return
        cancelConsent()
        messages = emptyList()
        input = ""
        error = null
    }

    /** Wipes everything, including a request in flight (used on logout). */
    fun reset() {
        contextState.reset()
        epoch++
        cancelConsent()
        consentSession = null
        job?.cancel()
        job = null
        messages = emptyList()
        input = ""
        error = null
        model = null
        sending = false
        showOverview = false
    }
}
