package com.tianxian.fruit.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.CloudApiException
import com.tianxian.fruit.sync.CloudSession
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.LedgerBook
import com.tianxian.fruit.sync.ScopedPurchaseInvitationClient
import com.tianxian.fruit.sync.SimplePurchaseJournal
import com.tianxian.fruit.sync.SimplePurchaseSyncWorker
import com.tianxian.fruit.sync.SimpleSharedPurchaseClient
import com.tianxian.fruit.sync.SharedPurchaseRefreshBus
import com.tianxian.fruit.sync.SharedPurchaseImportStatusBus
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.util.UUID

/** Remote rows are projections, never copied into the local financial tables. */
internal fun SimpleSharedPurchaseClient.DailyRow.pendingKey(): String = "$sourceBookId|${item.syncId}"

internal class DailySharedPurchaseState(val purchaseDate: String, val viewerBookId: String?) {
    var enabled by mutableStateOf(false)
    var managedScope by mutableStateOf(false)
    var pendingDeleteSupported by mutableStateOf(false)
    var pendingEditSupported by mutableStateOf(false)
    var completedCancelSupported by mutableStateOf(false)
    var completedEditSupported by mutableStateOf(false)
    var deletingItems by mutableStateOf<Set<String>>(emptySet())
    var invitations by mutableStateOf(DailyInviteSnapshot())
    var rows by mutableStateOf<List<SimpleSharedPurchaseClient.DailyRow>>(emptyList())
    var sources by mutableStateOf<List<SimpleSharedPurchaseClient.DailySource>>(emptyList())
    private data class ImportObservation(val row: SimpleSharedPurchaseClient.DailyRow,val status: String,val observedAt: Long)
    private var importObservations by mutableStateOf<Map<String,ImportObservation>>(emptyMap())
    fun observeImport(event: SharedPurchaseImportStatusBus.Observation) {
        if (stale || event.date!=purchaseDate) return
        val observed=rows.filter { it.sourceBookId==event.source && it.item.status=="COMPLETED" && it.orderSyncId in event.statuses }
            .associate { it.pendingKey() to ImportObservation(it,event.statuses.getValue(it.orderSyncId),event.observedAt) }
        importObservations=(importObservations+observed).filterValues { it.row in rows }.entries.takeLastBounded()
    }
    private fun Set<Map.Entry<String,ImportObservation>>.takeLastBounded(): Map<String,ImportObservation> =
        sortedByDescending { it.value.observedAt }.take(300).associate { it.key to it.value }
    fun expireImportObservations() {
        val now=android.os.SystemClock.elapsedRealtime()
        importObservations=importObservations.filterValues { now-it.observedAt in 0..90_000L && it.row in rows }
    }
    fun importStatus(row: SimpleSharedPurchaseClient.DailyRow): String? =
        if(stale) null else importObservations[row.pendingKey()]?.takeIf { it.row==row }?.status
    var pendingItems by mutableStateOf<Set<String>>(emptySet())
    var warning by mutableStateOf("")
    var deliveryWarning by mutableStateOf("")
    var stale by mutableStateOf(true)
    var refreshVersion by mutableIntStateOf(0)
        private set
    val refreshSignal = Channel<Unit>(Channel.CONFLATED)
    fun refresh(forceInvitations: Boolean = true) {
        if (forceInvitations) refreshVersion++
        refreshSignal.trySend(Unit)
    }
}

internal data class DailyInviteSnapshot(
    val enabled: Boolean = false,
    val daily: Boolean = false,
    val ownerAllowed: Boolean = false,
    val incoming: List<ScopedPurchaseInvitationClient.Invitation> = emptyList(),
    val outgoing: List<SimpleSharedPurchaseClient.Sent> = emptyList(),
    val periodSupported: Boolean = false,
    val importSettingsSupported: Boolean = false,
    val payerMappingSupported: Boolean = false,
    val productMappingSupported: Boolean = false,
    val importPreviewSupported: Boolean = false,
    val autoProductResolution: Boolean = false,
    val pendingInvitations: List<ScopedPurchaseInvitationClient.Invitation> = emptyList()
)

private data class DailyLoad(
    val enabled: Boolean, val rows: List<SimpleSharedPurchaseClient.DailyRow>,
    val sources: List<SimpleSharedPurchaseClient.DailySource>,
    val pendingItems: Set<String>, val deliveryWarning: String,
    val invitations: DailyInviteSnapshot, val managedScope: Boolean
)

