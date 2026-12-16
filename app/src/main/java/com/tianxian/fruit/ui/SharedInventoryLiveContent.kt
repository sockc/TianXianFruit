package com.tianxian.fruit.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.tianxian.fruit.data.BusinessDayClock
import com.tianxian.fruit.sync.CloudApiException
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.LedgerBook
import com.tianxian.fruit.sync.SharedInventorySnapshot
import com.tianxian.fruit.sync.SharedInventorySnapshotJson
import com.tianxian.fruit.sync.sharedBusinessSessionKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.math.BigDecimal

/** No local DB, finance, or sync writes. Retains only the currently displayed scope. */
@Composable
internal fun SharedInventoryLiveContent(cloud: CloudSyncManager, book: LedgerBook, day: String) {
    val session = cloud.session()
    val identity = session?.let { sharedBusinessSessionKey(it) }
    val bookId = runCatching { SharedInventorySnapshot.uuid(book.cloudBookId) }.getOrNull()
    if (session == null || identity == null || bookId == null ||
        book.permission != "OWNER" || !book.cloudEnabled) {
        Text("共享库存需要有效的云端本人账本", style = MaterialTheme.typography.bodySmall)
        return
    }
    if (day != BusinessDayClock.currentDay()) {
        Text("共享库存暂仅支持当前营业日", style = MaterialTheme.typography.bodySmall)
        return
    }
    val lifecycle = (LocalContext.current as? LifecycleOwner)?.lifecycle
    key(identity, book.id, bookId, day) {
        var rows by remember { mutableStateOf(emptyList<SharedStockViewRow>()) }
        var status by remember { mutableStateOf("正在读取共享库存…") }
        LaunchedEffect(cloud, identity, bookId, day, lifecycle) {
            fun scopeMatches() = cloud.session()?.let { sharedBusinessSessionKey(it) } == identity &&
                day == BusinessDayClock.currentDay()
            fun foreground() = lifecycle == null || lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            while (true) {
                if (!scopeMatches()) {
                    rows = emptyList()
                    status = "账本或营业日已变化，请重新进入"
                    break
                }
                if (!foreground()) {
                    rows = emptyList()
                    status = "等待重新核对共享库存"
                    delay(1000)
                    continue
                }
                try {
                    val snapshot = withContext(Dispatchers.IO) {
                        val raw = cloud.sharedInventoryRequest(session, "GET",
                            "/snapshot?book_id=$bookId&day=$day")
                        SharedInventorySnapshotJson.decode(raw)
                    }
                    if (!scopeMatches() || !foreground()) {
                        rows = emptyList()
                        status = "等待重新核对共享库存"
                        continue
                    }
                    val projected = SharedInventorySnapshot.project(bookId, day, snapshot)
                    val names = snapshot.sources.map { it.book }.filter { it != bookId }.sorted()
                        .mapIndexed { index, id -> id to "共享账本${index + 1}" }.toMap() +
                        (bookId to "本人")
                    fun fmt(q: BigDecimal?) = q?.stripTrailingZeros()?.toPlainString()
                    rows = projected.map { row ->
                        SharedStockViewRow(
                            id = row.key.toString(),
                            name = row.name,
                            unit = row.key.unit,
                            todayPurchaseText = fmt(row.knownPurchase),
                            knownRemainingText = fmt(row.knownRemaining),
                            complete = row.remainingComplete,
                            members = row.remainingByBook.map { (id, amount) ->
                                SharedStockMemberLine(id, names.getValue(id), fmt(amount))
                            },
                            purchaseComplete = row.purchaseComplete
                        )
                    }
                    status = if (snapshot.sources.size == 1) "暂无其他已授权账本" else
                        "共享库存 · ${snapshot.sources.size} 个账本"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Fail closed: never reuse previous authorized rows after a failed read.
                    rows = emptyList()
                    status = when ((e as? CloudApiException)?.statusCode) {
                        401, 403 -> "共享授权或登录已失效"
                        404 -> "共享库存未开启或不可用"
                        else -> "共享库存暂时无法读取"
                    }
                }
                // Page-scoped polling only. Check lifecycle/session during the interval.
                repeat(15) {
                    delay(1000)
                    if (!scopeMatches() || !foreground()) {
                        rows = emptyList()
                        status = "等待重新核对共享库存"
                    }
                }
            }
        }
        SharedInventoryReferenceContent(rows = rows, status = status)
    }
}
