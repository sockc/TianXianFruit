package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.data.AppDatabase
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Read-only server snapshot. The native balance screen and its writers are
 * deliberately not mounted in DIRECT mode. */
@Composable
internal fun DirectFundBalancePanel(cloud: CloudSyncManager, book: LedgerBook, db: AppDatabase, dataVersion: Int, onChanged:()->Unit, historyOnly:Boolean=false, displayCache:DirectSettlementDisplayCache?=null) {
    val session=cloud.session()
    val identity=session?.let(::sharedBusinessSessionKey)
    if(session==null || identity==null || !book.cloudEnabled || book.cloudBookId.isBlank() || book.permission!="OWNER") {
        Text("资金余额需要账本所有者登录。",modifier=Modifier.padding(12.dp));return
    }
    var today by remember(identity,book.id) { mutableStateOf(BusinessDayClock.currentDay()) }
    LaunchedEffect(identity,book.id) {
        while(true) { kotlinx.coroutines.delay(1000);today=BusinessDayClock.currentDay() }
    }
    key(identity,book.id,book.cloudBookId,today,historyOnly) {
        val scope=remember { DirectBusinessV115.Scope(identity,book.cloudBookId,today,cloud.sharedBusinessResetDeviceId(session)) }
        var start by remember { mutableStateOf(if(historyOnly)LocalDate.parse(today).withDayOfMonth(1).toString() else LocalDate.parse(today).minusDays(6).toString()) }
        var end by remember { mutableStateOf(today) }
        var custom by remember { mutableStateOf(false) }
        var dateFilter by remember { mutableStateOf(if(historyOnly)DirectFundDateRange.Filter.THIS_MONTH else DirectFundDateRange.Filter.LAST_7) }
        var filterRange by remember { mutableStateOf(DirectFundDateRange.Range(start,end)) }
        var knownEffective by remember { mutableStateOf<String?>(null) }
        var knownFirstActivity by remember { mutableStateOf<String?>(null) }
        var expandedDays by remember { mutableStateOf(setOf<String>()) }
        var draftStart by remember { mutableStateOf(start) }
        var draftEnd by remember { mutableStateOf(end) }
        var request by remember { mutableStateOf(0) }
        val latestDataVersion by rememberUpdatedState(dataVersion)
        var readGeneration by remember { mutableStateOf(dataVersion) }
        val freshGeneration=readGeneration==dataVersion
        var result by remember { mutableStateOf<DirectFundBalanceV115.Result?>(null) }
        var verifiedGeneration by remember { mutableStateOf<Pair<Int,Int>?>(null) }
        var names by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
        var selected by remember { mutableStateOf<String?>(null) }
        var showPlan by remember { mutableStateOf(false) }
        var cutoffFocus by remember { mutableStateOf<String?>(null) }
        var cutoffStatus by remember { mutableStateOf<DirectFundBalanceV115.CutoffCheck?>(null) }
        var cutoffIssue by remember { mutableStateOf("") }
        var cutoffBusy by remember { mutableStateOf(false) }
        val controller=remember(scope){cloud.directBusinessV115Finance(session,book)}
        val coroutine=rememberCoroutineScope()
        val latestChanged by rememberUpdatedState(onChanged)
        var pendingKind by remember { mutableStateOf<String?>(null) }
        var pendingUnknown by remember { mutableStateOf(true) }
        var expiryAvailable by remember { mutableStateOf(false) }
        var showExpiry by remember { mutableStateOf(false) }
        var writing by remember { mutableStateOf(false) }
        var notice by remember { mutableStateOf("") }
        var actualTransferred by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(true) }
        suspend fun readPending() {
            pendingUnknown=true
            try {
                val state=withContext(Dispatchers.IO){controller.pendingKind(scope) to controller.canReviewExpiry(scope)}
                pendingKind=state.first;expiryAvailable=state.second;pendingUnknown=false
            }
            catch(e:CancellationException){throw e}
            catch(_:Exception){notice="本机操作凭据无法读取，禁止继续结清。"}
        }
        suspend fun requireLocalReady(allowPending:Boolean=false) = withContext(Dispatchers.IO) {
            check(db.ledgerId==book.id && !cloud.isSyncRunning() &&
                db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0 &&
                BusinessDayClock.currentDay()==today && cloud.session()?.let(::sharedBusinessSessionKey)==identity &&
                (if(allowPending)controller.pendingKind(scope) in setOf("cutoff","cutoff_undo","profit_batch") else latestDataVersion==readGeneration && !controller.hasPending(scope)))
        }
        var issue by remember { mutableStateOf("") }
        LaunchedEffect(scope,readGeneration,request) { readPending() }
        fun query(a:String,b:String) {
            result=null;expandedDays=emptySet();showPlan=false;cutoffFocus=null;cutoffStatus=null;cutoffIssue="";actualTransferred=false;issue="";busy=true
            start=a;end=b;readGeneration=latestDataVersion;request++
        }
        fun perform(action:suspend ()->Map<String,Any?>?) {
            if(writing)return
            writing=true;notice=""
            coroutine.launch {
                try {
                    val response=action()
                    notice=if(response?.get("kind")=="profit_batch" && response["status"]=="committed")"已核实原生利润结算批次" else when(response?.get("state")){
                        "RECORDED"->"已核实原生结清记录"
                        "UNDONE"->"原结清记录已撤销"
                        "EXPIRED_NOT_RECORDED"->"旧请求已核实无法写入。请重新核对实际转账与账本余额。"
                        else->"未确认原操作结果"
                    }
                    if(response?.get("state") in setOf("RECORDED","UNDONE") || (response?.get("kind")=="profit_batch" && response["status"]=="committed"))latestChanged()
                } catch(e:CancellationException){throw e}
                catch(_:Exception){notice="操作结果尚未确认。不要重复实际转账；请核对原请求。"}
                finally { writing=false;cutoffFocus=null;cutoffStatus=null;actualTransferred=false;readPending();query(start,end) }
            }
        }
        LaunchedEffect(scope,start,end,request,readGeneration) {
            result=null;expandedDays=emptySet();showPlan=false;cutoffFocus=null;cutoffStatus=null;cutoffIssue="";actualTransferred=false;busy=true;issue=""
            if(historyOnly) { busy=false;return@LaunchedEffect }
            try {
                val a=LocalDate.parse(start);val b=LocalDate.parse(end)
                require(a.toString()==start && b.toString()==end && end<=today &&
                    ChronoUnit.DAYS.between(a,b) in 0L..30L) { "请选择不超过31天且不晚于今天的日期" }
                val response=withContext(Dispatchers.IO) {
                    check(db.ledgerId==book.id)
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/fund-evidence",
                        scope.body()+mapOf("start" to start,"end" to end))
                    val parsed=DirectFundBalanceV115.parse(scope,start,end,raw)
                    parsed to db.getPartners().associate { it.id.toString() to it.name }
                }
                check(BusinessDayClock.currentDay()==today && cloud.session()?.let(::sharedBusinessSessionKey)==identity) { "账本或营业日已切换" }
                names=response.second;result=response.first
                verifiedGeneration=request to readGeneration
                displayCache?.saveFund(scope,start,end,response.first,response.second)
                knownEffective=response.first.effectiveDay ?: knownEffective
                knownFirstActivity=response.first.legacyDisplay?.firstActivity
                val available=response.first.balances?.keys.orEmpty()+DirectFundBalanceV115.displayDays(response.first).flatMap{it.people.orEmpty()}.map{it.id}
                if(selected?.let{it !in available}==true) selected=null
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { issue="资金证据读取失败或不完整，请同步后刷新；不会回退旧余额。" }
            finally { busy=false }
        }
        // One bounded read per displayed range/sync generation. Do not add
        // a polling task or make balance availability depend on report success.
        var periodReport by remember(scope,start,end,request,readGeneration,result) {
            mutableStateOf<DirectUnifiedReportV115.Report?>(null)
        }
        var periodBusy by remember(scope,start,end,request,readGeneration,result) { mutableStateOf(false) }
        var periodIssue by remember(scope,start,end,request,readGeneration,result) { mutableStateOf(false) }
        LaunchedEffect(scope,start,end,request,readGeneration,result,historyOnly) {
            if(historyOnly || result==null)return@LaunchedEffect
            periodBusy=true;periodIssue=false
            try {
                val report=withContext(Dispatchers.IO) {
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/unified-report",
                        scope.body()+mapOf("start" to start,"end" to end))
                    DirectUnifiedReportV115.parse(scope,start,end,raw)
                }
                check(db.ledgerId==book.id && BusinessDayClock.currentDay()==today &&
                    cloud.session()?.let(::sharedBusinessSessionKey)==identity)
                periodReport=report
            } catch(e:CancellationException){throw e}
            catch(_:Exception){periodIssue=true}
            finally{periodBusy=false}
        }
        // Each as-of request verifies the complete server prefix for ONE
        // expanded date. No automatic 31-day scan or daily-residual accumulation.
        var asOfPoints by remember(scope,start,end,request,readGeneration,result) {
            mutableStateOf<Map<String,DirectFundAsOfV115.Point>>(emptyMap())
        }
        var asOfRequest by remember(scope,start,end,request,readGeneration,result) { mutableStateOf<String?>(null) }
        var asOfBusy by remember(scope,start,end,request,readGeneration,result) { mutableStateOf(false) }
        var asOfIssue by remember(scope,start,end,request,readGeneration,result) { mutableStateOf<String?>(null) }
        LaunchedEffect(scope,start,end,request,readGeneration,result,asOfRequest,writing,cutoffFocus) {
            val reference=result ?: return@LaunchedEffect
            val date=asOfRequest ?: return@LaunchedEffect
            if(historyOnly || writing || cutoffFocus!=null || date>=end)return@LaunchedEffect
            asOfBusy=true;asOfIssue=null
            try {
                val point=withContext(Dispatchers.IO) {
                    check(db.ledgerId==book.id)
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/fund-evidence",
                        scope.body()+mapOf("start" to date,"end" to date))
                    DirectFundAsOfV115.point(reference,DirectFundBalanceV115.parse(scope,date,date,raw),date)
                }
                check(db.ledgerId==book.id && BusinessDayClock.currentDay()==today &&
                    cloud.session()?.let(::sharedBusinessSessionKey)==identity)
                asOfPoints=asOfPoints+(date to point)
            } catch(e:CancellationException){throw e}
            catch(_:Exception){asOfIssue=date}
            finally{asOfBusy=false;asOfRequest=null}
        }
        val selectedPerson=selected
        var savedReport by remember(scope,start,end,request,readGeneration,selectedPerson,result) {
            mutableStateOf<DirectFinanceHistoryReport.Report?>(null)
        }
        var savedReportBusy by remember(scope,start,end,request,readGeneration,selectedPerson,result) { mutableStateOf(false) }
        val needSavedDetails=selectedPerson!=null && result?.days?.any {
            it.date in expandedDays && it.date<today && it.state=="VERIFIED_SAVED" &&
                it.people.orEmpty().any{p->p.id==selectedPerson}
        }==true
        LaunchedEffect(scope,start,end,request,readGeneration,selectedPerson,result,needSavedDetails) {
            if(!needSavedDetails || savedReport!=null)return@LaunchedEffect
            val last=minOf(end,LocalDate.parse(today).minusDays(1).toString())
            if(start>last)return@LaunchedEffect
            savedReportBusy=true
            try {
                val report=withContext(Dispatchers.IO) {
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/history-report",
                        scope.body()+mapOf("start" to start,"end" to last))
                    DirectFinanceHistoryReport.parse(scope,start,last,raw)
                }
                check(db.ledgerId==book.id && BusinessDayClock.currentDay()==today &&
                    cloud.session()?.let(::sharedBusinessSessionKey)==identity)
                savedReport=report
            } catch(e:CancellationException){throw e}
            catch(_:Exception){ /* Optional display evidence; no zero or legacy fallback. */ }
            finally{savedReportBusy=false}
        }
        LaunchedEffect(scope,cutoffFocus,result,readGeneration) {
            val focus=cutoffFocus ?: return@LaunchedEffect
            val proposal=result?.transferPlan?.transfers?.singleOrNull{it.focus==focus}
            cutoffStatus=null;cutoffIssue="";actualTransferred=false;cutoffBusy=true
            try {
                check(proposal!=null && latestDataVersion==readGeneration && end==today && BusinessDayClock.currentDay()==today)
                val checked=withContext(Dispatchers.IO) {
                    check(db.ledgerId==book.id && !cloud.isSyncRunning() &&
                        DirectProfitRulesV115.canWrite(db.getPendingSyncChangeCount(),db.getManualSyncConflictCount(),
                            cloud.directBusinessV115Finance(session,book).hasPending(scope),true))
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/cutoff/preflight",
                        scope.body()+mapOf("focus_partner_id" to focus))
                    DirectFundBalanceV115.cutoffCheck(scope,focus,proposal,raw)
                }
                check(BusinessDayClock.currentDay()==today && cloud.session()?.let(::sharedBusinessSessionKey)==identity)
                cutoffStatus=checked
            } catch(e:CancellationException){throw e}
            catch(_:Exception){cutoffIssue="核对失败：请先同步、刷新余额并重新核对。"}
            finally{cutoffBusy=false}
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=12.dp,vertical=6.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(if(historyOnly)"结算记录" else "资金余额",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
            fun useRange(range:DirectFundDateRange.Range) {
                filterRange=range
                val page=DirectFundDateRange.page(range)
                query(page.start,page.end)
                draftStart=range.start;draftEnd=range.end
            }
            val period=dateFilter.label
            var periodMenu by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                CompactDateNavigator(label=null,date=end,modifier=Modifier.weight(1f),showWeekday=true) { date ->
                    if(!busy && !writing && date<=today) {
                        val days=filterRange.days
                        dateFilter=DirectFundDateRange.Filter.CUSTOM;custom=false
                        useRange(DirectFundDateRange.Range(LocalDate.parse(date).minusDays(days-1).toString(),date))
                    }
                }
                Box {
                    OutlinedButton(enabled=!busy && !writing,onClick={periodMenu=true}){Text(period)}
                    DropdownMenu(expanded=periodMenu,onDismissRequest={periodMenu=false}) {
                        DirectFundDateRange.Filter.entries.forEach { option ->
                            DropdownMenuItem(text={Text(if(option==DirectFundDateRange.Filter.ALL && knownFirstActivity==null)"全部时间（V115）" else option.label)},
                                enabled=option!=DirectFundDateRange.Filter.ALL || knownEffective!=null,
                                onClick={
                                    periodMenu=false
                                    dateFilter=option;custom=option==DirectFundDateRange.Filter.CUSTOM
                                    if(custom) {draftStart=filterRange.start;draftEnd=filterRange.end}
                                    else useRange(DirectFundDateRange.select(option,today,end,knownFirstActivity ?: knownEffective))
                                })
                        }
                    }
                }
            }
            if(custom) {
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    CompactDateNavigator(label="开始日期",date=draftStart,modifier=Modifier.weight(1f)) {
                        if(!busy && !writing && it<=today) draftStart=it
                    }
                    CompactDateNavigator(label="结束日期",date=draftEnd,modifier=Modifier.weight(1f)) {
                        if(!busy && !writing && it<=today) draftEnd=it
                    }
                }
                val valid=runCatching { draftStart<=draftEnd && draftEnd<=today && DirectFundDateRange.Range(draftStart,draftEnd).days>0 }.getOrDefault(false)
                Button(enabled=!busy && !writing && valid,onClick={useRange(DirectFundDateRange.Range(draftStart,draftEnd))}){Text("查询")}
                if(!valid) Text("请选择有效日期范围。",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.error)
            }
            val currentPage=DirectFundDateRange.Range(start,end)
            if(filterRange.days>31) {
                Text("筛选范围 ${filterRange.start} ～ ${filterRange.end}",style=MaterialTheme.typography.labelMedium)
                Text(if(historyOnly)"每页最多31天；结算记录小计与当前页一致。" else "长周期每页最多31天。期间统计、日期明细及分享只对应当前页，累计余额截至当前页末。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                val prev=DirectFundDateRange.previous(filterRange,currentPage)
                val next=DirectFundDateRange.next(filterRange,currentPage)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(enabled=!busy && !writing && prev!=null,onClick={prev?.let{query(it.start,it.end)}},modifier=Modifier.weight(1f)){Text("更早日期")}
                    OutlinedButton(enabled=!busy && !writing && next!=null,onClick={next?.let{query(it.start,it.end)}},modifier=Modifier.weight(1f)){Text("较新日期")}
                }
            }
            if(!historyOnly && filterRange.days>31) {
                DirectFundRangeSummarySection(cloud,session,book,scope,filterRange,readGeneration,request,
                    selected,!busy && !writing && cutoffFocus==null)
            }
            if(dateFilter==DirectFundDateRange.Filter.ALL) Text(if(knownFirstActivity!=null)"全部时间从已核实最早历史活动日开始，缺失日期不按零。" else "全部时间从 V115 生效日开始；切换前日期可自定义查询，缺失证据不按零。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text("$start ～ $end",style=MaterialTheme.typography.labelMedium)
                TextButton(enabled=!busy && !writing,onClick={query(start,end)}){Text("刷新")}
            }
            if(busy || writing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(!freshGeneration)Text("账本已更新，保留上次核实内容；结清、撤销或分享前请刷新。",style=MaterialTheme.typography.bodySmall,color=Color.Gray)
            if(notice.isNotBlank())Text(notice,style=MaterialTheme.typography.bodySmall)
            if(pendingUnknown || pendingKind!=null) {
                Text(if(pendingUnknown)"正在核对本机操作凭据" else "有待核对的财务操作，禁止再次结清。")
                if(pendingKind in setOf("cutoff","cutoff_undo","profit_batch") && !pendingUnknown) {
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(enabled=!writing,onClick={perform{withContext(Dispatchers.IO){controller.recover(scope)}}}){Text("核对原结果")}
                        OutlinedButton(enabled=!writing && !expiryAvailable,onClick={perform{
                            requireLocalReady(true)
                            withContext(Dispatchers.IO){controller.retryCutoff(scope,BusinessDayClock.currentDay())}
                        }}){Text("同日重试原请求")}
                    }
                    Text("只重试同一笔账本记录，不需要再次实际转账；跨日不能重发。",style=MaterialTheme.typography.labelSmall)
                    if(expiryAvailable) TextButton(enabled=!writing,onClick={showExpiry=true}){Text("核对并解除过期请求")}
                    if(showExpiry) AlertDialog(onDismissRequest={showExpiry=false},title={Text("解除过期请求")},
                        text={Text("仅在服务端锁定并核实旧请求未写入且已过期时解除本机凭据。请先核实银行或现金流水；这不代表实际资金未转账，也不会补记资金。")},
                        confirmButton={TextButton(enabled=!writing,onClick={
                            showExpiry=false;perform{withContext(Dispatchers.IO){controller.releaseExpired(scope,true)}}
                        }){Text("已核实实际资金，解除旧请求")}},
                        dismissButton={TextButton(onClick={showExpiry=false}){Text("取消")}})
                } else if(!pendingUnknown)Text("请在原当日结算页面核对。",style=MaterialTheme.typography.labelSmall)
            }
            if(issue.isNotBlank())Text(issue,color=MaterialTheme.colorScheme.error)
            if(historyOnly) {
                DirectSettlementRecordsSection(cloud,session,book,scope,start,end,request,readGeneration,
                    freshGeneration && !busy && !writing && !pendingUnknown && pendingKind==null,onEffectiveDay={knownEffective=it},displayCache=displayCache) { checked ->
                    perform {
                        requireLocalReady()
                        withContext(Dispatchers.IO){controller.undoCutoff(scope,checked,BusinessDayClock.currentDay(),true)}
                    }
                }
            }
            if(!historyOnly && (result==null || verifiedGeneration!=(request to readGeneration))) {
                displayCache?.fund(scope,start,end)?.let { cached ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            Text("上次核实余额 · 仅供查看",fontWeight=FontWeight.Bold)
                            Text("截至 ${cached.through} · 正在重新核对或读取失败，不可据此结清、分享。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                            cached.balances.forEach { (id,value) ->
                                DirectSettlementSummaryRow(cached.names[id] ?: "合伙人 $id",directFundBalanceText(value))
                            }
                        }
                    }
                }
            }
            result?.takeIf{verifiedGeneration==(request to readGeneration)}?.let { r ->
                fun amount(v:Long)=java.math.BigDecimal.valueOf(v,2).stripTrailingZeros().toPlainString()
                val latestNames=DirectFundBalanceV115.displayDays(r).flatMap{it.people.orEmpty()}.associate{it.id to it.name}
                fun name(id:String)=latestNames[id]?:names[id]?:"合伙人 $id"
                val ids=(r.balances?.keys.orEmpty()+DirectFundBalanceV115.displayDays(r).flatMap{it.people.orEmpty()}.map{it.id}).distinct()
                    .sortedWith(compareBy({it==r.center},{it.toLong()}))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(selected==null) Button(onClick={selected=null}){Text("总览")}
                    else OutlinedButton(onClick={selected=null}){Text("总览")}
                    ids.forEach { id ->
                        val choose={selected=id;expandedDays=emptySet()}
                        if(selected==id) Button(onClick=choose){Text(name(id),maxLines=1)}
                        else OutlinedButton(onClick=choose){Text(name(id),maxLines=1)}
                    }
                }
                if(selected==null) {
                    val operating=remember(r,periodReport){runCatching{DirectFundPeriodV115.operating(r,periodReport)}.getOrNull()}
                    val transfers=remember(r){runCatching{DirectFundPeriodV115.transfers(r)}.getOrNull()}
                    Text("统计期间 $start ～ $end",style=MaterialTheme.typography.bodySmall)
                    if(periodBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if(periodIssue) Text("统一经营报表未核实，仅显示已有资金证据，请刷新重试。",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.error)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        DirectFundSummaryCard("采购金额",operating?.purchase?.let(::amount) ?: "—",Modifier.weight(1f),DirectFundPurple)
                        DirectFundSummaryCard("营业额",operating?.revenue?.let(::amount) ?: "—",Modifier.weight(1f),DirectFundGreen)
                        DirectFundSummaryCard("利润",operating?.profit?.let(::amount) ?: "—",Modifier.weight(1f),DirectFundOrange)
                    }
                    operating?.let { o ->
                        Text("已核实经营 ${o.covered}/${o.requested} 天"+(if(o.archiveDays>0)" · 归档 ${o.archiveDays} 天" else "")+
                            if(o.covered<o.requested)" · 仅核实小计" else "",
                            style=MaterialTheme.typography.labelSmall,color=if(o.covered<o.requested)MaterialTheme.colorScheme.error else Color.Gray)
                    }
                    DirectFundSummaryCard("已执行资金结算",transfers?.amount?.let(::amount) ?: "—",Modifier.fillMaxWidth(),DirectFundNeutral)
                    transfers?.let{ t ->
                        Text("实转证据 ${t.covered}/${t.requested} 天 · 按转出侧统计一次"+
                            if(t.covered<t.requested)" · 仅核实小计" else "",
                            style=MaterialTheme.typography.labelSmall,color=if(t.covered<t.requested)MaterialTheme.colorScheme.error else Color.Gray)
                    }
                    Text("期间经营和结算分别读取；缺失日期不按零计入。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                }
                val focusId=selected
                if(focusId!=null) {
                    val personal=remember(r,periodReport,focusId){runCatching{DirectFundPeriodV115.personal(r,periodReport,focusId)}.getOrNull()}
                    val center=remember(r){runCatching{DirectFundPeriodV115.centerPending(r)}.getOrNull()}
                    fun periodAmount(v:Long?)=v?.let(::amount) ?: "—"
                    val currentBalance=r.balances?.get(focusId)
                    val balanceTint=when {
                        currentBalance==null -> DirectFundNeutral
                        currentBalance>0L -> DirectFundGreen
                        currentBalance<0L -> DirectFundOrange
                        else -> DirectFundNeutral
                    }
                    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=balanceTint,contentColor=DirectFundInk)) {
                        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(name(focusId)+if(focusId==r.center)" · 资金中心" else "",
                                style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                            Text((if(focusId==r.center)"净待结 " else "")+
                                (currentBalance?.let(::directFundBalanceText) ?: "待核实"),
                                style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,
                                color=when { currentBalance==null -> Color.DarkGray;currentBalance>0L -> Color(0xFF16834B)
                                    currentBalance<0L -> Color(0xFFB3261E);else -> Color.DarkGray })
                            Text("截至 ${r.through} · 服务端累计余额",style=MaterialTheme.typography.bodySmall)
                        }
                    }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                            Text("期间资金统计",fontWeight=FontWeight.Bold)
                            Text("$start ～ $end",style=MaterialTheme.typography.labelSmall)
                            if(periodBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
                            DirectSettlementSummaryRow("期间个人采购",periodAmount(personal?.purchase))
                            DirectSettlementSummaryRow("期间费用垫付",periodAmount(personal?.expense))
                            DirectSettlementSummaryRow("期间营业收款",periodAmount(personal?.revenue))
                            DirectSettlementSummaryRow(if((personal?.profit ?: 0)<0)"期间个人亏损" else "期间个人利润",periodAmount(personal?.profit))
                            DirectSettlementSummaryRow("期间个人经营资金差",personal?.operatingBalance?.let(::directFundBalanceText) ?: "—")
                            if(personal!=null) {
                                Text("个人经营证据 ${personal.operatingDays}/${personal.requested} 天"+
                                    if(personal.operatingDays<personal.requested)" · 仅核实小计" else "",
                                    style=MaterialTheme.typography.labelSmall,color=if(personal.operatingDays<personal.requested)MaterialTheme.colorScheme.error else Color.Gray)
                                if(personal.defaultRuleDays>0)Text("其中 ${personal.defaultRuleDays} 天按当前默认利润规则，非已保存分配。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                            }
                            HorizontalDivider()
                            DirectSettlementSummaryRow("期间实际转出",periodAmount(personal?.sent))
                            DirectSettlementSummaryRow("期间实际转入",periodAmount(personal?.received))
                            DirectSettlementSummaryRow("期间已执行转账",periodAmount(personal?.executed))
                            if(personal!=null)Text("个人实转证据 ${personal.transferDays}/${personal.requested} 天"+
                                if(personal.transferDays<personal.requested)" · 仅核实小计" else "",
                                style=MaterialTheme.typography.labelSmall,color=if(personal.transferDays<personal.requested)MaterialTheme.colorScheme.error else Color.Gray)
                            if(focusId==r.center && center!=null) {
                                HorizontalDivider()
                                Text("资金中心",fontWeight=FontWeight.Bold)
                                fun total(v:java.math.BigInteger)=java.math.BigDecimal(v,2).stripTrailingZeros().toPlainString()
                                DirectSettlementSummaryRow("当前待收合伙人",total(center.receivable))
                                DirectSettlementSummaryRow("当前待付合伙人",total(center.payable))
                                DirectSettlementSummaryRow("期间代收（全部转入）",periodAmount(personal?.received))
                                DirectSettlementSummaryRow("期间代付（全部转出）",periodAmount(personal?.sent))
                                val history=r.displayHistory?.windows?.get(focusId)
                                DirectSettlementSummaryRow("累计代收合伙人",periodAmount(history?.totalReceived))
                                DirectSettlementSummaryRow("累计代付合伙人",periodAmount(history?.totalSent))
                                if(history==null) Text("代收代付仅为所选期间核实的资金中心转入、转出；全部历史累计待补证据。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                            }
                            val points=asOfPoints.values+DirectFundAsOfV115.endpoint(r)
                            val zero=DirectFundAsOfV115.observedZero(points,focusId)
                            val window=r.displayHistory?.windows?.get(focusId)
                            HorizontalDivider()
                            if(window!=null) {
                                DirectSettlementSummaryRow("未结时间范围",window.rangeStart?.let{"$it ～ ${r.through}"} ?: "无未结范围")
                                DirectSettlementSummaryRow("涉及营业日","${window.businessDays}天")
                                window.verifiedSharedDays?.let{DirectSettlementSummaryRow("已核实共享营业日","${it}天")}
                                window.verifiedCombinedDays?.let{DirectSettlementSummaryRow("本机及共享经营日（已核实）","${it}天")}
                                DirectSettlementSummaryRow("最近归零/核对断点",window.lastCheckpoint ?: "—")
                                DirectSettlementSummaryRow("累计已执行转账",amount(window.executedSinceCheckpoint))
                                Text("同一服务端快照 · 营业日按原生经营日期统计，无经营时按财务活动日期。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                            } else {
                                DirectSettlementSummaryRow("已核实日末归零",zero ?: "—")
                                Text("仅显示已读取日期中最近的日末零余额，不等于完整历史最近归零日。未结起始日及涉及营业日待完整窗口证据。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                            }
                            Text("经营资金差非累计待结余额；缺失日期不按零处理。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                        }
                    }
                }
                if(selected==null) Text("截至 ${r.through} 累计资金余额",style=MaterialTheme.typography.titleMedium)
                Text("日期范围仅筛选明细。按服务器已接收数据计算，其他离线设备后续可能产生差额。",style=MaterialTheme.typography.bodySmall)
                if(r.balances==null) {
                    Text("累计余额待核实${r.blockedDay?.let { "（$it）" }.orEmpty()}",color=MaterialTheme.colorScheme.error)
                    Text(r.reason.orEmpty(),style=MaterialTheme.typography.labelSmall)
                } else {
                    val balances=r.balances
                    if(selected==null) {
                        val others=balances.filterKeys{it!=r.center}.values
                        val centerReceives=others.filter{it<0}.fold(java.math.BigInteger.ZERO){a,v->a-java.math.BigInteger.valueOf(v)}
                        val centerPays=others.filter{it>0}.fold(java.math.BigInteger.ZERO){a,v->a+java.math.BigInteger.valueOf(v)}
                        fun total(v:java.math.BigInteger)=java.math.BigDecimal(v,2).stripTrailingZeros().toPlainString()
                        Text("资金中心：${r.center?.let{ name(it) } ?: "—"}",style=MaterialTheme.typography.bodySmall)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            DirectFundSummaryCard("待结人数","${others.count{it!=0L}}人",Modifier.weight(1f),DirectFundPurple)
                            DirectFundSummaryCard("中心待收",total(centerReceives),Modifier.weight(1f),DirectFundGreen)
                            DirectFundSummaryCard("中心待付",total(centerPays),Modifier.weight(1f),DirectFundOrange)
                        }
                    }
                    if(selected==null) {
                        // Restore the original overview card detail using only the
                        // already-verified result and period report (no extra requests).
                        val periodByPartner=remember(r,periodReport) {
                            balances.keys.associateWith { id ->
                                runCatching { DirectFundPeriodV115.personal(r,periodReport,id) }.getOrNull()
                            }
                        }
                        val centerPending=remember(r) { runCatching{DirectFundPeriodV115.centerPending(r)}.getOrNull() }
                        balances.entries.sortedWith(compareBy({it.key==r.center},{it.key.toLong()})).forEach { (id,value)->
                            key(id) {
                                val personal=periodByPartner[id]
                                val window=r.displayHistory?.windows?.get(id)
                                val centerHasOpen=id==r.center && balances.any{it.key!=id && it.value!=0L}
                                Card(Modifier.fillMaxWidth().clickable { selected=id;expandedDays=emptySet() }) {
                                    Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                            Text(name(id)+if(id==r.center)" · 资金中心" else "",modifier=Modifier.weight(1f),fontWeight=FontWeight.Bold)
                                            Text((if(id==r.center)"净差额 " else "")+directFundBalanceText(value),
                                                fontWeight=FontWeight.Bold,color=directFundBalanceColor(value))
                                        }
                                        fun shown(v:Long?)=v?.let(::amount) ?: "—"
                                        val profitLabel=if((personal?.profit ?: 0L)<0L)"个人亏损" else "个人利润"
                                        val previewLabel=if((personal?.defaultRuleDays ?: 0)>0)"（含预览）" else ""
                                        Text("个人采购 "+shown(personal?.purchase)+" · 个人收款 "+shown(personal?.revenue)+
                                            " · "+profitLabel+previewLabel+" "+shown(personal?.profit),style=MaterialTheme.typography.bodySmall)
                                        Text("期间已执行转账 "+shown(personal?.executed),style=MaterialTheme.typography.bodySmall)
                                        if(personal!=null && (personal.operatingDays<personal.requested || personal.transferDays<personal.requested)) {
                                            Text("仅核实小计 · 经营 ${personal.operatingDays}/${personal.requested} 天 · 实转 ${personal.transferDays}/${personal.requested} 天",
                                                style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.error)
                                        } else if(personal==null) Text("期间明细待核实",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                                        if((personal?.defaultRuleDays ?: 0)>0)
                                            Text("${personal?.defaultRuleDays} 天按当前默认利润规则，非已保存分配",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                                        if(id==r.center && centerPending!=null) {
                                            fun total(v:java.math.BigInteger)=java.math.BigDecimal(v,2).stripTrailingZeros().toPlainString()
                                            Text("中心待收 "+total(centerPending.receivable)+" · 待付 "+total(centerPending.payable),
                                                style=MaterialTheme.typography.bodySmall)
                                        }
                                        if(window?.rangeStart!=null) {
                                            Text("未结范围 ${window.rangeStart} ～ ${r.through} · ${window.businessDays}个营业日",
                                                style=MaterialTheme.typography.bodySmall)
                                        } else if(value!=0L || centerHasOpen) {
                                            Text("未结范围待核实",style=MaterialTheme.typography.bodySmall,color=Color.Gray)
                                        } else Text("截至 ${r.through} 余额已平",style=MaterialTheme.typography.bodySmall,color=DirectFundGreenText)
                                        window?.lastCheckpoint?.let { Text("最近归零/核对断点 $it",style=MaterialTheme.typography.labelSmall,color=Color.Gray) }
                                        Text("点击查看日期明细",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                                    }
                                }
                            }
                        }
                    }
                    Text("累计余额来自服务端快照，不是所选日期明细的加总。",style=MaterialTheme.typography.labelSmall)
                    DirectSettlementShareButtons(scope,cloud,freshGeneration && !busy && !writing && !pendingUnknown && pendingKind==null &&
                        (selected?.let{it in balances.keys} != false),"天鲜果业_资金余额_$end") {
                        DirectSettlementShareLines.fund(r,start,names+latestNames,selected,periodReport)
                    }
                    if(end==today) {
                        val proposal=r.transferPlan
                        if(proposal!=null) {
                            OutlinedButton(onClick={showPlan=true},modifier=Modifier.fillMaxWidth()) {
                                Text("最少转账方案（资金中心）")
                            }
                            val focus=selected
                            if(focus!=null && proposal.transfers.any{it.focus==focus}) {
                                OutlinedButton(enabled=freshGeneration && !busy && !cutoffBusy && !writing && !pendingUnknown && pendingKind==null,onClick={
                                    cutoffStatus=null;cutoffIssue="";actualTransferred=false;cutoffFocus=focus
                                },modifier=Modifier.fillMaxWidth()) { Text("结清截至今日 · 前置核对") }
                            }
                            if(cutoffFocus!=null) AlertDialog(
                                onDismissRequest={if(!writing){cutoffFocus=null;cutoffStatus=null;cutoffIssue="";actualTransferred=false}},
                                title={Text("累计结清前置核对")},
                                text={Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                                    Text("按服务器已接收版本核对，其他离线设备可能还有未上传数据。")
                                    if(cutoffBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    if(cutoffIssue.isNotBlank())Text(cutoffIssue,color=MaterialTheme.colorScheme.error)
                                    cutoffStatus?.let { checked ->
                                        Text(if(checked.ready)"服务端版本核对通过" else "暂不能结清")
                                        checked.amount?.let{Text("待核对金额 "+amount(it))}
                                        checked.reason?.let{Text(it,style=MaterialTheme.typography.labelSmall)}
                                    }
                                    val checked=cutoffStatus
                                    if(checked?.ready==true) {
                                        Text(name(checked.transfer.from)+" → "+name(checked.transfer.to)+"  "+amount(checked.transfer.amount))
                                        Row {
                                            Checkbox(checked=actualTransferred,onCheckedChange={actualTransferred=it},enabled=!writing && !cutoffBusy)
                                            Text("我已实际完成上述转账，接受服务器当前版本。")
                                        }
                                    } else Text("服务端未授权，不能记录结清。",style=MaterialTheme.typography.bodySmall)
                                }},
                                confirmButton={
                                    val checked=cutoffStatus
                                    if(checked?.ready==true) TextButton(enabled=freshGeneration && actualTransferred && !writing && !cutoffBusy && !pendingUnknown && pendingKind==null,onClick={
                                        actualTransferred=false
                                        perform {
                                            requireLocalReady()
                                            withContext(Dispatchers.IO){controller.recordCutoff(scope,checked,BusinessDayClock.currentDay(),true)}
                                        }
                                    }){Text("确认记录结清")}
                                    else TextButton(onClick={cutoffFocus=null;cutoffStatus=null;cutoffIssue=""}){Text("关闭")}
                                },
                                dismissButton={TextButton(enabled=!writing,onClick={cutoffFocus=null;cutoffStatus=null;actualTransferred=false}){Text("取消")}}
                            )
                            if(showPlan) AlertDialog(
                                onDismissRequest={showPlan=false},
                                title={Text("资金中心转账方案 · 只读")},
                                text={
                                    Column(Modifier.heightIn(max=360.dp).verticalScroll(rememberScrollState()),
                                        verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                        Text("仅供核对。未确认全部设备同步，不能据此执行或记录结清。")
                                        if(proposal.transfers.isEmpty())Text("当前快照无待转账差额")
                                        proposal.transfers.forEach { transfer->
                                            Text(name(transfer.from)+" → "+name(transfer.to)+"  "+amount(transfer.amount))
                                        }
                                        Text("共 "+proposal.transfers.size+" 笔 · "+amount(proposal.total),
                                            style=MaterialTheme.typography.titleSmall)
                                    }
                                },
                                confirmButton={TextButton(onClick={showPlan=false}){Text("关闭")}}
                            )
                        } else Text("转账方案尚未核实",style=MaterialTheme.typography.labelSmall)
                    }
                }
                DirectProfitBatchSection(cloud,session,book,scope,start,end,request,readGeneration,names,
                    freshGeneration && !busy && !writing && !pendingUnknown && pendingKind==null) { checked ->
                    perform {
                        requireLocalReady()
                        withContext(Dispatchers.IO){controller.recordProfitBatch(scope,checked,BusinessDayClock.currentDay(),true)}
                    }
                }
                DirectCutoffHistorySection(cloud,session,book,scope,start,end,request,readGeneration,
                    freshGeneration && !busy && !writing && !pendingUnknown && pendingKind==null) { checked ->
                    perform {
                        requireLocalReady()
                        withContext(Dispatchers.IO){controller.undoCutoff(scope,checked,BusinessDayClock.currentDay(),true)}
                    }
                }
                if(r.guardedCount>0)Text("包含 ${r.guardedCount} 天受保护历史归档",style=MaterialTheme.typography.labelSmall)
                if(r.openingDefaultRuleCount>0)Text("切换前 ${r.openingDefaultRuleCount} 天使用当前默认利润规则",style=MaterialTheme.typography.labelSmall)
                HorizontalDivider()
                if(selected==null) {
                    Text("经营日期明细",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                    Text("选择合伙人查看每日差额及实际转账。",style=MaterialTheme.typography.bodySmall,color=Color.Gray)
                } else {
                    DirectFundTransferHistorySection(cloud,session,book,scope,start,end,request,readGeneration,
                        r,periodReport,requireNotNull(selected),!busy && !writing && cutoffFocus==null)
                    Text("${name(requireNotNull(selected))} · 经营日期明细",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                    DirectFundBalanceV115.displayDays(r).asReversed().forEach { d->
                        val label=when(d.state) {
                            "VERIFIED_SAVED"->"已保存结算"
                            "GUARDED_HISTORY_AS_OF"->"受保护归档"
                            "CURRENT_PREVIEW","CURRENT_RAW_PREVIEW"->"当日预览"
                            "LEGACY_DISPLAY"->"切换前 · 已核实原生记录"
                            "PRE_CUTOVER"->"切换前（已纳入期初计算）"
                            else->"证据待核实"
                        }
                        val person=d.people?.singleOrNull{it.id==selected}
                        val expanded=d.date in expandedDays
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                    Text(d.date,modifier=Modifier.weight(1f),fontWeight=FontWeight.Bold)
                                    Text(person?.let{directFundBalanceText(it.residual)} ?: "—",
                                        fontWeight=FontWeight.Bold,color=if(person!=null) directFundBalanceColor(person.residual) else Color.Gray)
                                }
                                Text(label,style=MaterialTheme.typography.labelSmall)
                                if(d.ratioSource=="CURRENT_DEFAULT_RULES") Text("按当前默认利润规则计算",style=MaterialTheme.typography.labelSmall)
                                val point=DirectFundAsOfV115.sameSnapshot(r,d.date) ?: if(d.date==r.through)DirectFundAsOfV115.endpoint(r)
                                    else asOfPoints[d.date]
                                val asOfBalance=selected?.let{point?.balances?.get(it)}
                                DirectSettlementSummaryRow("截至当日累计未结",asOfBalance?.let(::directFundBalanceText) ?: "—")
                                if(d.date<r.through && point==null) {
                                    TextButton(enabled=!busy && !writing && !asOfBusy && cutoffFocus==null && d.state!="PRE_CUTOVER",
                                        onClick={asOfRequest=d.date},contentPadding=PaddingValues(0.dp)) {
                                        Text(if(asOfBusy && asOfRequest==d.date)"正在核对" else if(asOfIssue==d.date)"核对失败 · 重试" else "核对截至该日余额")
                                    }
                                } else if(point!=null && asOfBalance==null) {
                                    Text("该日累计余额待核实",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                                }
                                if(person==null) Text("该日个人资金明细未核实，不按零处理。",style=MaterialTheme.typography.bodySmall)
                                else {
                                    DirectSettlementSummaryRow("当日剩余差额",directFundBalanceText(person.residual))
                                    if(person.cleared) Text("存在归零断点",style=MaterialTheme.typography.labelSmall)
                                    TextButton(onClick={expandedDays=if(expanded) expandedDays-d.date else expandedDays+d.date},
                                        contentPadding=PaddingValues(0.dp)) {Text(if(expanded)"收起资金构成" else "查看资金构成")}
                                    if(expanded) {
                                        DirectSettlementSummaryRow("当日实际转出",amount(person.dailySent))
                                        DirectSettlementSummaryRow("当日实际转入",amount(person.dailyReceived))
                                        DirectSettlementSummaryRow("独立结清转出",amount(person.standaloneSent))
                                        DirectSettlementSummaryRow("独立结清转入",amount(person.standaloneReceived))
                                        val unifiedDetail=runCatching{DirectFundPeriodV115.personalDay(d,person.id,
                                            periodReport?.days?.singleOrNull{it.date==d.date})}.getOrNull()
                                        val saved=DirectFundBalanceV115.savedDetail(d,person,savedReport)
                                        val detail=unifiedDetail ?: saved?.let{
                                            DirectFundBalanceV115.PersonalOperating(it.id,it.purchase,it.expense,it.revenue,it.profit,it.balance)
                                        }
                                        if(detail!=null) {
                                            DirectSettlementSummaryRow("采购垫付",amount(detail.purchase))
                                            DirectSettlementSummaryRow("费用垫付",amount(detail.expense))
                                            DirectSettlementSummaryRow("营业收款",amount(detail.revenue))
                                            DirectSettlementSummaryRow(if(detail.profit<0)"亏损分担" else "利润分配",amount(detail.profit))
                                            DirectSettlementSummaryRow("原当日净额",directFundBalanceText(detail.balance))
                                            Text(when(d.state){"LEGACY_DISPLAY"->"切换前已保存原生结算";"GUARDED_HISTORY_AS_OF"->"受保护历史归档";"CURRENT_RAW_PREVIEW"->"当日服务端原始证据";else->"已保存结算快照 · 已与资金证据核对"},style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                                        } else Text(if(savedReportBusy && d.state=="VERIFIED_SAVED" && d.date<today)
                                            "正在核对已保存结算明细" else "个人采购、费用、收款、利润分项当前证据未提供；不使用旧核算金额代替。",
                                            style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                                        Text(if(asOfBalance==null)"截至该日累计未结未单独核实。" else "截至日服务端独立快照 · 不累加当日剩余差额",
                                            style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val DirectFundGreen=Color(0xFFE9F8F0)
private val DirectFundOrange=Color(0xFFFFF3E3)
private val DirectFundPurple=Color(0xFFF3ECFF)
private val DirectFundNeutral=Color(0xFFF4F5F7)
private val DirectFundInk=Color(0xFF202124)
private val DirectFundGreenText=Color(0xFF16834B)

@Composable
private fun DirectFundSummaryCard(label:String,value:String,modifier:Modifier=Modifier,tint:Color=DirectFundNeutral) {
    Card(modifier,colors=CardDefaults.cardColors(containerColor=tint,contentColor=DirectFundInk)) {
        Column(Modifier.padding(horizontal=10.dp,vertical=8.dp)) {
            Text(label,style=MaterialTheme.typography.labelSmall)
            Text(value,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
        }
    }
}

private fun directFundBalanceText(value:Long):String {
    val amount=java.math.BigDecimal.valueOf(value,2).abs().stripTrailingZeros().toPlainString()
    return when { value>0L->"应收 $amount";value<0L->"应付 $amount";else->"已平" }
}

@Composable
private fun directFundBalanceColor(value:Long):Color = when {
    value>0L->Color(0xFF16834B)
    value<0L->MaterialTheme.colorScheme.error
    else->Color.Gray
}
