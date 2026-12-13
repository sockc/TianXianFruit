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

/** Explicit request only. No normal sync polling and no legacy fallback. */
@Composable
internal fun DirectProfitBatchSection(cloud:CloudSyncManager,session:CloudSession,book:LedgerBook,
    scope:DirectBusinessV115.Scope,start:String,end:String,request:Int,dataVersion:Int,names:Map<String,String>,
    allowCommit:Boolean,onCommit:(DirectProfitBatchV115.Preview)->Unit) {
    key(scope,start,end,request,dataVersion,names) {
        var open by remember{mutableStateOf(false)}
        var selected by remember{mutableStateOf(names.keys.toSet())}
        var sequence by remember{mutableStateOf(0)}
        var preview by remember{mutableStateOf<DirectProfitBatchV115.Preview?>(null)}
        var busy by remember{mutableStateOf(false)}
        var error by remember{mutableStateOf("")}
        var confirm by remember{mutableStateOf(false)}
        var checked by remember{mutableStateOf(false)}
        LaunchedEffect(sequence,selected,open) {
            preview=null;confirm=false;checked=false;error=""
            if(!open || sequence==0 || selected.isEmpty())return@LaunchedEffect
            busy=true
            try {
                val p=selected.sorted()
                preview=withContext(Dispatchers.IO){
                    val raw=cloud.directBusinessV115Call(session,book,scope,"/finance/profit-batch/preview",
                        scope.body()+mapOf("start" to start,"end" to end,"partners" to p))
                    DirectProfitBatchV115.parse(scope,start,end,p,raw)
                }
            } catch(e:CancellationException){throw e}
            catch(_:Exception){error="当前范围存在未核实利润记录或旧账本日期，不能生成批次。"}
            finally{busy=false}
        }
        OutlinedButton(onClick={open=!open;sequence=0;preview=null},modifier=Modifier.fillMaxWidth()){
            Text(if(open)"收起批量利润结算" else "批量利润结算")
        }
        if(open) {
            Text("按合伙人抵扣期间亏损，仅发放正净额。日期沿用上方范围。",style=MaterialTheme.typography.labelSmall)
            names.entries.sortedBy{it.key.toLongOrNull()}.forEach{(id,name)->
                Row {Checkbox(checked=id in selected,onCheckedChange={v->sequence=0;selected=if(v)selected+id else selected-id;preview=null},enabled=!busy)
                    Text(name,modifier=Modifier.padding(top=12.dp))}
            }
            TextButton(enabled=!busy && selected.isNotEmpty(),onClick={sequence++}){Text("核对批量利润")}
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
            preview?.let{p->
                p.net.forEach{(id,v)->Text((names[id]?:id)+"  净额 "+DirectBusinessV115FinanceForm.amount(v))}
                Text("待发放净额 "+DirectBusinessV115FinanceForm.amount(p.total))
                if(p.missing.isNotEmpty())Text("缺少已核实分配： "+p.missing.joinToString("、")+"；以上仅部分金额。",color=MaterialTheme.colorScheme.error)
                if(p.ready)Button(enabled=allowCommit && !busy,onClick={confirm=true;checked=false},modifier=Modifier.fillMaxWidth()){Text("记录利润结算批次")}
                else Text("当前不可写入利润结算批次",style=MaterialTheme.typography.labelSmall)
                if(confirm)AlertDialog(onDismissRequest={confirm=false;checked=false},title={Text("确认利润净额")},
                    text={Column{
                        Text("本次净额 "+DirectBusinessV115FinanceForm.amount(p.total)+"，共 "+p.items.size+" 条有正有负的日期明细。记录不执行真实转账；离线设备后续同步可能产生差额。")
                        Row{Checkbox(checked=checked,onCheckedChange={checked=it});Text("已核实实际发放并接受服务器当前版本")}
                    }},
                    confirmButton={TextButton(enabled=allowCommit && checked,onClick={confirm=false;checked=false;onCommit(p)}){Text("确认记录")}},
                    dismissButton={TextButton(onClick={confirm=false;checked=false}){Text("取消")}})
            }
        }
    }
}
