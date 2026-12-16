package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.BigInteger
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One date range, two read-only evidence sources. Never replay or synthesize
 * a native settlement from these display rows. */
@Composable
internal fun DirectSettlementRecordsSection(cloud:CloudSyncManager,session:CloudSession,book:LedgerBook,
    scope:DirectBusinessV115.Scope,start:String,end:String,request:Int,dataVersion:Int,allowCheck:Boolean,
    onEffectiveDay:(String)->Unit,displayCache:DirectSettlementDisplayCache?=null,onUndo:(DirectCutoffHistoryV115.UndoCheck)->Unit) {
    key(scope,start,end,request,dataVersion) {
        var report by remember { mutableStateOf<DirectUnifiedReportV115.Report?>(null) }
        var cutoffs by remember { mutableStateOf<List<DirectCutoffHistoryV115.Entry>?>(null) }
        var dailyBusy by remember { mutableStateOf(true) }
        var cutoffBusy by remember { mutableStateOf(true) }
        var showUnpaid by remember { mutableStateOf(false) }
        var target by remember { mutableStateOf<DirectCutoffHistoryV115.Entry?>(null) }
        val latestEffectiveDay by rememberUpdatedState(onEffectiveDay)
        LaunchedEffect(Unit) {
            try {
                val verified=withContext(Dispatchers.IO){
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/unified-report",
                        scope.body()+mapOf("start" to start,"end" to end))
                    DirectUnifiedReportV115.parse(scope,start,end,raw)
                }
                check(cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey && BusinessDayClock.currentDay()==scope.day)
                report=verified
                verified.effectiveDay?.let(latestEffectiveDay)
            } catch(e:CancellationException){throw e}
            catch(_:Exception){report=null}
            finally{dailyBusy=false}
        }
        LaunchedEffect(Unit) {
            try {
                val verified=withContext(Dispatchers.IO){
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/cutoff/history",
                        scope.body()+mapOf("start" to start,"end" to end))
                    DirectCutoffHistoryV115.parse(scope,start,end,raw)
                }
                check(cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey && BusinessDayClock.currentDay()==scope.day)
                cutoffs=verified
            } catch(e:CancellationException){throw e}
            catch(_:Exception){cutoffs=null}
            finally{cutoffBusy=false}
        }
        if(dailyBusy || cutoffBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
        val view=remember(report,cutoffs){runCatching{DirectSettlementRecordsV115.build(start,end,report,cutoffs)}.getOrNull()}
        LaunchedEffect(view,dailyBusy,cutoffBusy) {
            if(!dailyBusy && !cutoffBusy && report!=null && cutoffs!=null && view!=null)
                displayCache?.saveHistory(scope,start,end,view)
        }
        if((dailyBusy || cutoffBusy) && report==null && cutoffs==null) {
            displayCache?.history(scope,start,end)?.let { cached ->
                Text("上次核实实转小计 ${settlementRecordAmount(cached.total)} · 仅供查看",style=MaterialTheme.typography.bodySmall,color=Color.Gray)
            }
        }
        if(view==null) {
            Text("结算证据不一致，请刷新后核对。",color=MaterialTheme.colorScheme.error)
        } else {
            val total=view.actualTotal
            val complete=view.savedDays==view.requested && view.cutoffRead
            val dailyLabel=when{
                dailyBusy->"正在核对日结快照"
                view.savedDays==null->"日结快照核对失败，请刷新"
                else->"已核实日结快照 ${view.savedDays}/${view.requested} 天"
            }
            val cutoffLabel=when{
                cutoffBusy->"正在核对累计结清记录"
                !view.cutoffRead->"累计结清记录核对失败，请刷新"
                else->"累计结清记录已核实（新版）"
            }
            Text(dailyLabel,style=MaterialTheme.typography.labelMedium,
                color=if(!dailyBusy && report==null)MaterialTheme.colorScheme.error else Color.Gray)
            Text(cutoffLabel,style=MaterialTheme.typography.labelMedium,
                color=if(!cutoffBusy && cutoffs==null)MaterialTheme.colorScheme.error else Color.Gray)
            if((view.preCutoverDays ?: 0)>0)
                Text("切换前 ${view.preCutoverDays} 天请在本机结算记录查看，不并入新版小计。",style=MaterialTheme.typography.labelSmall)
            if(!complete)Text("缺失证据不按零计入；下方仅为已核实记录。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                SettlementRecordStat("记录次数",if(total==null)"--" else "${view.actualRecords.size}次",Color(0xFFF3ECFF),Modifier.weight(1f))
                SettlementRecordStat("已结清",if(total==null)"--" else "${view.fullySettled}次",Color(0xFFE9F8F0),Modifier.weight(1f))
                SettlementRecordStat("实转小计",total?.let(::settlementRecordAmount)?:"--",Color(0xFFFFF3E3),Modifier.weight(1.3f))
            }
            Text("日结与累计结清分别核对；非同一事务快照，实转金额仅为账本确认记录，不代表银行流水。",
                style=MaterialTheme.typography.labelSmall,color=Color.Gray)
            if(total!=null && (view.partial>0 || view.undone>0))
                Text("部分结算 ${view.partial} 条 · 已撤销 ${view.undone} 条",style=MaterialTheme.typography.labelMedium)
            if(total!=null && view.actualRecords.isEmpty() && !dailyBusy && !cutoffBusy)
                Text("已核实范围内暂无实转或撤销记录",style=MaterialTheme.typography.bodySmall)
            if(view.unpaid>0)TextButton(onClick={showUnpaid=!showUnpaid}){
                Text(if(showUnpaid)"收起无实转日结单" else "查看无实转日结单（${view.unpaid}）")
            }
            if(!dailyBusy && !cutoffBusy && report!=null && cutoffs!=null) {
                DirectSettlementShareButtons(scope,cloud,allowCheck && target==null,"天鲜果业_结算记录_$end") {
                    DirectSettlementShareLines.records(start,end,view)
                }
            }
            val savedCash=remember(report){report?.days.orEmpty().associate{it.date to it.cash}}
            view.records.filter{showUnpaid || it.status!=DirectSettlementRecordsV115.Status.UNPAID}.forEach{row->
                key(row.id) {
                    SettlementRecordCard(row,scope,allowCheck,if(row.cutoff==null)savedCash[row.date] else null){target=it}
                }
            }
        }
        target?.let{entry->
            DirectCutoffUndoDialog(cloud,session,book,scope,entry,allowCheck,
                onDismiss={target=null},onUndo={proof->target=null;onUndo(proof)})
        }
    }
}

