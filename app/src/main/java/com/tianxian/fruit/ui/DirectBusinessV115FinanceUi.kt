package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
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
import com.tianxian.fruit.data.CashSettlementBundle
import com.tianxian.fruit.data.ProfitDistributionRecord
import com.tianxian.fruit.sync.DirectProfitRulesV115
import com.tianxian.fruit.sync.DirectBusinessV115History
import com.tianxian.fruit.sync.CloudApiException
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.DirectBusinessV115
import com.tianxian.fruit.sync.DirectBusinessV115Finance
import com.tianxian.fruit.sync.DirectDailyPaymentTargets
import com.tianxian.fruit.sync.DirectFinanceHistoryReport
import com.tianxian.fruit.sync.DirectBusinessV115FinanceForm as Form
import com.tianxian.fruit.sync.LedgerBook
import com.tianxian.fruit.sync.sharedBusinessSessionKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Candidate current-day integration. Local-only ledgers keep their established UI.
 * Never mount legacy cloud finance writers on a failed direct read. Explicit
 * preview/commit; actual cash transfers are made outside the app. */
@Composable
internal fun DirectBusinessV115FinancePanel(cloud:CloudSyncManager,book:LedgerBook,day:String,
    profitOnly:Boolean,onChanged:()->Unit,allowEdit:Boolean=true,db:AppDatabase?=null,
    protectRules: (String, String, () -> Unit) -> Unit = { _,_,_ -> },
    onWorkDateChange: ((String) -> Unit)? = null, dataVersion:Int?=null) {
    val session=cloud.session()
    val identity=session?.let(::sharedBusinessSessionKey)
    if(session==null || identity==null || !book.cloudEnabled || book.cloudBookId.isBlank() || book.permission!="OWNER") {
        Text("新版云端财务需要账本所有者登录；旧写入入口已停用。",modifier=Modifier.padding(12.dp))
        return
    }
    key(identity,book.id,book.cloudBookId,day,profitOnly) {
        val originalDayLayout = !profitOnly && onWorkDateChange != null
        val scope=remember(identity,book.cloudBookId,day) {
            runCatching { DirectBusinessV115.Scope(identity,book.cloudBookId,day,cloud.sharedBusinessResetDeviceId(session)) }.getOrNull()
        }
        if(scope==null) {
            Text("设备或账本身份待核对",modifier=Modifier.padding(12.dp))
        } else {
            val controller=remember(scope) { cloud.directBusinessV115Finance(session,book) }
            val coroutine=rememberCoroutineScope()
            val latestChanged by rememberUpdatedState(onChanged)
            var busy by remember { mutableStateOf(false) }
            var backgroundReading by remember { mutableStateOf(false) }
            val latestDataVersion by rememberUpdatedState(dataVersion)
            var pending by remember { mutableStateOf(true) }
            var error by remember { mutableStateOf("") }
            var modeReady by remember { mutableStateOf(false) }
            var historicalSnapshot by remember { mutableStateOf<DirectLegacyFinanceSnapshot?>(null) }
            var savedSnapshot by remember { mutableStateOf<DirectLegacyFinanceSnapshot?>(null) }
            var preview by remember { mutableStateOf<DirectBusinessV115Finance.Preview?>(null) }
            var payment by remember { mutableStateOf<DirectBusinessV115Finance.Payment?>(null) }
            var partners by remember { mutableStateOf(emptyList<DirectBusinessV115Finance.Partner>()) }
            var inputs by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
            var editing by remember { mutableStateOf(false) }
            var ratioEditorOpen by remember { mutableStateOf(false) }
            var observedDataVersion by remember { mutableStateOf(dataVersion) }
            val dataChanged=dataVersion!=null && dataVersion!=observedDataVersion
            var confirmed by remember { mutableStateOf(false) }
            var currentDay by remember { mutableStateOf(BusinessDayClock.currentDay()) }
            var target by remember { mutableStateOf<DirectBusinessV115Finance.Transfer?>(null) }
            var paymentInput by remember { mutableStateOf("") }
            var confirmSave by remember { mutableStateOf(false) }
            var confirmAll by remember { mutableStateOf(false) }
            var deleteProof by remember { mutableStateOf<DirectBusinessV115Finance.Payment?>(null) }
            var stalePreview by remember { mutableStateOf<DirectBusinessV115.FinancePreview?>(null) }
            var historyRefresh by remember { mutableStateOf(0) }
            var ruleCenter by remember { mutableStateOf("") }
            var ruleNotice by remember { mutableStateOf("") }
            suspend fun requireSyncReady() = withContext(Dispatchers.IO) {
                val local = requireNotNull(db) { "本机账本不可用" }
                check(local.ledgerId == book.id && !cloud.isSyncRunning() && cloud.session()?.let(::sharedBusinessSessionKey) == identity &&
                    DirectProfitRulesV115.canWrite(local.getPendingSyncChangeCount(), local.getManualSyncConflictCount(),
                        controller.hasPending(scope), scope.day == BusinessDayClock.currentDay())) { "本机有待上传数据、同步冲突或待核对操作，请先同步并刷新" }
            }
            val current=day==currentDay
            val canEdit=allowEdit && current && modeReady && !pending && !busy
            val canRecord=canEdit && !dataChanged
            // Keep the date fence current even if the screen stays open at rollover.
            LaunchedEffect(scope) { while(true) { currentDay=BusinessDayClock.currentDay();delay(1000) } }
            suspend fun verifyMode():DirectBusinessV115History.Route {
                val operating=BusinessDayClock.currentDay()
                check(day<=operating) { "不能选择未来营业日；当前营业日 $operating（凌晨05:00切换）" }
                val liveScope=scope.copy(day=operating)
                val p=withContext(Dispatchers.IO) {
                    DirectBusinessV115.preferences(liveScope,cloud.directBusinessV115Call(session,book,liveScope,"/preferences",liveScope.body()))
                }
                val route=DirectBusinessV115History.route(p,day,operating)
                check(route!=DirectBusinessV115History.Route.BLOCK) {
                    if(p.mode==DirectBusinessV115.Mode.LEGACY) "当前账本服务端尚未启用新版结算，请刷新共享管理"
                    else "新版结算模式未核实，请同步后刷新"
                }
                modeReady=route==DirectBusinessV115History.Route.CURRENT_DIRECT
                return route
            }
            suspend fun loadProfit(ratios:List<DirectBusinessV115.Ratio>?=null,kind:String="profit") {
                val requestedVersion=latestDataVersion
                val first=withContext(Dispatchers.IO){controller.readPreview(scope,kind,ratios)}
                // Default rules are only a suggestion until the server returns a real preview.
                // Never save allocation or compute a local substitute on screen entry.
                val defaults=if(originalDayLayout && kind=="profit" && ratios==null && first.value.ratios.isEmpty() && first.suggested.isNotEmpty())
                    runCatching{Form.ratios(first.partners,Form.defaults(first.partners,first.suggested))}.getOrNull() else null
                val p=if(defaults!=null) withContext(Dispatchers.IO){controller.readPreview(scope,"profit",defaults)} else first
                observedDataVersion=requestedVersion
                check(p.partners.isNotEmpty()) { "合伙人资料未完整返回" }
                preview=p;payment=null;historicalSnapshot=null;savedSnapshot=null;stalePreview=null;partners=p.partners
                val nativeCenter = withContext(Dispatchers.IO) { db?.getSettlementCenter()?.id?.toString() }
                if (!editing || ruleCenter !in partners.map { it.id })
                    ruleCenter = partners.singleOrNull { it.nativeId == nativeCenter }?.id.orEmpty()
                if(!editing || ratios!=null) inputs=Form.defaults(p.partners,p.value.ratios.ifEmpty { p.suggested })
            }
            suspend fun loadPayment():Boolean {
                val p=try { withContext(Dispatchers.IO){controller.readPayment(scope)} }
                catch(e:CloudApiException) {
                    if(e.statusCode==409 && e.message=="SETTLEMENT_NOT_FOUND_OR_AMBIGUOUS") return false
                    throw e
                }
                payment=p;preview=null;historicalSnapshot=null;stalePreview=null
                // Display only: never infer a saved settlement from current
                // local operating totals. The server payment proof stays the
                // sole authority for all buttons and transfer writes.
                savedSnapshot=withContext(Dispatchers.IO) {
                    val local=db
                    if(!originalDayLayout || local==null || local.ledgerId!=book.id) null
                    else runCatching {
                        if(local.getPendingSyncChangeCount()!=0 || local.getManualSyncConflictCount()!=0) null
                        else verifiedLocalDailyDisplay(p,local.getCashSettlement(day),local.getProfitDistribution(day))
                    }.getOrNull()
                }
                // A stale unpaid plan can be compared against a separate read-only
                // server profit preview. Never replace or reconstruct the saved proof.
                if(originalDayLayout && p.value.stale && day==BusinessDayClock.currentDay()) {
                    try {
                        stalePreview=withContext(Dispatchers.IO) {
                            val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/preview",
                                DirectBusinessV115.financePreview(scope,"profit",null))
                            require(raw["book_id"]==scope.book && raw["day"]==scope.day && raw["kind"]=="profit")
                            DirectBusinessV115.parseFinancePreview(raw)
                        }
                    } catch(e:CancellationException){throw e}
                    catch(_:Exception){stalePreview=null}
                }
                return true
            }
            suspend fun refresh(preserveDisplay:Boolean=false) {
                val requestedVersion=latestDataVersion
                if(!preserveDisplay) {
                    preview=null;payment=null;historicalSnapshot=null;savedSnapshot=null;stalePreview=null
                    deleteProof=null;modeReady=false;confirmed=false
                }
                val route=verifyMode()
                suspend fun readHistoricalCache() {
                    val local=requireNotNull(db) { "本机历史记录不可用" }
                    val next=withContext(Dispatchers.IO) {
                        DirectLegacyFinanceSnapshot(local.getCashSettlement(day),local.getProfitDistribution(day))
                    }
                    historicalSnapshot=next;preview=null;payment=null;savedSnapshot=null;stalePreview=null
                    observedDataVersion=requestedVersion
                }
                if(route==DirectBusinessV115History.Route.HISTORICAL_CACHE) { readHistoricalCache();return }
                if(loadPayment()) { observedDataVersion=requestedVersion;return }
                if(route==DirectBusinessV115History.Route.HISTORICAL_DIRECT) { readHistoricalCache();return }
                loadProfit()
                // A sync arriving during either part of the read is not acknowledged.
                observedDataVersion=requestedVersion
            }
            fun run(background:Boolean=false,action:suspend ()->Unit) {
                if(busy)return
                busy=true;backgroundReading=background;error="";confirmed=false
                coroutine.launch {
                    try { action() }
                    catch(e:CancellationException){throw e}
                    catch(e:Exception) {
                        modeReady=false
                        if(!background) { preview=null;payment=null;historicalSnapshot=null;savedSnapshot=null;stalePreview=null;target=null;confirmSave=false;confirmAll=false;deleteProof=null }
                        error=if(background) "后台核对未完成，保留上次显示；请手动刷新后操作。" else e.message ?: "财务操作未确认，请联网核对"
                    }
                    finally {
                        try { pending=withContext(Dispatchers.IO){controller.hasPending(scope.copy(day=BusinessDayClock.currentDay()))} }
                        catch(e:CancellationException){throw e}
                        catch(_:Exception){pending=true}
                        backgroundReading=false;busy=false
                    }
                }
            }
            LaunchedEffect(scope) { run { refresh() } }
            // Opportunistic evidence observation, never a settlement or a
            // background job after the screen closes. Keep ordinary refresh
            // and actual finance writes independent of observation failure.
            val captureReady by rememberUpdatedState(canEdit && !editing &&
                !confirmSave && !confirmAll && deleteProof==null && target == null && payment == null && preview?.kind == "profit" && db != null)
            LaunchedEffect(scope) {
                while (true) {
                    delay(15000)
                    if (!captureReady || !DirectBusinessV115.claimFundCapture(scope, android.os.SystemClock.elapsedRealtime())) continue
                    try {
                        requireSyncReady()
                        withContext(Dispatchers.IO) {
                            val result = cloud.directBusinessV115Call(session, book, scope, "/finance/fund-capture", scope.body())
                            check(result["book_id"] == scope.book && result["day"] == scope.day &&
                                result["finalized"] == false && result["can_settle"] == false)
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* Optional capture; retry on a later eligible interval. */ }
                }
            }
            // One stable, rate-limited observer. Sync generations are hints, not a
            // timer that clears/recreates the page. Saved plans, edits, historical
            // dates and confirmation dialogs never enter an automatic read.
            val idleRead by rememberUpdatedState(current && dataChanged && modeReady &&
                !busy && !editing && !ratioEditorOpen && !confirmSave && !confirmAll &&
                deleteProof==null && target==null && !pending && preview?.kind=="profit" && !confirmed)
            val refreshIdle by rememberUpdatedState<()->Unit>({ run(background=true){refresh(preserveDisplay=true)} })
            LaunchedEffect(scope) {
                while(true) {
                    delay(30000L)
                    if(idleRead) refreshIdle()
                }
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=14.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(originalDayLayout) {
                    DirectSettlementPageHeader()
                    CompactDateNavigator(label=null,date=day,modifier=Modifier.fillMaxWidth(),
                        chineseDisplay=true,showWeekday=true) { selected ->
                        if(selected>BusinessDayClock.currentDay()) error="不能选择未来营业日"
                        else if(!busy && !confirmSave && !confirmAll && deleteProof==null && target==null) onWorkDateChange?.invoke(selected)
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                        TextButton(enabled=!busy && !confirmAll && !confirmSave && deleteProof==null && target==null,onClick={editing=false;ratioEditorOpen=false;historyRefresh++;run{refresh()}}){Text("刷新")}
                    }
                } else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(if(profitOnly) "利润分配 · $day" else "当日结算 · $day",style=MaterialTheme.typography.titleMedium)
                    TextButton(enabled=!busy && deleteProof==null,onClick={editing=false;run{refresh()}}){Text("刷新")}
                }
                if(busy && !backgroundReading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
                if(dataChanged && current)
                    Text("账本数据已更新；保留当前显示，结算前请核对最新数据。",style=MaterialTheme.typography.bodySmall,color=Color.Gray)
                if(ruleNotice.isNotBlank()) Text(ruleNotice,style=MaterialTheme.typography.bodySmall)
                if(pending) {
                    Text("有待核对的财务操作，先查询原操作结果。累计结清重试请使用资金余额页面。")
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled=!busy,onClick={run{
                            val actual=scope.copy(day=BusinessDayClock.currentDay())
                            if(withContext(Dispatchers.IO){controller.recover(actual)}!=null)latestChanged()
                            refresh()
                        }}){Text("核对结果")}
                        OutlinedButton(enabled=!busy && current && allowEdit,onClick={run{
                            withContext(Dispatchers.IO){controller.retry(scope,BusinessDayClock.currentDay())};latestChanged();refresh()
                        }}){Text("重试原请求")}
                    }
                }
                historicalSnapshot?.let { snapshot -> DirectLegacyFinanceContent(snapshot,profitOnly) }
                val p=preview
                if(p!=null) {
                    val v=p.value
                    if(originalDayLayout) {
                        DirectSettlementSummaryCards(dailyMoney(v.revenue),dailyMoney(v.purchase),dailyMoney(v.profit))
                        DirectSettlementSummaryRow("经营费用",dailyMoney(v.expense))
                    } else {
                        Text("营业额 ${Form.amount(v.revenue)}　采购 ${Form.amount(v.purchase)}")
                        Text("开销 ${Form.amount(v.expense)}　利润 ${Form.amount(v.profit)}",style=MaterialTheme.typography.titleMedium)
                    }
                    if(v.unresolved.isNotEmpty()) Text("存在未明确收款归属，不能生成资金结算。",color=MaterialTheme.colorScheme.error)
                    if(p.kind=="profit") {
                        val showRatioEditor=ratioEditorOpen || inputs.values.any { it.isBlank() }
                        if(originalDayLayout) {
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                Text(if(v.profit<0) "当日亏损分担" else "当日利润分担",
                                    style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                                if(!showRatioEditor) TextButton(enabled=canEdit,onClick={ratioEditorOpen=true;editing=true;confirmed=false}) {
                                    Text("调整比例")
                                }
                            }
                            Text("金额按服务器当前预览显示，未确认保存不会改变已保存分配。",
                                style=MaterialTheme.typography.bodySmall,color=Color.Gray)
                        }
                        val visiblePartners=if(originalDayLayout && !showRatioEditor && !editing)
                            partners.filter { partner ->
                                val ratio=inputs[partner.id]?.let{runCatching{Form.parsePercent(it)}.getOrNull()}
                                ratio!=0L || v.shares[partner.id]?.let{it!=0L}==true
                            } else partners
                        visiblePartners.forEach { partner ->
                            if(originalDayLayout) {
                                Card(Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,
                                        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                        Column(Modifier.weight(1f)) {
                                            Text(partner.name,fontWeight=FontWeight.Bold)
                                            if(!showRatioEditor) Text(inputs[partner.id].orEmpty()+"%",style=MaterialTheme.typography.bodySmall,color=Color.Gray)
                                        }
                                        if(showRatioEditor) OutlinedTextField(value=inputs[partner.id].orEmpty(),onValueChange={if(canEdit){inputs=inputs+(partner.id to it);editing=true;confirmed=false}},
                                            label={Text("比例 %")},singleLine=true,enabled=canEdit,modifier=Modifier.weight(0.8f))
                                        else {
                                            val share=v.shares[partner.id]?.takeIf { !editing }
                                            Text(share?.let(::dailySigned) ?: "待预览",fontWeight=FontWeight.Bold,
                                                color=if(share==null) Color.Gray else if(share<0) MaterialTheme.colorScheme.error else DirectSettlementGreen)
                                        }
                                    }
                                }
                            } else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(partner.name)
                                    v.shares[partner.id]?.let { Text(if(editing) "待重新预览" else "分配 ${Form.amount(it)}") }
                                }
                                OutlinedTextField(value=inputs[partner.id].orEmpty(),onValueChange={if(canEdit){inputs=inputs+(partner.id to it);editing=true}},
                                    label={Text("比例 %")},singleLine=true,enabled=canEdit,modifier=Modifier.weight(1f))
                            }
                        }
                        if(originalDayLayout && visiblePartners.size<partners.size)
                            Text("另有 ${partners.size-visiblePartners.size} 名合伙人本次分配为0，仍参与资金轧差。",
                                style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                        if(profitOnly && !originalDayLayout && db != null) {
                            Text("资金中心",style=MaterialTheme.typography.labelMedium)
                            partners.forEach { partner ->
                                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                                    RadioButton(selected=ruleCenter==partner.id,enabled=canEdit,onClick={ruleCenter=partner.id;editing=true})
                                    Text(partner.name)
                                }
                            }
                            OutlinedButton(enabled=canEdit && ruleCenter.isNotBlank(), onClick={
                                val values=inputs.toMap(); val chosen=ruleCenter; val directory=partners.toList()
                                protectRules(day,"修改利润分配规则和资金中心") {
                                    run {
                                        requireSyncReady()
                                        withContext(Dispatchers.IO) {
                                            val native=db.getPartners()
                                            val draft=DirectProfitRulesV115.draft(directory,values,chosen,native.associate{it.id to it.name})
                                            val byId=native.associateBy{it.id}
                                            check(db.saveProfitRules(draft.rules.map { byId.getValue(it.nativeId) to (it.milliPercent/1000.0) },draft.centerId)) { "利润规则本机保存失败" }
                                        }
                                        controller.invalidate();preview=null;payment=null;editing=false
                                        ruleNotice="默认比例与资金中心已保存本机，联网同步确认后再生成结算。"
                                        latestChanged()
                                    }
                                }
                            },modifier=Modifier.fillMaxWidth()){Text("保存百分比规则")}
                        }
                        val validRatios=runCatching { Form.ratios(partners,inputs) }.getOrNull()
                        if(originalDayLayout && showRatioEditor) {
                            val total=runCatching { inputs.values.fold(0L){sum,raw->Math.addExact(sum,Form.parsePercent(raw))} }.getOrNull()
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                Text("比例合计 "+(total?.let{Form.percent(it)+"%"} ?: "—"),
                                    modifier=Modifier.weight(1f),color=if(validRatios!=null)DirectSettlementGreen else MaterialTheme.colorScheme.error)
                                TextButton(enabled=canEdit,onClick={
                                    inputs=Form.defaults(p.partners,p.value.ratios.ifEmpty{p.suggested})
                                    editing=false;ratioEditorOpen=false;confirmed=false
                                }){Text("取消调整")}
                            }
                        }
                        Button(enabled=canEdit && validRatios!=null,onClick={run{loadProfit(Form.ratios(partners,inputs));editing=false;ratioEditorOpen=false;confirmed=true}},modifier=Modifier.fillMaxWidth()){Text("预览利润分配")}
                        Button(enabled=canRecord && !editing && confirmed && v.ratios.isNotEmpty() && v.profit!=0L,onClick={confirmSave=true},modifier=Modifier.fillMaxWidth()){Text("保存当日分配")}
                        if(!profitOnly) {
                            if(originalDayLayout) {
                                HorizontalDivider()
                                DirectSettlementCashHeading()
                                DirectSettlementCheckCard(v.purchase,v.revenue,v.expense,v.shares.values.fold(0L,Math::addExact),
                                    "预览利润/亏损分担")
                            }
                            Button(enabled=canEdit && validRatios!=null && v.unresolved.isEmpty(),onClick={run{loadProfit(Form.ratios(partners,inputs),"cash");editing=false;ratioEditorOpen=false;confirmed=true}},modifier=Modifier.fillMaxWidth()){
                                Text(if(originalDayLayout) "生成当日资金轧差方案" else "预览资金结算")
                            }
                        }
                    } else {
                        if(originalDayLayout) {
                            DirectSettlementCashHeading()
                            DirectSettlementCheckCard(v.purchase,v.revenue,v.expense,v.shares.values.fold(0L,Math::addExact),
                                "预览利润/亏损分担")
                            Text("每人最终余额",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                            if(p.cashRows.isEmpty()) Text("个人轧差明细未返回，不按零处理。",style=MaterialTheme.typography.bodySmall,color=Color.Gray)
                            p.cashRows.forEach { row ->
                                DirectSettlementPartnerAmountsCard(row.name,row.purchasePaid,row.expensePaid,
                                    row.revenueReceived,row.profitShare,row.balance,null)
                            }
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                Text("最少转账方案",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                                p.cashCenterName?.let { Text("资金中心 · "+it,style=MaterialTheme.typography.bodySmall,color=DirectSettlementGreen) }
                            }
                            Text("服务器预览 · 尚未保存结算单",style=MaterialTheme.typography.bodySmall,color=Color.Gray)
                            if(p.transfers.isEmpty()) Text("本次预览无需转账",color=DirectSettlementGreen)
                            p.transfers.forEach { t->DirectSettlementTransferCard(t, false, false, {}) }
                            DirectSettlementShareButtons(scope,cloud,!busy && !pending && !dataChanged && confirmed && v.unresolved.isEmpty(),
                                "天鲜果业_当日结算预览_$day"){DirectSettlementShareLines.preview(p)}
                        } else p.transfers.forEach { t->Text("${t.fromName} → ${t.toName}　${Form.amount(t.amount)}") }
                        Button(enabled=canRecord && confirmed,onClick={confirmSave=true},modifier=Modifier.fillMaxWidth()){Text(if(originalDayLayout) "确认生成资金轧差方案" else "生成结算单")}
                        TextButton(enabled=!busy,onClick={run{refresh()}}){Text("返回")}
                    }
                }
                val pay=payment
                if(pay!=null) {
                    val localDisplay=savedSnapshot
                    if(originalDayLayout) {
                        val local=localDisplay?.bundle
                        DirectSettlementSummaryCards(dailyMoney(pay.revenue),local?.let { localMoney(it.settlement.purchaseCost) } ?: "—",dailyMoney(pay.profit))
                        Text("已保存结算依据",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                        if(localDisplay==null || local==null) Text("进货及个人明细待本机同步核对，未按零计入。",style=MaterialTheme.typography.bodySmall,color=Color.Gray)
                        else {
                            Text("进货及个人明细为本机已同步记录；转账金额以服务器核验结果为准。",style=MaterialTheme.typography.bodySmall,color=Color.Gray)
                            DirectSettlementStoredAllocations(localDisplay.allocations,local.settlement.profit)
                            DirectSettlementCashHeading()
                            DirectSettlementCheckCard(localFen(local.settlement.purchaseCost),pay.revenue,localFen(local.settlement.expense),
                                local.partners.fold(0L){n,row->Math.addExact(n,localFen(row.profitShare))},"已保存利润/亏损分担")
                            Text("每人最终余额",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                            local.partners.forEach { row ->
                                val balance=localFen(row.balance)
                                val related=pay.transfers.filter {
                                    if(balance>=0) it.to==row.partnerId.toString() else it.from==row.partnerId.toString()
                                }
                                val paid=related.fold(0L){n,t->Math.addExact(n,t.paid)}
                                DirectSettlementPartnerAmountsCard(row.partnerName,localFen(row.purchasePaid),localFen(row.expensePaid),
                                    localFen(row.revenueReceived),localFen(row.profitShare),balance,paid,
                                    if(pay.value.cutoffActive) "原轧差余额；累计结清覆盖后的余额请查看资金余额。" else null)
                            }
                        }
                        if(pay.value.stale) {
                            Card(colors=CardDefaults.cardColors(containerColor=Color(0xFFFFF3D6))) {
                                Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                    Text("结算后账目发生变化",fontWeight=FontWeight.Bold,color=Color(0xFF8A5A00))
                                    val fresh=stalePreview?.takeUnless{dataChanged}
                                    if(fresh!=null) {
                                        DirectSettlementSummaryRow("原轧差利润",dailyMoney(pay.profit))
                                        DirectSettlementSummaryRow("当前服务端预览利润",dailyMoney(fresh.profit))
                                        DirectSettlementSummaryRow("利润差额",dailySigned(Math.subtractExact(fresh.profit,pay.profit)))
                                        DirectSettlementSummaryRow("营业额差额",dailySigned(Math.subtractExact(fresh.revenue,pay.revenue)))
                                    } else Text("当前利润及金额差额待核对",style=MaterialTheme.typography.bodySmall)
                                    Text("原方案不会自动改写；请重新生成后再记录实际转账。",style=MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            Text("最少转账方案",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                            Text(when(pay.value.status){1L->"已结清";2L->"部分结算";else->"未结算"},style=MaterialTheme.typography.bodySmall)
                        }
                    } else Text("结算营业额 ${Form.amount(pay.revenue)}　利润 ${Form.amount(pay.profit)}")
                    Text(if(pay.value.cutoffActive) "当日存在累计结清，原结算单只读；请在资金余额核对" else if(pay.value.frozen) "已记录实际转账，结算依据已固定" else if(pay.value.stale) "营业数据已变化，请重新生成结算" else "结算单已保存")
                    if(!profitOnly) pay.transfers.forEach { t->
                        if(originalDayLayout) DirectSettlementTransferCard(t,true,canRecord && pay.value.mayPay(true)) {
                            target=t;paymentInput=Form.amount(t.amount)
                        } else {
                            Text("${t.fromName} → ${t.toName}　${Form.amount(t.amount)}")
                            Text("已记录 ${Form.amount(t.paid)}")
                            TextButton(enabled=canEdit && pay.value.mayPay(true),onClick={target=t;paymentInput=Form.amount(t.paid)}){Text("确认 / 撤销转账")}
                        }
                    }
                    if(originalDayLayout && pay.transfers.isEmpty()) Text("原结算单无需转账",color=DirectSettlementGreen)
                    val outstanding=runCatching { DirectDailyPaymentTargets.outstanding(pay.value) }.getOrNull()
                    if(originalDayLayout && outstanding!=null) {
                        Button(enabled=canRecord && pay.value.mayPay(true),onClick={confirmAll=true},
                            modifier=Modifier.fillMaxWidth()){Text("全部确认当日资金已结清")}
                    }
                    if(originalDayLayout) DirectSettlementShareButtons(scope,cloud,!busy && !pending && !dataChanged && !pay.value.stale,
                        "天鲜果业_当日结算_$day") {
                        val local=localDisplay?.bundle
                        val rows=local?.partners?.map { row ->
                            DirectBusinessV115Finance.CashRow(row.partnerId.toString(),row.partnerName,localFen(row.purchasePaid),
                                localFen(row.expensePaid),localFen(row.revenueReceived),localFen(row.profitShare),
                                localFen(row.shouldKeep),localFen(row.balance))
                        }.orEmpty()
                        DirectSettlementShareLines.saved(pay,local?.let{localFen(it.settlement.purchaseCost)},
                            local?.let{localFen(it.settlement.expense)},rows)
                    }
                    if(originalDayLayout && current && pay.value.mayDelete(true)) {
                        OutlinedButton(enabled=canRecord,onClick={deleteProof=pay},modifier=Modifier.fillMaxWidth(),
                            colors=ButtonDefaults.outlinedButtonColors(contentColor=MaterialTheme.colorScheme.error)) {
                            Text("删除未付款结算单")
                        }
                    }
                    if(!pay.value.cutoffActive && !pay.value.frozen && current) OutlinedButton(enabled=canEdit,onClick={run{loadProfit();confirmed=false}},modifier=Modifier.fillMaxWidth()){Text("调整利润 / 重新生成")}
                }
                if(originalDayLayout && current && (modeReady || preview!=null || payment!=null)) {
                    DirectRecentDailySettlements(cloud,session,book,scope,historyRefresh,
                        !busy && !confirmAll && !confirmSave && deleteProof==null && target==null) { selected ->
                        onWorkDateChange?.invoke(selected)
                    }
                    var showHistory by remember(scope){mutableStateOf(false)}
                    TextButton(onClick={showHistory=!showHistory}){Text(if(showHistory)"收起历史查询" else "更多历史查询")}
                    if(showHistory) DirectFinanceHistoryReportSection(cloud,session,book,scope)
                } else if(!profitOnly && current && modeReady) DirectFinanceHistoryReportSection(cloud,session,book,scope)
            }
            if(confirmSave && preview!=null) AlertDialog(onDismissRequest={confirmSave=false},title={Text("确认保存")},text={Text("按当前预览保存财务记录；不会执行真实银行转账。")},
                confirmButton={TextButton(enabled=canRecord,onClick={val proof=preview!!;confirmSave=false;run{
                    requireSyncReady();withContext(Dispatchers.IO){controller.save(scope,proof,BusinessDayClock.currentDay())};latestChanged();refresh()
                }}){Text("确认")}},dismissButton={TextButton(onClick={confirmSave=false}){Text("取消")}})
            deleteProof?.let { proof ->
                AlertDialog(onDismissRequest={deleteProof=null},title={Text("删除当日结算单")},text={
                    Text("仅删除 $day 尚未付款的资金轧差方案及其转账计划，保留利润分配、营业和采购。删除后可重新生成结算单，不会退回或转移实际资金。")
                },confirmButton={TextButton(enabled=canRecord && payment===proof && proof.value.mayDelete(true),onClick={
                    deleteProof=null;run {
                        requireSyncReady()
                        withContext(Dispatchers.IO){controller.deleteCash(scope,proof,BusinessDayClock.currentDay(),true)}
                        historyRefresh++;latestChanged();refresh()
                    }
                }){Text("确认删除",color=MaterialTheme.colorScheme.error)}},
                    dismissButton={TextButton(onClick={deleteProof=null}){Text("取消")}})
            }
            if(confirmAll && payment!=null) {
                val proof=payment!!
                val targets=runCatching { DirectDailyPaymentTargets.outstanding(proof.value) }.getOrNull()
                val rows=proof.transfers.filter{t->t.id?.let{it in targets.orEmpty().keys}==true}
                var actualTransferred by remember(proof){mutableStateOf(false)}
                AlertDialog(onDismissRequest={confirmAll=false},title={Text("全部确认当日结清")},text={
                    Column(Modifier.heightIn(max=340.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text("只记录实际已经完成的转账，不会执行银行转账。")
                        rows.forEach { t ->
                            Text("${t.fromName} → ${t.toName}　剩余 "+dailyMoney(Math.subtractExact(t.amount,t.paid)))
                        }
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(checked=actualTransferred,onCheckedChange={actualTransferred=it})
                            Text("已核对并实际完成上述全部剩余转账")
                        }
                    }
                },confirmButton={TextButton(enabled=canRecord && proof.value.mayPay(true) && targets!=null && actualTransferred,onClick={
                    confirmAll=false;run{
                        requireSyncReady()
                        withContext(Dispatchers.IO){controller.recordAll(scope,proof,BusinessDayClock.currentDay())}
                        latestChanged();refresh()
                    }
                }){Text("确认结清")}},dismissButton={TextButton(onClick={confirmAll=false}){Text("取消")}})
            }
            target?.let { t->AlertDialog(onDismissRequest={target=null},title={Text("实际已转账金额")},text={Column {
                Text("${t.fromName} → ${t.toName}")
                Text("方案 ${Form.amount(t.amount)} · 已结 ${Form.amount(t.paid)} · 剩 ${Form.amount(t.amount-t.paid)}")
                Text("输入本笔累计实际已转金额，默认全部结清；填0撤销记录，不会退回真实资金。")
                OutlinedTextField(value=paymentInput,onValueChange={paymentInput=it},singleLine=true)
            }},confirmButton={TextButton(enabled=canRecord && payment?.value?.mayPay(true)==true,onClick={
                val proof=payment!!;val input=paymentInput;target=null;run{
                    val value=Form.parsePayment(input,t.amount)
                    requireSyncReady();withContext(Dispatchers.IO){controller.record(scope,proof,mapOf(requireNotNull(t.id) to value),BusinessDayClock.currentDay())};latestChanged();refresh()
                }
            }){Text("结算")}},dismissButton={
                Row {
                    if(t.paid>0L) TextButton(enabled=canRecord && payment?.value?.mayPay(true)==true,onClick={
                        val proof=payment!!;target=null;run{
                            requireSyncReady()
                            withContext(Dispatchers.IO){controller.record(scope,proof,mapOf(requireNotNull(t.id) to 0L),BusinessDayClock.currentDay())}
                            latestChanged();refresh()
                        }
                    }){Text("改为未结算")}
                    TextButton(onClick={target=null}){Text("取消")}
                }
            }) }
        }
    }
}

/** Only previously saved native history. No getDailySummary, no local mutation,
 * no reconstruction from currently visible source sales. */
private data class DirectLegacyFinanceSnapshot(val bundle:CashSettlementBundle?,val allocations:List<ProfitDistributionRecord>)

private val DirectSettlementGreen=Color(0xFF13A868)
private val DirectSettlementSoftGreen=Color(0xFFE9F8F0)
private fun dailyMoney(fen:Long):String {
    val value=java.math.BigDecimal.valueOf(fen,2)
    return "¥"+(if(fen%100L==0L)value.stripTrailingZeros() else value).toPlainString()
}
private fun dailySigned(fen:Long):String = when {
    fen>0 -> "+"+dailyMoney(fen)
    fen<0 -> "-"+dailyMoney(Math.negateExact(fen))
    else -> dailyMoney(0)
}
private fun localFen(value:Double):Long = java.math.BigDecimal.valueOf(value).movePointRight(2).longValueExact()
private fun localMoney(value:Double):String = dailyMoney(localFen(value))

/** Strict display admission for saved native details. This is not a proof
 * for a financial write. No local daily-summary calculation or fallback. */
private fun verifiedLocalDailyDisplay(payment:DirectBusinessV115Finance.Payment,
    bundle:CashSettlementBundle?,allocations:List<ProfitDistributionRecord>):DirectLegacyFinanceSnapshot? {
    val b=bundle ?: return null
    val day=payment.scope.day
    if(b.settlement.date!=day || localFen(b.settlement.revenue)!=payment.revenue ||
        localFen(b.settlement.profit)!=payment.profit || b.settlement.status.toLong()!=payment.value.status) return null
    data class TransferKey(val from:String,val to:String,val amount:Long,val paid:Long,val fromName:String,val toName:String)
    val local=b.transfers.map {
        if(it.date!=day || it.settlementId!=b.settlement.id || it.settlementKind!="DAILY") return null
        TransferKey(it.fromPartnerId.toString(),it.toPartnerId.toString(),localFen(it.amount),localFen(it.settledAmount),it.fromPartnerName,it.toPartnerName)
    }
    val remote=payment.transfers.map { TransferKey(it.from,it.to,it.amount,it.paid,it.fromName,it.toName) }
    if(local.size!=remote.size || local.toSet().size!=local.size || local.toSet()!=remote.toSet()) return null
    val people=b.partners
    if(people.isEmpty() || people.map{it.partnerId}.distinct().size!=people.size ||
        people.any{it.date!=day || it.settlementId!=b.settlement.id}) return null
    val ids=people.map{it.partnerId.toString()}.toSet()
    if(remote.any{it.from !in ids || it.to !in ids}) return null
    fun sum(values:List<Long>)=values.fold(0L,Math::addExact)
    if(people.any {
        val paid=localFen(it.purchasePaid);val expense=localFen(it.expensePaid);val received=localFen(it.revenueReceived)
        val kept=localFen(it.shouldKeep)
        paid<0 || expense<0 || received<0 || sum(listOf(paid,expense,localFen(it.profitShare)))!=kept ||
            Math.subtractExact(kept,received)!=localFen(it.balance)
    }) return null
    if(sum(people.map{localFen(it.purchasePaid)})!=localFen(b.settlement.purchaseCost) ||
        sum(people.map{localFen(it.expensePaid)})!=localFen(b.settlement.expense) ||
        sum(people.map{localFen(it.revenueReceived)})!=payment.revenue ||
        sum(people.map{localFen(it.profitShare)})!=payment.profit ||
        sum(people.map{localFen(it.balance)})!=0L) return null
    val byId=people.associateBy{it.partnerId}
    if(allocations.map{it.partnerId}.distinct().size!=allocations.size ||
        allocations.any{it.date!=day || it.partnerId !in byId || !it.ratio.isFinite() || it.ratio !in 0.0..1.000001 ||
            localFen(it.allocatedProfit)!=localFen(byId.getValue(it.partnerId).profitShare)} ||
        sum(allocations.map{localFen(it.allocatedProfit)})!=payment.profit) return null
    return DirectLegacyFinanceSnapshot(b,allocations)
}

@Composable
private fun DirectSettlementCashHeading() {
    Text("资金轧差方案",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
    Text("当天未结清的金额会继续进入资金余额。",style=MaterialTheme.typography.bodySmall,color=Color.Gray)
}

@Composable
private fun DirectSettlementCheckCard(purchase:Long,revenue:Long,expense:Long,shares:Long,shareLabel:String) {
    Card(colors=CardDefaults.cardColors(containerColor=Color(0xFFF8FAFC))) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text("结算前核对",fontWeight=FontWeight.Bold)
            DirectSettlementSummaryRow("进货垫付合计",dailyMoney(purchase))
            DirectSettlementSummaryRow("实际收款合计",dailyMoney(revenue))
            DirectSettlementSummaryRow("费用垫付合计",dailyMoney(expense))
            DirectSettlementSummaryRow(shareLabel,dailyMoney(shares))
        }
    }
}

