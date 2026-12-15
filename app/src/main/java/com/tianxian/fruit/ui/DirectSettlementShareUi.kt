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
    fun fund(r:DirectFundBalanceV115.Result,start:String,names:Map<String,String>,selected:String?):List<ReportLine> = buildList {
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
        if(selected!=null) {
            add(ReportLine("每日资金证据",ReportLineStyle.SECTION))
            r.days.asReversed().forEach { d ->
                val person=d.people?.singleOrNull{it.id==selected}
                if(person==null)add(ReportLine(d.date+" · 未核实",ReportLineStyle.WARNING))
                else {
                    add(ReportLine(d.date+" · 当日剩余差额",ReportLineStyle.TOTAL,amount(person.residual)))
                    add(row("实际转出",person.dailySent));add(row("实际转入",person.dailyReceived))
                    add(row("独立结清转出",person.standaloneSent));add(row("独立结清转入",person.standaloneReceived))
                    if(person.cleared)add(ReportLine("存在归零断点",ReportLineStyle.MUTED))
                }
            }
            add(ReportLine("未核实的逐日累计余额未计算",ReportLineStyle.MUTED))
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
