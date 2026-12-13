package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
    protectRules: (String, String, () -> Unit) -> Unit = { _,_,_ -> }) {
    val session=cloud.session()
    val identity=session?.let(::sharedBusinessSessionKey)
    if(session==null || identity==null || !book.cloudEnabled || book.cloudBookId.isBlank() || book.permission!="OWNER") {
        Text("新版云端财务需要账本所有者登录；旧写入入口已停用。",modifier=Modifier.padding(12.dp))
        return
    }
    key(identity,book.id,book.cloudBookId,day,profitOnly) {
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
            var pending by remember { mutableStateOf(true) }
            var error by remember { mutableStateOf("") }
            var modeReady by remember { mutableStateOf(false) }
            var historicalSnapshot by remember { mutableStateOf<DirectLegacyFinanceSnapshot?>(null) }
            var preview by remember { mutableStateOf<DirectBusinessV115Finance.Preview?>(null) }
            var payment by remember { mutableStateOf<DirectBusinessV115Finance.Payment?>(null) }
            var partners by remember { mutableStateOf(emptyList<DirectBusinessV115Finance.Partner>()) }
            var inputs by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
            var editing by remember { mutableStateOf(false) }
            var confirmed by remember { mutableStateOf(false) }
            var currentDay by remember { mutableStateOf(BusinessDayClock.currentDay()) }
            var target by remember { mutableStateOf<DirectBusinessV115Finance.Transfer?>(null) }
            var paymentInput by remember { mutableStateOf("") }
            var confirmSave by remember { mutableStateOf(false) }
            var ruleCenter by remember { mutableStateOf("") }
            var ruleNotice by remember { mutableStateOf("") }
            suspend fun requireSyncReady() = withContext(Dispatchers.IO) {
                val local = requireNotNull(db) { "本机账本不可用" }
                check(local.ledgerId == book.id && cloud.session()?.let(::sharedBusinessSessionKey) == identity &&
                    DirectProfitRulesV115.canWrite(local.getPendingSyncChangeCount(), local.getManualSyncConflictCount(),
                        controller.hasPending(scope), scope.day == BusinessDayClock.currentDay())) { "本机有待上传数据、同步冲突或待核对操作，请先同步并刷新" }
            }
            val current=day==currentDay
            val canEdit=allowEdit && current && modeReady && !pending && !busy
            // Keep the date fence current even if the screen stays open at rollover.
            LaunchedEffect(scope) { while(true) { currentDay=BusinessDayClock.currentDay();delay(1000) } }
            suspend fun verifyMode():DirectBusinessV115History.Route {
                val operating=BusinessDayClock.currentDay()
                val liveScope=scope.copy(day=operating)
                val p=withContext(Dispatchers.IO) {
                    DirectBusinessV115.preferences(liveScope,cloud.directBusinessV115Call(session,book,liveScope,"/preferences",liveScope.body()))
                }
                val route=DirectBusinessV115History.route(p,day,operating)
                check(route!=DirectBusinessV115History.Route.BLOCK) { "请先在共享管理启用新版结算" }
                modeReady=route==DirectBusinessV115History.Route.CURRENT_DIRECT
                return route
            }
            suspend fun loadProfit(ratios:List<DirectBusinessV115.Ratio>?=null,kind:String="profit") {
                val p=withContext(Dispatchers.IO){controller.readPreview(scope,kind,ratios)}
                check(p.partners.isNotEmpty()) { "合伙人资料未完整返回" }
                preview=p;payment=null;partners=p.partners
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
                payment=p;preview=null;return true
            }
            suspend fun refresh() {
                preview=null;payment=null;historicalSnapshot=null;modeReady=false;confirmed=false
                val route=verifyMode()
                suspend fun readHistoricalCache() {
                    val local=requireNotNull(db) { "本机历史记录不可用" }
                    historicalSnapshot=withContext(Dispatchers.IO) {
                        DirectLegacyFinanceSnapshot(local.getCashSettlement(day),local.getProfitDistribution(day))
                    }
                }
                if(route==DirectBusinessV115History.Route.HISTORICAL_CACHE) { readHistoricalCache();return }
                if(loadPayment()) return
                if(route==DirectBusinessV115History.Route.HISTORICAL_DIRECT) { readHistoricalCache();return }
                loadProfit()
            }
            fun run(action:suspend ()->Unit) {
                if(busy)return
                busy=true;error="";confirmed=false
                coroutine.launch {
                    try { action() }
                    catch(e:CancellationException){throw e}
                    catch(e:Exception) { preview=null;payment=null;historicalSnapshot=null;target=null;confirmSave=false;error=e.message ?: "财务操作未确认，请联网核对" }
                    finally {
                        try { pending=withContext(Dispatchers.IO){controller.hasPending(scope.copy(day=BusinessDayClock.currentDay()))} }
                        catch(e:CancellationException){throw e}
                        catch(_:Exception){pending=true}
                        busy=false
                    }
                }
            }
            LaunchedEffect(scope) { run { refresh() } }
            // Opportunistic evidence observation, never a settlement or a
            // background job after the screen closes. Keep ordinary refresh
            // and actual finance writes independent of observation failure.
            val captureReady by rememberUpdatedState(canEdit && !editing &&
                !confirmSave && target == null && payment == null && preview?.kind == "profit" && db != null)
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
            // Read-only refresh of the current data while idle; do not replace a user
            // edited percentage/amount or an explicit write preview during confirmation.
            LaunchedEffect(scope,busy,editing,confirmSave,target,pending,preview?.kind,confirmed) {
                if(!busy && !editing && !confirmSave && target==null && !pending && preview?.kind!="cash" && !confirmed) {
                    delay(15000);run { refresh() }
                }
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(if(profitOnly) "利润分配 · $day" else "当日结算 · $day",style=MaterialTheme.typography.titleMedium)
                    TextButton(enabled=!busy,onClick={editing=false;run{refresh()}}){Text("刷新")}
                }
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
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
                if(!profitOnly && current && modeReady) DirectFinanceHistoryReportSection(cloud,session,book,scope)
                historicalSnapshot?.let { snapshot -> DirectLegacyFinanceContent(snapshot,profitOnly) }
                val p=preview
                if(p!=null) {
                    val v=p.value
                    Text("营业额 ${Form.amount(v.revenue)}　采购 ${Form.amount(v.purchase)}")
                    Text("开销 ${Form.amount(v.expense)}　利润 ${Form.amount(v.profit)}",style=MaterialTheme.typography.titleMedium)
                    if(v.unresolved.isNotEmpty()) Text("存在未明确收款归属，不能生成资金结算。",color=MaterialTheme.colorScheme.error)
                    if(p.kind=="profit") {
                        partners.forEach { partner ->
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(partner.name)
                                    v.shares[partner.id]?.let { Text(if(editing) "待重新预览" else "分配 ${Form.amount(it)}") }
                                }
                                OutlinedTextField(value=inputs[partner.id].orEmpty(),onValueChange={if(canEdit){inputs=inputs+(partner.id to it);editing=true}},
                                    label={Text("比例 %")},singleLine=true,enabled=canEdit,modifier=Modifier.weight(1f))
                            }
                        }
                        if(profitOnly && db != null) {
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
                        Button(enabled=canEdit,onClick={run{loadProfit(Form.ratios(partners,inputs));editing=false;confirmed=true}},modifier=Modifier.fillMaxWidth()){Text("预览利润分配")}
                        Button(enabled=canEdit && !editing && confirmed && v.ratios.isNotEmpty() && v.profit!=0L,onClick={confirmSave=true},modifier=Modifier.fillMaxWidth()){Text("保存当日分配")}
                        if(!profitOnly) OutlinedButton(enabled=canEdit,onClick={run{loadProfit(Form.ratios(partners,inputs),"cash");editing=false;confirmed=true}},modifier=Modifier.fillMaxWidth()){Text("预览资金结算")}
                    } else {
                        p.transfers.forEach { t->Text("${t.fromName} → ${t.toName}　${Form.amount(t.amount)}") }
                        Button(enabled=canEdit && confirmed,onClick={confirmSave=true},modifier=Modifier.fillMaxWidth()){Text("生成结算单")}
                        TextButton(enabled=!busy,onClick={run{refresh()}}){Text("返回")}
                    }
                }
                val pay=payment
                if(pay!=null) {
                    Text("结算营业额 ${Form.amount(pay.revenue)}　利润 ${Form.amount(pay.profit)}")
                    Text(if(pay.value.cutoffActive) "当日存在累计结清，原结算单只读；请在资金余额核对" else if(pay.value.frozen) "已记录实际转账，结算依据已固定" else if(pay.value.stale) "营业数据已变化，请重新生成结算" else "结算单已保存")
                    if(!profitOnly) pay.transfers.forEach { t->
                        Text("${t.fromName} → ${t.toName}　${Form.amount(t.amount)}")
                        Text("已记录 ${Form.amount(t.paid)}")
                        TextButton(enabled=canEdit && pay.value.mayPay(true),onClick={target=t;paymentInput=Form.amount(t.paid)}){Text("确认 / 撤销转账")}
                    }
                    if(!pay.value.cutoffActive && !pay.value.frozen && current) OutlinedButton(enabled=canEdit,onClick={run{loadProfit();confirmed=false}}){Text("调整利润 / 重新生成")}
                }
            }
            if(confirmSave && preview!=null) AlertDialog(onDismissRequest={confirmSave=false},title={Text("确认保存")},text={Text("按当前预览保存财务记录；不会执行真实银行转账。")},
                confirmButton={TextButton(enabled=canEdit,onClick={val proof=preview!!;confirmSave=false;run{
                    requireSyncReady();withContext(Dispatchers.IO){controller.save(scope,proof,BusinessDayClock.currentDay())};latestChanged();refresh()
                }}){Text("确认")}},dismissButton={TextButton(onClick={confirmSave=false}){Text("取消")}})
            target?.let { t->AlertDialog(onDismissRequest={target=null},title={Text("实际已转账金额")},text={Column {
                Text("${t.fromName} → ${t.toName}，上限 ${Form.amount(t.amount)}；填0撤销记录，不会退回真实资金。")
                OutlinedTextField(value=paymentInput,onValueChange={paymentInput=it},singleLine=true)
            }},confirmButton={TextButton(enabled=canEdit && payment?.value?.mayPay(true)==true,onClick={
                val proof=payment!!;val input=paymentInput;target=null;run{
                    val value=Form.parsePayment(input,t.amount)
                    requireSyncReady();withContext(Dispatchers.IO){controller.record(scope,proof,mapOf(requireNotNull(t.id) to value),BusinessDayClock.currentDay())};latestChanged();refresh()
                }
            }){Text("确认")}},dismissButton={TextButton(onClick={target=null}){Text("取消")}}) }
        }
    }
}

