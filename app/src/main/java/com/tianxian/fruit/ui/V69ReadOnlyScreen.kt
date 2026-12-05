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
    var pending by remember(book.id) { mutableStateOf<String?>(null) }
    var pendingWork by remember(book.id) { mutableStateOf<String?>(null) }
    var journalReady by remember(book.id) { mutableStateOf(false) }
    var notice by remember(book.id) { mutableStateOf("") }
    var confirm by remember(book.id) { mutableStateOf<V69ReadOnlyPolicy.Readout?>(null) }
    var confirmRetry by remember(book.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun reloadJournal() {
        journalReady = false
        try {
            pending = cloud.v69DailyPending(book)
            pendingWork = cloud.v69WorkPending(book)
            journalReady = true
        }
        catch (e: Exception) { error = e.message ?: "原操作存储无法核对" }
    }
    LaunchedEffect(book.id) { reloadJournal() }
    fun operate(consent: V69ReadOnlyPolicy.Readout?, resend: Boolean) {
        if (busy || !journalReady) return
        busy = true; error = ""; notice = ""; result = null
        scope.launch {
            try {
                notice = withContext(Dispatchers.IO) {
                    if (consent != null) cloud.submitV69Daily(book, consent)
                    else cloud.recoverV69Daily(book, resend)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "原操作结果未知，请核对"
            } finally { reloadJournal(); busy = false }
        }
    }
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
                Text("专用测试账本 · 新增采购、计划采购、营业、日结及实际转账使用新版原子协议。禁止旧通用同步及历史重写。",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = date, onValueChange = { date = it; result = null; error = "" },
                    label = { Text("营业日期 YYYY-MM-DD") }, singleLine = true,
                    enabled = !busy, modifier = Modifier.fillMaxWidth())
                V69WorkflowPanel(book,date,cloud,busy,journalReady,pending,pendingWork,
                    onBusy = { busy = it }, onChanged = { result = null; reloadJournal() })
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { read(V69ReadOnlyPolicy.Kind.RULES) }, enabled = !busy && V69ReadOnlyPolicy.validDay(date)) { Text("利润规则") }
                    OutlinedButton(onClick = { read(V69ReadOnlyPolicy.Kind.DAILY) }, enabled = !busy && V69ReadOnlyPolicy.validDay(date)) { Text("日结预览") }
                }
                OutlinedButton(onClick = { read(V69ReadOnlyPolicy.Kind.BALANCE) }, enabled = !busy && V69ReadOnlyPolicy.validDay(date),
                    modifier = Modifier.fillMaxWidth()) { Text("累计资金余额") }
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                if (notice.isNotBlank()) Text(notice)
                pending?.let { day ->
                    Text("原日结操作待核对：" + day, color = MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { operate(null, false) }, enabled = !busy && journalReady) { Text("查询原操作") }
                        OutlinedButton(onClick = { confirmRetry = true }, enabled = !busy && journalReady) { Text("按原请求重试") }
                    }
                }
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
                        Button(onClick = { confirm = r }, enabled = !busy && journalReady && pending == null && pendingWork == null,
                            modifier = Modifier.fillMaxWidth()) { Text("生成并保存当日结算") }
                    }
                    r.balance?.let { b ->
                        HorizontalDivider()
                        Text("累计资金余额", style = MaterialTheme.typography.titleMedium)
                        b.rows.forEach { V69ReadLine(it.name + if (it.center) " · 资金中心" else "", it.amount) }
                        Text("来源游标：" + b.cursor, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("规则摘要：" + r.source.digest.take(12), style = MaterialTheme.typography.bodySmall)
                    Text("服务端核对结果，不代表实机本地计算已通过核对或款项已转账。", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        confirm?.let { r ->
            AlertDialog(onDismissRequest = { confirm = null }, title = { Text("确认首次生成日结？") },
                text = { Text(r.date + " · 利润 " + r.daily?.profit + "。将再次核对全部金额、规则和来源，再保存原请求并提交；不会登记实际转账。") },
                confirmButton = { TextButton(onClick = { confirm = null; operate(r, false) }) { Text("确认生成") } },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } })
        }
        if (confirmRetry) {
            AlertDialog(onDismissRequest = { confirmRetry = false }, title = { Text("重试原日结？") },
                text = { Text("先查询原操作。仅在未查到且原预览完全一致时发送同一请求，不创建新操作 ID。") },
                confirmButton = { TextButton(onClick = { confirmRetry = false; operate(null, true) }) { Text("确认重试") } },
                dismissButton = { TextButton(onClick = { confirmRetry = false }) { Text("取消") } })
        }
    }
}
@Composable private fun V69ReadLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, modifier = Modifier.weight(1f))
        Text(value)
    }
}
