package com.smartnutrition.data.sync

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

object SyncScheduler {
    internal const val OWNER_ID = "owner_id"
    private fun name(ownerId: String) = "smartnutrition-diary-sync-$ownerId"

    fun schedule(context: Context, ownerId: String) {
        if (ownerId.isBlank()) return
        try {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setInputData(workDataOf(OWNER_ID to ownerId))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .build()
            // Appending avoids losing a new operation added as a worker finishes.
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                name(ownerId), ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        } catch (_: Exception) {
            // The Room operation is already saved. Never report it as an unsaved write.
            Log.w("DiarySync", "Could not schedule work; queue retained")
        }
    }

    fun cancel(context: Context, ownerId: String) {
        if (ownerId.isBlank()) return
        try {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(name(ownerId))
        } catch (_: Exception) {
            Log.w("DiarySync", "Could not cancel scheduled work")
        }
    }
}
