package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Fresh mode decision shared by the two finance entry points. A known DIRECT
 * book never downgrades. The authenticated transport also persists this latch. */
@Composable
internal fun rememberDirectFinanceRoute(cloud: CloudSyncManager, book: LedgerBook, dataVersion: Int): DirectFinanceRoute {
    if (!book.cloudEnabled && book.cloudBookId.isBlank()) return DirectFinanceRoute.LEGACY
    val session = cloud.session()
    val identity = session?.let(::sharedBusinessSessionKey)
    if (session == null || identity == null || !book.cloudEnabled || book.cloudBookId.isBlank()) return DirectFinanceRoute.BLOCK
    var route by remember(identity, book.id, book.cloudBookId) { mutableStateOf(DirectFinanceRoute.BLOCK) }
    var directSeen by remember(identity, book.id, book.cloudBookId) { mutableStateOf(false) }
    LaunchedEffect(identity, book.id, book.cloudBookId, dataVersion) {
        // A verified DIRECT route is sticky within this mounted account/book.
        // Its panels still independently verify scope, current-day and write proofs.
        // Global sync notifications must not tear down a visible DIRECT screen.
        if (directSeen && route == DirectFinanceRoute.DIRECT) return@LaunchedEffect
        while (true) {
            try {
                val day = BusinessDayClock.currentDay()
                val mode = withContext(Dispatchers.IO) {
                    val scope = DirectBusinessV115.Scope(identity, book.cloudBookId, day, cloud.sharedBusinessResetDeviceId(session))
                    val result = cloud.directBusinessV115Call(session, book, scope, "/mode", scope.body())
                    DirectBusinessV115.mode(scope, result)
                }
                if (BusinessDayClock.currentDay() != day || cloud.session()?.let(::sharedBusinessSessionKey) != identity) {
                    route = DirectFinanceRoute.BLOCK
                } else {
                    if (mode == DirectBusinessV115.Mode.DIRECT) directSeen = true
                    route = DirectFinanceRoute.choose(true, mode, directSeen)
                    if (route == DirectFinanceRoute.DIRECT) break // direct panel owns its own refresh
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { route = DirectFinanceRoute.BLOCK }
            delay(15000)
        }
    }
    return route
}

@Composable
internal fun DirectFinanceModeUnavailable() {
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("正在核对云端结算模式，暂不允许写入")
        Text("若联网后仍无法核对，请确认服务端支持新版；不会自动回退旧结算。", style=MaterialTheme.typography.bodySmall)
    }
}
