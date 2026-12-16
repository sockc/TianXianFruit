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
import java.math.BigDecimal

/** Presentation of verified evidence only. No database, controller or write proof. */
internal object DirectSettlementShareLines {
    private fun amount(v:Long)=BigDecimal.valueOf(v,2).stripTrailingZeros().toPlainString()
    private fun row(label:String,value:Long)=ReportLine(label,ReportLineStyle.NORMAL,amount(value))
    private fun heading(title:String,date:String)=listOf(
        ReportLine("天鲜果业",ReportLineStyle.TITLE),
        ReportLine(title,ReportLineStyle.SUBTITLE),
        ReportLine(date,ReportLineStyle.MUTED))
    private fun MutableList<ReportLine>.cashRows(rows:List<DirectBusinessV115Finance.CashRow>) {
        add(ReportLine("个人资金构成 · 原当日轧差",ReportLineStyle.SECTION))
        if(rows.isEmpty())add(ReportLine("个人明细未核实，不按零计入",ReportLineStyle.WARNING))
        rows.forEach { r ->
            add(ReportLine(r.name,ReportLineStyle.TOTAL,amount(r.balance)))
            add(row("采购垫付",r.purchasePaid));add(row("费用垫付",r.expensePaid))
            add(row("营业收款",r.revenueReceived));add(row("利润 / 亏损分担",r.profitShare))
            add(row("最终应留",r.shouldKeep))
        }
    }
    private fun MutableList<ReportLine>.transfers(rows:List<DirectBusinessV115Finance.Transfer>,saved:Boolean) {
        add(ReportLine("最少转账方案",ReportLineStyle.SECTION))
        if(rows.isEmpty())add(ReportLine("原方案无需转账",ReportLineStyle.MUTED))
        rows.forEach { t ->
            add(ReportLine(t.fromName+" → "+t.toName,ReportLineStyle.TOTAL,amount(t.amount)))
            if(saved) {add(row("实际已转",t.paid));add(row("原方案剩余",Math.subtractExact(t.amount,t.paid)))}
        }
    }
    fun preview(p:DirectBusinessV115Finance.Preview):List<ReportLine> {
        require(p.kind=="cash" && p.value.unresolved.isEmpty())
        return buildList {
            addAll(heading("当日结算预览",p.scope.day))
            add(ReportLine("未保存结算单 · 不是实际转账凭证",ReportLineStyle.WARNING))
            add(row("营业额",p.value.revenue));add(row("采购",p.value.purchase))
            add(row("费用",p.value.expense));add(row("利润",p.value.profit))
            p.cashCenterName?.let{add(ReportLine("资金中心："+it))}
            cashRows(p.cashRows);transfers(p.transfers,false)
        }
    }
    fun saved(p:DirectBusinessV115Finance.Payment,purchase:Long?,expense:Long?,
        rows:List<DirectBusinessV115Finance.CashRow>):List<ReportLine> = buildList {
        require(!p.value.stale)
        addAll(heading("当日结算分享",p.scope.day))
        add(ReportLine(when(p.value.status){1L->"已结清";2L->"部分结算";else->"未结算"},ReportLineStyle.MUTED))
        add(row("营业额",p.revenue));add(row("利润",p.profit))
        if(purchase!=null && expense!=null) {add(row("采购",purchase));add(row("费用",expense))}
        else add(ReportLine("采购和费用待本机同步核对，不按零计入",ReportLineStyle.WARNING))
        if(p.value.cutoffActive) add(ReportLine("存在累计结清；下列为原方案，不代表当前待转金额",ReportLineStyle.WARNING))
        cashRows(rows);transfers(p.transfers,true)
    }
    fun fund(r:DirectFundBalanceV115.Result,start:String,names:Map<String,String>,selected:String?,report:DirectUnifiedReportV115.Report?=null):List<ReportLine> = buildList {
        val balances=requireNotNull(r.balances) { "累计余额待核实" }
        require(selected==null || selected in balances)
        addAll(heading("资金余额分享","截至 "+r.through))
        add(ReportLine("服务端已接收版本快照 · 非实际转账授权",ReportLineStyle.WARNING))
        add(ReportLine("明细筛选 "+start+" ～ "+r.through+"；累计余额不是期间加总",ReportLineStyle.MUTED))
        fun name(id:String)=names[id] ?: "合伙人 "+id
        r.center?.let{add(ReportLine("资金中心："+name(it)))}
        add(ReportLine("累计资金余额",ReportLineStyle.SECTION))
        balances.entries.sortedBy{it.key.toLong()}.filter{selected==null || it.key==selected}.forEach{(id,v)->
            add(ReportLine(name(id),ReportLineStyle.TOTAL,amount(v)))
        }
        add(ReportLine("正数应收，负数应付",ReportLineStyle.MUTED))
        val op=runCatching{DirectFundPeriodV115.operating(r,report)}.getOrNull()
        val actual=runCatching{DirectFundPeriodV115.transfers(r)}.getOrNull()
        fun optional(label:String,value:Long?) { add(ReportLine(label,ReportLineStyle.NORMAL,value?.let(::amount) ?: "—")) }
        add(ReportLine("期间统计 · 已核实小计",ReportLineStyle.SECTION))
        if(selected==null) {
            optional("采购金额",op?.purchase);optional("营业额",op?.revenue);optional("利润",op?.profit)
            optional("已执行资金结算",actual?.amount)
            add(ReportLine("经营 ${op?.covered ?: 0}/${r.days.size} 天 · 实转 ${actual?.covered ?: 0}/${r.days.size} 天",ReportLineStyle.MUTED))
            DirectFundPeriodV115.centerPending(r)?.let { c ->
                add(ReportLine("中心待收",ReportLineStyle.NORMAL,BigDecimal(c.receivable,2).stripTrailingZeros().toPlainString()))
                add(ReportLine("中心待付",ReportLineStyle.NORMAL,BigDecimal(c.payable,2).stripTrailingZeros().toPlainString()))
            }
        } else {
            val p=runCatching{DirectFundPeriodV115.personal(r,report,selected)}.getOrNull()
            optional("期间个人采购",p?.purchase);optional("期间费用垫付",p?.expense)
            optional("期间营业收款",p?.revenue);optional("期间个人利润/亏损",p?.profit)
            optional("期间个人经营资金差",p?.operatingBalance);optional("期间已执行转账",p?.executed)
            add(ReportLine("个人经营 ${p?.operatingDays ?: 0}/${r.days.size} 天 · 实转 ${p?.transferDays ?: 0}/${r.days.size} 天",ReportLineStyle.MUTED))
            if((p?.defaultRuleDays ?: 0)>0)add(ReportLine("含当前默认利润规则预览，非已保存分配",ReportLineStyle.WARNING))
            val w=r.displayHistory?.windows?.get(selected)
            if(w!=null) {
                add(ReportLine("未结时间范围："+(w.rangeStart?.let{"$it ～ ${r.through}"} ?: "无未结范围")))
                add(ReportLine("涉及营业日：${w.businessDays} 天"))
                add(ReportLine("最近归零/核对断点："+(w.lastCheckpoint ?: "—")))
                optional("累计已执行转账",w.executedSinceCheckpoint)
            }
        }
        add(ReportLine("缺失证据不按零计入；期间统计不是累计余额。",ReportLineStyle.WARNING))
        if(selected!=null) {
            add(ReportLine("每日资金证据",ReportLineStyle.SECTION))
            DirectFundBalanceV115.displayDays(r).asReversed().forEach { d ->
                val person=d.people?.singleOrNull{it.id==selected}
                if(person==null)add(ReportLine(d.date+" · 未核实",ReportLineStyle.WARNING))
                else {
                    add(ReportLine(d.date+" · 当日剩余差额",ReportLineStyle.TOTAL,amount(person.residual)))
                    add(row("实际转出",person.dailySent));add(row("实际转入",person.dailyReceived))
                    add(row("独立结清转出",person.standaloneSent));add(row("独立结清转入",person.standaloneReceived))
                    val point=DirectFundAsOfV115.sameSnapshot(r,d.date) ?: if(d.date==r.through)DirectFundAsOfV115.endpoint(r) else null
                    optional("截至当日累计未结",point?.balances?.get(selected))
                    if(person.cleared)add(ReportLine("存在归零断点",ReportLineStyle.MUTED))
                }
            }
            add(ReportLine("未核实的逐日累计余额未计算",ReportLineStyle.MUTED))
        }
    }
    fun records(start:String,end:String,view:DirectSettlementRecordsV115.View):List<ReportLine> = buildList {
        require(view.savedDays!=null && view.cutoffRead)
        addAll(heading("结算记录分享","$start ～ $end"))
        add(ReportLine("已核实日结 ${view.savedDays}/${view.requested} 天；累计结清已核实（新版）",ReportLineStyle.MUTED))
        if(view.savedDays!=view.requested)add(ReportLine("仅核实小计，缺失及切换前证据不按零计入",ReportLineStyle.WARNING))
        add(ReportLine("两类证据分别读取，非同一事务快照；非银行流水",ReportLineStyle.WARNING))
        add(ReportLine("实转小计",ReportLineStyle.TOTAL,BigDecimal(requireNotNull(view.actualTotal),2).stripTrailingZeros().toPlainString()))
        view.actualRecords.forEach { r ->
            val status=when(r.status){
                DirectSettlementRecordsV115.Status.FULL->"已结清"
                DirectSettlementRecordsV115.Status.PARTIAL->"部分结算"
                DirectSettlementRecordsV115.Status.UNDONE->"已撤销"
                DirectSettlementRecordsV115.Status.UNPAID->"未结算"
            }
            add(ReportLine(r.date+" · "+(if(r.cutoff==null)"当日结算" else "累计结清")+" · "+status,ReportLineStyle.SECTION))
            if(r.cutoff!=null)add(ReportLine("范围 ${r.start} ～ ${r.date} · ${r.businessDays} 天"))
            r.transfers.forEach { t ->
                add(ReportLine(t.from+" → "+t.to,ReportLineStyle.NORMAL,
                    if(r.status==DirectSettlementRecordsV115.Status.UNDONE)amount(t.planned)+"（已撤销）" else amount(t.paid)+" / "+amount(t.planned)))
            }
        }
    }
}

