package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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

@Composable
internal fun DirectUnifiedReportScreen(cloud:CloudSyncManager,session:CloudSession,book:LedgerBook,
    scope:DirectBusinessV115.Scope,dataVersion:Int,exportEnabled:Boolean=false,personalOnly:Boolean=false) {
    key(scope,dataVersion,personalOnly) {
        val context=LocalContext.current;val coroutine=rememberCoroutineScope()
        var start by remember{mutableStateOf(LocalDate.parse(scope.day).minusDays(6).toString())}
        var end by remember{mutableStateOf(scope.day)}
        var custom by remember{mutableStateOf(false)}
        var busy by remember{mutableStateOf(false)}
        var issue by remember{mutableStateOf("")}
        var report by remember{mutableStateOf<DirectUnifiedReportV115.Report?>(null)}
        var funds by remember{mutableStateOf<DirectFundBalanceV115.Result?>(null)}
        var expanded by remember{mutableStateOf<String?>(null)}
        fun fresh(){check(BusinessDayClock.currentDay()==scope.day && cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey){"营业日或账本已切换"}}
        fun query() {
            if(busy)return
            report=null;funds=null;expanded=null;issue="";busy=true
            val a=start;val b=end
            coroutine.launch {
                try {
                    fresh()
                    require(ChronoUnit.DAYS.between(LocalDate.parse(a),LocalDate.parse(b)) in 0..30 && b<=scope.day)
                    val parsed=withContext(Dispatchers.IO){
                        DirectUnifiedReportV115.parse(scope,a,b,cloud.directBusinessV115Call(session,book,scope,
                            "/finance/unified-report",scope.body()+mapOf("start" to a,"end" to b)))
                    }
                    fresh();report=parsed
                } catch(e:CancellationException){throw e}
                catch(_:Exception){issue="统一报表无法核实，请刷新或缩短日期范围；不回退本机金额。"}
                finally{busy=false}
            }
        }
        fun amount(v:Long)=DirectBusinessV115FinanceForm.amount(v)
        fun ratio(v:Long?)=v?.let{java.math.BigDecimal.valueOf(it,3).stripTrailingZeros().toPlainString()+"% "}.orEmpty()
        fun preset(n:Long){start=LocalDate.parse(scope.day).minusDays(n-1).toString();end=scope.day;query()}
        LaunchedEffect(scope){query()}
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                OutlinedButton(enabled=!busy,onClick={preset(7)},modifier=Modifier.weight(1f)){Text("近7天")}
                OutlinedButton(enabled=!busy,onClick={preset(30)},modifier=Modifier.weight(1f)){Text("近30天")}
                TextButton(enabled=!busy,onClick={custom=!custom}){Text("自定义")}
            }
            if(custom){
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    OutlinedTextField(start,{start=it;report=null;funds=null},label={Text("开始日期")},singleLine=true,enabled=!busy,modifier=Modifier.weight(1f))
                    OutlinedTextField(end,{end=it;report=null;funds=null},label={Text("截至日期")},singleLine=true,enabled=!busy,modifier=Modifier.weight(1f))
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("$start ～ $end");TextButton(enabled=!busy,onClick={query()}){Text("刷新")}}
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(issue.isNotBlank())Text(issue,color=MaterialTheme.colorScheme.error)
            report?.let{r->
                Text("经营证据 "+r.operatingCount+"/"+r.days.size+" 天 · 实际分配 "+r.allocationCount+"/"+r.days.size+" 天 · 结算 "+r.cashCount+"/"+r.days.size+" 天",style=MaterialTheme.typography.labelSmall)
                Text("实时服务器金额与历史保存快照分别标注；缺失日期不按0计入。",style=MaterialTheme.typography.bodySmall)
                if(r.operatingCount!=r.days.size)Text("经营小计不完整",color=MaterialTheme.colorScheme.error)
                if(!personalOnly){
                    Text("已核实经营小计",style=MaterialTheme.typography.titleMedium)
                    Text("营业 "+amount(r.totals.getValue("revenue"))+"　共享 "+amount(r.totals.getValue("shared_revenue")))
                    Text("采购 "+amount(r.totals.getValue("purchase"))+"　开销 "+amount(r.totals.getValue("expense"))+"　利润 "+amount(r.totals.getValue("profit")))
                    Text("位置排行（来源分开）",style=MaterialTheme.typography.titleSmall)
                    r.locations.forEach{l->Text(l.label+"　"+amount(l.revenue)+"　"+l.days+"天　日均 "+amount(java.math.BigDecimal.valueOf(l.revenue).divide(java.math.BigDecimal.valueOf(l.days),0,java.math.RoundingMode.HALF_UP).longValueExact()))}
                    Text("位置名称为当前可核实名称；客流仅本机原生记录，不含共享来源客流。",style=MaterialTheme.typography.labelSmall)
                }
                HorizontalDivider()
                Text("个人实际利润分配",style=MaterialTheme.typography.titleSmall)
                if(r.allocations.isEmpty())Text("此范围无已核实分配记录")
                r.allocations.forEach{p->Text(p.name+"　"+amount(p.amount)+"　"+p.days+"天")}
                Text("实际分配不等于已发放利润。",style=MaterialTheme.typography.labelSmall)
                HorizontalDivider()
                Text(if(personalOnly)"每日实际分配" else "每日经营及资金结算明细",style=MaterialTheme.typography.titleSmall)
                r.days.asReversed().forEach{d->
                    val label=when(d.state){"CURRENT_SERVER"->"当日服务器";"COMMITTED_CASH"->"保存结算";"COMMITTED_PROFIT"->"保存分配";"PRE_CUTOVER"->"切换前";else->"缺少证据"}
                    TextButton(onClick={expanded=if(expanded==d.date)null else d.date},modifier=Modifier.fillMaxWidth()){
                        Text(d.date+"　"+label+(if(!personalOnly)d.totals?.let{"　"+amount(it.getValue("revenue"))}.orEmpty() else ""))
                    }
                    if(expanded==d.date){
                        if(!personalOnly){
                            d.locations.forEach{l->Text(l.label+"　"+amount(l.revenue))}
                            d.totals?.let{t->Text("日合计 "+amount(t.getValue("revenue"))+"　采购 "+amount(t.getValue("purchase"))+"　利润 "+amount(t.getValue("profit")))}
                        }
                        d.allocations?.forEach{p->Text("实际分配 "+p.name+"　"+ratio(p.ratio)+amount(p.amount))}?:Text("实际分配待核实")
                        if(!personalOnly)d.cash?.let{c->
                            Text("保存结算：营业 "+amount(c.revenue)+"　利润 "+amount(c.profit)+"　应转 "+amount(c.planned)+"　实转 "+amount(c.paid))
                            val names=c.people.associate{it.id to it.name}
                            c.people.forEach{p->Text(p.name+"　垫付 "+amount(Math.addExact(p.purchase,p.expense))+"　收款 "+amount(p.revenue)+"　轧差 "+amount(p.balance)+"　剩余 "+amount(p.remaining),style=MaterialTheme.typography.labelSmall)}
                            c.transfers.forEach{t->Text((names[t.from]?:t.from)+" → "+(names[t.to]?:t.to)+"　"+amount(t.amount)+" / 已转 "+amount(t.paid))}
                        }?:Text("未核实保存结算")
                    }
                }
                if(!personalOnly){
                    OutlinedButton(enabled=!busy,onClick={
                        busy=true;funds=null;issue=""
                        coroutine.launch{
                            try{fresh();val parsed=withContext(Dispatchers.IO){
                                DirectFundBalanceV115.parse(scope,r.start,r.end,cloud.directBusinessV115Call(session,book,scope,
                                    "/finance/fund-evidence",scope.body()+mapOf("start" to r.start,"end" to r.end)))
                            };fresh();funds=parsed}
                            catch(e:CancellationException){throw e}
                            catch(_:Exception){issue="累计余额证据未核实"}
                            finally{busy=false}
                        }
                    },modifier=Modifier.fillMaxWidth()){Text("单独核对截至日累计资金余额")}
                    funds?.let{f->
                        Text("独立读取的累计资金快照 · 不与报表小计相加",style=MaterialTheme.typography.labelSmall)
                        val names=f.days.flatMap{it.people.orEmpty()}.associate{it.id to it.name}+r.allocations.associate{it.id to it.name}
                        f.balances?.forEach{(id,v)->Text((names[id]?:id)+(if(id==f.center)" · 资金中心" else "")+"　"+amount(v))}
                            ?:Text("累计余额待核实："+f.reason.orEmpty(),color=MaterialTheme.colorScheme.error)
                        f.transferPlan?.let{p->Text("资金中心最少转账预览 "+p.transfers.size+" 笔　"+amount(p.total))}
                        if(exportEnabled && f.balances!=null) {
                            fun exportFunds(pdf:Boolean) {
                                if(busy)return
                                busy=true;issue=""
                                coroutine.launch{
                                    try{fresh();val file=withContext(Dispatchers.IO){
                                        val lines=DirectFundSnapshotExport.lines(f,names)
                                        val base="天鲜果业_累计资金快照_"+f.through
                                        if(pdf)ReportGenerator.createPdf(context,base,lines) else ReportGenerator.createPng(context,base,lines)
                                    };fresh();ReportGenerator.share(context,file)}
                                    catch(e:CancellationException){throw e}
                                    catch(_:Exception){issue="资金快照生成失败"}
                                    finally{busy=false}
                                }
                            }
                            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                OutlinedButton(enabled=!busy,onClick={exportFunds(true)},modifier=Modifier.weight(1f)){Text("余额 PDF")}
                                OutlinedButton(enabled=!busy,onClick={exportFunds(false)},modifier=Modifier.weight(1f)){Text("余额图片")}
                            }
                        }
                    }
                }
                if(exportEnabled && r.operatingCount>0){
                    fun export(pdf:Boolean){
                        if(busy)return
                        busy=true;issue=""
                        coroutine.launch{
                            try{fresh();val file=withContext(Dispatchers.IO){
                                val lines=DirectUnifiedReportExport.lines(r)
                                val name="天鲜果业_统一报表_"+r.start+"_"+r.end
                                if(pdf)ReportGenerator.createPdf(context,name,lines) else ReportGenerator.createPng(context,name,lines)
                            };fresh();ReportGenerator.share(context,file)}
                            catch(e:CancellationException){throw e}
                            catch(_:Exception){issue="报表生成失败"}
                            finally{busy=false}
                        }
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        Button(enabled=!busy,onClick={export(true)},modifier=Modifier.weight(1f)){Text("PDF 分享")}
                        OutlinedButton(enabled=!busy,onClick={export(false)},modifier=Modifier.weight(1f)){Text("图片分享")}
                    }
                }
            }
        }
    }
}
internal object DirectUnifiedReportExport {
    fun lines(r:DirectUnifiedReportV115.Report):List<ReportLine> = buildList {
        fun amount(v:Long)=DirectBusinessV115FinanceForm.amount(v)
        add(ReportLine("天鲜果业",ReportLineStyle.TITLE))
        add(ReportLine("统一经营及结算报表",ReportLineStyle.SUBTITLE))
        add(ReportLine(r.start+" ～ "+r.end,ReportLineStyle.MUTED))
        add(ReportLine("经营 "+r.operatingCount+"/"+r.days.size+" 天；实际分配 "+r.allocationCount+"/"+r.days.size+" 天；结算 "+r.cashCount+"/"+r.days.size+" 天",ReportLineStyle.WARNING))
        add(ReportLine("只含服务器已核实金额，缺失日期不计为0；累计余额另行核对",ReportLineStyle.MUTED))
        for((k,label) in listOf("revenue" to "营业额","own_revenue" to "本机营业","shared_revenue" to "共享营业","purchase" to "采购","expense" to "开销","profit" to "利润"))
            add(ReportLine(label,ReportLineStyle.NORMAL,amount(r.totals.getValue(k))))
        add(ReportLine("位置排行（来源分开）",ReportLineStyle.SECTION))
        r.locations.forEach{l->add(ReportLine(l.label+" · "+l.days+"天",ReportLineStyle.NORMAL,amount(l.revenue)))}
        add(ReportLine("实际利润分配（非已发放金额）",ReportLineStyle.SECTION))
        r.allocations.forEach{p->add(ReportLine(p.name+" · "+p.days+"天",ReportLineStyle.NORMAL,amount(p.amount)))}
        r.days.forEach{d->
            val label=when(d.state){"CURRENT_SERVER"->"当日服务器";"COMMITTED_CASH"->"保存结算";"COMMITTED_PROFIT"->"保存分配";"PRE_CUTOVER"->"切换前";else->"缺少证据"}
            add(ReportLine(d.date+" · "+label,ReportLineStyle.SECTION))
            d.locations.forEach{l->add(ReportLine(l.label,ReportLineStyle.NORMAL,amount(l.revenue)))}
            d.totals?.let{t->add(ReportLine("日合计营业 / 采购 / 利润",ReportLineStyle.NORMAL,listOf("revenue","purchase","profit").joinToString(" / "){amount(t.getValue(it))}))}
            d.allocations?.forEach{p->add(ReportLine("实际分配 "+p.name+" "+p.ratio?.let{java.math.BigDecimal.valueOf(it,3).stripTrailingZeros().toPlainString()+"%"}.orEmpty(),ReportLineStyle.NORMAL,amount(p.amount)))}
                ?:add(ReportLine("实际分配待核实",ReportLineStyle.WARNING))
            d.cash?.let{c->
                add(ReportLine("保存结算营业 / 利润",ReportLineStyle.NORMAL,amount(c.revenue)+" / "+amount(c.profit)))
                add(ReportLine("应转 / 实转",ReportLineStyle.NORMAL,amount(c.planned)+" / "+amount(c.paid)))
                val names=c.people.associate{it.id to it.name}
                c.people.forEach{p->
                    add(ReportLine(p.name+" · 垫付 / 收款",ReportLineStyle.NORMAL,amount(Math.addExact(p.purchase,p.expense))+" / "+amount(p.revenue)))
                    add(ReportLine("轧差 / 剩余",ReportLineStyle.NORMAL,amount(p.balance)+" / "+amount(p.remaining)))
                }
                c.transfers.forEach{t->add(ReportLine((names[t.from]?:t.from)+" → "+(names[t.to]?:t.to),ReportLineStyle.NORMAL,amount(t.amount)+" / "+amount(t.paid)))}
            }?:add(ReportLine("未核实保存结算",ReportLineStyle.MUTED))
        }
    }
}

