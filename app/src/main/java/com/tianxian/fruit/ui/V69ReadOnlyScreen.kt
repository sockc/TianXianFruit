package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.LedgerBook
import com.tianxian.fruit.sync.V69ReadOnlyPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/** Only reachable for the dedicated V69 test prefix. Normal app is untouched. */
@Composable
fun V69ReadOnlyScreen(book: LedgerBook, books: List<LedgerBook>, cloud: CloudSyncManager, onSwitch: (String) -> Unit) {
    var date by remember(book.id) { mutableStateOf(LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()) }
    var result by remember(book.id) { mutableStateOf<V69ReadOnlyPolicy.Readout?>(null) }
    var error by remember(book.id) { mutableStateOf("") }
    var busy by remember(book.id) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun read(kind: V69ReadOnlyPolicy.Kind) {
        if (busy || !V69ReadOnlyPolicy.validDay(date)) return
        val requested = date
        result = null; error = ""; busy = true
        scope.launch {
            try {
                val value = withContext(Dispatchers.IO) { cloud.readV69DatedBook(book, requested, kind) }
                if (date == requested) result = value
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "读取失败"
            } finally { busy = false }
        }
    }
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row {
                    Text("日期规则核对", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Box {
                        TextButton(onClick = { menu = true }, enabled = !busy) { Text("切换账本") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            books.filter { it.id != book.id && it.permission != "REVOKED" }.forEach { b ->
                                DropdownMenuItem(text = { Text(b.name) }, onClick = { menu = false; onSwitch(b.id) })
                            }
                        }
                    }
                }
                Text(book.name, style = MaterialTheme.typography.titleMedium)
                Text("专用测试账本 · 在线只读。旧版录入、同步上传和资金登记暂时关闭；不会改写本机或云端历史账务。",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = date, onValueChange = { date = it; result = null; error = "" },
                    label = { Text("营业日期 YYYY-MM-DD") }, singleLine = true,
                    enabled = !busy, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { read(V69ReadOnlyPolicy.Kind.RULES) }, enabled = !busy && V69ReadOnlyPolicy.validDay(date)) { Text("利润规则") }
                    OutlinedButton(onClick = { read(V69ReadOnlyPolicy.Kind.DAILY) }, enabled = !busy && V69ReadOnlyPolicy.validDay(date)) { Text("日结预览") }
                }
                OutlinedButton(onClick = { read(V69ReadOnlyPolicy.Kind.BALANCE) }, enabled = !busy && V69ReadOnlyPolicy.validDay(date),
                    modifier = Modifier.fillMaxWidth()) { Text("累计资金余额") }
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                result?.takeIf { it.date == date }?.let { r ->
                    val group = r.source.group(date)
                    fun name(id: String): String = r.daily?.rows?.firstOrNull { it.id == id }?.name
                        ?: r.balance?.rows?.firstOrNull { it.id == id }?.name ?: "合伙人编号 $id"
                    Text("生效规则：" + (group.date ?: "历史基线"), style = MaterialTheme.typography.titleMedium)
                    group.ratios.forEach { ratio ->
                        V69ReadLine(name(ratio.id) + if (ratio.id == group.center) " · 资金中心" else "", ratio.percent + "%")
                    }
                    r.daily?.let { p ->
                        HorizontalDivider()
                        Text("当日结算预览", style = MaterialTheme.typography.titleMedium)
                        V69ReadLine("营业额", p.revenue); V69ReadLine("采购", p.purchase)
                        V69ReadLine("费用", p.expense); V69ReadLine("库存估值差", p.inventoryDelta)
                        V69ReadLine("利润", p.profit)
                        p.rows.forEach { row ->
                            Text(row.name + if (row.id == p.center) " · 资金中心" else "", style = MaterialTheme.typography.titleSmall)
                            V69ReadLine("利润份额", row.profit); V69ReadLine("资金差额", row.balance)
                        }
                        Text("最少转账方案 · " + p.transfers.size + "笔", style = MaterialTheme.typography.titleMedium)
                        if (p.transfers.isEmpty()) Text("无转账需求")
                        p.transfers.forEach { V69ReadLine(name(it.from) + " → " + name(it.to), it.amount) }
                        Text("来源游标：" + p.cursor, style = MaterialTheme.typography.bodySmall)
                    }
                    r.balance?.let { b ->
                        HorizontalDivider()
                        Text("累计资金余额", style = MaterialTheme.typography.titleMedium)
                        b.rows.forEach { V69ReadLine(it.name + if (it.center) " · 资金中心" else "", it.amount) }
                        Text("来源游标：" + b.cursor, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("规则摘要：" + r.source.digest.take(12), style = MaterialTheme.typography.bodySmall)
                    Text("服务端只读结果，不代表实机本地计算已通过核对或款项已转账。", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
@Composable private fun V69ReadLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, modifier = Modifier.weight(1f))
        Text(value)
    }
}
