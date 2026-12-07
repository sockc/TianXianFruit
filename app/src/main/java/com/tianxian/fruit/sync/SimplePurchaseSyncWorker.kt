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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Silent network retry of an ALREADY locally persisted operation.
 * Uses existing account credentials and the original operation UUID/body.
 * Host book records are never inserted into the invitee's local database.
 */
internal class SimplePurchaseSyncWorker(
    context: Context, params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val cloud = CloudSyncManager(ctx, LedgerManager(ctx))
        val current = cloud.session() ?: return@withContext Result.success()
        val journal = SimplePurchaseJournal(ctx)
        val operations = journal.forCurrentAccount(current)
        if (operations.isEmpty()) return@withContext Result.success()
        val client = SimpleSharedPurchaseClient(current)
        try {
            if (!client.enabled()) return@withContext Result.success()
            for (op in operations) {
                val still = cloud.session()
                if (still?.username != current.username || still.baseUrl != current.baseUrl ||
                    still.token != current.token
                ) return@withContext Result.success()
                val result = try {
                    client.receipt(op) ?: client.complete(op)
                } catch (e: CloudApiException) {
                    if (e.statusCode in listOf(401, 403, 409, 410, 422, 503)) continue
                    if (e.statusCode in 500..599 || e.statusCode in listOf(408, 429))
                        return@withContext Result.retry()
                    continue
                }
                if (!journal.clearWithReceipt(current, op, result) &&
                    journal.pending(current, op.sessionId) != null
                ) return@withContext Result.retry()
            }
            Result.success()
        } catch (_: IOException) {
            Result.retry()
        } catch (_: Exception) {
            // Preserve the journal on all unexpected errors; never regenerate IDs.
            Result.success()
        }
    }

    companion object {
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<SimplePurchaseSyncWorker>()
                .setConstraints(Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                "simple_shared_purchase_delivery_v79",
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
