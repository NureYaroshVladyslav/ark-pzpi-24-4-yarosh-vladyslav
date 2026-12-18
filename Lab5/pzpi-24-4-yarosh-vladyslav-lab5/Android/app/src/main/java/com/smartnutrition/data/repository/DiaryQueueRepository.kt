package com.smartnutrition.data.repository

import android.content.Context
import com.smartnutrition.app.navigation.SelectedScaleMeasurement
import com.smartnutrition.data.remote.diaryMeasurementId
import androidx.room.withTransaction
import com.smartnutrition.data.local.db.SmartNutritionDatabase
import com.smartnutrition.data.remote.ServerDiaryEntry
import com.smartnutrition.data.remote.acceptsDiaryEditMass
import com.smartnutrition.data.sync.SyncScheduler
import com.smartnutrition.data.local.dao.CatalogCacheDao
import com.smartnutrition.data.local.dao.PendingDiaryOperationDao
import com.smartnutrition.data.local.entity.PendingDiaryOperationEntity
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.serverMeals
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.util.UUID

/** Durable offline diary mutations; the confirmed snapshot is never changed here. */
class DiaryQueueRepository(
    private val queue: PendingDiaryOperationDao,
    private val catalog: CatalogCacheDao,
    private val context: Context
) {
    suspend fun enqueueCreate(session: NutritionApi.CatalogSession, productId: String,
        date: String, meal: String, grams: Double, measurement: SelectedScaleMeasurement? = null) {
        require(productId.isNotBlank() && LocalDate.parse(date).toString() == date)
        require(meal in serverMeals && grams.isFinite() && grams > 0 && grams <= 10000)
        val measurementId = diaryMeasurementId(measurement, grams)
        checkSession(session)
        val snapshot = catalog.readSnapshot(session.ownerId)
        require(snapshot?.products?.any { it.productId == productId } == true)
        checkSession(session)
        val body = JSONObject().put("product_id", productId).put("date", date)
            .put("meal", meal).put("grams", grams)
            .apply { if (measurementId != null) put("measurement_id", measurementId) }.toString()
        queue.enqueue(PendingDiaryOperationEntity(ownerId = session.ownerId,
            operationId = UUID.randomUUID().toString(), method = "POST", diaryDate = date,
            entryId = null, bodyJson = body, createdAtMillis = System.currentTimeMillis()))
        SyncScheduler.schedule(context, session.ownerId)
    }

    suspend fun enqueueUpdate(session: NutritionApi.CatalogSession, entry: ServerDiaryEntry,
        meal: String, grams: Double) {
        require(meal in serverMeals && entry.acceptsDiaryEditMass(grams))
        val body = JSONObject().put("meal", meal).put("grams", grams).toString()
        enqueueExisting(session, entry, "PATCH", body)
    }

    suspend fun enqueueDelete(session: NutritionApi.CatalogSession, entry: ServerDiaryEntry) {
        enqueueExisting(session, entry, "DELETE", null)
    }

    private suspend fun enqueueExisting(session: NutritionApi.CatalogSession, entry: ServerDiaryEntry,
        method: String, body: String?) {
        require(entry.id.isNotBlank() && LocalDate.parse(entry.date).toString() == entry.date)
        require(entry.version != null && entry.version > 0) { "Refresh diary to obtain version" }
        checkSession(session)
        val db = SmartNutritionDatabase.getInstance(context)
        db.withTransaction {
            checkSession(session)
            val cached = db.diaryCacheDao().readSnapshot(session.ownerId, entry.date)
                ?.entries?.firstOrNull { it.entryId == entry.id }
            require(cached != null && cached.meal == entry.meal && cached.grams == entry.grams && cached.version == entry.version &&
                cached.measurementId == entry.measurementId && cached.measurementSource == entry.measurementSource) {
                "Cached entry changed or is missing"
            }
            check(queue.list(session.ownerId).none { it.entryId == entry.id }) {
                "Entry already has a pending operation"
            }
            checkSession(session)
            queue.enqueue(PendingDiaryOperationEntity(ownerId = session.ownerId,
                operationId = UUID.randomUUID().toString(), method = method, diaryDate = entry.date,
                entryId = entry.id, bodyJson = body, createdAtMillis = System.currentTimeMillis(),
                expectedVersion = entry.version))
        }
        SyncScheduler.schedule(context, session.ownerId)
    }

    private suspend fun checkSession(session: NutritionApi.CatalogSession) {
        currentCoroutineContext().ensureActive()
        if (!NutritionApi.isCatalogSessionCurrent(session)) throw IOException("Session changed")
    }
}
