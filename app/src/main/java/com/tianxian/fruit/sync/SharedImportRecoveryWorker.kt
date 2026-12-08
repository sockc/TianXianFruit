package com.tianxian.fruit.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** One manager/ordinary sync monitor shared by the UI and recovery Worker.
 * WorkManager's default in-process service does not use an isolated process.
 * Application context only, no Activity reference is retained by this object. */
internal class SharedImportRecoveryRuntime private constructor(context: Context) {
    val ledgerManager = LedgerManager(context.applicationContext)
    val cloud = CloudSyncManager(context.applicationContext, ledgerManager)
    companion object {
        @Volatile private var instance: SharedImportRecoveryRuntime? = null
        fun get(context: Context): SharedImportRecoveryRuntime = instance ?: synchronized(this) {
            instance ?: SharedImportRecoveryRuntime(context.applicationContext).also { instance = it }
        }
    }
}

/** Persist a wakeup identity only. No token, order payload, cursor or admission
 * is serialized into WorkManager. Recovery revalidates the original scope. */
internal class SharedImportRecoveryWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val book = inputData.getString("book") ?: return@withContext Result.success()
        val scope = inputData.getString("scope") ?: return@withContext Result.success()
        if (book.isBlank() || !scope.matches(Regex("^[0-9a-f]{64}$"))) return@withContext Result.success()
        val cloud = SharedImportRecoveryRuntime.get(applicationContext).cloud
        when (cloud.runSharedImportRecovery(book, scope, runAttemptCount) { isStopped }) {
            SharedImportRecoveryPolicy.Decision.DONE -> Result.success()
            SharedImportRecoveryPolicy.Decision.RETRY -> Result.retry()
            SharedImportRecoveryPolicy.Decision.EXHAUSTED -> Result.failure()
        }
    }

    companion object {
        fun enqueue(context: Context, book: String, scope: String, first: Boolean) {
            val request = OneTimeWorkRequestBuilder<SharedImportRecoveryWorker>()
                .setInputData(workDataOf("book" to book, "scope" to scope))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10L, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                "shared_import_recovery_v212_$scope",
                if (first) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
                request)
        }
    }
}
