package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
internal fun DirectFundBalancePanel(cloud: CloudSyncManager, book: LedgerBook, db: AppDatabase, dataVersion: Int, onChanged:()->Unit) {
    val session=cloud.session()
    val identity=session?.let(::sharedBusinessSessionKey)
    if(session==null || identity==null || !book.cloudEnabled || book.cloudBookId.isBlank() || book.permission!="OWNER") {
        Text("资金余额需要账本所有者登录。",modifier=Modifier.padding(12.dp));return
    }
    var today by remember(identity,book.id) { mutableStateOf(BusinessDayClock.currentDay()) }
    LaunchedEffect(identity,book.id) {
        while(true) { kotlinx.coroutines.delay(1000);today=BusinessDayClock.currentDay() }
    }
    key(identity,book.id,book.cloudBookId,today) {
        val scope=remember { DirectBusinessV115.Scope(identity,book.cloudBookId,today,cloud.sharedBusinessResetDeviceId(session)) }
        var start by remember { mutableStateOf(LocalDate.parse(today).minusDays(6).toString()) }
        var end by remember { mutableStateOf(today) }
        var custom by remember { mutableStateOf(false) }
        var draftStart by remember { mutableStateOf(start) }
        var draftEnd by remember { mutableStateOf(end) }
        var request by remember { mutableStateOf(0) }
        var result by remember { mutableStateOf<DirectFundBalanceV115.Result?>(null) }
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
                (if(allowPending)controller.pendingKind(scope) in setOf("cutoff","cutoff_undo","profit_batch") else !controller.hasPending(scope)))
        }
        var issue by remember { mutableStateOf("") }
        LaunchedEffect(scope,dataVersion,request) { readPending() }
        fun query(a:String,b:String) {
            result=null;selected=null;showPlan=false;cutoffFocus=null;cutoffStatus=null;cutoffIssue="";actualTransferred=false;issue="";busy=true
            start=a;end=b;draftStart=a;draftEnd=b;request++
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
        LaunchedEffect(scope,start,end,request,dataVersion) {
            result=null;selected=null;showPlan=false;cutoffFocus=null;cutoffStatus=null;cutoffIssue="";actualTransferred=false;busy=true;issue=""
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
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { issue="资金证据读取失败或不完整，请同步后刷新；不会回退旧余额。" }
            finally { busy=false }
        }
        LaunchedEffect(scope,cutoffFocus,result,dataVersion) {
            val focus=cutoffFocus ?: return@LaunchedEffect
            val proposal=result?.transferPlan?.transfers?.singleOrNull{it.focus==focus}
            cutoffStatus=null;cutoffIssue="";actualTransferred=false;cutoffBusy=true
            try {
                check(proposal!=null && end==today && BusinessDayClock.currentDay()==today)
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
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                OutlinedButton(enabled=!busy && !writing,onClick={query(LocalDate.parse(today).minusDays(6).toString(),today)},modifier=Modifier.weight(1f)){Text("近7天")}
                OutlinedButton(enabled=!busy && !writing,onClick={query(LocalDate.parse(today).minusDays(29).toString(),today)},modifier=Modifier.weight(1f)){Text("近30天")}
                TextButton(enabled=!busy && !writing,onClick={custom=!custom}){Text("自定义")}
            }
            if(custom) {
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(draftStart,{draftStart=it},label={Text("开始日期")},singleLine=true,enabled=!busy && !writing,modifier=Modifier.weight(1f))
                    OutlinedTextField(draftEnd,{draftEnd=it},label={Text("截至日期")},singleLine=true,enabled=!busy && !writing,modifier=Modifier.weight(1f))
                }
                Button(enabled=!busy && !writing,onClick={query(draftStart,draftEnd)}){Text("查询")}
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text("$start ～ $end",style=MaterialTheme.typography.labelMedium)
                TextButton(enabled=!busy && !writing,onClick={query(start,end)}){Text("刷新")}
            }
            if(busy || writing) LinearProgressIndicator(Modifier.fillMaxWidth())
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
            result?.let { r ->
                fun amount(v:Long)=DirectBusinessV115FinanceForm.amount(v)
                val latestNames=r.days.flatMap{it.people.orEmpty()}.associate{it.id to it.name}
                fun name(id:String)=latestNames[id]?:names[id]?:"合伙人 $id"
                Text("截至 ${r.through} 累计资金余额",style=MaterialTheme.typography.titleMedium)
                Text("日期范围仅筛选明细。按服务器已接收数据计算，其他离线设备后续可能产生差额。",style=MaterialTheme.typography.bodySmall)
                if(r.balances==null) {
                    Text("累计余额待核实${r.blockedDay?.let { "（$it）" }.orEmpty()}",color=MaterialTheme.colorScheme.error)
                    Text(r.reason.orEmpty(),style=MaterialTheme.typography.labelSmall)
                } else {
                    r.balances.entries.sortedWith(compareBy({it.key==r.center},{it.key.toLong()})).forEach { (id,value)->
                        OutlinedButton(onClick={selected=if(selected==id)null else id},modifier=Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                                Text(name(id)+if(id==r.center)" · 资金中心" else "")
                                Text(amount(value))
                            }
                        }
                    }
                    Text("正数为应收，负数为应付；资金中心按其他合伙人余额轧差。",style=MaterialTheme.typography.labelSmall)
                    if(end==today) {
                        val proposal=r.transferPlan
                        if(proposal!=null) {
                            OutlinedButton(onClick={showPlan=true},modifier=Modifier.fillMaxWidth()) {
                                Text("最少转账方案（资金中心）")
                            }
                            val focus=selected
                            if(focus!=null && proposal.transfers.any{it.focus==focus}) {
                                OutlinedButton(enabled=!busy && !cutoffBusy && !writing && !pendingUnknown && pendingKind==null,onClick={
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
                                    if(checked?.ready==true) TextButton(enabled=actualTransferred && !writing && !cutoffBusy && !pendingUnknown && pendingKind==null,onClick={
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
                DirectProfitBatchSection(cloud,session,book,scope,start,end,request,dataVersion,names,
                    !busy && !writing && !pendingUnknown && pendingKind==null) { checked ->
                    perform {
                        requireLocalReady()
                        withContext(Dispatchers.IO){controller.recordProfitBatch(scope,checked,BusinessDayClock.currentDay(),true)}
                    }
                }
                DirectCutoffHistorySection(cloud,session,book,scope,start,end,request,dataVersion,
                    !busy && !writing && !pendingUnknown && pendingKind==null) { checked ->
                    perform {
                        requireLocalReady()
                        withContext(Dispatchers.IO){controller.undoCutoff(scope,checked,BusinessDayClock.currentDay(),true)}
                    }
                }
                if(r.guardedCount>0)Text("包含 ${r.guardedCount} 天受保护历史归档",style=MaterialTheme.typography.labelSmall)
                if(r.openingDefaultRuleCount>0)Text("切换前 ${r.openingDefaultRuleCount} 天使用当前默认利润规则",style=MaterialTheme.typography.labelSmall)
                HorizontalDivider()
                Text(selected?.let { "${name(it)} · 每日差额" }?:"每日资金证据",style=MaterialTheme.typography.titleSmall)
                r.days.asReversed().forEach { d->
                    val label=when(d.state) {
                        "VERIFIED_SAVED"->"已保存结算"
                        "GUARDED_HISTORY_AS_OF"->"受保护归档"
                        "CURRENT_PREVIEW","CURRENT_RAW_PREVIEW"->"当日预览"
                        "PRE_CUTOVER"->"切换前（已纳入期初计算）"
                        else->"证据待核实"
                    }
                    Text("${d.date} · $label",style=MaterialTheme.typography.labelMedium)
                    if(d.ratioSource=="CURRENT_DEFAULT_RULES") Text("按当前默认利润规则计算",style=MaterialTheme.typography.labelSmall)
                    d.people?.filter{selected==null || it.id==selected}?.forEach { p->
                        Text("${p.name}  差额 ${amount(p.residual)}${if(p.cleared)" · 归零断点" else ""}",style=MaterialTheme.typography.bodySmall)
                        if(p.dailySent!=0L || p.dailyReceived!=0L || p.standaloneSent!=0L || p.standaloneReceived!=0L)
                            Text("实转出 ${amount(p.dailySent)} / 入 ${amount(p.dailyReceived)}；累计转出 ${amount(p.standaloneSent)} / 入 ${amount(p.standaloneReceived)}",style=MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
