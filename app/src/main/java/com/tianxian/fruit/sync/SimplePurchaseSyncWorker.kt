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
            for (original in operations) {
                var op = original
                val still = cloud.session()
                if (still?.username != current.username || still.baseUrl != current.baseUrl ||
                    still.token != current.token
                ) return@withContext Result.success()
                val result = try {
                    val receipt = client.receipt(op)
                    if (receipt != null) receipt else {
                        if (journal.requiresPreparation(current, op)) {
                            val prepared = client.prepareFirstSend(op)
                            // Persist the exact outgoing body before the first POST.
                            if (!journal.prepareDispatch(current, op, prepared)) {
                                journal.rememberFailure(current, op, "无法保存发送准备状态，采购已保留")
                                continue
                            }
                            op = prepared
                        }
                        val active = cloud.session()
                        if (active?.username != current.username || active.baseUrl != current.baseUrl ||
                            active.token != current.token) return@withContext Result.success()
                        client.complete(op)
                    }
                } catch (e: CloudApiException) {
                    if (e.statusCode in listOf(401, 403, 409, 410, 422, 503)) {
                        journal.rememberFailure(current, op, when (e.statusCode) {
                            409 -> "采购状态已变化，请核对双方清单；本机待确认数据仍保留"
                            401, 403, 410 -> "账号或邀请授权已失效，待确认采购仍保留"
                            422 -> "采购输入未通过服务器校验，待确认采购仍保留"
                            else -> "共享采购暂不可用，待确认采购仍保留"
                        })
                        continue
                    }
                    if (e.statusCode in 500..599 || e.statusCode in listOf(408, 429))
                        return@withContext Result.retry()
                    continue
                }
                if (!journal.clearWithReceipt(current, op, result) &&
                    journal.operationPending(current, op.operationId)
                ) {
                    journal.rememberFailure(current, op, "尚未核对到对应正式采购回执，已保留本机数据")
                    return@withContext Result.retry()
                }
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
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }
    }
}
