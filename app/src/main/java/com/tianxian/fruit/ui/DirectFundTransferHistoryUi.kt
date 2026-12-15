package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Bounded, explicitly opened, read-only transfer history. No undo or write
 * authority is exposed by this list. */
@Composable
internal fun DirectFundTransferHistorySection(cloud:CloudSyncManager,session:CloudSession,book:LedgerBook,
    scope:DirectBusinessV115.Scope,start:String,end:String,request:Int,dataVersion:Int,
    funds:DirectFundBalanceV115.Result,report:DirectUnifiedReportV115.Report?,partner:String,allowRead:Boolean) {
    key(scope,start,end,request,dataVersion,funds,partner) {
        var opened by remember{mutableStateOf(false)}
        var busy by remember{mutableStateOf(false)}
        var retry by remember{mutableStateOf(0)}
        var issue by remember{mutableStateOf(false)}
        var cutoff by remember{mutableStateOf<List<DirectCutoffHistoryV115.Entry>?>(null)}
        LaunchedEffect(opened,allowRead,retry) {
            if(!opened || !allowRead)return@LaunchedEffect
            busy=true;issue=false;cutoff=null
            try {
                val rows=withContext(Dispatchers.IO){
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/cutoff/history",
                        scope.body()+mapOf("start" to start,"end" to end))
                    DirectCutoffHistoryV115.parse(scope,start,end,raw)
                }
                check(cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey &&
                    BusinessDayClock.currentDay()==scope.day)
                cutoff=rows
            } catch(e:CancellationException){throw e}
            catch(_:Exception){issue=true}
            finally{busy=false}
        }
        TextButton(enabled=allowRead,onClick={opened=!opened}){Text(if(opened)"收起实际转账历史" else "查看实际转账历史")}
        if(opened) {
            val history=remember(funds,report,cutoff,partner){runCatching{
                DirectFundTransferHistoryV115.build(funds,report,cutoff,partner)
            }.getOrNull()}
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(issue)TextButton(enabled=allowRead && !busy,onClick={retry++}){Text("累计结清历史读取失败 · 重试")}
            Text("实际转账历史 · $start ～ $end",fontWeight=FontWeight.Bold)
            Text("仅列有效已记录金额，不含待转方案或已撤销记录；普通日结时间为最近一次确认时间。切换前记录依据原生账本，不代表银行流水。",style=MaterialTheme.typography.labelSmall,color=Color.Gray)
            if(history==null)Text("转账证据未核实",style=MaterialTheme.typography.bodySmall)
            else {
                Text("日结证据 ${history.dailyCovered}/${history.requested} 天 · 累计结清证据 ${history.cutoffCovered}/${history.requested} 天",
                    style=MaterialTheme.typography.labelSmall,
                    color=if(history.dailyCovered<history.requested || history.cutoffCovered<history.requested)MaterialTheme.colorScheme.error else Color.Gray)
                if(history.entries.isEmpty())Text("当前页暂无已核实的实际转账记录。",style=MaterialTheme.typography.bodySmall)
                history.entries.forEach{e->
                    Card(Modifier.fillMaxWidth()){
                        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                            Text(e.date+" · "+e.kind,style=MaterialTheme.typography.labelSmall)
                            Text(e.fromName+" → "+e.toName,fontWeight=FontWeight.Bold)
                            val amount=java.math.BigDecimal.valueOf(e.amount,2).stripTrailingZeros().toPlainString()
                            Text((if(e.from==partner)"转出 " else "转入 ")+amount)
                            val at=e.confirmedAt?.let{runCatching{java.time.Instant.ofEpochMilli(it)
                                .atZone(java.time.ZoneId.of("Asia/Shanghai"))
                                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))}.getOrNull()}
                            Text("确认时间 "+(at ?: "未提供"),style=MaterialTheme.typography.labelSmall,color=Color.Gray)
                        }
                    }
                }
            }
        }
    }
}
