package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Open explicitly; don't add a history scan to ordinary finance refresh. */
@Composable
internal fun DirectCutoffHistorySection(cloud:CloudSyncManager,session:CloudSession,book:LedgerBook,
    scope:DirectBusinessV115.Scope,start:String,end:String,request:Int,dataVersion:Int,allowCheck:Boolean,
    onUndo:(DirectCutoffHistoryV115.UndoCheck)->Unit) {
    key(scope,start,end,request,dataVersion) {
        var opened by remember { mutableStateOf(false) }
        var rows by remember { mutableStateOf<List<DirectCutoffHistoryV115.Entry>?>(null) }
        var busy by remember { mutableStateOf(false) }
        var issue by remember { mutableStateOf("") }
        var target by remember { mutableStateOf<DirectCutoffHistoryV115.Entry?>(null) }
        var check by remember { mutableStateOf<DirectCutoffHistoryV115.UndoCheck?>(null) }
        var checkBusy by remember { mutableStateOf(false) }
        var confirmed by remember { mutableStateOf(false) }
        LaunchedEffect(opened) {
            if(!opened)return@LaunchedEffect
            busy=true;rows=null;issue=""
            try {
                rows=withContext(Dispatchers.IO) {
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/cutoff/history",
                        scope.body()+mapOf("start" to start,"end" to end))
                    DirectCutoffHistoryV115.parse(scope,start,end,raw)
                }
            } catch(e:CancellationException){throw e}
            catch(_:Exception){issue="结清历史无法核实，请刷新后重试。"}
            finally{busy=false}
        }
        LaunchedEffect(target,allowCheck) {
            val entry=target ?: return@LaunchedEffect
            check=null;confirmed=false
            if(!allowCheck)return@LaunchedEffect
            checkBusy=true;issue=""
            try {
                check=withContext(Dispatchers.IO){
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/cutoff/undo-preflight",
                        scope.body()+("target_operation_id" to entry.operation))
                    DirectCutoffHistoryV115.undoCheck(scope,entry,raw)
                }
            } catch(e:CancellationException){throw e}
            catch(_:Exception){issue="撤销条件未满足或数据已变化，请刷新。"}
            finally{checkBusy=false}
        }
        OutlinedButton(onClick={opened=!opened;target=null;check=null;issue=""},modifier=Modifier.fillMaxWidth()){
            Text(if(opened)"收起累计结清历史" else "累计结清历史")
        }
        if(opened) {
            Text("新版累计结清记录 · 旧账本历史暂不在此列表",style=MaterialTheme.typography.labelSmall)
            if(busy || checkBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(issue.isNotBlank())Text(issue,color=MaterialTheme.colorScheme.error)
            rows?.let { entries ->
                if(entries.isEmpty())Text("此范围内暂无新版结清记录")
                entries.forEach { e->
                    Text(e.date+" · "+if(e.undone)"已撤销" else "已结清",style=MaterialTheme.typography.labelMedium)
                    Text(e.fromName+" → "+e.toName+"  "+DirectBusinessV115FinanceForm.amount(e.amount))
                    Text(e.start+" ～ "+e.date+" · "+e.businessDays+" 天",style=MaterialTheme.typography.labelSmall)
                    if(!e.undone && e.date==scope.day) {
                        TextButton(enabled=allowCheck && !checkBusy,onClick={target=e;check=null}){Text("撤销前置核对")}
                    }
                    HorizontalDivider()
                }
            }
            target?.let {
                AlertDialog(onDismissRequest={target=null;check=null},
                    title={Text("撤销结清前置核对")},
                    text={Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text("撤销仅撤销账本记录，不会退回真实资金。")
                        if(checkBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
                        if(issue.isNotBlank())Text(issue,color=MaterialTheme.colorScheme.error)
                        if(!allowCheck)Text("当前有待核对操作，请先处理。")
                        check?.let{r->
                            Text(if(r.ready)"服务端核对通过" else "暂不能撤销："+r.reason.orEmpty())
                            if(r.ready && allowCheck) Row {
                                Checkbox(checked=confirmed,onCheckedChange={confirmed=it})
                                Text("已核实实际资金，确认撤销账本记录")
                            }
                        }
                    }},
                    confirmButton={
                        val proof=check
                        if(proof?.ready==true) TextButton(enabled=allowCheck && !checkBusy && confirmed,onClick={
                            target=null;check=null;confirmed=false;onUndo(proof)
                        }){Text("确认撤销")}
                        else TextButton(onClick={target=null;check=null;confirmed=false}){Text("关闭")}
                    },dismissButton={TextButton(onClick={target=null;check=null;confirmed=false}){Text("取消")}})
            }
        }
    }
}