@Composable
private fun DirectSettlementStoredAllocations(rows:List<ProfitDistributionRecord>,profit:Double) {
    Text(if(profit<0) "当日亏损分担" else "当日利润分担",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
    rows.filter { kotlin.math.abs(it.allocatedProfit)>0.005 || kotlin.math.abs(it.ratio)>0.000001 }.forEach { row ->
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.partnerName,fontWeight=FontWeight.Bold)
                    Text(java.math.BigDecimal.valueOf(row.ratio).movePointRight(2).stripTrailingZeros().toPlainString()+"%",
                        style=MaterialTheme.typography.bodySmall,color=Color.Gray)
                }
                val value=localFen(row.allocatedProfit)
                Text(dailySigned(value),fontWeight=FontWeight.Bold,color=if(value<0)MaterialTheme.colorScheme.error else DirectSettlementGreen)
            }
        }
    }
}

@Composable
private fun DirectSettlementPartnerAmountsCard(name:String,purchase:Long,expense:Long,revenue:Long,
    share:Long,balance:Long,paid:Long?,statusNote:String?=null) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(11.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row {
                Text(name,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                Text(when {balance>0->"应收 "+dailyMoney(balance);balance<0->"应补 "+dailyMoney(Math.negateExact(balance));else->"已平"},
                    fontWeight=FontWeight.Bold,color=if(balance>0)DirectSettlementGreen else if(balance<0)MaterialTheme.colorScheme.error else Color.Gray)
            }
            Text("采购垫付 +${dailyMoney(purchase)} · 费用 +${dailyMoney(expense)} · "+
                (if(share<0) "亏损 -${dailyMoney(Math.negateExact(share))}" else "利润 +${dailyMoney(share)}")+
                " · 已收 -${dailyMoney(revenue)}",style=MaterialTheme.typography.bodySmall,color=Color.Gray)
            if(statusNote!=null) Text(statusNote,style=MaterialTheme.typography.labelSmall,color=Color.Gray)
            else if(paid==null) Text("服务器预览，尚未生成结算单。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
            else if(balance!=0L) {
                val need=if(balance<0)Math.negateExact(balance) else balance
                val remaining=(need-paid).coerceAtLeast(0L)
                Text(when {
                    paid==0L -> "当日资金：未结算 · 结转 "+dailyMoney(need)
                    remaining==0L -> "当日资金：已结清 "+dailyMoney(paid)
                    else -> "当日资金：已结 "+dailyMoney(paid)+" · 结转 "+dailyMoney(remaining)
                },style=MaterialTheme.typography.bodySmall,fontWeight=FontWeight.SemiBold,
                    color=if(remaining==0L)DirectSettlementGreen else Color.DarkGray)
            }
        }
    }
}

