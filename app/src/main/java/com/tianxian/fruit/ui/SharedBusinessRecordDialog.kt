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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class RecordSource(val grant:UnifiedGrant,val row:SharedBusinessRow,val label:String)
private data class RecordParts(val summary:SharedOwnSummary,val sources:List<RecordSource>,
    val canEdit:Boolean,val canOwn:Boolean,val canPromote:Boolean,val canOvernight:Boolean,val deletePreviewOnly:Boolean=false)

/** Open from the ordinary row. Only a mixed row needs component selection.
 * Never write the aggregate to SQLite or infer edit permission from a mapping. */
@Composable
internal fun SharedBusinessRecordDialog(session:CloudSession?,book:LedgerBook,day:String,
    store:String,name:String,deleting:Boolean,onClose:()->Unit) {
    val context=LocalContext.current.applicationContext
    val runtime=remember(context){SharedImportRecoveryRuntime.get(context)}
    val client=remember(session,book.id,book.cloudBookId,book.permission,book.cloudEnabled) {
        if(session==null || !book.cloudEnabled || book.permission!="OWNER" ||
            book.id!=book.cloudBookId || V69ReadOnlyPolicy.isDedicated(book.name)) null
        else runCatching { UnifiedSharingClient(session,book.id) }.getOrNull()
    }
    var parts by remember(client,day,store){mutableStateOf<RecordParts?>(null)}
    var selected by remember(client,day,store){mutableStateOf<RecordSource?>(null)}
    var own by remember(client,day,store){mutableStateOf(false)}
    var promote by remember(client,day,store){mutableStateOf(false)}
    var busy by remember(client,day,store){mutableStateOf(false)}
    var editorBusy by remember(client,day,store){mutableStateOf(false)}
    var error by remember(client,day,store){mutableStateOf("")}
    var retry by remember(client,day,store){mutableIntStateOf(0)}
    fun active():Boolean {
        val current=runtime.ledgerManager.currentBook()
        return client!=null && client.sameSession(runtime.cloud.session()) &&
            current.id==book.id && current.cloudBookId==book.id &&
            current.permission=="OWNER" && current.cloudEnabled
    }
    LaunchedEffect(client,day,store,retry){
        parts=null;selected=null;own=false;promote=false;error=""
        if(client==null || store.isBlank()){error="当前账本或位置未获得共享营业权限";return@LaunchedEffect}
        busy=true
        try{
            val next=withContext(Dispatchers.IO){
                check(active())
                val device=runtime.cloud.unifiedSharingDeviceId(client)
                val serverDay=client.backgroundAdmission(device) ?: error("当前设备未获得营业共享授权")
                val currentDay=serverDay==day
                check(currentDay || client.historicalBusinessSupported(day,serverDay)){
                    "该营业日尚未开放历史修改权限"
                }
                val summary=client.readOwnSummary(day,store,device)
                val center=client.center()
                val sources=mutableListOf<RecordSource>()
                val grants=center.grants.filter{it.recipient==client.book && it.module==SharingModule.BUSINESS &&
                    it.state=="ACTIVE" && it.access!=SharingAccess.NONE}
                check(grants.size<=12)
                for(g in grants){
                    val referenceId=java.util.UUID.nameUUIDFromBytes(("store_daily_record|"+day+"|"+store).toByteArray(Charsets.UTF_8)).toString()
                    for(row in client.businessDay(g,day).rows){
                        if(row.directOriginal && row.referenceKnown && row.referenceRecordId==referenceId && row.referenceSourceVersion==row.version)
                            sources+=RecordSource(g,row,center.labels[g.source] ?: "共享账号 …"+g.source.takeLast(8))
                    }
                }
                check(sources.distinctBy{it.grant.source to it.row.id}.size==sources.size)
                check(sources.size==summary.sources){"共享来源已有变化，请先同步"}
                val canEdit=client.directBusinessCapabilities().second
                val only=sources.singleOrNull()
                val deletePreviewOnly=!summary.current && only!=null && canEdit &&
                    LegacySharedDeletePreviewPolicy.allowed(deleting, !currentDay, summary, only.grant, only.row, store)
                check(summary.current || deletePreviewOnly){"共享来源已有变化，修改需先完成核对；历史纯共享删除由服务器独立核对"}
                RecordParts(summary,sources,canEdit,!deletePreviewOnly && client.isolatedOwnLifecycleSupported(),
                    !deletePreviewOnly && currentDay && client.isolatedPromotionSupported(),
                    !deletePreviewOnly && currentDay && client.isolatedOvernightEditSupported(),deletePreviewOnly)
            }
            if(active()){
                parts=next
                if(!next.summary.hasOwn && next.sources.size==1 && next.canEdit &&
                    next.sources[0].grant.access==SharingAccess.EDIT) selected=next.sources[0]
            }
        }catch(e:CancellationException){throw e}
        catch(e:CloudApiException){error="营业记录核对失败（HTTP "+e.statusCode+"）："+(e.message ?: "请核对服务器")}
        catch(e:IllegalStateException){error=e.message ?: "营业记录暂不能修改，请先同步"}
        catch(_:Exception){error="营业记录核对失败，请同步后重试"}
        finally{busy=false}
    }
    AlertDialog(
        onDismissRequest={if(!editorBusy)onClose()},
        title={Text(day+" · "+name)},
        text={
            Column(Modifier.fillMaxWidth().heightIn(max=480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(6.dp)){
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(error.isNotBlank()){
                    Text(error,color=MaterialTheme.colorScheme.error)
                    TextButton(enabled=!busy,onClick={retry++}){Text("重试")}
                }
                val p=parts
                val c=client
                if(p!=null && c!=null && active()){
                    val s=selected
                    if(s!=null){
                        Text("共享营业 · "+s.label,style=MaterialTheme.typography.bodySmall)
                        if(p.deletePreviewOnly) Text("历史入账与当前配置存在差异。仅可核对并申请删除原始营业，不会重新分配历史收款人；最终由服务器校验。",
                            color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                        SharedOriginalEditor(c,s.grant,day,s.row,true,onChanged=onClose,
                            onBusyChange={editorBusy=it},startDelete=deleting,deletePreviewOnly=p.deletePreviewOnly)
                    }else if(own){
                        SharedOwnLifecyclePanel(c,day,store,p.summary,onChanged=onClose,
                            onBusyChange={editorBusy=it},startDelete=deleting)
                    }else if(promote){
                        SharedOwnPositionPanel(c,day,store,name,true,onChanged=onClose,onBusyChange={editorBusy=it})
                    }else{
                        Text("营业额 "+p.summary.total,style=MaterialTheme.typography.titleMedium)
                        if(p.summary.hasOwn){
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                                Text("本人 "+p.summary.own)
                                if(p.canOwn) TextButton(onClick={own=true}){Text(if(deleting)"删除" else "修改")}
                            }
                        }
                        for(source in p.sources){
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                                Column(Modifier.weight(1f)){
                                    Text(source.label+" · "+source.row.store)
                                    Text("共享 "+source.row.revenue,style=MaterialTheme.typography.bodySmall)
                                }
                                if(source.grant.access==SharingAccess.EDIT && p.canEdit)
                                    TextButton(onClick={selected=source}){Text(if(deleting)"删除" else "修改")}
                                else Text("仅查看",style=MaterialTheme.typography.bodySmall)
                            }
                        }
                        if(!deleting && !p.summary.hasOwn && p.canPromote && p.summary.collectors.isNotEmpty())
                            TextButton(onClick={promote=true}){Text("新增本人营业")}
                    }
                }
            }
        },
        confirmButton={TextButton(enabled=!editorBusy,onClick=onClose){Text("关闭")}}
    )
}
