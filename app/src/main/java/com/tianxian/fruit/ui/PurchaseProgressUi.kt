package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
    onDismiss: () -> Unit, onComplete: () -> Unit) {
    val item = row.item
    val current = state.rows.firstOrNull { it.sourceBookId == row.sourceBookId && it.item.syncId == item.syncId }
    val allowed = current == row && row.canComplete && item.status == "PENDING" && !state.stale &&
        row.pendingKey() !in state.pendingItems && row.expiresAtMillis > System.currentTimeMillis()
    val unitPrice = runCatching { BigDecimal(item.estimatedAmount).divide(BigDecimal(item.quantity), 2, RoundingMode.HALF_UP).toPlainString() }.getOrNull()
    PurchaseItemActionDialog(item.name, item.buyerName, row.sourceBookName, false, item.quantity, item.unit,
        purchaseProgressAmount(listOf(item.estimatedAmount)), unitPrice?.let { "¥$it" } ?: "待核对",
        onDismiss, null, onComplete.takeIf { allowed }, null,
        if (allowed) "修改、删除请在来源账本操作" else "当前状态或授权不允许完成采购，请刷新核对")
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
