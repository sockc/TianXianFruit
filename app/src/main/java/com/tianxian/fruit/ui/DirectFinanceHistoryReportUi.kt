package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.report.ReportGenerator
import com.tianxian.fruit.report.ReportLine
import com.tianxian.fruit.report.ReportLineStyle
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The same verified snapshot can be reviewed in settlement or exported in reports.
 * Deliberately not a batch settlement or a cumulative available-to-transfer balance.
 */
@Composable
internal fun DirectFinanceHistoryReportSection(
    cloud:CloudSyncManager,session:CloudSession,book:LedgerBook,scope:DirectBusinessV115.Scope,
    exportEnabled:Boolean=false
) {
    val context=LocalContext.current
    var report by remember(scope){mutableStateOf<DirectFinanceHistoryReport.Report?>(null)}
    var busy by remember(scope){mutableStateOf(false)}
    var issue by remember(scope){mutableStateOf("")}
    var start by remember(scope){mutableStateOf(LocalDate.parse(scope.day).minusDays(7).toString())}
    var end by remember(scope){mutableStateOf(LocalDate.parse(scope.day).minusDays(1).toString())}
    var custom by remember(scope){mutableStateOf(false)}
    var expanded by remember(scope){mutableStateOf<String?>(null)}
    val coroutine=rememberCoroutineScope()
    fun query(a:String,b:String) {
        if(busy)return
        busy=true;report=null;issue="";expanded=null
        coroutine.launch {
            try {
                val today=BusinessDayClock.currentDay();require(today==scope.day){"营业日已切换，请刷新"}
                val first=LocalDate.parse(a);val last=LocalDate.parse(b)
                require(first.toString()==a && last.toString()==b && last<LocalDate.parse(today) &&
                    ChronoUnit.DAYS.between(first,last) in 0L..30L){"仅查询过去1～31天，日期范围无效"}
                val result=withContext(Dispatchers.IO) {
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/history-report",scope.body()+mapOf("start" to a,"end" to b))
                    DirectFinanceHistoryReport.parse(scope,a,b,raw)
                }
                check(cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey && BusinessDayClock.currentDay()==today){"账本或营业日已切换"}
                report=result
            } catch(e:CancellationException){throw e}
            catch(e:Exception){issue=e.message ?: "历史记录未核实"}
            finally{busy=false}
        }
    }
    fun preset(count:Long) {
        start=LocalDate.parse(scope.day).minusDays(count).toString()
        end=LocalDate.parse(scope.day).minusDays(1).toString()
        query(start,end)
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled=!busy,onClick={preset(7)},modifier=Modifier.weight(1f)){Text("近7天")}
        OutlinedButton(enabled=!busy,onClick={preset(30)},modifier=Modifier.weight(1f)){Text("近30天")}
        TextButton(enabled=!busy,onClick={custom=!custom}){Text("自定义")}
    }
    if(custom) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(start,{start=it;report=null},label={Text("开始日期")},singleLine=true,enabled=!busy,modifier=Modifier.weight(1f))
            OutlinedTextField(end,{end=it;report=null},label={Text("结束日期")},singleLine=true,enabled=!busy,modifier=Modifier.weight(1f))
        }
        Text("格式 YYYY-MM-DD，最多31天，不含当天",style=MaterialTheme.typography.labelSmall)
        Button(enabled=!busy,onClick={query(start,end)},modifier=Modifier.fillMaxWidth()){Text("查询结算快照")}
    }
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(issue.isNotBlank())Text(issue,color=MaterialTheme.colorScheme.error)
    report?.let { r ->
        fun amount(v:Long)=DirectBusinessV115FinanceForm.amount(v)
        Text("已保存结算快照 ${r.saved}/${r.days.size} 天 · 只读",style=MaterialTheme.typography.titleSmall)
        Text("以下不是完整经营数据或当前可转账余额。",style=MaterialTheme.typography.bodySmall)
        if(!r.complete)Text("缺失或切换前日期不计为零。",color=MaterialTheme.colorScheme.error)
        Text("营业额 ${amount(r.totals.getValue("revenue"))}　采购 ${amount(r.totals.getValue("purchase"))}")
        Text("开销 ${amount(r.totals.getValue("expense"))}　利润 ${amount(r.totals.getValue("profit"))}")
        Text("应转 ${amount(r.totals.getValue("planned"))}　实转 ${amount(r.totals.getValue("paid"))}")
        val checkpoints=remember(r){DirectFinanceHistoryReport.checkpoints(r)}
        HorizontalDivider()
        Text("合伙人每日结算差额核对",style=MaterialTheme.typography.titleSmall)
        Text("仅核对每日快照和归零断点；未计独立累计结清及期初余额。",style=MaterialTheme.typography.labelSmall)
        r.partners.forEach { p ->
            val point=checkpoints.single { it.id==p.id }
            Text("${p.names.joinToString(" / ")} · 每日差额小计 ${amount(p.remaining)}")
            Text(if(point.dailyCarry!=null) "自 ${point.clearedOn} 归零断点起：${amount(point.dailyCarry)}（仅每日快照）"
                else "跨日累计待核实",style=MaterialTheme.typography.labelSmall)
        }
        HorizontalDivider()
        r.days.forEach { d ->
            if(d.state!="SAVED") {
                Text("${d.date}　"+if(d.state=="PRE_CUTOVER") "切换前历史" else "未保存结算单",style=MaterialTheme.typography.bodySmall)
            } else {
                TextButton(onClick={expanded=if(expanded==d.date)null else d.date},modifier=Modifier.fillMaxWidth()) {
                    Text("${d.date}　营业 ${amount(requireNotNull(d.revenue))}　${if(expanded==d.date)"收起" else "详情 ›"}")
                }
                if(expanded==d.date) {
                    Text("采购 ${amount(requireNotNull(d.purchase))}　开销 ${amount(requireNotNull(d.expense))}　利润 ${amount(requireNotNull(d.profit))}")
                    Text("应转 ${amount(requireNotNull(d.planned))}　实转 ${amount(requireNotNull(d.paid))}")
                    d.people.forEach { p ->
                        Text(p.name,style=MaterialTheme.typography.labelLarge)
                        Text("采购垫付 ${amount(p.purchase)}　开销垫付 ${amount(p.expense)}　收款 ${amount(p.revenue)}",style=MaterialTheme.typography.bodySmall)
                        Text("利润 ${amount(p.profit)}　实转出 ${amount(p.sent)}　实转入 ${amount(p.received)}　剩余 ${amount(p.remaining)}",style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if(exportEnabled) {
            fun export(pdf:Boolean) {
                if(busy || r.saved==0)return
                busy=true;issue=""
                coroutine.launch {
                    try {
                        check(cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey &&
                            BusinessDayClock.currentDay()==scope.day){"账本或营业日已切换，请重新查询"}
                        val file=withContext(Dispatchers.IO) {
                            val lines=DirectFinanceSnapshotExport.lines(r)
                            val base="天鲜果业_结算快照_${r.days.first().date}_${r.days.last().date}"
                            if(pdf) ReportGenerator.createPdf(context,base,lines)
                            else ReportGenerator.createPng(context,base,lines)
                        }
                        check(cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey &&
                            BusinessDayClock.currentDay()==scope.day){"账本或营业日已切换"}
                        ReportGenerator.share(context,file)
                    } catch(e:CancellationException){throw e}
                    catch(e:Exception){issue=e.message ?: "报表生成失败"}
                    finally{busy=false}
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Button(enabled=!busy && r.saved>0,onClick={export(true)},modifier=Modifier.weight(1f)){Text("PDF 分享")}
                OutlinedButton(enabled=!busy && r.saved>0,onClick={export(false)},modifier=Modifier.weight(1f)){Text("图片分享")}
            }
        }
        TextButton(enabled=!busy,onClick={report=null}){Text("收起")}
    }
}

/** No recomputation from local ledger or current grants. Exact parsed report only. */
internal object DirectFinanceSnapshotExport {
    fun lines(r:DirectFinanceHistoryReport.Report):List<ReportLine> {
        require(r.days.isNotEmpty() && r.saved>0)
        fun amount(v:Long)=DirectBusinessV115FinanceForm.amount(v)
        return buildList {
            add(ReportLine("天鲜果业",ReportLineStyle.TITLE))
            add(ReportLine("已保存资金结算快照",ReportLineStyle.SUBTITLE))
            add(ReportLine("${r.days.first().date} ～ ${r.days.last().date}",ReportLineStyle.MUTED))
            add(ReportLine("仅已核实每日结算，不是完整经营报表或当前可转账余额",ReportLineStyle.WARNING))
            add(ReportLine("已保存 ${r.saved}/${r.days.size} 天；切换前和未保存日期不按零计入",ReportLineStyle.MUTED))
            add(ReportLine("快照小计",ReportLineStyle.SECTION))
            for((key,label) in listOf("revenue" to "营业额","purchase" to "采购","expense" to "开销",
                "profit" to "利润","planned" to "应转金额","paid" to "实际已转金额"))
                add(ReportLine(label,ReportLineStyle.NORMAL,amount(r.totals.getValue(key))))
            for(d in r.days) {
                add(ReportLine(d.date,ReportLineStyle.SECTION))
                if(d.state!="SAVED") {
                    add(ReportLine(if(d.state=="PRE_CUTOVER")"切换前历史" else "未保存结算单",ReportLineStyle.WARNING))
                    continue
                }
                add(ReportLine("营业额 / 采购",ReportLineStyle.NORMAL,"${amount(requireNotNull(d.revenue))} / ${amount(requireNotNull(d.purchase))}"))
                add(ReportLine("开销 / 利润",ReportLineStyle.NORMAL,"${amount(requireNotNull(d.expense))} / ${amount(requireNotNull(d.profit))}"))
                add(ReportLine("应转 / 实转",ReportLineStyle.NORMAL,"${amount(requireNotNull(d.planned))} / ${amount(requireNotNull(d.paid))}"))
                d.people.forEach { p ->
                    add(ReportLine("${p.name} · ${p.id}",ReportLineStyle.NORMAL))
                    add(ReportLine("垫付采购 / 开销",ReportLineStyle.NORMAL,"${amount(p.purchase)} / ${amount(p.expense)}"))
                    add(ReportLine("收款 / 利润",ReportLineStyle.NORMAL,"${amount(p.revenue)} / ${amount(p.profit)}"))
                    add(ReportLine("实转出 / 实转入",ReportLineStyle.NORMAL,"${amount(p.sent)} / ${amount(p.received)}"))
                    add(ReportLine("每日快照差额",ReportLineStyle.NORMAL,amount(p.remaining)))
                }
            }
        }
    }
}