private fun stateForDelivery(operations: List<SimpleSharedPurchaseClient.Completion>,
    journal: SimplePurchaseJournal, session: CloudSession): String {
    val failures = operations.map { journal.failure(session, it) }.filter { it.isNotBlank() }
    return when (failures.size) {
        0 -> ""
        1 -> failures.first()
        else -> "${failures.size}项共享采购待核对 · ${failures.first()}"
    }
}

@Composable
internal fun DailyDeliveryWarning(state: DailySharedPurchaseState) {
    val context = LocalContext.current
    if (state.deliveryWarning.isNotBlank()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(state.deliveryWarning, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                runCatching { SimplePurchaseSyncWorker.enqueue(context) }
                state.refresh()
            }) { Text("重试") }
        }
    }
}

@Composable
internal fun rememberDailySharedPurchaseState(
    session: CloudSession?, book: LedgerBook, date: String,
    onImportCheck: ((Boolean) -> Unit)? = null
): DailySharedPurchaseState {
    val context = LocalContext.current
    val state = remember(session?.baseUrl, session?.username, session?.token, book.id, book.cloudBookId, book.cloudEnabled, date) {
        DailySharedPurchaseState(date, book.cloudBookId.ifBlank { book.id }.takeIf { book.cloudEnabled })
    }
    val journal = remember(context) { SimplePurchaseJournal(context) }
    val importHint by rememberUpdatedState(onImportCheck)
    LaunchedEffect(session?.baseUrl, session?.username, session?.token) {
        if (session != null && withContext(Dispatchers.IO) { journal.forCurrentAccount(session).isNotEmpty() }) {
            runCatching { SimplePurchaseSyncWorker.enqueue(context) }
        }
    }
    LaunchedEffect(state) {
        val active=session ?: return@LaunchedEffect
        val viewer=state.viewerBookId ?: return@LaunchedEffect
        val statusScope=SharedPurchaseImportStatusBus.scope(active,viewer)
        SharedPurchaseImportStatusBus.events.collect { event ->
            if(event.scope==statusScope && event.date==state.purchaseDate) state.observeImport(event)
        }
    }
    LaunchedEffect(state) {
        while(true) { delay(15_000L); state.expireImportObservations() }
    }
    LaunchedEffect(state) {
        if (session == null) return@LaunchedEffect
        SharedPurchaseRefreshBus.events.collect { event ->
            if (event.matches(session.baseUrl, session.username, state.viewerBookId, date))
                state.refresh(forceInvitations = false)
        }
    }
    // A single polling loop per scope: hints coalesce without cancelling an
    // in-flight network read or resetting the invitation/capability caches.
    LaunchedEffect(state) {
        if (session == null) return@LaunchedEffect
        val client = SimpleSharedPurchaseClient(session)
        // Cache is scoped to server, account, login session, ledger and date.
        // It is display-only and never inserted into SQLite accounting tables.
        val prefs = context.applicationContext.getSharedPreferences("daily_shared_purchase_cache", android.content.Context.MODE_PRIVATE)
        val cacheKey = java.security.MessageDigest.getInstance("SHA-256").digest(
            "${session.baseUrl}|${session.username}|${session.token}|${book.id}|$date".toByteArray(Charsets.UTF_8)
        ).joinToString("") { "%02x".format(it) }
        val cached = withContext(Dispatchers.IO) {
            val raw = prefs.getString(cacheKey, null)
            if (raw == null) emptyList() else runCatching {
                client.parseDay(raw, date)
            }.getOrElse { emptyList() }
        }
        if (cached.isNotEmpty() && state.rows.isEmpty()) {
            state.rows = cached
            state.enabled = true
            state.stale = true
            state.warning = "共享采购 · 上次同步记录"
        }
        val inviteClient = ScopedPurchaseInvitationClient(session)
        var lastCapability: SimpleSharedPurchaseClient.Capabilities? = null
        var lastCapabilityCheck = 0L
        var lastInviteCheck = 0L
        var latestInvites = state.invitations
        var processedRefresh = -1
        var lastImportHint = 0L
        var lastCompletedRows: List<SimpleSharedPurchaseClient.DailyRow> = emptyList()
        while (true) {
            val requestedRefresh = state.refreshVersion
            val explicit = requestedRefresh != processedRefresh
            try {
                val result = withContext(Dispatchers.IO) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val caps = lastCapability?.takeIf { !explicit && it.enabled && now - lastCapabilityCheck < 120_000L }
                        ?: client.capabilities().also { lastCapability = it; lastCapabilityCheck = now }
                    val bookId = book.cloudBookId.ifBlank { book.id }
                    if (!caps.enabled) {
                        latestInvites = DailyInviteSnapshot()
                    } else if (explicit || lastInviteCheck == 0L || now - lastInviteCheck >= 30_000L) {
                        val owner = book.permission == "OWNER" && book.cloudEnabled &&
                            inviteClient.isOwnerInviteSupported(bookId)
                        val allInvitations = inviteClient.listInvitations()
                        latestInvites = DailyInviteSnapshot(true, caps.daily, owner,
                            allInvitations.filter {
                                it.covers(date) && it.status in setOf("PENDING", "ACCEPTED")
                            }, if (owner) client.sent(bookId, date, caps.period) else emptyList(), caps.period, caps.importSettings, caps.payerMappings, caps.productMappings, caps.importPreview, caps.autoProductResolution,
                            pendingInvitations = allInvitations.filter {
                                it.status == "PENDING" && (it.recipientBookId == null || it.recipientBookId == bookId) &&
                                    runCatching { java.time.OffsetDateTime.parse(it.expiresAt).toInstant().toEpochMilli() }
                                        .getOrDefault(0L) > System.currentTimeMillis()
                            })
                        lastInviteCheck = now
                    }
                    val enabled = caps.daily
                    var sources = emptyList<SimpleSharedPurchaseClient.DailySource>()
                    var managedScope = false
                    val rows = if (enabled) {
                        val raw = client.dayRaw(date, book.cloudBookId.ifBlank { book.id }.takeIf { book.cloudEnabled }, caps.period)
                        val parsed = client.parseDay(raw, date)
                        managedScope = org.json.JSONObject(raw).opt("management_contract") == 1
                        sources = client.parseDailySources(raw, date)
                        // Bound storage and remove expired/previous-session snapshots.
                        val edit = prefs.edit()
                        prefs.all.keys.filter { it != cacheKey }.forEach { edit.remove(it) }
                        if (raw.length <= 2_000_000 && parsed.isNotEmpty()) edit.putString(cacheKey, raw)
                        else edit.remove(cacheKey)
                        edit.apply()
                        parsed
                    } else {
                        prefs.edit().remove(cacheKey).apply()
                        emptyList()
                    }
                    val operations = journal.forCurrentAccount(session)
                    val pending = rows.filter { row ->
                        row.item.status == "PENDING" && (
                            journal.confirmedForRow(session, row, date) ||
                            operations.any { op -> op.itemSyncId == row.item.syncId &&
                                (op.sourceBookId?.let { it == row.sourceBookId } ?: (op.sessionId == row.sessionId)) })
                    }.map { it.pendingKey() }.toSet()
                    stateForDelivery(operations, journal, session).let { delivery ->
                        DailyLoad(enabled, rows, sources, pending, delivery, latestInvites, managedScope)
                    }
                }
                processedRefresh = requestedRefresh
                state.invitations = result.invitations
                state.enabled = result.enabled
                state.pendingDeleteSupported = lastCapability?.pendingDelete == true
                state.pendingEditSupported = lastCapability?.pendingEdit == true
                state.completedCancelSupported = lastCapability?.completedCancel == true
                state.completedEditSupported = lastCapability?.completedEdit == true
                state.rows = result.rows
                state.sources = result.sources
                state.managedScope = result.managedScope
                state.pendingItems = result.pendingItems
                state.deliveryWarning = result.deliveryWarning
                state.warning = ""
                state.stale = false
                val elapsed = android.os.SystemClock.elapsedRealtime()
                val completedRows = result.rows.filter { it.item.status == "COMPLETED" }
                val changedCompleted = completedRows != lastCompletedRows
                lastCompletedRows = completedRows
                if (lastCapability?.automaticImport == true && state.invitations.ownerAllowed &&
                    (changedCompleted || completedRows.isNotEmpty() &&
                        (lastImportHint == 0L || elapsed - lastImportHint >= 60_000L))) {
                    lastImportHint = elapsed
                    // New completion/edit/removal bypasses the quiet scan once.
                    // Periodic hints remain throttled. No financial write here.
                    importHint?.invoke(changedCompleted)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                state.stale = true
                state.pendingDeleteSupported = false
                state.pendingEditSupported = false
                state.completedCancelSupported = false
                state.completedEditSupported = false
                // A failed board read must not hide a durable delivery error.
                state.deliveryWarning = withContext(Dispatchers.IO) {
                    stateForDelivery(journal.forCurrentAccount(session), journal, session)
                }
                if (e is CloudApiException && e.statusCode in setOf(401,403,404,410,503)) {
                    lastCapability = null
                    latestInvites = DailyInviteSnapshot()
                    lastInviteCheck = 0L
                    state.invitations = latestInvites
                    state.rows = emptyList()
                    state.sources = emptyList()
                    lastCompletedRows = emptyList()
                    state.enabled = false
                    withContext(Dispatchers.IO) { prefs.edit().remove(cacheKey).apply() }
                } else {
                    // Grant expiration is still enforced when the network is unavailable.
                    state.rows = state.rows.filter { it.expiresAtMillis > System.currentTimeMillis() }
                    state.sources = emptyList() // no mapping writes from stale scope
                    if (state.rows.isEmpty()) withContext(Dispatchers.IO) { prefs.edit().remove(cacheKey).apply() }
                }
                state.warning = if (state.enabled && state.rows.isNotEmpty())
                    "共享采购暂未同步 · 已显示上次读取结果"
                else if (state.deliveryWarning.isNotBlank()) "共享清单暂未读取，待确认采购仍保留"
                else ""
            }
            val activeSharing = state.rows.isNotEmpty() ||
                state.invitations.incoming.any { it.status == "ACCEPTED" } ||
                state.invitations.outgoing.any { it.status == "ACCEPTED" }
            // Remote devices still use authenticated reads, not invented push.
            // Back off on error; otherwise keep an active shared board responsive.
            val interval = if (activeSharing && !state.stale) 5_000L else 15_000L
            withTimeoutOrNull(interval) { state.refreshSignal.receive() }
        }
    }
    return state
}

