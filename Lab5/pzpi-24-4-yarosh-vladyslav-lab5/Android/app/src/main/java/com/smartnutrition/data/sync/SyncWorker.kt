package com.smartnutrition.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.smartnutrition.data.local.db.SmartNutritionDatabase
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.repository.DiaryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** Persistent, account-scoped work. Never store credentials in WorkManager Data. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ownerId = inputData.getString(SyncScheduler.OWNER_ID)?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure()
        var session: NutritionApi.CatalogSession? = null
        try {
            val db = SmartNutritionDatabase.getInstance(applicationContext)
            val dao = db.pendingDiaryOperationDao()
            val head = dao.first(ownerId) ?: return@withContext Result.success()
            if (head.blockedReason != null) return@withContext Result.success()
            val lease = NutritionApi.openBackgroundSession(applicationContext, ownerId)
                ?: return@withContext Result.success() // Signed out, expired, or another account.
            session = lease
            NutritionApi.verifyBackgroundSession(lease)
            when (val outcome = SyncManager(dao, DiaryRepository(db.diaryCacheDao())).synchronize(lease)) {
                is SyncResult.Success, is SyncResult.Blocked -> Result.success()
                is SyncResult.Retry -> Result.retry()
                is SyncResult.NeedsConnectionOrLogin ->
                    if (NutritionApi.isCatalogSessionCurrent(lease)) Result.success() else Result.retry()
                is SyncResult.Failed -> Result.retry()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NutritionApi.HttpStatusException) {
            if (e.statusCode == 408 || e.statusCode == 425 || e.statusCode == 429 || e.statusCode in 500..599)
                Result.retry() else Result.success() // Keep the queue for a verified login/manual retry.
        } catch (e: IOException) {
            Result.retry()
        } catch (e: Exception) {
            Result.failure() // Durable queue remains intact; a later login can reschedule.
        } finally {
            session?.let { NutritionApi.closeBackgroundSession(it) }
        }
    }
}