@Composable
private fun DirectSettlementTransferCard(t:DirectBusinessV115Finance.Transfer,saved:Boolean,canHandle:Boolean,onHandle:()->Unit) {
    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=DirectSettlementSoftGreen)) {
        Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("${t.fromName}  →  ${t.toName}",fontWeight=FontWeight.Bold)
                    Text(dailyMoney(t.amount),fontWeight=FontWeight.Bold,color=DirectSettlementGreen)
                }
                Text(if(!saved) "待生成结算单" else if(t.paid==t.amount) "已结清" else if(t.paid>0)
                    "已结 ${dailyMoney(t.paid)} · 剩 ${dailyMoney(t.amount-t.paid)}" else "未结算",
                    style=MaterialTheme.typography.labelSmall,color=Color.Gray)
            }
            if(saved) TextButton(enabled=canHandle,onClick=onHandle){Text("处理")}
        }
    }
}
@Composable
private fun DirectLegacyFinanceContent(snapshot:DirectLegacyFinanceSnapshot,profitOnly:Boolean) {
    fun fmt(v:Double)=java.math.BigDecimal.valueOf(v).setScale(2,java.math.RoundingMode.HALF_UP).toPlainString()
    Text("本机已同步的历史财务记录 · 只读",style=MaterialTheme.typography.labelMedium)
    Text("不重新计算历史营业额；本机记录可能尚未同步完整。",style=MaterialTheme.typography.bodySmall)
    val b=snapshot.bundle
    if(b!=null) {
        if(!profitOnly) {
            DirectSettlementSummaryCards("¥"+fmt(b.settlement.revenue),"¥"+fmt(b.settlement.purchaseCost),"¥"+fmt(b.settlement.profit))
            DirectSettlementSummaryRow("经营费用","¥"+fmt(b.settlement.expense))
            Text("最少转账方案",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
            b.transfers.forEach { t ->
                Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=DirectSettlementSoftGreen)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${t.fromPartnerName} → ${t.toPartnerName}　${fmt(t.amount)}",fontWeight=FontWeight.Bold)
                        Text("已记录 ${fmt(t.settledAmount)}",style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else {
            Text("营业额 ${fmt(b.settlement.revenue)}　采购 ${fmt(b.settlement.purchaseCost)}")
            Text("开销 ${fmt(b.settlement.expense)}　利润 ${fmt(b.settlement.profit)}")
        }
    }
    snapshot.allocations.forEach { a -> Text("${a.partnerName}　${fmt(a.ratio*100)}%　${fmt(a.allocatedProfit)}") }
    if(b==null && snapshot.allocations.isEmpty()) Text("本机未找到已保存的历史财务记录")
}


/** Bounded recent history, exclusively from the saved server snapshots.
 * Not a current balance and not a settlement authorization. */
@Composable
private fun DirectRecentDailySettlements(cloud:CloudSyncManager,session:com.tianxian.fruit.sync.CloudSession,
    book:LedgerBook,scope:DirectBusinessV115.Scope,refresh:Int,allowSelect:Boolean,onSelect:(String)->Unit) {
    var report by remember(scope,refresh){mutableStateOf<DirectFinanceHistoryReport.Report?>(null)}
    var issue by remember(scope,refresh){mutableStateOf(false)}
    var loading by remember(scope,refresh){mutableStateOf(true)}
    var retry by remember(scope,refresh){mutableStateOf(0)}
    LaunchedEffect(scope,refresh,retry) {
        loading=true;issue=false;report=null
        try {
            val today=java.time.LocalDate.parse(scope.day)
            val start=today.minusDays(30).toString()
            val end=today.minusDays(1).toString()
            val parsed=withContext(Dispatchers.IO) {
                val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/history-report",
                    scope.body()+mapOf("start" to start,"end" to end))
                DirectFinanceHistoryReport.parse(scope,start,end,raw)
            }
            check(cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey &&
                BusinessDayClock.currentDay()==scope.day)
            report=parsed
        } catch(e:CancellationException){throw e}
        catch(_:Exception){issue=true}
        finally{loading=false}
    }
    HorizontalDivider()
    Text("最近资金轧差记录",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
    if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if(issue) {
        Text("最近记录暂未核实",style=MaterialTheme.typography.bodySmall,color=Color.Gray)
        TextButton(onClick={retry++}){Text("重试")}
    }
    report?.let { r ->
        val saved=r.days.asReversed().filter{it.state=="SAVED"}.take(7)
        Text("近30天最近7条已核实日结 · 原方案状态",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
        if(saved.isEmpty()) Text("近30天没有已核实日结记录",style=MaterialTheme.typography.bodySmall)
        saved.forEach { d ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(d.date,fontWeight=FontWeight.Bold)
                        Text("营业 "+dailyMoney(requireNotNull(d.revenue))+" · 进货 "+dailyMoney(requireNotNull(d.purchase))+
                            " · 利润 "+dailyMoney(requireNotNull(d.profit)),style=MaterialTheme.typography.bodySmall)
                        Text("实转 "+dailyMoney(requireNotNull(d.paid))+" / "+dailyMoney(requireNotNull(d.planned)),
                            style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                    }
                    TextButton(enabled=allowSelect,onClick={onSelect(d.date)}) {
                        Text(when(d.status){1L->"已结清";2L->"部分结算";else->"未结算"}+" ›",
                            color=when(d.status){1L->DirectSettlementGreen;2L->Color(0xFF8A6D00);else->MaterialTheme.colorScheme.error})
                    }
                }
            }
        }
        if(!r.complete) Text("切换前或未保存的日期未列入；累计结清状态请查资金余额。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
    }
}
