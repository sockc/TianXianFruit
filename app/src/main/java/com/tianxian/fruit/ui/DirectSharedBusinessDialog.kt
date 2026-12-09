package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.*

/** Shared row operations use the source book and row identity, not a local mirror. */
@Composable
internal fun DirectSharedBusinessDialog(client:UnifiedSharingClient,entry:DailySharedBusinessEntry,
    deleting:Boolean,onClose:()->Unit) {
    var busy by remember(client,entry.grant,entry.row.id,entry.row.version){mutableStateOf(false)}
    var ownBusy by remember(client,entry.grant,entry.row.id,entry.row.version){mutableStateOf(false)}
    val g=entry.grant
    val row=entry.row
    val editable=entry.canEdit && (g.source==client.book || g.access==SharingAccess.EDIT)
    val target=row.targetStoreId
    var ownMode by remember(client,entry.day,row.id,row.version){mutableStateOf(false)}
    var canAddOwn by remember(client,entry.day,row.id,row.version,target,entry.referenceEnabled){mutableStateOf(false)}
    LaunchedEffect(client,entry.day,row.id,row.version,target,entry.referenceEnabled,deleting){
        canAddOwn=false
        if(!deleting && g.recipient==client.book && row.referenceRecordId==null && entry.referenceEnabled==false && target!=null){
            try{canAddOwn=withContext(Dispatchers.IO){client.closedReferenceOwnSupported()}}
            catch(e:CancellationException){throw e}
            catch(_:Exception){canAddOwn=false}
        }
    }
    AlertDialog(
        onDismissRequest={if(!busy && !ownBusy)onClose()},
        title={Text(entry.day+" · "+row.store)},
        text={
            Column(Modifier.fillMaxWidth().heightIn(max=480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text("来源："+entry.label,style=MaterialTheme.typography.bodySmall)
                if(canAddOwn && target!=null && !busy && !ownBusy){
                    TextButton(onClick={ownMode=!ownMode}){Text(if(ownMode) "返回共享营业" else "新增本人营业")}
                }
                if(ownMode && canAddOwn && target!=null){
                    SharedOwnPositionPanel(client,entry.day,target,row.store,true,onChanged=onClose,
                        onBusyChange={ownBusy=it})
                }else if(editable){
                    SharedOriginalEditor(client,g,entry.day,row,true,onChanged=onClose,
                        onBusyChange={busy=it},startDelete=deleting)
                }else{
                    Text("营业额 "+row.revenue,style=MaterialTheme.typography.titleMedium)
                    Text("仅查看",style=MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton={TextButton(enabled=!busy && !ownBusy,onClick=onClose){Text("关闭")}}
    )
}
