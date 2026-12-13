package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Only one read-only refresh job while Home is visible. No legacy posting. */
@Composable
internal fun rememberDirectOperatingView(
    cloud: CloudSyncManager, book: LedgerBook, selected: String,
    dataVersion: Int, canViewBusiness: Boolean
): DirectOperatingViewV115.State {
    if (!book.cloudEnabled && book.cloudBookId.isBlank())
        return DirectOperatingViewV115.State(DirectOperatingViewV115.Source.NATIVE)
    val session = cloud.session()
    val identity = session?.let(::sharedBusinessSessionKey)
    if (!canViewBusiness || session == null || identity == null || !book.cloudEnabled || book.cloudBookId.isBlank())
        return DirectOperatingViewV115.State(DirectOperatingViewV115.Source.MODE_UNVERIFIED)
    var state by remember(identity, book.id, book.cloudBookId, book.permission, selected, dataVersion) {
        mutableStateOf(DirectOperatingViewV115.State(DirectOperatingViewV115.Source.MODE_UNVERIFIED))
    }
    LaunchedEffect(identity, book.id, book.cloudBookId, book.permission, selected, dataVersion) {
        while (true) {
            val operating = BusinessDayClock.currentDay()
            val next = try {
                withContext(Dispatchers.IO) {
                    val scope = DirectBusinessV115.Scope(identity, book.cloudBookId, operating, cloud.sharedBusinessResetDeviceId(session))
                    DirectOperatingViewV115.read(scope, selected, book.permission == "OWNER",
                        DirectBusinessV115Operations.Transport { s, path, body -> cloud.directBusinessV115Call(session, book, s, path, body) })
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { DirectOperatingViewV115.State(DirectOperatingViewV115.Source.MODE_UNVERIFIED) }
            state = if (BusinessDayClock.currentDay() == operating && cloud.session()?.let(::sharedBusinessSessionKey) == identity)
                next else DirectOperatingViewV115.State(DirectOperatingViewV115.Source.MODE_UNVERIFIED)
            delay(if (state.nativeAnalyticsOnly) 30000L else 60000L)
        }
    }
    return state
}

/** Preserve native report access while making its data boundary explicit.
 * Saved native settlement outputs may already include direct amounts; the
 * local business detail and calculated balances are not a full direct report.
 */
@Composable
internal fun NativeOperatingReportScope(book: LedgerBook, content: @Composable () -> Unit) {
    if (!book.cloudEnabled && book.cloudBookId.isBlank()) {
        content()
    } else {
        Column(Modifier.fillMaxSize()) {
            Text("本机记录口径 · 未合并直接共享营业明细",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}