/** Export only the independently parsed cumulative snapshot; never use
 * an operating period subtotal as a balance or a blocked state as zero. */
internal object DirectFundSnapshotExport {
    fun lines(f:DirectFundBalanceV115.Result,names:Map<String,String>):List<ReportLine> {
        val balances=requireNotNull(f.balances)
        val center=requireNotNull(f.center)
        require(center in balances)
        fun amount(v:Long)=DirectBusinessV115FinanceForm.amount(v)
        fun name(id:String)=names[id]?.takeIf{it.isNotBlank()} ?: "合伙人 "+id
        return buildList {
            add(ReportLine("天鲜果业",ReportLineStyle.TITLE))
            add(ReportLine("累计资金余额 · 服务器快照",ReportLineStyle.SUBTITLE))
            add(ReportLine("截至营业日 "+f.through,ReportLineStyle.MUTED))
            add(ReportLine("独立读取，非区间合计；其他离线设备可能有未上传数据",ReportLineStyle.WARNING))
            add(ReportLine("正数应收，负数应付；不构成转账确认",ReportLineStyle.MUTED))
            if(f.guardedCount>0)add(ReportLine("含受保护历史归档 "+f.guardedCount+" 天",ReportLineStyle.WARNING))
            if(f.openingDefaultRuleCount>0)add(ReportLine("切换前 "+f.openingDefaultRuleCount+" 天按当前默认规则估算",ReportLineStyle.WARNING))
            for((id,v) in balances.entries.sortedWith(compareBy({it.key==center},{it.key.toLong()})))
                add(ReportLine(name(id)+if(id==center)" · 资金中心" else "",ReportLineStyle.NORMAL,amount(v)))
            f.transferPlan?.let{p->
                add(ReportLine("资金中心转账预览（非实际付款）",ReportLineStyle.SECTION))
                p.transfers.forEach{t->add(ReportLine(name(t.from)+" → "+name(t.to),ReportLineStyle.NORMAL,amount(t.amount)))}
                add(ReportLine("预览合计 "+p.transfers.size+" 笔",ReportLineStyle.NORMAL,amount(p.total)))
            }
        }
    }
}