/** Only previously saved native history. No getDailySummary, no local mutation,
 * no reconstruction from currently visible source sales. */
private data class DirectLegacyFinanceSnapshot(val bundle:CashSettlementBundle?,val allocations:List<ProfitDistributionRecord>)
@Composable
private fun DirectLegacyFinanceContent(snapshot:DirectLegacyFinanceSnapshot,profitOnly:Boolean) {
    fun fmt(v:Double)=java.math.BigDecimal.valueOf(v).setScale(2,java.math.RoundingMode.HALF_UP).toPlainString()
    Text("本机已同步的历史财务记录 · 只读",style=MaterialTheme.typography.labelMedium)
    Text("不重新计算历史营业额；本机记录可能尚未同步完整。",style=MaterialTheme.typography.bodySmall)
    val b=snapshot.bundle
    if(b!=null) {
        Text("营业额 ${fmt(b.settlement.revenue)}　采购 ${fmt(b.settlement.purchaseCost)}")
        Text("开销 ${fmt(b.settlement.expense)}　利润 ${fmt(b.settlement.profit)}")
        if(!profitOnly) b.transfers.forEach { t ->
            Text("${t.fromPartnerName} → ${t.toPartnerName}　${fmt(t.amount)}")
            Text("已记录 ${fmt(t.settledAmount)}",style=MaterialTheme.typography.bodySmall)
        }
    }
    snapshot.allocations.forEach { a -> Text("${a.partnerName}　${fmt(a.ratio*100)}%　${fmt(a.allocatedProfit)}") }
    if(b==null && snapshot.allocations.isEmpty()) Text("本机未找到已保存的历史财务记录")
}