/** One compact visual language for local and shared purchase rows.
 * Amounts are already calculated by the caller; this component never accounts. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CompactPurchaseStatusCard(
    name: String, completed: Boolean, quantity: String, unit: String,
    amount: String, unitPrice: String?, buyer: String? = null,
    source: String? = null, stock: String? = null, remark: String = "",
    statusOverride: String? = null, clickable: Boolean = true, onLongClick: (() -> Unit)? = null, onClick: () -> Unit
) {
    val accent = if (completed) Color(0xFF13A868) else Color(0xFF8A6D00)
    Card(
        modifier = Modifier.fillMaxWidth().then(when {
            !clickable -> Modifier
            onLongClick != null -> Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
            else -> Modifier.clickable(onClick = onClick)
        }),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor =
            if (completed) Color(0xFFE7F7ED) else Color(0xFFF7F5F8))
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (completed) "✓" else "○", fontWeight = FontWeight.Bold, color = accent)
                Spacer(Modifier.width(6.dp))
                Text(name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                if (stock != null) Text("库存 $stock", color = Color(0xFFD32F2F), style = MaterialTheme.typography.labelSmall)
                if (source != null) {
                    Spacer(Modifier.width(4.dp))
                    Text("共享", color = Color(0xFF13A868), style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.semantics { contentDescription = "共享来源：$source" })
                }
                Spacer(Modifier.width(6.dp))
                Text(statusOverride ?: if (completed) "已采购" else if (clickable) "待采购 ›" else "待采购",
                    color = accent, style = MaterialTheme.typography.labelMedium)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("$quantity$unit" + (unitPrice?.let { "  $it/$unit" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = Color.DarkGray)
                if (!buyer.isNullOrBlank()) Text("  $buyer", style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray, modifier = Modifier.weight(1f), maxLines = 1)
                else Spacer(Modifier.weight(1f))
                if (amount.isNotBlank()) Text(amount, color = Color(0xFF13A868), fontWeight = FontWeight.SemiBold)
            }
            if (remark.isNotBlank()) Text(remark, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            // Only the compact marker is shown in the main list. The source
            // is shown in the completion dialog; accessibility retains it.
        }
    }
}

@Composable
internal fun DailySharedPurchaseRow(
    row: SimpleSharedPurchaseClient.DailyRow,
    busy: Boolean,
    stale: Boolean,
    alreadyAccounted: Boolean = false,
    importStatus: String? = null,
    onLongClick: (() -> Unit)? = null,
    onComplete: () -> Unit
) {
    val item = row.item
    val pending = item.status == "PENDING"
    val canComplete = pending && row.canComplete && !busy && !stale && row.expiresAtMillis > System.currentTimeMillis()
    val rawAmount = if (pending) item.estimatedAmount else item.actualAmount
    val amount = runCatching { BigDecimal(rawAmount).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() }
        .getOrDefault(rawAmount)
    val rawQuantity = if (pending) item.quantity else item.actualQuantity.ifBlank { item.quantity }
    val quantity = runCatching { BigDecimal(rawQuantity).stripTrailingZeros().toPlainString() }
        .getOrDefault(rawQuantity)
    val unitPrice = runCatching {
        BigDecimal(rawAmount).divide(BigDecimal(rawQuantity), 2, java.math.RoundingMode.HALF_UP).toPlainString()
    }.getOrNull()
    CompactPurchaseStatusCard(name = item.name, completed = !pending, quantity = quantity, unit = item.unit,
        amount = if (amount.isBlank()) "金额待核对" else "¥$amount", unitPrice = unitPrice?.let { "¥$it" }, buyer = item.buyerName.ifBlank { "未指定采购人" },
        source = row.sourceBookName, remark = item.remark,
        statusOverride = when {
            busy -> "待同步"
            stale -> "待刷新"
            pending && !canComplete -> "待采购 · 查看"
            !pending && importStatus != null -> SharedPurchaseImportStatusBus.label(importStatus,alreadyAccounted)
            !pending && alreadyAccounted -> "本机已入账"
            !pending -> "共享展示 · 入账待核对"
            else -> null
        },
        clickable = true, onLongClick = onLongClick.takeIf { !pending && !busy && !stale }, onClick = onComplete)
}

@Composable
internal fun DailySharedCompleteDialog(
    row: SimpleSharedPurchaseClient.DailyRow,
    session: CloudSession,
    cloudSyncManager: CloudSyncManager,
    state: DailySharedPurchaseState,
    onDismiss: () -> Unit,
    onSaved: () -> Unit = onDismiss,
    onSkip: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val journal = remember(context) { SimplePurchaseJournal(context) }
    val item = row.item
    var quantity by remember(row) { mutableStateOf(item.quantity) }
    var amount by remember(row) { mutableStateOf(item.estimatedAmount.takeIf { runCatching { BigDecimal(it) >= BigDecimal.ZERO }.getOrDefault(false) }.orEmpty()) }
    var weight by remember(row) { mutableStateOf("0") }
    var unitPrice by remember(row) { mutableStateOf(purchaseDerivedUnitPrice(item.quantity, item.estimatedAmount).orEmpty()) }
    var warning by remember(row) { mutableStateOf("") }
    fun valid(value: String, positive: Boolean, scale: Int) = runCatching {
        val number = BigDecimal(value)
        (if (positive) number > BigDecimal.ZERO else number >= BigDecimal.ZERO) && number.scale() <= scale
    }.getOrDefault(false)
    val current = state.rows.firstOrNull {
        it.sourceBookId == row.sourceBookId && it.item.syncId == item.syncId && it.item.status == "PENDING"
    }
    val unchanged = current != null && current.invitationId == row.invitationId &&
        current.sessionId == row.sessionId && current.item == row.item && current.canComplete &&
        current.grantRevision == row.grantRevision &&
        !state.stale && row.pendingKey() !in state.pendingItems &&
        current.expiresAtMillis > System.currentTimeMillis()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("完成采购 · ${item.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PurchaseEditingHint(item.buyerName, row.sourceBookName)
                Text("计划总价：${purchaseProgressAmount(listOf(item.estimatedAmount))} · 计入来源账本", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                PurchaseCompletionFields(item.unit, quantity, weight, unitPrice, amount,
                    onQuantity = { value ->
                        quantity = value
                        purchaseDerivedAmount(value, unitPrice)?.let { amount = it }
                    },
                    onWeight = { weight = it },
                    onUnitPrice = { value ->
                        unitPrice = value
                        amount = purchaseDerivedAmount(quantity, value).orEmpty()
                    },
                    onTotal = { value ->
                        amount = value
                        unitPrice = purchaseDerivedUnitPrice(quantity, value).orEmpty()
                    }, quantityScale = 3, weightScale = 3)
                Text("请核对实购数量和总价后确认", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                if (!unchanged) Text("商品状态或共享授权已变化，请关闭后刷新", color = MaterialTheme.colorScheme.error)
                if (warning.isNotBlank()) Text(warning, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(enabled = unchanged && valid(quantity,true,3) && valid(amount,false,2) && valid(weight,false,3),
                onClick = {
                    val device = cloudSyncManager.simplePurchaseDeviceId()
                    if (device == null) {
                        warning = "账号设备尚未同步"
                    } else {
                        val body = SimpleSharedPurchaseClient.Completion(
                            row.sessionId, item.syncId, item.itemVersion, current?.planVersion ?: row.planVersion, item.collaborationVersion,
                            UUID.randomUUID().toString(), device, quantity, amount, weight, row.invitationId, row.sourceBookId,
                            state.purchaseDate, state.viewerBookId, current?.grantRevision)
                        if (journal.save(session, body)) {
                            state.pendingItems = state.pendingItems + row.pendingKey()
                            runCatching { SimplePurchaseSyncWorker.enqueue(context) }
                            state.refresh(forceInvitations = false)
                            onSaved()
                        } else {
                            warning = "该商品已保存或已完成，请刷新后核对"
                            state.refresh(forceInvitations = false)
                        }
                    }
                }) { Text("完成采购") }
        },
        dismissButton = {
            Row {
                if (onSkip != null) TextButton(onClick = onSkip) { Text("跳过") }
                TextButton(onClick = onDismiss) { Text(if (onSkip != null) "结束" else "取消") }
            }
        }
    )
}

/** Signed-in users without local purchase permission see only granted remote data. */
@Composable
internal fun DailySharedPurchaseOnlyScreen(
    session: CloudSession, book: LedgerBook, date: String,
    cloudSyncManager: CloudSyncManager, onDate: (String) -> Unit
) {
    val state = rememberDailySharedPurchaseState(session, book, date)
    var action by remember(session.token, book.id, date) { mutableStateOf<SimpleSharedPurchaseClient.DailyRow?>(null) }
    var selected by remember(session.token, book.id, date) {
        mutableStateOf<SimpleSharedPurchaseClient.DailyRow?>(null)
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            CompactDateNavigator(label = null, date = date, modifier = Modifier.fillMaxWidth(),
                chineseDisplay = true, showWeekday = true) { onDate(it) }
        }
        item {
            SimpleSharedPurchaseCard(session, book, date, emptyList(), cloudSyncManager,
                inlineBoard = true, onDailyChanged = { state.refresh() }, sharedState = state)
        }
        if (state.warning.isNotBlank()) item { Text(state.warning, color = Color.Gray) }
        if (state.deliveryWarning.isNotBlank()) item { DailyDeliveryWarning(state) }
        if (state.enabled) {
            val pending = state.rows.filter { it.item.status == "PENDING" }
            val completed = state.rows.filter { it.item.status == "COMPLETED" }
            item { Text("待采购 · ${pending.size} 项", fontWeight = FontWeight.SemiBold) }
            items(pending, key = { "p_${it.sourceBookId}_${it.item.syncId}" }) {
                DailySharedPurchaseRow(it, it.pendingKey() in state.pendingItems || it.pendingKey() in state.deletingItems, state.stale) { action = it }
            }
            item { Text("已采购 · ${completed.size} 项", fontWeight = FontWeight.SemiBold) }
            items(completed, key = { "c_${it.sourceBookId}_${it.orderSyncId}_${it.item.syncId}" }) {
                DailySharedPurchaseRow(it, false, state.stale, onComplete = {})
            }
        }
    }
    action?.let { row -> DailySharedActionDialog(row, state, session, cloudSyncManager, onDismiss = { action = null }, onComplete = { action = null; selected = row }) }
    selected?.let { DailySharedCompleteDialog(it, session, cloudSyncManager, state, onDismiss = { selected = null }) }
}
