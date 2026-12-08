package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.tianxian.fruit.sync.CloudSession
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.CloudApiException
import com.tianxian.fruit.sync.SharedPurchaseRefreshBus
import com.tianxian.fruit.sync.SharedPendingEditPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.SimpleSharedPurchaseClient
import java.math.BigDecimal
import java.math.RoundingMode

internal data class PurchaseProgressKey(val source: String, val buyerId: String, val name: String)

/** Monetary display only: never feed these totals into accounting or stock. */
internal fun purchaseProgressAmount(values: List<String?>): String {
    val amounts = values.map { value -> value?.let { runCatching { BigDecimal(it) }.getOrNull() } }
    if (amounts.any { it == null }) return "金额待核对"
    val total = amounts.filterNotNull().fold(BigDecimal.ZERO, BigDecimal::add)
    val rounded = total.setScale(2, RoundingMode.HALF_UP)
    return "¥" + if (rounded.stripTrailingZeros().scale() <= 0) rounded.stripTrailingZeros().toPlainString() else rounded.toPlainString()
}

@Composable
internal fun PurchaseBuyerProgressLine(name: String, source: String?, pending: Int, completed: Int,
    actual: String, pendingAmount: String, stale: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 1.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(name + (source?.takeIf { it != name }?.let { " · $it" } ?: ""), modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text("待 $pending · 完成 $completed · $actual", color = Color(0xFF13A868),
                style = MaterialTheme.typography.labelSmall)
        }
        if (stale || pendingAmount == "金额待核对") Text(
            if (stale) "共享数据待刷新" else "待采购金额待核对",
            style = MaterialTheme.typography.labelSmall, color = Color.Gray)
    }
}

