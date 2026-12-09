package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.*
import com.tianxian.fruit.data.AppDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class MainSharedSource(val grant:UnifiedGrant,val row:SharedBusinessRow,val label:String)
private data class MainSharedPosition(val name:String,val id:String,val summary:SharedOwnSummary?,
    val sources:List<MainSharedSource>,val pending:List<String> = emptyList())
private data class MainSharedAction(val position:MainSharedPosition,val source:MainSharedSource?=null,val ownLifecycle:Boolean=false,val overnight:Boolean=false,val originalOvernight:Boolean=false)
private data class MainSharedReport(val positions:List<MainSharedPosition>,val unresolved:Int,val editSupported:Boolean,val ownLifecycleSupported:Boolean,val overnightSupported:Boolean,val outgoingPositions:List<MainSharedPosition>)

/** RC17 closeout: posted amounts and existing isolated operations in the main table, on explicit request.
 * These amounts are already included in the local ledger when synced; never add
 * them to todayRecords, derive a new sale, or silently alter a receipt draft. */
@Composable
internal fun SharedBusinessMainPanel(db:AppDatabase,session:CloudSession?,book:LedgerBook,day:String,dataVersion:Int,
    onRequestLeave:((()->Unit)->Unit),focusStore:String?=null,focusDelete:Boolean=false) {
    val client=remember(session,book.id,book.cloudBookId,book.permission,book.name,book.cloudEnabled) {
        if(session==null || !book.cloudEnabled || book.permission!="OWNER" ||
            V69ReadOnlyPolicy.isDedicated(book.name) || book.id!=book.cloudBookId) null
        else runCatching { UnifiedSharingClient(session,book.cloudBookId) }.getOrNull()
    } ?: return
    val context=LocalContext.current.applicationContext
    val runtime=remember(context){SharedImportRecoveryRuntime.get(context)}
    var expanded by remember(client,day,focusStore){mutableStateOf(focusStore!=null)}
    var reload by remember(client,day){mutableIntStateOf(0)}
    var report by remember(client,day,dataVersion){mutableStateOf<MainSharedReport?>(null)}
    var error by remember(client,day,dataVersion){mutableStateOf("")}
    var busy by remember(client,day,dataVersion){mutableStateOf(false)}
    var action by remember(client,day){mutableStateOf<MainSharedAction?>(null)}
    var actionBusy by remember(client,day){mutableStateOf(false)}
    var focusedOpened by remember(client,day,focusStore){mutableStateOf(false)}
    fun stillActive():Boolean {
        val selected=runtime.ledgerManager.currentBook()
        return client.sameSession(runtime.cloud.session()) && selected.cloudEnabled &&
            selected.permission=="OWNER" && selected.id==client.book &&
            selected.cloudBookId==client.book && !V69ReadOnlyPolicy.isDedicated(selected.name)
    }
    LaunchedEffect(client,day,dataVersion,expanded,reload,action!=null) {
        if(!expanded || action!=null) return@LaunchedEffect
        busy=true;report=null;error=""
        try {
            val next=withContext(Dispatchers.IO) {
                check(stillActive())
                check(client.formalBusinessSupported() || (book.name.startsWith("iOS_TEST_") && client.isolatedPromotionSupported())) { "当前服务器未开启共享营业入账核对" }
                val device=runtime.cloud.unifiedSharingDeviceId(client)
                val serverDay=client.backgroundAdmission(device) ?: error("当前设备未获共享营业准入")
                check(serverDay==day || client.historicalLifecycleSupported(day,serverDay)) { "历史营业暂未开放修改；记录日期 $day，服务器当天 $serverDay" }
                val center=client.center()
                val grants=center.grants.filter {
                    it.recipient==client.book && it.module==SharingModule.BUSINESS && it.state=="ACTIVE"
                }
                check(grants.size<=12) { "共享成员较多，请在共享管理中逐个核对" }
                val targets=linkedMapOf<String,String>()
                val sourceRows=linkedMapOf<String,MutableList<MainSharedSource>>()
                val pending=linkedMapOf<String,MutableList<String>>()
                var unresolved=0
                for(g in grants) {
                    check(stillActive())
                    val rows=client.businessDay(g,day)
                    unresolved+=rows.blocked
                    unresolved+=rows.rows.count{!it.mapped || it.targetStoreId==null}
                    val posting=client.postingPreview(g,day).rows.associateBy{it.id}
                    val mapped=rows.rows.filter{it.mapped && (focusStore==null || it.targetStoreId==focusStore)}.mapNotNull{it.targetStoreId}.distinct()
                    if(mapped.isEmpty()) continue
                    val names=client.businessMappings(g).targets.getValue("LOCATION").associate{it.id to it.name}
                    for(id in mapped) {
                        val name=checkNotNull(names[id]) { "位置映射已变化，请刷新" }
                        check(targets[id]==null || targets[id]==name) { "位置资料已变化，请刷新" }
                        targets[id]=name
                    }
                    rows.rows.filter{it.mapped && (focusStore==null || it.targetStoreId==focusStore)}.forEach{row->
                        val id=row.targetStoreId ?: return@forEach
                        val proof=posting[row.id]?.takeIf{it.version==row.version}
                        // Mapping alone is not a posting receipt. A stale preview is not authorization.
                        if(proof!=null && "ALREADY_BOUND" in proof.reasons) {
                            sourceRows.getOrPut(id){mutableListOf()}.add(
                                MainSharedSource(g,row,center.labels[g.source] ?: "共享账本 …"+g.source.takeLast(8)))
                        } else {
                            val reasons=proof?.reasons.orEmpty().map{client.postingReason(it)}
                            pending.getOrPut(id){mutableListOf()}.add(row.store+" "+row.revenue+" · 尚未入账"+
                                if(reasons.isEmpty()) "，等待同步" else "："+reasons.joinToString("、"))
                        }
                    }
                    check(targets.size<=24) { "共享位置较多，请在共享管理中逐个核对" }
                }
                val editSupported=grants.any{it.access==SharingAccess.EDIT} && client.isolatedSharedEditSupported()
                val ownLifecycleSupported=client.isolatedOwnLifecycleSupported()
                val overnightSupported=serverDay==day && client.isolatedOvernightEditSupported()
                val outgoingGrants=center.grants.filter{
                    it.source==client.book && it.module==SharingModule.BUSINESS && it.state=="ACTIVE"
                }
                val ownerEditSupported=outgoingGrants.isNotEmpty() && client.sharedOriginalLifecycleSupported()
                // Local position is only an identity hint, not evidence of posting.
                // The V100 read checks the exact source receipt and current row version.
                val outgoing=if((ownerEditSupported || overnightSupported) && outgoingGrants.isNotEmpty())
                    db.getDailyRecords(day).filter{!db.isV96SharedBusinessProtected(it.id) && (focusStore==null || db.getStoreSyncId(it.storeId)==focusStore)}.mapNotNull{record->
                        db.getStoreSyncId(record.storeId).takeIf{it.isNotBlank()}?.let{store->
                            val id=java.util.UUID.nameUUIDFromBytes(("store_daily_record|"+day+"|"+store).toByteArray(Charsets.UTF_8)).toString()
                            val candidates=if(ownerEditSupported) outgoingGrants.map{g->
                                MainSharedSource(g,SharedBusinessRow(id,record.storeName,"0.00",0L,false),
                                    center.labels[g.recipient] ?: "接收账本 …"+g.recipient.takeLast(8))
                            } else emptyList()
                            MainSharedPosition(record.storeName,store,null,candidates)
                        }
                    }.distinctBy{it.id} else emptyList()
                MainSharedReport(targets.entries.sortedBy{it.value}.map { (id,name) ->
                    check(stillActive())
                    val summary=if(sourceRows[id].isNullOrEmpty()) null else try { client.readOwnSummary(day,id,device) }
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){null}
                    if(summary!=null){
                        check(stillActive())
                        db.rememberV96SharedPosition(client.book,day,id,summary.version)
                    }
                    MainSharedPosition(name,id,summary,sourceRows[id].orEmpty().distinctBy{it.grant.source to it.row.id},pending[id].orEmpty())
                },unresolved,editSupported,ownLifecycleSupported,overnightSupported,outgoing)
            }
            if(stillActive()) {
                report=next
                if(focusStore!=null && !focusedOpened){
                    focusedOpened=true
                    val p=next.positions.singleOrNull{it.id==focusStore}
                    val summary=p?.summary
                    val source=p?.sources?.singleOrNull()?.takeIf{it.grant.access==SharingAccess.EDIT && next.editSupported}
                    // A pure shared position with exactly one editable source needs no extra selection.
                    if(p!=null && summary!=null && !summary.hasOwn && summary.current && source!=null && p.pending.isEmpty())
                        action=MainSharedAction(p,source)
                    else if(p!=null && summary!=null && summary.hasOwn && summary.current && next.ownLifecycleSupported && !focusDelete)
                        action=MainSharedAction(p,ownLifecycle=true)
                }
            }
        } catch(e:CancellationException){throw e}
        catch(e:Exception){error=if(e is IllegalStateException && e.message?.startsWith("历史营业暂未开放")==true) e.message.orEmpty() else "共享入账暂不能核对，请确认服务器能力及网络后刷新"}
        finally{busy=false}
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        TextButton(enabled=action==null,onClick={expanded=!expanded}){Text(if(expanded)"收起共享营业管理" else "本人／共享营业管理")}
        if(expanded) TextButton(enabled=!busy && action==null,onClick={reload++}){Text("刷新")}
    }
    if(expanded) {
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        report?.let{r->
            Text("服务器已入账分项 · 不再叠加到营业表合计",style=MaterialTheme.typography.bodySmall)
            if(r.positions.isEmpty())Text("暂无可核对的映射位置",style=MaterialTheme.typography.bodySmall)
            r.positions.forEach{p->
                key(p.id){
                    val s=p.summary
                    Text(p.name,style=MaterialTheme.typography.titleSmall)
                    p.pending.forEach{Text(it,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)}
                    if(s==null && p.sources.isNotEmpty())Text("已入账，但分项核对失败；不能修改汇总",style=MaterialTheme.typography.bodySmall)
                    else if(s==null)Text("尚无已入账共享营业",style=MaterialTheme.typography.bodySmall)
                    if(s!=null){
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            Text("本人 ${s.own}",style=MaterialTheme.typography.bodySmall)
                            Text("共享 ${s.shared}",style=MaterialTheme.typography.bodySmall)
                            Text("合计 ${s.total}",style=MaterialTheme.typography.bodySmall)
                        }
                        if(!s.current)Text("来源已有变化，以上仅为已入账金额",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                        if(!s.hasOwn && s.current && s.collectors.isNotEmpty()) {
                            TextButton(enabled=!busy && action==null,onClick={
                                onRequestLeave { if(stillActive()) action=MainSharedAction(p) }
                            }) {Text("新增本人营业")}
                        }
                        if(s.hasOwn && s.current && r.ownLifecycleSupported) {
                            TextButton(enabled=!busy && action==null,onClick={
                                onRequestLeave { if(stillActive()) action=MainSharedAction(p,ownLifecycle=true) }
                            }) {Text("修改／删除本人营业")}
                        }
                        if(s.hasOwn && s.current && r.overnightSupported) {
                            TextButton(enabled=!busy && action==null,onClick={
                                onRequestLeave{if(stillActive())action=MainSharedAction(p,overnight=true)}
                            }){Text("修正本人凌晨收款")}
                        }
                    }
                    if(s!=null && s.current && r.editSupported && p.sources.any{it.grant.access==SharingAccess.EDIT}) {
                        p.sources.filter{it.grant.access==SharingAccess.EDIT}.forEach{source->
                            TextButton(enabled=!busy && action==null,onClick={
                                onRequestLeave { if(stillActive()) action=MainSharedAction(p,source) }
                            }) {Text("修改原始营业 · "+source.label+" · "+source.row.store)}
                        }
                    }
                }
            }
            if(r.outgoingPositions.isNotEmpty()){
                HorizontalDivider()
                Text("本人原始营业 · 共享管理",style=MaterialTheme.typography.titleSmall)
                r.outgoingPositions.forEach{p->
                    key("outgoing",p.id) {
                        Text(p.name,style=MaterialTheme.typography.titleSmall)
                        p.sources.forEach{source->
                            TextButton(enabled=!busy && action==null,onClick={
                                onRequestLeave{if(stillActive())action=MainSharedAction(p,source)}
                            }){Text("修改／删除原始营业 · "+source.label)}
                        }
                        if(r.overnightSupported) TextButton(enabled=!busy && action==null,onClick={
                            onRequestLeave{if(stillActive())action=MainSharedAction(p,overnight=true,originalOvernight=true)}
                        }){Text("修正原始凌晨收款")}
                    }
                }
                Text("是否已入账由服务器核对；修改或删除原始营业将联动所有已入账账本。",style=MaterialTheme.typography.bodySmall)
            }
            if(r.unresolved>0)Text("${r.unresolved} 条来源尚需映射或核对",style=MaterialTheme.typography.bodySmall)
        }
    }
    action?.let{chosen->
        if(stillActive()) {
            val close={
                action=null
                actionBusy=false
                reload++
                Unit
            }
            AlertDialog(
                onDismissRequest={if(!actionBusy)close()},
                title={Text(day+" · "+chosen.position.name+" · "+when{chosen.overnight->"凌晨收款";chosen.ownLifecycle->"本人营业";chosen.source==null->"新增本人营业";else->"原始共享营业"})},
                text={
                    Column(Modifier.fillMaxWidth().heightIn(max=480.dp).verticalScroll(rememberScrollState())){
                        val source=chosen.source
                        if(chosen.overnight){
                            SharedOvernightEditPanel(db,client,day,chosen.position.id,chosen.originalOvernight,
                                chosen.position.summary,onChanged=close,onBusyChange={actionBusy=it})
                        }else if(chosen.ownLifecycle){
                            chosen.position.summary?.let{s->
                                SharedOwnLifecyclePanel(client,day,chosen.position.id,s,onChanged=close,onBusyChange={actionBusy=it})
                            }
                        }else if(source==null){
                            Text("仅录入本人实际营业，不得包含共享金额。请先核对最新入账。",style=MaterialTheme.typography.bodySmall)
                            SharedOwnPositionPanel(client,day,chosen.position.id,chosen.position.name,true,
                                onChanged=close,onBusyChange={actionBusy=it})
                        }else{
                            Text((if(source.grant.source==client.book)"接收方：" else "来源：")+source.label+" · "+source.row.store,style=MaterialTheme.typography.bodySmall)
                            SharedOriginalEditor(client,source.grant,day,source.row,true,
                                onChanged=close,onBusyChange={actionBusy=it},startDelete=focusDelete)
                        }
                    }
                },
                confirmButton={TextButton(enabled=!actionBusy,onClick=close){Text("关闭")}}
            )
        }
    }
}
