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
 * Process-restart-safe, connectivity-constrained silent delivery for already
 * persisted V73 purchase operations. No token or password is saved in the
 * durable journal; use the CURRENT authenticated cloud session on each run.
 *
 * Permanent 401/403/409/410/422/503 errors are never blindly retried.
 * The record survives logout/account switch and stays for manual resolution.
 * No official purchase is marked complete locally before a matching receipt.
 */
internal class ScopedPurchaseCompletionWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val cloud = CloudSyncManager(context, LedgerManager(context))
        val session = cloud.session() ?: return@withContext Result.success()
        val journal = ScopedPurchaseCompletionJournal(context)
        val pending = journal.pendingForAccount(session)
        if (pending.isEmpty()) return@withContext Result.success()
        val client = ScopedPurchaseWorkClient(session)
        try {
            if (!client.capabilities() || !client.completionEnabled()) {
                // Server gate disabled; keep records without polling an
                // unauthorized formal write endpoint.
                return@withContext Result.success()
            }
            for (operation in pending) {
                // An account change during background execution must never
                // let an earlier account submit using a later user's session.
                val current = cloud.session()
                if (current?.username != session.username ||
                    current.baseUrl != session.baseUrl ||
                    current.token != session.token
                ) return@withContext Result.success()

                val result = try {
                    client.confirmedCompletion(operation) ?: client.complete(operation)
                } catch (error: CloudApiException) {
                    if (error.statusCode in listOf(401, 403, 409, 410, 422, 503)) {
                        // Retain for explicit account/version/permission repair.
                        continue
                    }
                    if (error.statusCode in 500..599 || error.statusCode == 408 ||
                        error.statusCode == 429) return@withContext Result.retry()
                    // An unexpected 4xx is also not proof the operation
                    // was rejected without a commit. Preserve the evidence.
                    continue
                }
                if (result.optBoolean("official_purchase_created", false)) {
                    if (!journal.clearConfirmed(session, operation, result)) {
                        // Could be a concurrent in-app confirmed cleanup.
                        if (journal.pending(session, operation.sessionId) != null) {
                            return@withContext Result.retry()
                        }
                    }
                } else {
                    // Never mark a purchase complete from a vague 200.
                    return@withContext Result.retry()
                }
            }
            Result.success()
        } catch (_: IOException) {
            Result.retry()
        } catch (_: Exception) {
            // Malformed responses, missing grants and unexpected application
            // errors do not justify changing IDs or deleting the journal.
            Result.success()
        }
    }

    companion object {
        private const val UNIQUE_NAME = "scoped_purchase_complete_v78"

        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<ScopedPurchaseCompletionWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_NAME, ExistingWorkPolicy.KEEP, request
            )
        }
    }
}