@Composable
internal fun PurchaseBuyerGroupHeader(name: String, source: String?, count: Int, amount: String) {
    Row(Modifier.fillMaxWidth().padding(top = 3.dp, start = 2.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name + (source?.takeIf { it != name }?.let { " · $it" } ?: ""), Modifier.weight(1f),
            color = Color(0xFF4B5563), fontWeight = FontWeight.Bold, maxLines = 1)
        Text("${count}项 · $amount", style = MaterialTheme.typography.labelMedium,
            color = Color(0xFF13A868), fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun PurchaseEditingHint(buyer: String, source: String?) {
    Text("正在编辑：${buyer.ifBlank { "未指定采购人" }}的采购单" +
        if (source == null) " · 本账本" else " · 共享来源：$source",
        style = MaterialTheme.typography.bodySmall, color = Color.Gray)
}

@Composable
internal fun PurchaseItemActionDialog(name: String, buyer: String, source: String?, completed: Boolean,
    quantity: String, unit: String, amount: String, unitPrice: String, onDismiss: () -> Unit,
    onModify: (() -> Unit)?, onComplete: (() -> Unit)?, onDelete: (() -> Unit)?,
    note: String? = null) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("采购单 · $name") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PurchaseEditingHint(buyer, source)
                Text(if (completed) "已完成采购" else "待采购")
                Text("数量 $quantity$unit · ${if (completed) "实际单价" else "参考单价"} $unitPrice/$unit")
                Text("${if (completed) "实际总价" else "计划总价"} $amount")
                if (note != null) Text(note, color = Color.Gray, style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = {
            Row {
                if (onModify != null) TextButton(onClick = onModify) { Text("修改") }
                if (onComplete != null) TextButton(onClick = onComplete) { Text(if (completed) "恢复未完成" else "完成采购") }
                if (onDelete != null) TextButton(onClick = onDelete) { Text("删除", color = MaterialTheme.colorScheme.error) }
            }
        }, dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}

@Composable
internal fun DailySharedActionDialog(row: SimpleSharedPurchaseClient.DailyRow, state: DailySharedPurchaseState,
    session: CloudSession?, cloudSyncManager: CloudSyncManager,
    onDismiss: () -> Unit, onComplete: () -> Unit) {
    val item = row.item
    val current = state.rows.firstOrNull { it.sourceBookId == row.sourceBookId && it.item.syncId == item.syncId }
    val allowed = current == row && row.canComplete && item.status == "PENDING" && !state.stale &&
        row.pendingKey() !in state.pendingItems && row.pendingKey() !in state.deletingItems &&
        row.expiresAtMillis > System.currentTimeMillis()
    val versioned = allowed && session != null && row.grantRevision != null &&
        row.item.itemVersion > 0 && row.item.collaborationVersion > 0 && row.planVersion > 0
    val canDelete = versioned && state.pendingDeleteSupported
    val canEdit = versioned && state.pendingEditSupported
    var editing by remember(row) { mutableStateOf(false) }
    var confirming by remember(row) { mutableStateOf(false) }
    var sending by remember(row) { mutableStateOf(false) }
    var warning by remember(row) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val unitPrice = runCatching { BigDecimal(item.estimatedAmount).divide(BigDecimal(item.quantity), 2, RoundingMode.HALF_UP).toPlainString() }.getOrNull()
    if (editing) {
        SharedPendingEditDialog(row, state, session, cloudSyncManager, canEdit,
            onBack = { editing = false }, onSaved = onDismiss)
    } else if (confirming) {
        AlertDialog(onDismissRequest = { if (!sending) confirming = false },
            title = { Text("删除共享待采购 · ${item.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PurchaseEditingHint(item.buyerName, row.sourceBookName)
                    Text("删除后双方清单均移除此商品，不影响其他采购和已结算记录。")
                    if (sending) Text("正在核对服务器删除回执…")
                    if (warning.isNotBlank()) Text(warning, color = MaterialTheme.colorScheme.error)
                    if (!canDelete && !sending && warning.isBlank()) Text("授权或商品版本已变化，请刷新后操作", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = canDelete && !sending, onClick = {
                    val active = cloudSyncManager.session()
                    val device = cloudSyncManager.simplePurchaseDeviceId()
                    if (session == null || active != session || device == null) {
                        warning = "当前账号或设备已变化，请重新打开采购表"
                    } else {
                        sending = true
                        state.deletingItems = state.deletingItems + row.pendingKey()
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    if (cloudSyncManager.session() != session) throw IllegalStateException("账号已变化")
                                    SimpleSharedPurchaseClient(session).deletePending(row, state.purchaseDate, state.viewerBookId, device)
                                }
                                // Never remove a projection locally. Re-read the authoritative board.
                                SharedPurchaseRefreshBus.publish(session, state.viewerBookId, state.purchaseDate)
                                state.refresh()
                                onDismiss()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: CloudApiException) {
                                warning = when (e.statusCode) {
                                    401,403,410 -> "共享授权已失效，请刷新"
                                    404,409,422 -> "商品、版本或结算状态已变化，请刷新核对"
                                    else -> "删除结果尚未核对，请刷新后重试"
                                }
                                state.refresh()
                            } catch (_: Exception) {
                                warning = "删除结果尚未核对，请刷新后重试"
                                state.refresh()
                            } finally {
                                state.deletingItems = state.deletingItems - row.pendingKey()
                                sending = false
                            }
                        }
                    }
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(enabled = !sending, onClick = { confirming = false }) { Text("取消") } })
    } else {
        PurchaseItemActionDialog(item.name, item.buyerName, row.sourceBookName, false, item.quantity, item.unit,
            purchaseProgressAmount(listOf(item.estimatedAmount)), unitPrice?.let { "¥$it" } ?: "待核对",
            onDismiss, ({ editing = true }).takeIf { canEdit }, onComplete.takeIf { allowed }, ({ confirming = true }).takeIf { canDelete },
            when {
                !allowed -> "当前状态或授权已变化，请刷新核对"
                !canEdit && !canDelete -> "修改、删除请在来源账本操作"
                !canEdit -> "修改请在来源账本操作"
                else -> null
            })
    }
}

@Composable
private fun SharedPendingEditDialog(row: SimpleSharedPurchaseClient.DailyRow, state: DailySharedPurchaseState,
    session: CloudSession?, cloudSyncManager: CloudSyncManager, allowed: Boolean,
    onBack: () -> Unit, onSaved: () -> Unit) {
    val item = row.item
    var quantity by remember(row) { mutableStateOf(item.quantity) }
    var total by remember(row) { mutableStateOf(item.estimatedAmount) }
    var remark by remember(row) { mutableStateOf(item.remark) }
    var sending by remember(row) { mutableStateOf(false) }
    var warning by remember(row) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val valid = SharedPendingEditPolicy.quantity(quantity) != null && SharedPendingEditPolicy.amount(total) != null
    AlertDialog(onDismissRequest = { if (!sending) onBack() },
        title = { Text("修改共享待采购 · ${item.name}") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PurchaseEditingHint(item.buyerName,row.sourceBookName)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedTextField(quantity,{ if (it.length <= 16 && SharedPendingEditPolicy.input(it,3)) quantity = it },
                        modifier = Modifier.weight(1f),enabled = !sending,label = { Text("数量(${item.unit})") },singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                    OutlinedTextField(total,{ if (it.length <= 16 && SharedPendingEditPolicy.input(it,2)) total = it },
                        modifier = Modifier.weight(1f),enabled = !sending,label = { Text("计划总价") },singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                }
                Text("参考单价：${purchaseDerivedUnitPrice(quantity,total) ?: "待核对"}/${item.unit}",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(remark,{ if (it.codePointCount(0,it.length) <= 1000) remark = it },
                    modifier = Modifier.fillMaxWidth(),enabled = !sending,label = { Text("备注") },maxLines = 3)
                if (!allowed && !sending) Text("商品或授权已变化，请关闭后刷新",color = MaterialTheme.colorScheme.error)
                if (warning.isNotBlank()) Text(warning,color = MaterialTheme.colorScheme.error)
                if (sending) Text("正在核对服务器修改回执…")
            }
        }, confirmButton = {
            TextButton(enabled = allowed && valid && !sending,onClick = {
                val device = cloudSyncManager.simplePurchaseDeviceId()
                if (session == null || cloudSyncManager.session() != session || device == null) {
                    warning = "当前账号或设备已变化，请重新打开采购表"
                } else {
                    sending = true
                    state.deletingItems = state.deletingItems + row.pendingKey()
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                check(cloudSyncManager.session() == session) { "账号已变化" }
                                SimpleSharedPurchaseClient(session).editPending(row,state.purchaseDate,state.viewerBookId,
                                    device,quantity,total,remark)
                            }
                            SharedPurchaseRefreshBus.publish(session,state.viewerBookId,state.purchaseDate)
                            state.refresh()
                            onSaved()
                        } catch (e: CancellationException) { throw e }
                        catch (e: CloudApiException) {
                            warning = when(e.statusCode) {
                                401,403,410 -> "共享授权已失效，请刷新"
                                404,409,422 -> "商品、版本或结算状态已变化，请刷新核对"
                                else -> "修改结果尚未核对，请刷新后重试"
                            }
                            state.refresh()
                        } catch (_: Exception) {
                            warning = "修改结果尚未核对，请刷新后重试"
                            state.refresh()
                        } finally {
                            state.deletingItems = state.deletingItems - row.pendingKey()
                            sending = false
                        }
                    }
                }
            }) { Text("保存") }
        }, dismissButton = { TextButton(enabled = !sending,onClick = onBack) { Text("返回") } })
}

/** Same four fields for local and shared completion. Callers retain their
 * respective validation, permissions, precision and persistence paths. */
@Composable
internal fun PurchaseCompletionFields(unit: String, quantity: String, weight: String, unitPrice: String, total: String,
    onQuantity: (String) -> Unit, onWeight: (String) -> Unit, onUnitPrice: (String) -> Unit,
    onTotal: (String) -> Unit, quantityScale: Int = 2, weightScale: Int = 2) {
    @Composable fun Field(label: String, value: String, change: (String) -> Unit, scale: Int, modifier: Modifier) {
        OutlinedTextField(value, { next ->
            if (next.length <= 24 && next.matches(Regex("^\\d*(\\.\\d{0,$scale})?$"))) change(next)
        }, modifier = modifier, label = { Text(label) }, singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Field("实际数量($unit)", quantity, onQuantity, quantityScale, Modifier.weight(1f))
        Field("每件重量(斤/$unit)", weight, onWeight, weightScale, Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Field("实际单价", unitPrice, onUnitPrice, 2, Modifier.weight(1f))
        Field("实际总价", total, onTotal, 2, Modifier.weight(1f))
    }
}

internal fun purchaseDerivedAmount(quantity: String, unitPrice: String): String? = runCatching {
    val q = BigDecimal(quantity)
    val price = BigDecimal(unitPrice)
    require(q > BigDecimal.ZERO && price >= BigDecimal.ZERO)
    q.multiply(price).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
}.getOrNull()

internal fun purchaseDerivedUnitPrice(quantity: String, total: String): String? = runCatching {
    val q = BigDecimal(quantity)
    val amount = BigDecimal(total)
    require(q > BigDecimal.ZERO && amount >= BigDecimal.ZERO)
    amount.divide(q, 2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
}.getOrNull()
