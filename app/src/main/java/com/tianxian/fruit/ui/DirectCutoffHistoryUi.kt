package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Open explicitly; don't add a history scan to ordinary finance refresh. */
@Composable
internal fun DirectCutoffHistorySection(cloud:CloudSyncManager,session:CloudSession,book:LedgerBook,
    scope:DirectBusinessV115.Scope,start:String,end:String,request:Int,dataVersion:Int,allowCheck:Boolean,initiallyOpen:Boolean=false,
    onUndo:(DirectCutoffHistoryV115.UndoCheck)->Unit) {
    key(scope,start,end,request,dataVersion,initiallyOpen) {
        var opened by remember { mutableStateOf(initiallyOpen) }
        var rows by remember { mutableStateOf<List<DirectCutoffHistoryV115.Entry>?>(null) }
        var busy by remember { mutableStateOf(false) }
        var issue by remember { mutableStateOf("") }
        var target by remember { mutableStateOf<DirectCutoffHistoryV115.Entry?>(null) }
        LaunchedEffect(opened) {
            if(!opened)return@LaunchedEffect
            busy=true;rows=null;issue=""
            try {
                val verified=withContext(Dispatchers.IO) {
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/cutoff/history",
                        scope.body()+mapOf("start" to start,"end" to end))
                    DirectCutoffHistoryV115.parse(scope,start,end,raw)
                }
                kotlin.check(cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey && BusinessDayClock.currentDay()==scope.day)
                rows=verified
            } catch(e:CancellationException){throw e}
            catch(_:Exception){issue="结清历史无法核实，请刷新后重试。"}
            finally{busy=false}
        }
        if(!initiallyOpen) OutlinedButton(onClick={opened=!opened;target=null;issue=""},modifier=Modifier.fillMaxWidth()){
            Text(if(opened)"收起累计结清历史" else "累计结清历史")
        }
        if(opened) {
            Text("新版累计结清记录 · 旧账本历史暂不在此列表",style=MaterialTheme.typography.labelSmall)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(issue.isNotBlank())Text(issue,color=MaterialTheme.colorScheme.error)
            rows?.let { entries ->
                val active=entries.filterNot{it.undone}
                val total=active.fold(java.math.BigInteger.ZERO){sum,e->sum+java.math.BigInteger.valueOf(e.amount)}
                Text("累计结清 ${active.size}次 · 已撤销 ${entries.size-active.size}次",style=MaterialTheme.typography.titleSmall)
                DirectSettlementSummaryRow("未撤销结清金额",java.math.BigDecimal(total,2).stripTrailingZeros().toPlainString(),true)
                if(entries.isEmpty())Text("此范围内暂无新版结清记录")
                entries.sortedWith(compareByDescending<DirectCutoffHistoryV115.Entry>{it.date}.thenByDescending{it.confirmedAt}).forEach { e->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                Text("结清截至今日",modifier=Modifier.weight(1f),fontWeight=FontWeight.Bold)
                                Text(if(e.undone)"已撤销" else "已结清",fontWeight=FontWeight.Bold,
                                    color=if(e.undone)Color.Gray else Color(0xFF16834B))
                            }
                            Text("结算日 ${e.date}",style=MaterialTheme.typography.bodySmall)
                            Text("时间范围 ${e.start} ～ ${e.date} · ${e.businessDays}个营业日",style=MaterialTheme.typography.bodySmall)
                            HorizontalDivider()
                            DirectSettlementSummaryRow(e.fromName+" → "+e.toName+(if(e.undone)"（原结算）" else ""),
                                java.math.BigDecimal.valueOf(e.amount,2).stripTrailingZeros().toPlainString(),true)
                            if(!e.undone && e.date==scope.day) {
                                OutlinedButton(enabled=allowCheck,onClick={target=e},
                                    modifier=Modifier.fillMaxWidth()){Text("撤销本次结清")}
                            } else if(!e.undone) Text("跨营业日记录只读",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                        }
                    }
                }
            }
            target?.let { entry ->
                DirectCutoffUndoDialog(cloud,session,book,scope,entry,allowCheck,
                    onDismiss={target=null},onUndo={proof->target=null;onUndo(proof)})
            }
        }
    }
}

/** The same server preflight and explicit real-funds acknowledgement for every
 * history entry point. A date, permission, pending operation or scope change
 * invalidates the prior proof; no old local undo fallback. */
@Composable
internal fun DirectCutoffUndoDialog(cloud:CloudSyncManager,session:CloudSession,book:LedgerBook,
    scope:DirectBusinessV115.Scope,entry:DirectCutoffHistoryV115.Entry,allowCheck:Boolean,
    onDismiss:()->Unit,onUndo:(DirectCutoffHistoryV115.UndoCheck)->Unit) {
    key(scope,entry,allowCheck) {
        var check by remember { mutableStateOf<DirectCutoffHistoryV115.UndoCheck?>(null) }
        var checkBusy by remember { mutableStateOf(false) }
        var confirmed by remember { mutableStateOf(false) }
        var issue by remember { mutableStateOf("") }
        LaunchedEffect(Unit) {
            if(!allowCheck || entry.undone || entry.date!=scope.day)return@LaunchedEffect
            checkBusy=true
            try {
                val verified=withContext(Dispatchers.IO){
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/cutoff/undo-preflight",
                        scope.body()+("target_operation_id" to entry.operation))
                    DirectCutoffHistoryV115.undoCheck(scope,entry,raw)
                }
                kotlin.check(cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey && BusinessDayClock.currentDay()==scope.day)
                check=verified
            } catch(e:CancellationException){throw e}
            catch(_:Exception){issue="撤销条件未满足或数据已变化，请刷新。"}
            finally{checkBusy=false}
        }
        AlertDialog(onDismissRequest=onDismiss,title={Text("撤销结清前置核对")},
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
                if(proof?.ready==true) TextButton(enabled=allowCheck && !checkBusy && confirmed &&
                    !entry.undone && entry.date==scope.day,onClick={
                        if(BusinessDayClock.currentDay()==scope.day &&
                            cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey)onUndo(proof)
                        else onDismiss()
                    }){Text("确认撤销")}
                else TextButton(onClick=onDismiss){Text("关闭")}
            },dismissButton={TextButton(onClick=onDismiss){Text("取消")}})
    }
}
