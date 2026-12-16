package com.tianxian.fruit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Reference-only view data. The caller must provide already authorized data. */
data class SharedStockMemberLine(val bookId: String, val bookName: String, val remainingText: String?)
data class SharedStockViewRow(
    val id: String,
    val name: String,
    val unit: String,
    val todayPurchaseText: String?,
    val knownRemainingText: String?,
    val complete: Boolean,
    val members: List<SharedStockMemberLine>,
    val purchaseComplete: Boolean = true
)

@Composable
fun InventoryModeSelector(shared: Boolean, onModeChanged: (Boolean) -> Unit) {
    val selected = Color(0xFF228842)
    val neutral = MaterialTheme.colorScheme.surfaceVariant
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(false to "本人库存", true to "共享库存").forEach { (value, title) ->
            val active = value == shared
            Text(
                text = title,
                color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
                    .background(if (active) selected else neutral, RoundedCornerShape(8.dp))
                    .clickable { if (value != shared) onModeChanged(value) }
                    .padding(vertical = 10.dp, horizontal = 12.dp)
            )
        }
    }
}

/**
 * Renders values supplied by the caller. A null quantity is unknown, never zero.
 * This component does not load data, change inventory, or initiate a purchase.
 */
@Composable
fun SharedInventoryReferenceContent(
    rows: List<SharedStockViewRow>,
    status: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(status, style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (rows.isEmpty()) {
            Text("暂无可显示的共享库存", style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 8.dp))
        }
        rows.forEach { stock ->
            Column(
                modifier = Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stock.name, fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium)
                    if (!stock.complete) {
                        Text("不完整", color = Color(0xFF9A6400),
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "今日采购 ${stock.todayPurchaseText?.let { it + stock.unit + if (stock.purchaseComplete) "" else "（已知）" } ?: "未知"}   " +
                        "剩余合计 ${stock.knownRemainingText?.let { it + stock.unit } ?: "未知"}" +
                        if (!stock.complete && stock.knownRemainingText != null) "（已知）" else "",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    stock.members.joinToString(" · ") { member ->
                        "${member.bookName} ${member.remainingText?.let { it + stock.unit } ?: "未盘点或未同步"}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
