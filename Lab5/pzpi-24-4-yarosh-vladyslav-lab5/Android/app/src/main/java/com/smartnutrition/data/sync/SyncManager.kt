package com.smartnutrition.data.sync

import com.smartnutrition.data.local.dao.PendingDiaryOperationDao
import com.smartnutrition.data.local.entity.PendingDiaryOperationEntity
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.validDiaryCreateKeys
import com.smartnutrition.data.remote.ServerDiaryEntry
import com.smartnutrition.data.remote.isMeasuredMassLocked
import com.smartnutrition.data.remote.acceptsDiaryEditMass
import com.smartnutrition.data.repository.DiaryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.util.UUID

/** Drain only the current account's durable FIFO, using the same key on every retry. */
class SyncManager(
    private val dao: PendingDiaryOperationDao,
    private val diaryRepository: DiaryRepository
) {
    companion object {
        // Shared by coordinator instances within this application process.
        private val drainMutex = Mutex()
    }

    suspend fun synchronize(session: NutritionApi.CatalogSession): SyncResult = drainMutex.withLock {
        var acknowledged = 0
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!isOnlineSession(session)) return@withLock SyncResult.NeedsConnectionOrLogin(acknowledged)
                val op = dao.first(session.ownerId) ?: return@withLock SyncResult.Success(acknowledged)
                if (op.ownerId != session.ownerId) return@withLock SyncResult.Failed(acknowledged, "owner_mismatch")
                if (!isOnlineSession(session)) return@withLock SyncResult.NeedsConnectionOrLogin(acknowledged)
                if (op.blockedReason != null) return@withLock SyncResult.Blocked(acknowledged, op.operationId, op.blockedReason)
                if (op.method in listOf("PATCH", "DELETE") && (op.expectedVersion == null || op.expectedVersion <= 0))
                    return@withLock block(session, op, acknowledged, "missing_version")
                if (!validOperation(op)) return@withLock block(session, op, acknowledged, "invalid_local_operation")

                val entry = try {
                    NutritionApi.sendQueuedDiaryMutation(session, op.method, op.entryId, op.operationId, op.bodyJson, op.expectedVersion)
                } catch (e: NutritionApi.HttpStatusException) {
                    if (!isOnlineSession(session) || e.statusCode == 401) {
                        return@withLock SyncResult.NeedsConnectionOrLogin(acknowledged)
                    }
                    if (e.statusCode in listOf(408, 425, 429) || e.statusCode in 500..599) {
                        return@withLock SyncResult.Retry(acknowledged, "http_${e.statusCode}")
                    }
                    val reason = when {
                        e.diaryVersionConflict -> "version_conflict"
                        op.method in listOf("PATCH", "DELETE") && e.statusCode in listOf(404, 410) -> "entry_missing"
                        else -> "http_${e.statusCode}"
                    }
                    return@withLock block(session, op, acknowledged, reason)
                } catch (e: IOException) {
                    return@withLock if (isOnlineSession(session)) SyncResult.Retry(acknowledged, "transport")
                        else SyncResult.NeedsConnectionOrLogin(acknowledged)
                }

                // Do not forget a committed mutation until the affected day's server
                // snapshot is successfully cached. A lost response or refresh is safe
                // to retry using the same key. Never acknowledge a cached fallback.
                val dates = listOfNotNull(op.diaryDate, entry?.date).distinct()
                for (date in dates) {
                    if (!isOnlineSession(session)) return@withLock SyncResult.NeedsConnectionOrLogin(acknowledged)
                    val snapshot = try {
                        diaryRepository.load(session, date)
                    } catch (e: IOException) {
                        return@withLock if (isOnlineSession(session)) SyncResult.Retry(acknowledged, "refresh_failed")
                            else SyncResult.NeedsConnectionOrLogin(acknowledged)
                    }
                    if (snapshot.cachedAtMillis != null || snapshot.cacheWriteFailed) {
                        return@withLock SyncResult.Retry(acknowledged, "refresh_failed")
                    }
                }
                currentCoroutineContext().ensureActive()
                if (!isOnlineSession(session)) return@withLock SyncResult.NeedsConnectionOrLogin(acknowledged)
                if (dao.acknowledge(session.ownerId, op.operationId) != 1) {
                    return@withLock SyncResult.Failed(acknowledged, "acknowledge_failed")
                }
                acknowledged++
            }
            @Suppress("UNREACHABLE_CODE")
            SyncResult.Success(acknowledged)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No raw exception, request payload or credentials in result/logs.
            SyncResult.Failed(acknowledged, "local_or_unexpected_error")
        }
    }

    // Resolve only the blocked FIFO head. The preview is read from the server,
    // not from a possibly stale Room snapshot. Never silently change the key/version.
    suspend fun previewConflict(session: NutritionApi.CatalogSession, operationId: String): DiaryConflictPreview =
        drainMutex.withLock {
            check(isOnlineSession(session))
            val op = requireNotNull(dao.first(session.ownerId))
            check(op.operationId == operationId && op.blockedReason != null && op.entryId != null)
            val current = NutritionApi.getDiaryEntryForSession(session, op.entryId)
            check(isOnlineSession(session))
            DiaryConflictPreview(op, current)
        }

    suspend fun resolveConflict(session: NutritionApi.CatalogSession, preview: DiaryConflictPreview,
        applyMine: Boolean) = drainMutex.withLock {
        check(isOnlineSession(session))
        val op = requireNotNull(dao.first(session.ownerId))
        check(op == preview.operation && op.ownerId == session.ownerId)
        val reason = requireNotNull(op.blockedReason)
        // Update confirmed snapshots first; if connectivity fails, leave the operation intact.
        for (date in listOfNotNull(op.diaryDate, preview.current?.date).distinct()) {
            val snapshot = diaryRepository.load(session, date)
            check(snapshot.cachedAtMillis == null && !snapshot.cacheWriteFailed)
        }
        currentCoroutineContext().ensureActive()
        check(isOnlineSession(session))
        if (applyMine) {
            check(preview.canApplyMine)
            val current = requireNotNull(preview.current)
            // Use the version the user actually reviewed, even if another edit occurs meanwhile.
            check(dao.replaceBlocked(session.ownerId, op.operationId, reason,
                UUID.randomUUID().toString(), requireNotNull(current.version), current.date) == 1)
        } else {
            check(dao.discardBlocked(session.ownerId, op.operationId, reason) == 1)
        }
    }

    private fun isOnlineSession(session: NutritionApi.CatalogSession): Boolean =
        !session.offlineOnly && NutritionApi.isCatalogSessionCurrent(session)

    private suspend fun block(session: NutritionApi.CatalogSession, op: PendingDiaryOperationEntity,
        acknowledged: Int, reason: String): SyncResult {
        currentCoroutineContext().ensureActive()
        if (!isOnlineSession(session)) return SyncResult.NeedsConnectionOrLogin(acknowledged)
        return if (dao.markBlocked(session.ownerId, op.operationId, reason) == 1)
            SyncResult.Blocked(acknowledged, op.operationId, reason)
        else SyncResult.Failed(acknowledged, "block_failed")
    }

    // First write stage is intentionally limited to existing catalogue products,
    // same-day edits of meal/quantity, and deletion of known server entries.
    private fun validOperation(op: PendingDiaryOperationEntity): Boolean = try {
        val date = LocalDate.parse(op.diaryDate).toString()
        val key = UUID.fromString(op.operationId).toString()
        if (date != op.diaryDate || key != op.operationId) false else when (op.method) {
            "POST" -> {
                val body = JSONObject(requireNotNull(op.bodyJson))
                op.entryId == null && op.expectedVersion == null && validDiaryCreateKeys(body.keys().asSequence().toSet(), body.opt("measurement_id")) &&
                    body.opt("product_id") is String && body.getString("product_id").isNotBlank() &&
                    body.opt("date") == date && validMealAndGrams(body)
            }
            "PATCH" -> {
                val body = JSONObject(requireNotNull(op.bodyJson))
                !op.entryId.isNullOrBlank() && body.keys().asSequence().toSet() == setOf("meal", "grams") && validMealAndGrams(body)
            }
            "DELETE" -> !op.entryId.isNullOrBlank() && op.bodyJson == null
            else -> false
        }
    } catch (e: Exception) { false }

    private fun validMealAndGrams(body: JSONObject): Boolean {
        val grams = (body.opt("grams") as? Number)?.toDouble() ?: return false
        return body.opt("meal") in listOf("Сніданок", "Обід", "Вечеря", "Перекус") && grams.isFinite() && grams > 0 && grams <= 10000
    }
}

data class DiaryConflictPreview(val operation: PendingDiaryOperationEntity, val current: ServerDiaryEntry?) {
    val canApplyMine: Boolean get() {
        val entry = current ?: return false
        if (operation.blockedReason != "version_conflict" ||
            operation.method !in listOf("PATCH", "DELETE") ||
            entry.version?.let { it > 0 } != true || entry.id != operation.entryId) return false
        if (operation.method == "PATCH" && entry.isMeasuredMassLocked) {
            // A stale offline edit must not detach a newly linked server measurement.
            val grams = runCatching {
                (JSONObject(requireNotNull(operation.bodyJson)).opt("grams") as? Number)?.toDouble()
            }.getOrNull() ?: return false
            return entry.acceptsDiaryEditMass(grams)
        }
        return true
    }
}

sealed interface SyncResult {
    data class Success(val acknowledged: Int) : SyncResult
    data class NeedsConnectionOrLogin(val acknowledged: Int) : SyncResult
    data class Retry(val acknowledged: Int, val reason: String) : SyncResult
    data class Blocked(val acknowledged: Int, val operationId: String, val reason: String) : SyncResult
    data class Failed(val acknowledged: Int, val reason: String) : SyncResult
}
