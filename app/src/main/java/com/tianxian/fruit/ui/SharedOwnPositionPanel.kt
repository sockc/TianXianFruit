package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal

/** RC16: one verified posted position summary, never sum it into the ledger again. */
@Composable
internal fun SharedOwnPositionPanel(client:UnifiedSharingClient,day:String,store:String,label:String,
    enabled:Boolean,onChanged:()->Unit,onBusyChange:(Boolean)->Unit={}) {
    val context=LocalContext.current.applicationContext
    val runtime=remember(context){SharedImportRecoveryRuntime.get(context)}
    val scope=rememberCoroutineScope()
    var summary by remember(client,day,store){mutableStateOf<SharedOwnSummary?>(null)}
    var drafts by remember(client,day,store){mutableStateOf<List<SharedEditCollector>>(emptyList())}
    var editing by remember(client,day,store){mutableStateOf(false)}
    var busy by remember(client,day,store){mutableStateOf(false)}
    var menu by remember(client,day,store){mutableStateOf(false)}
    var error by remember(client,day,store){mutableStateOf("")}
    var expense by remember(client,day,store){mutableStateOf("0")}
    var opening by remember(client,day,store){mutableStateOf("0")}
    var closing by remember(client,day,store){mutableStateOf("0")}
    var start by remember(client,day,store){mutableStateOf("")}
    var end by remember(client,day,store){mutableStateOf("")}
    fun activeBook():LedgerBook?=runtime.ledgerManager.currentBook().takeIf {
        client.sameSession(runtime.cloud.session()) && it.cloudEnabled && it.permission=="OWNER" &&
            it.cloudBookId==client.book && it.id==client.book && !V69ReadOnlyPolicy.isDedicated(it.name)
    }
    fun normalize(v:String):String?=if(v.matches(Regex("(0|[1-9][0-9]{0,6})([.][0-9]{0,2})?")))
        runCatching{BigDecimal(v.removeSuffix(".")).setScale(2).toPlainString()}.getOrNull() else null
    fun normalized():List<SharedEditCollector>? {
        val out=mutableListOf<SharedEditCollector>()
        for(c in drafts)out+=c.copy(wechat=normalize(c.wechat)?:return null,
            alipay=normalize(c.alipay)?:return null,cash=normalize(c.cash)?:return null)
        return out.takeIf{it.isNotEmpty() && it.all{c->(BigDecimal(c.wechat)+BigDecimal(c.alipay)+BigDecimal(c.cash)).signum()>0}}
    }
    fun read() {
        if(busy || activeBook()==null) return
        busy=true;onBusyChange(true);summary=null;editing=false;drafts=emptyList();error=""
        scope.launch {
            try {
                val next=withContext(Dispatchers.IO){
                    check(activeBook()!=null)
                    client.readOwnSummary(day,store,runtime.cloud.unifiedSharingDeviceId(client))
                }
                if(activeBook()!=null)summary=next
            }catch(e:CancellationException){throw e}
            catch(_:Exception){error="该位置尚无可核对的入账合计，或记录受保护"}
            finally{busy=false;onBusyChange(false)}
        }
    }
    if(!enabled || activeBook()==null)return
    HorizontalDivider()
    TextButton(enabled=!busy && !editing,onClick={read()}){Text("核对本账本位置：$label")}
    summary?.let{current->
        Text("本位置已入账合计（不是单个来源）",style=MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("本人营业");Text(current.own)}
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("共享已入账 · ${current.sources} 条");Text(current.shared)}
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("实际营业额");Text(current.total)}
        if(!current.current)Text("来源或映射已有变化，请先同步核对",color=MaterialTheme.colorScheme.error)
        if(!current.hasOwn && current.current && !editing && current.collectors.isNotEmpty()) {
            TextButton(enabled=!busy,onClick={
                editing=true;error="";drafts=emptyList();expense="0";opening="0";closing="0";start="";end=""
            }){Text("新增本人营业")}
        }
        if(editing) {
            Text("仅填写本人实际收入，勿包含共享收入",style=MaterialTheme.typography.bodySmall)
            Box{
                TextButton(enabled=!busy && drafts.size<12 && current.collectors.any{c->drafts.none{it.id==c.id}},
                    onClick={menu=true}){Text("添加本人收款人")}
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                    current.collectors.filter{c->drafts.none{it.id==c.id}}.forEach{c->
                        DropdownMenuItem(text={Text(c.name)},onClick={
                            menu=false;drafts=drafts+SharedEditCollector(c.id,c.name,"0","0","0")
                        })
                    }
                }
            }
            drafts.forEachIndexed{index,c->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    Text(c.name)
                    TextButton(enabled=!busy,onClick={drafts=drafts.filterIndexed{i,_->i!=index}}){Text("移除")}
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    OutlinedTextField(c.wechat,{v->drafts=drafts.mapIndexed{i,d->if(i==index)d.copy(wechat=v.take(10))else d}},
                        enabled=!busy,label={Text("微信")},singleLine=true,modifier=Modifier.weight(1f))
                    OutlinedTextField(c.alipay,{v->drafts=drafts.mapIndexed{i,d->if(i==index)d.copy(alipay=v.take(10))else d}},
                        enabled=!busy,label={Text("支付宝")},singleLine=true,modifier=Modifier.weight(1f))
                    OutlinedTextField(c.cash,{v->drafts=drafts.mapIndexed{i,d->if(i==index)d.copy(cash=v.take(10))else d}},
                        enabled=!busy,label={Text("现金")},singleLine=true,modifier=Modifier.weight(1f))
                }
            }
            OutlinedTextField(expense,{expense=it.take(10)},enabled=!busy,label={Text("本人开销（未指定付款人）")},singleLine=true)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                OutlinedTextField(opening,{opening=it.take(10)},enabled=!busy,label={Text("开摊估值")},singleLine=true,modifier=Modifier.weight(1f))
                OutlinedTextField(closing,{closing=it.take(10)},enabled=!busy,label={Text("收摊估值")},singleLine=true,modifier=Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                OutlinedTextField(start,{start=it.take(5)},enabled=!busy,label={Text("开始 HH:mm")},singleLine=true,modifier=Modifier.weight(1f))
                OutlinedTextField(end,{end=it.take(5)},enabled=!busy,label={Text("结束 HH:mm")},singleLine=true,modifier=Modifier.weight(1f))
            }
            val rows=normalized();val e=normalize(expense);val o=normalize(opening);val c=normalize(closing)
            val validTime=Regex("([01][0-9]|2[0-3]):[0-5][0-9]")
            val times=(start.isEmpty() && end.isEmpty()) || (validTime.matches(start)&&validTime.matches(end)&&start!=end)
            Row {
                TextButton(enabled=!busy,onClick={editing=false;drafts=emptyList()}){Text("取消")}
                TextButton(enabled=!busy && rows!=null && e!=null && o!=null && c!=null && times,
                    onClick={
                        val outgoing=rows?:return@TextButton
                        val ex=e?:return@TextButton;val op=o?:return@TextButton;val cl=c?:return@TextButton
                        val st=start;val en=end
                        if(activeBook()==null)return@TextButton
                        busy=true;onBusyChange(true);error=""
                        scope.launch{
                            try {
                                withContext(Dispatchers.IO){
                                    check(activeBook()!=null)
                                    client.promoteOwn(day,store,runtime.cloud.unifiedSharingDeviceId(client),current,outgoing,ex,op,cl,st,en){activeBook()!=null}
                                    activeBook()?.let{runtime.cloud.scheduleAutoSync(it)}
                                }
                                summary=null;editing=false;drafts=emptyList()
                                if(activeBook()!=null)onChanged()
                            }catch(e:CancellationException){throw e}
                            catch(_:Exception){
                                summary=null;editing=false;drafts=emptyList()
                                error="保存结果待核对，请重新读取入账合计，不会自动重试"
                                activeBook()?.let{runtime.cloud.scheduleAutoSync(it)}
                            }finally{busy=false;onBusyChange(false)}
                        }
                    }){Text("保存本人营业")}
            }
            Text("此跨账本汇总变更需服务器确认，不会生成重复的本机营业。",style=MaterialTheme.typography.bodySmall)
        }
    }
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
}
