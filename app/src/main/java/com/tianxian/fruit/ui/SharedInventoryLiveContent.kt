package com.tianxian.fruit.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.tianxian.fruit.sync.CloudApiException
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.LedgerBook
import com.tianxian.fruit.sync.SharedInventoryReadCache
import com.tianxian.fruit.sync.SharedInventorySnapshot
import com.tianxian.fruit.sync.SharedInventorySnapshotJson
import com.tianxian.fruit.sync.sharedBusinessSessionKey
import com.tianxian.fruit.sync.sharedBusinessSessionUnexpired
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal

private fun inventoryRows(snapshot: SharedInventorySnapshot.Snapshot): List<SharedStockViewRow> {
    val projected = SharedInventorySnapshot.project(snapshot.book, snapshot.day, snapshot)
    val names = snapshot.sources.associate {
        it.book to (if (it.book == snapshot.book) "本人" else it.bookName ?: "账本 " + it.book.takeLast(8))
    }
    fun fmt(q: BigDecimal?) = q?.stripTrailingZeros()?.toPlainString()
    return projected.map { row ->
        SharedStockViewRow(
            id = row.key.toString(), name = row.name, unit = row.key.unit,
            todayPurchaseText = fmt(row.knownPurchase), knownRemainingText = fmt(row.knownRemaining),
            complete = row.remainingComplete,
            members = row.remainingByBook.map { (id, amount) ->
                SharedStockMemberLine(id, names.getValue(id), fmt(amount))
            },
            purchaseComplete = row.purchaseComplete
        )
    }
}

/** No local DB, finance, or sync writes. Only a short-lived scoped memory read cache. */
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
        val cache = cloud.sharedInventoryReadCache
        val readScope = remember(identity, book.id, bookId, day) {
            SharedInventoryReadCache.Scope(identity, book.id, bookId, day)
        }
        var rows by remember { mutableStateOf(emptyList<SharedStockViewRow>()) }
        var status by remember { mutableStateOf("正在读取共享库存…") }
        var manage by remember { mutableStateOf(false) }
        // Only the legacy server may expose separate inventory grant management.
        var legacyManagement by remember { mutableStateOf(false) }
        LaunchedEffect(cloud, identity, bookId) {
            legacyManagement = try {
                withContext(Dispatchers.IO) {
                    com.tianxian.fruit.sync.SharedManagementSettingsClient(cloud, session, bookId).read()
                }
                false
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                e is CloudApiException && e.statusCode == 404 && e.message == "Not Found"
            }
            if(!legacyManagement) manage=false
        }
        LaunchedEffect(cloud, readScope, lifecycle, manage) {
            fun scopeMatches() = cloud.session()?.let { sharedBusinessSessionKey(it) } == identity &&
                day == BusinessDayClock.currentDay()
            fun canShowCache() = cloud.session()?.let { sharedBusinessSessionUnexpired(it) } == true
            fun foreground() = lifecycle == null || lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            fun show(snapshot: SharedInventorySnapshot.Snapshot) {
                rows = inventoryRows(snapshot)
                status = if (snapshot.sources.size == 1) "暂无其他已授权账本" else
                    "共享库存 · ${snapshot.sources.size} 个账本"
            }
            if (manage) {
                rows = emptyList()
                status = "等待重新核对共享库存"
                cache.invalidate()
                return@LaunchedEffect
            }
            var ticket = cache.begin(readScope)
            var displaying = false
            fun clear(message: String) {
                rows = emptyList()
                status = message
                displaying = false
            }
            coroutineScope {
                // The IO call may outlast the cache TTL. Independently remove
                // visible data on expiry, background, logout or scope change.
                val watchdog = launch {
                    while (true) {
                        val scopeValid = scopeMatches() && foreground()
                        if (!scopeValid) cache.discard(ticket)
                        if (!scopeValid || !canShowCache() ||
                            cache.read(ticket, SystemClock.elapsedRealtime()) == null) {
                            if (displaying) clear("等待重新核对共享库存")
                        }
                        delay(500)
                    }
                }
                try {
                    while (true) {
                        if (!scopeMatches()) {
                            cache.discard(ticket)
                            clear("账本或营业日已变化，请重新进入")
                            break
                        }
                        if (!foreground()) {
                            cache.discard(ticket)
                            clear("等待重新核对共享库存")
                            delay(1000)
                            continue
                        }
                        if (!cache.isCurrent(ticket)) {
                            ticket = cache.begin(readScope)
                            clear("等待重新核对共享库存")
                        }
                        val now = SystemClock.elapsedRealtime()
                        val cached = if (canShowCache()) cache.read(ticket, now) else null
                        if (cached != null) {
                            if (!displaying) {
                                show(cached.value)
                                displaying = true
                            }
                            // Start refresh before the absolute 15-second TTL.
                            if (now - cached.receivedAt < 12_000L) {
                                delay(500)
                                continue
                            }
                        } else if (displaying) {
                            clear("等待重新核对共享库存")
                        }
                        val requestStarted = SystemClock.elapsedRealtime()
                        val requestTicket = ticket
                        try {
                            val snapshot = withContext(Dispatchers.IO) {
                                val raw = cloud.sharedInventoryRequest(session, "GET",
                                    "/snapshot?book_id=$bookId&day=$day")
                                SharedInventorySnapshotJson.decode(raw)
                            }
                            require(snapshot.book == bookId && snapshot.day == day)
                            if (!scopeMatches() || !foreground() || !canShowCache() ||
                                !cache.storeFetched(requestTicket, snapshot, requestStarted,
                                    SystemClock.elapsedRealtime())) {
                                cache.discard(requestTicket)
                                clear("等待重新核对共享库存")
                                delay(1000L)
                                continue
                            }
                            show(snapshot)
                            displaying = true
                            delay(500)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            cache.discard(requestTicket)
                            clear(when ((e as? CloudApiException)?.statusCode) {
                                401, 403 -> "共享授权或登录已失效"
                                404 -> "共享库存未开启或不可用"
                                else -> "共享库存暂时无法读取"
                            })
                            delay(15_000)
                        }
                    }
                } finally {
                    watchdog.cancel()
                }
            }
        }
        if (legacyManagement) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { manage = true }) { Text("共享管理") }
        }
        SharedInventoryReferenceContent(rows = rows, status = status)
        if (manage) Dialog(onDismissRequest = { manage = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize().systemBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { manage = false }) { Text("‹ 返回") }
                        Text("共享管理", style = MaterialTheme.typography.titleLarge)
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        SharedInventoryManagementContent(cloud, book)
                    }
                }
            }
        }
    }
}
