package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import java.math.BigDecimal
import java.math.RoundingMode
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.data.AppDatabase
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SharedCompletedActionDialog(row: SimpleSharedPurchaseClient.DailyRow,state: DailySharedPurchaseState,
    session: CloudSession?,cloud: CloudSyncManager,db: AppDatabase,onDismiss: ()->Unit,onSaved: ()->Unit,
    initialDelete: Boolean = false) {
    val scope=rememberCoroutineScope()
    val viewer=state.viewerBookId
    val current=state.rows.singleOrNull { it.sourceBookId==row.sourceBookId && it.item.syncId==row.item.syncId && it.orderSyncId==row.orderSyncId }
    val fresh=current==row && !state.stale && row.expiresAtMillis>System.currentTimeMillis()
    val eligible=fresh && state.completedCancelSupported && row.completedGrantRevision!=null && viewer!=null && session!=null &&
        row.pendingKey() !in state.deletingItems && row.pendingKey() !in state.pendingItems
    var preview by remember(row) { mutableStateOf<SimpleSharedPurchaseClient.CompletedPreview?>(null) }
    var action by remember(row) { mutableStateOf<String?>(null) }
    var busy by remember(row) { mutableStateOf(false) }
    var warning by remember(row) { mutableStateOf("") }
    var uncertain by remember(row) { mutableStateOf(false) }
    var quantity by remember(row) { mutableStateOf("") }
    var amount by remember(row) { mutableStateOf("") }
    var price by remember(row) { mutableStateOf("") }
    fun priceOf(q: String,a: String): String = runCatching {
        BigDecimal(a).divide(BigDecimal(q), 6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }.getOrDefault("")
    fun amountOf(q: String,p: String): String? = runCatching {
        BigDecimal(q).multiply(BigDecimal(p)).setScale(2,RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }.getOrNull()
    fun validEdit(): Boolean = runCatching {
        val q=BigDecimal(quantity); val a=BigDecimal(amount)
        val selected=preview?.lines?.single { it.syncId==row.item.syncId } ?: return@runCatching false
        quantity.matches(Regex("^[0-9]{1,20}(\\.[0-9]{1,3})?$")) &&
            amount.matches(Regex("^[0-9]{1,20}(\\.[0-9]{1,3})?$")) &&
            q.signum()>0 && a.signum()>=0 && q<=BigDecimal("1000000") && a<=BigDecimal("1000000") &&
            q.stripTrailingZeros().scale()<=3 && a.stripTrailingZeros().scale()<=2 &&
            a.divide(q,12,RoundingMode.HALF_UP)<=BigDecimal("1000000") &&
            (q.compareTo(BigDecimal(selected.quantity))!=0 || a.compareTo(BigDecimal(selected.amount))!=0)
    }.getOrDefault(false)
    fun load() {
        val active=session ?: return
        val bid=viewer ?: return
        val device=cloud.simplePurchaseDeviceId() ?: return
        busy=true;warning="";preview=null;action=null;uncertain=false
        scope.launch {
            try {
                preview=withContext(Dispatchers.IO) {
                    check(cloud.session()==active) { "当前登录已变化" }
                    SimpleSharedPurchaseClient(active).previewCompleted(row,state.purchaseDate,bid,device)
                }
                val selected=preview!!.lines.single { it.syncId==row.item.syncId }
                quantity=BigDecimal(selected.quantity).stripTrailingZeros().toPlainString()
                amount=BigDecimal(selected.amount).stripTrailingZeros().toPlainString()
                price=priceOf(quantity,amount)
                action=if (initialDelete) "DELETE" else if (state.completedEditSupported) "EDIT" else null
            } catch(e: CancellationException) { throw e }
            catch(e: CloudApiException) { warning=when(e.statusCode) {
                401,403,410 -> "共享授权或采购人不符合操作条件"
                409 -> "采购关联、结算或同步状态尚未核对，请到来源账本检查"
                else -> "暂不能核对采购，请刷新重试"
            }} catch(_: Exception) { warning="暂不能核对采购，请刷新重试" }
            finally { busy=false }
        }
    }
    LaunchedEffect(row, eligible) {
        if (eligible && !busy && preview == null && !uncertain && warning.isBlank()) load()
    }
    val p=preview
    AlertDialog(onDismissRequest={ if (!busy) onDismiss() },title={ Text("已完成采购 · ${row.item.name}") },text={
        Column(Modifier.heightIn(max=360.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            PurchaseEditingHint(row.item.buyerName,row.sourceBookName)
            Text("数量 ${row.item.actualQuantity.ifBlank { row.item.quantity }}${row.item.unit} · ${purchaseProgressAmount(listOf(row.item.actualAmount))}")
            if (!state.completedCancelSupported) Text("当前服务器尚未开放跨账本已完成采购删除或恢复；请在来源账本操作。")
            else if (!fresh && !uncertain) Text("共享记录已变化，请关闭后刷新。")
            if (p!=null) {
                Text("整张采购单：${p.lines.size}项 · ${purchaseProgressAmount(listOf(p.total))}")
                p.lines.forEach { line -> Text("${line.name}  ${line.quantity}${line.unit}  ${purchaseProgressAmount(listOf(line.amount))}",style=MaterialTheme.typography.bodySmall) }
                if (action=="EDIT") {
                    Text("仅修改当前商品，保留原订单和其他商品。")
                    if (p.mirrorCount>0) Text("已入账副本与来源采购同一事务修改。")
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value=quantity,onValueChange={ q ->
                            quantity=q
                            // Keep total authoritative when quantity changes;
                            // the explicitly edited unit price recalculates total.
                            price=priceOf(q,amount)
                        },label={Text("数量 · ${row.item.unit}")},singleLine=true,enabled=!busy&&!uncertain,
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.weight(1f))
                        OutlinedTextField(value=price,onValueChange={ v ->
                            price=v
                            amount=amountOf(quantity,v).orEmpty()
                        },label={Text("单价")},singleLine=true,enabled=!busy&&!uncertain,
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.weight(1f))
                    }
                    OutlinedTextField(value=amount,onValueChange={ v -> amount=v;price=priceOf(quantity,v) },
                        label={Text("总金额")},singleLine=true,enabled=!busy&&!uncertain,
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth())
                    Text("总金额为入账依据；数量或金额有变化后才能保存。",style=MaterialTheme.typography.bodySmall)
                    if (!uncertain) Row {
                        if (p.canRestore) TextButton(enabled=eligible&&!busy,onClick={ action="RESTORE" }) { Text("恢复待采购") }
                        TextButton(enabled=eligible&&!busy,onClick={ action="DELETE" }) { Text("删除整单",color=MaterialTheme.colorScheme.error) }
                    }
                } else {
                    if (p.mirrorCount>0) Text("同时撤销本账本已核对的共享入账副本。")
                    Text("恢复和删除均作用于上方整张采购单，不是只删除当前商品。",style=MaterialTheme.typography.bodySmall)
                    if (action!=null) Text(if (action=="RESTORE") "确认恢复待采购？原正式采购单将撤销。" else "确认删除整张采购单？关联待采购也将删除，不再恢复。",color=MaterialTheme.colorScheme.error)
                }
            }
            if (warning.isNotBlank()) Text(warning,color=MaterialTheme.colorScheme.error)
            if (busy) Text("正在核对，请勿重复操作…")
        }
    },confirmButton={
        if (p==null) {
            if (warning.isNotBlank()) TextButton(enabled=eligible&&!busy,onClick={ load() }) { Text("重试") }
        }
        else if (action==null) Row {
            if (p.canRestore) TextButton(enabled=eligible&&!busy,onClick={ action="RESTORE" }) { Text("恢复待采购") }
            TextButton(enabled=eligible&&!busy,onClick={ action="DELETE" }) { Text("删除整单",color=MaterialTheme.colorScheme.error) }
        } else TextButton(enabled=(eligible||uncertain)&&!busy&&
            (action!="EDIT" || (state.completedEditSupported || uncertain) && validEdit()),onClick={
            if (busy) return@TextButton
            val active=session ?: return@TextButton
            val bid=viewer ?: return@TextButton
            val mode=action ?: return@TextButton
            val submittedQuantity=quantity
            val submittedAmount=amount
            busy=true;warning=""
            state.deletingItems=state.deletingItems+row.pendingKey()
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        if (mode=="EDIT") cloud.editCompletedSharedPurchase(db,active,bid,row,state.purchaseDate,p,submittedQuantity,submittedAmount)
                        else cloud.cancelCompletedSharedPurchase(db,active,bid,row,state.purchaseDate,p,mode)
                    }
                    SharedPurchaseImportBridge.requestRefresh(active,bid)
                    SharedPurchaseRefreshBus.publish(active,bid,state.purchaseDate)
                    state.refresh()
                    onSaved()
                } catch(e: CancellationException) { throw e }
                catch(e: Exception) {
                    uncertain=true
                    warning="结果尚未确认：请先刷新共享清单；如原记录仍在，可按原操作重试。"
                    state.refresh()
                } finally { busy=false; state.deletingItems=state.deletingItems-row.pendingKey() }
            }
        }) { Text(if (uncertain) "核对原请求" else if(action=="EDIT") "保存修改" else "确认",
            color=if(action=="EDIT") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
    },dismissButton={
        Row {
            if (p!=null && action in setOf("RESTORE","DELETE") && !uncertain && !initialDelete)
                TextButton(enabled=!busy,onClick={ action=if(state.completedEditSupported) "EDIT" else null }) { Text("返回") }
            TextButton(enabled=!busy,onClick=onDismiss) { Text("关闭") }
        }
    })
}

