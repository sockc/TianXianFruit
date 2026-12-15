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
        var check by remember { mutableStateOf<DirectCutoffHistoryV115.UndoCheck?>(null) }
        var checkBusy by remember { mutableStateOf(false) }
        var confirmed by remember { mutableStateOf(false) }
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
        LaunchedEffect(target,allowCheck) {
            val entry=target ?: return@LaunchedEffect
            check=null;confirmed=false
            if(!allowCheck)return@LaunchedEffect
            checkBusy=true;issue=""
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
        if(!initiallyOpen) OutlinedButton(onClick={opened=!opened;target=null;check=null;issue=""},modifier=Modifier.fillMaxWidth()){
            Text(if(opened)"收起累计结清历史" else "累计结清历史")
        }
        if(opened) {
            Text("新版累计结清记录 · 旧账本历史暂不在此列表",style=MaterialTheme.typography.labelSmall)
            if(busy || checkBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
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
                            DirectSettlementSummaryRow(e.fromName+" → "+e.toName,
                                java.math.BigDecimal.valueOf(e.amount,2).stripTrailingZeros().toPlainString(),true)
                            if(!e.undone && e.date==scope.day) {
                                OutlinedButton(enabled=allowCheck && !checkBusy,onClick={target=e;check=null},
                                    modifier=Modifier.fillMaxWidth()){Text("撤销本次结清")}
                            } else if(!e.undone) Text("跨营业日记录只读",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                        }
                    }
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
