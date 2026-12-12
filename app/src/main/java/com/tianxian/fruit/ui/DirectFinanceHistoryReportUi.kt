package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Saved history subtotal only. No batch settlement or local write entry. */
@Composable
internal fun DirectFinanceHistoryReportSection(cloud:CloudSyncManager,session:CloudSession,book:LedgerBook,scope:DirectBusinessV115.Scope) {
    var report by remember(scope){mutableStateOf<DirectFinanceHistoryReport.Report?>(null)}
    var busy by remember(scope){mutableStateOf(false)}
    var issue by remember(scope){mutableStateOf("")}
    val coroutine=rememberCoroutineScope()
    fun query(count:Long) {
        if(busy)return
        busy=true;report=null;issue=""
        coroutine.launch {
            try {
                val today=BusinessDayClock.currentDay();require(today==scope.day){"营业日已切换，请刷新"}
                val end=LocalDate.parse(today).minusDays(1).toString();val start=LocalDate.parse(today).minusDays(count).toString()
                val result=withContext(Dispatchers.IO) {
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/history-report",scope.body()+mapOf("start" to start,"end" to end))
                    DirectFinanceHistoryReport.parse(scope,start,end,raw)
                }
                check(cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey && BusinessDayClock.currentDay()==today){"账本或营业日已切换"}
                report=result
            } catch(e:CancellationException){throw e}
            catch(e:Exception){issue=e.message ?: "历史记录未核实"}
            finally{busy=false}
        }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled=!busy,onClick={query(7)},modifier=Modifier.weight(1f)){Text("近7天结算快照")}
        OutlinedButton(enabled=!busy,onClick={query(30)},modifier=Modifier.weight(1f)){Text("近30天")}
    }
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(issue.isNotBlank())Text(issue,color=MaterialTheme.colorScheme.error)
    report?.let { r ->
        fun amount(v:Long)=DirectBusinessV115FinanceForm.amount(v)
        Text("已保存结算快照 ${r.saved}/${r.days.size} 天 · 只读",style=MaterialTheme.typography.titleSmall)
        Text("快照小计，不代表完整经营数据或当前可转账余额。",style=MaterialTheme.typography.bodySmall)
        if(!r.complete)Text("部分日期未核实，不按零金额计入。",color=MaterialTheme.colorScheme.error)
        Text("营业额 ${amount(r.totals.getValue("revenue"))}　利润 ${amount(r.totals.getValue("profit"))}")
        Text("应转 ${amount(r.totals.getValue("planned"))}　已转 ${amount(r.totals.getValue("paid"))}")
        r.partners.forEach { p ->Text("${p.names.joinToString(" / ")} · 快照剩余 ${amount(p.remaining)}") }
        r.days.forEach{d->Text("${d.date}　"+when(d.state){"SAVED"->"营业 ${amount(requireNotNull(d.revenue))}";"PRE_CUTOVER"->"切换前历史";else->"未保存结算单"},style=MaterialTheme.typography.bodySmall)}
        TextButton(onClick={report=null}){Text("收起")}
    }
}