private fun settlementRecordAmount(v:BigInteger)=BigDecimal(v,2).stripTrailingZeros().toPlainString()
private fun settlementRecordAmount(v:Long)=settlementRecordAmount(BigInteger.valueOf(v))
private fun settlementRecordTime(v:Long):String=runCatching{
    Instant.ofEpochMilli(v).atZone(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
}.getOrDefault("未核实")

@Composable
private fun SettlementRecordStat(label:String,value:String,color:Color,modifier:Modifier) {
    Card(modifier,colors=CardDefaults.cardColors(containerColor=color,contentColor=Color(0xFF25322D))) {
        Column(Modifier.padding(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(label,style=MaterialTheme.typography.labelSmall)
            Text(value,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun SettlementRecordCard(row:DirectSettlementRecordsV115.Record,scope:DirectBusinessV115.Scope,
    allowCheck:Boolean,cash:DirectUnifiedReportV115.Cash?,onUndo:(DirectCutoffHistoryV115.Entry)->Unit) {
    var showDetail by remember { mutableStateOf(false) }
    val status=when(row.status){
        DirectSettlementRecordsV115.Status.FULL->"已结清"
        DirectSettlementRecordsV115.Status.PARTIAL->"部分结算"
        DirectSettlementRecordsV115.Status.UNPAID->if(row.planned==0L)"无需转账" else "未结算"
        DirectSettlementRecordsV115.Status.UNDONE->"已撤销"
    }
    val color=when(row.status){
        DirectSettlementRecordsV115.Status.FULL->Color(0xFF16834B)
        DirectSettlementRecordsV115.Status.PARTIAL->Color(0xFFAD6800)
        else->Color.Gray
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(row.date,modifier=Modifier.weight(1f),fontWeight=FontWeight.Bold)
                Text(status,fontWeight=FontWeight.Bold,color=color)
            }
            Text(if(row.cutoff==null)"当日结算" else "累计结清 · ${row.start} ～ ${row.date} · ${row.businessDays}个营业日",
                style=MaterialTheme.typography.bodySmall)
            if(row.status==DirectSettlementRecordsV115.Status.UNDONE)DirectSettlementSummaryRow("原结清金额",settlementRecordAmount(row.planned),true)
            else {
                DirectSettlementSummaryRow("应转金额",settlementRecordAmount(row.planned))
                DirectSettlementSummaryRow("已确认实转",settlementRecordAmount(row.paid),true)
            }
            val confirmedAt=row.confirmedAt
            if(confirmedAt!=null)Text("确认时间 "+settlementRecordTime(confirmedAt),style=MaterialTheme.typography.labelSmall)
            else if(row.paid>0)Text("确认时间未核实",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
            if(row.transfers.isNotEmpty()) HorizontalDivider()
            row.transfers.forEach{t->
                val value=when{
                    row.status==DirectSettlementRecordsV115.Status.UNDONE->settlementRecordAmount(t.planned)+"（已撤销）"
                    t.paid==t.planned->settlementRecordAmount(t.paid)
                    else->settlementRecordAmount(t.paid)+" / "+settlementRecordAmount(t.planned)
                }
                DirectSettlementSummaryRow(t.from+" → "+t.to,value)
                if(row.cutoff==null && t.paid>0 && t.confirmedAt!=null)Text(settlementRecordTime(t.confirmedAt),style=MaterialTheme.typography.labelSmall,color=Color.Gray)
            }
            if(cash!=null) {
                TextButton(onClick={showDetail=!showDetail}){Text(if(showDetail)"收起日结明细" else "查看日结明细")}
                if(showDetail) {
                    DirectSettlementSummaryRow("营业额",settlementRecordAmount(cash.revenue))
                    DirectSettlementSummaryRow("采购",settlementRecordAmount(cash.purchase))
                    DirectSettlementSummaryRow("开销",settlementRecordAmount(cash.expense))
                    DirectSettlementSummaryRow("利润",settlementRecordAmount(cash.profit),true)
                    cash.people.forEach{p->
                        HorizontalDivider()
                        Text(p.name,fontWeight=FontWeight.Bold)
                        DirectSettlementSummaryRow("采购垫付",settlementRecordAmount(p.purchase))
                        DirectSettlementSummaryRow("开销垫付",settlementRecordAmount(p.expense))
                        DirectSettlementSummaryRow("收款",settlementRecordAmount(p.revenue))
                        DirectSettlementSummaryRow("利润分配",settlementRecordAmount(p.share))
                        DirectSettlementSummaryRow("日结差额",settlementRecordAmount(p.balance))
                        DirectSettlementSummaryRow("实转出",settlementRecordAmount(cash.transfers.filter{it.from==p.id}.sumOf{it.paid}))
                        DirectSettlementSummaryRow("实转入",settlementRecordAmount(cash.transfers.filter{it.to==p.id}.sumOf{it.paid}))
                        DirectSettlementSummaryRow("该日剩余",settlementRecordAmount(p.remaining),true)
                    }
                    Text("仅保存的当日结算快照，非截至该日累计未结余额。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                }
            }
            row.cutoff?.let{e->
                if(!e.undone && e.date==scope.day)OutlinedButton(enabled=allowCheck,onClick={onUndo(e)},
                    modifier=Modifier.fillMaxWidth()){Text("撤销本次结清")}
                else if(!e.undone)Text("跨营业日记录只读",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
            }
        }
    }
}

