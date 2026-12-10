package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.data.AppDatabase
import com.tianxian.fruit.sync.*
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A local tombstone is only an identity hint, never proof of a remote delete.
 * Only an exact single pending item is eligible. Never clear the queue here. */
internal data class PendingOriginalDelete(val queueId:Long,val sid:String,val version:Long,
    val day:String,val store:String,val storeId:String,val revenue:String,
    val payload:Map<String,Any?>) {
    companion object {
        fun read(db:AppDatabase):PendingOriginalDelete? = runCatching {
            if(db.getSyncConflictCount()!=0)return null
            val change=db.getPendingSyncChanges(2).singleOrNull()?:return null
            if(change.tableName!="store_daily_record" || change.operation!="DELETE" || change.rowVersion<=1)return null
            val s=db.getSyncUploadSnapshot(change)?:return null
            val p=s.payload
            if(s.localChangeIds!=listOf(change.id) || s.change.rowVersion!=change.rowVersion ||
                s.change.operation!="DELETE" || p.optInt("deleted",0)!=1 ||
                p.optLong("row_version",0)!=change.rowVersion || p.optString("sync_id")!=change.recordSyncId)return null
            val day=p.getString("date");val storeId=p.getString("store_sync_id");val store=p.getString("store_name")
            if(LocalDate.parse(day).toString()!=day || UUID.fromString(storeId).toString()!=storeId || store.isBlank())return null
            val expected=UUID.nameUUIDFromBytes(("store_daily_record|"+day+"|"+storeId).toByteArray(Charsets.UTF_8)).toString()
            if(expected!=change.recordSyncId)return null
            val amount=BigDecimal(p.getString("revenue")).setScale(2)
            if(amount.signum()<=0)return null
            PendingOriginalDelete(change.id,change.recordSyncId,change.rowVersion,day,store,storeId,
                amount.toPlainString(),ExactBusinessDeleteAckPolicy.fields(p))
        }.getOrNull()
    }
    fun unchanged(db:AppDatabase):Boolean {
        val next=read(db)?:return false
        return queueId==next.queueId && sid==next.sid && version==next.version && day==next.day &&
            store==next.store && storeId==next.storeId && revenue==next.revenue &&
            ExactBusinessDeleteAckPolicy.samePayload(payload,next.payload)
    }
}

/** The owner uses the existing authenticated original-delete route, with a
 * final user confirmation. The receiving account cannot retire source NATURAL. */
@Composable
internal fun PendingOriginalDeleteRecoveryDialog(db:AppDatabase,manager:CloudSyncManager,book:LedgerBook,
    candidate:PendingOriginalDelete,onClose:()->Unit,onChanged:()->Unit) {
    val context=LocalContext.current.applicationContext
    val runtime=remember(context){SharedImportRecoveryRuntime.get(context)}
    val session=manager.session()
    val client=remember(session,book.id,book.cloudBookId,book.permission,book.cloudEnabled){
        if(session==null || book.permission!="OWNER" || !book.cloudEnabled || book.id!=book.cloudBookId ||
            V69ReadOnlyPolicy.isDedicated(book.name))null
        else runCatching{UnifiedSharingClient(session,book.id)}.getOrNull()
    }
    var grant by remember(client,candidate){mutableStateOf<UnifiedGrant?>(null)}
    var busy by remember(client,candidate){mutableStateOf(false)}
    var editorBusy by remember(client,candidate){mutableStateOf(false)}
    var problem by remember(client,candidate){mutableStateOf("")}
    var retry by remember(client,candidate){mutableIntStateOf(0)}
    fun active():Boolean{
        val current=runtime.ledgerManager.currentBook()
        return client!=null && client.sameSession(manager.session()) && current.id==book.id &&
            current.cloudBookId==book.id && current.cloudEnabled && current.permission=="OWNER"
    }
    LaunchedEffect(client,candidate,retry){
        grant=null;problem=""
        if(client==null || !active()){problem="当前账本未获得原始营业核对权限";return@LaunchedEffect}
        busy=true
        try{
            val result=withContext(Dispatchers.IO){
                check(active() && candidate.unchanged(db)){"本机待上传记录已变化"}
                val device=manager.unifiedSharingDeviceId(client)
                val serverDay=client.backgroundAdmission(device)?:error("当前设备未获得营业共享授权")
                check(client.historicalBusinessSupported(candidate.day,serverDay)){"该营业日未开放历史操作"}
                check(client.directBusinessCapabilities().second && client.sharedOriginalLifecycleSupported()){"服务器未开放原始营业删除"}
                val choices=client.center().grants.filter{it.source==book.id && it.module==SharingModule.BUSINESS &&
                    it.state=="ACTIVE" && it.access!=SharingAccess.NONE && it.revision>0}
                check(choices.size==1){"需要精确的单一有效共享关系，不能猜测删除目标"}
                choices.single()
            }
            if(active())grant=result
        }catch(e:CancellationException){throw e}
        catch(e:Exception){problem=e.message?:"读取遗留营业失败"}
        finally{busy=false}
    }
    AlertDialog(onDismissRequest={if(!editorBusy)onClose()},title={Text("核对遗留营业删除")},
        text={Column(Modifier.fillMaxWidth().heightIn(max=480.dp).verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(candidate.day+" · "+candidate.store+" · "+candidate.revenue)
            Text("本机已申请删除，但云端尚待核对。只有原始金额、版本及服务器财务保护全部通过，才能确认联动删除。",
                style=MaterialTheme.typography.bodySmall)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(problem.isNotBlank()){Text(problem,color=MaterialTheme.colorScheme.error);TextButton(enabled=!busy,onClick={retry++}){Text("重新核对")}}
            val g=grant
            if(g!=null && client!=null && active()){
                val row=SharedBusinessRow(candidate.sid,candidate.store,candidate.revenue,candidate.version-1,true)
                SharedOriginalEditor(client,g,candidate.day,row,true,onChanged=onChanged,
                    onBusyChange={editorBusy=it},startDelete=true,deletePreviewOnly=true,
                    preDeleteCheck={active() && candidate.unchanged(db)})
            }
        }},confirmButton={TextButton(enabled=!editorBusy,onClick=onClose){Text("关闭")}})
}