/** User explicitly shares the displayed snapshot. Export never refreshes or
 * invalidates a one-shot finance proof and never switches account scope. */
@Composable
internal fun DirectSettlementShareButtons(scope:DirectBusinessV115.Scope,cloud:CloudSyncManager,
    enabled:Boolean,baseName:String,lines:()->List<ReportLine>) {
    val context=LocalContext.current
    val coroutine=rememberCoroutineScope()
    var busy by remember(scope){mutableStateOf(false)}
    var issue by remember(scope){mutableStateOf("")}
    fun share(image:Boolean) {
        if(!enabled || busy)return
        val operating=BusinessDayClock.currentDay()
        fun checkScope() {
            check(cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey &&
                BusinessDayClock.currentDay()==operating) { "账本或营业日已切换" }
        }
        busy=true;issue=""
        coroutine.launch {
            try {
                checkScope()
                val snapshot=lines()
                if(image) {
                    val file=withContext(Dispatchers.IO){ReportGenerator.createPng(context,baseName,snapshot)}
                    checkScope()
                    ReportGenerator.share(context,file)
                } else {
                    checkScope()
                    ReportGenerator.shareText(context,snapshot.filter{it.style!=ReportLineStyle.SPACER}
                        .joinToString("\n"){listOf(it.text,it.rightText).filter{v->v.isNotBlank()}.joinToString("  ")},"分享结算")
                }
            } catch(e:CancellationException){throw e}
            catch(_:Exception){issue="分享失败，请刷新并重新核对。"}
            finally{busy=false}
        }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled=enabled && !busy,onClick={share(true)},modifier=Modifier.weight(1f)){Text("分享图片")}
        OutlinedButton(enabled=enabled && !busy,onClick={share(false)},modifier=Modifier.weight(1f)){Text("分享文本")}
    }
    if(issue.isNotBlank())Text(issue,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
}