/** The historical mirror is never edited or deleted locally. Resolve the
 * exact source line through the authenticated dated board, without changing
 * the selected work date or starting another polling loop. */
internal data class SharedHistorySelection(val date: String,val orderId: Long,val itemId: Long,val delete: Boolean)

@Composable
internal fun SharedHistoryActionDialog(selection: SharedHistorySelection,book: LedgerBook,
    session: CloudSession?,cloud: CloudSyncManager,db: AppDatabase,onDismiss: ()->Unit,onSaved: ()->Unit) {
    val viewer=book.cloudBookId.ifBlank { book.id }
    val state=remember(selection,viewer,session?.token) { DailySharedPurchaseState(selection.date,viewer) }
    var row by remember(state) { mutableStateOf<SimpleSharedPurchaseClient.DailyRow?>(null) }
    var loading by remember(state) { mutableStateOf(true) }
    var failure by remember(state) { mutableStateOf("") }
    var serial by remember(state) { mutableIntStateOf(0) }
    LaunchedEffect(state,serial) {
        loading=true; failure=""; row=null
        try {
            val active=session ?: error("请先登录云端账号")
            val found=withContext(Dispatchers.IO) {
                check(book.cloudEnabled && cloud.session()==active) { "账本或账号状态已变化" }
                val pair=db.sharedMirrorIdentity(selection.date,selection.orderId,selection.itemId)
                    ?: error("本账本共享入账记录已变化，请刷新")
                val api=SimpleSharedPurchaseClient(active)
                val caps=api.capabilities()
                check(caps.daily && caps.completedCancel) { "服务器尚未支持共享采购操作" }
                val candidates=api.parseDay(api.dayRaw(selection.date,viewer,caps.period),selection.date)
                    .filter { it.item.status=="COMPLETED" &&
                        SharedPurchaseProgressDedup.matchesMirror(viewer,it.sourceBookId,it.orderSyncId,it.item.syncId,pair.first,pair.second) }
                check(candidates.size==1) { "来源采购或共享授权已变化，暂不能操作" }
                check(cloud.session()==active && db.sharedMirrorIdentity(selection.date,selection.orderId,selection.itemId)==pair) {
                    "账本记录已变化，请刷新"
                }
                candidates.single() to caps.completedEdit
            }
            state.rows=listOf(found.first); state.stale=false; state.completedCancelSupported=true
            state.completedEditSupported=found.second
            row=found.first
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) { failure=e.message ?: "来源采购核对失败" }
        finally { loading=false }
    }
    val matched=row
    if (matched!=null) {
        SharedCompletedActionDialog(matched,state,session,cloud,db,onDismiss=onDismiss,onSaved={
            cloud.scheduleAutoSync(book,purchasePriority=true)
            onSaved()
        },initialDelete=selection.delete)
    } else AlertDialog(onDismissRequest=onDismiss,title={ Text("共享入账采购") },
        text={ Text(if (loading) "正在自动核对原采购身份…" else failure) },
        confirmButton={ if (!loading) TextButton(onClick={ serial++ }) { Text("重试") } },
        dismissButton={ TextButton(onClick=onDismiss) { Text("关闭") } })
}
