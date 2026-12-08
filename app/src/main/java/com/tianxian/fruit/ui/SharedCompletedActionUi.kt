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
                if (initialDelete) action="DELETE"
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
                if (p.mirrorCount>0) Text("同时撤销本账本已核对的共享入账副本。")
                Text("恢复和删除均作用于上方整张采购单，不是只删除当前商品。",style=MaterialTheme.typography.bodySmall)
                if (action!=null) Text(if (action=="RESTORE") "确认恢复待采购？原正式采购单将撤销。" else "确认删除整张采购单？关联待采购也将删除，不再恢复。",color=MaterialTheme.colorScheme.error)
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
        } else TextButton(enabled=(eligible||uncertain)&&!busy,onClick={
            val active=session ?: return@TextButton
            val bid=viewer ?: return@TextButton
            val mode=action ?: return@TextButton
            busy=true;warning=""
            state.deletingItems=state.deletingItems+row.pendingKey()
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { cloud.cancelCompletedSharedPurchase(db,active,bid,row,state.purchaseDate,p,mode) }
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
        }) { Text(if (uncertain) "核对原请求" else "确认",color=MaterialTheme.colorScheme.error) }
    },dismissButton={ TextButton(enabled=!busy,onClick=onDismiss) { Text("关闭") } })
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
                candidates.single()
            }
            state.rows=listOf(found); state.stale=false; state.completedCancelSupported=true
            row=found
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
