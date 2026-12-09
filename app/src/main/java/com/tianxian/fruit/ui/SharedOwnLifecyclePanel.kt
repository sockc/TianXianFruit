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

/** RC17F: edit or remove only the own component. Never save an aggregate locally. */
@Composable
internal fun SharedOwnLifecyclePanel(client:UnifiedSharingClient,day:String,store:String,
    expected:SharedOwnSummary,onChanged:()->Unit,onBusyChange:(Boolean)->Unit,startDelete:Boolean=false) {
    val context=LocalContext.current.applicationContext
    val runtime=remember(context){SharedImportRecoveryRuntime.get(context)}
    val scope=rememberCoroutineScope()
    var current by remember(client,day,store,expected.version){mutableStateOf<UnifiedSharingClient.OwnLifecycleSnapshot?>(null)}
    var drafts by remember(client,day,store,expected.version){mutableStateOf<List<SharedEditCollector>>(emptyList())}
    var expense by remember(client,day,store,expected.version){mutableStateOf("")}
    var opening by remember(client,day,store,expected.version){mutableStateOf("")}
    var closing by remember(client,day,store,expected.version){mutableStateOf("")}
    var busy by remember(client,day,store,expected.version){mutableStateOf(false)}
    var message by remember(client,day,store,expected.version){mutableStateOf("")}
    var confirmDelete by remember(client,day,store,expected.version){mutableStateOf(false)}
    var attempted by remember(client,day,store,expected.version){mutableStateOf(false)}
    fun activeBook():LedgerBook?=runtime.ledgerManager.currentBook().takeIf{
        client.sameSession(runtime.cloud.session()) && it.cloudEnabled && it.permission=="OWNER" &&
            it.id==client.book && it.cloudBookId==client.book && !V69ReadOnlyPolicy.isDedicated(it.name)
    }
    fun normalize(v:String):String?=if(v.matches(Regex("(0|[1-9][0-9]{0,6})([.][0-9]{0,2})?")))
        runCatching{BigDecimal(v.removeSuffix(".")).setScale(2).toPlainString()}.getOrNull() else null
    fun normalized():List<SharedEditCollector>?{
        val result=mutableListOf<SharedEditCollector>()
        for(c in drafts)result+=c.copy(wechat=normalize(c.wechat)?:return null,
            alipay=normalize(c.alipay)?:return null,cash=normalize(c.cash)?:return null)
        return result.takeIf{it.isNotEmpty() && it.all{c->
            (BigDecimal(c.wechat)+BigDecimal(c.alipay)+BigDecimal(c.cash)).signum()>0}}
    }
    fun save(delete:Boolean){
        val old=current?:return
        if(busy || attempted || activeBook()==null)return
        val rows=if(delete)emptyList() else normalized()?:return
        val e=if(delete)"0.00" else normalize(expense)?:return
        val o=if(delete)"0.00" else normalize(opening)?:return
        val c=if(delete)"0.00" else normalize(closing)?:return
        attempted=true;busy=true;onBusyChange(true);message="";confirmDelete=false
        scope.launch{
            try{
                withContext(Dispatchers.IO){
                    check(activeBook()!=null)
                    client.commitOwnLifecycle(day,store,runtime.cloud.unifiedSharingDeviceId(client),old,delete,rows,e,o,c){activeBook()!=null}
                    activeBook()?.let{runtime.cloud.scheduleAutoSync(it)}
                }
                if(activeBook()!=null)onChanged()
            }catch(e:CancellationException){throw e}
            catch(_:Exception){
                current=null
                message="操作未确认，请关闭后刷新核对；不会自动重试"
                activeBook()?.let{runtime.cloud.scheduleAutoSync(it)}
            }finally{busy=false;onBusyChange(false)}
        }
    }
    LaunchedEffect(client,day,store,expected.version){
        busy=true;onBusyChange(true)
        try{
            val next=withContext(Dispatchers.IO){
                check(activeBook()!=null)
                client.readOwnLifecycle(day,store,runtime.cloud.unifiedSharingDeviceId(client),expected)
            }
            if(activeBook()!=null){
                current=next;drafts=next.collectors
                expense=next.expense;opening=next.opening;closing=next.closing
                confirmDelete=startDelete
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){message="本人营业暂不能修改或删除，请确认来源同步、凌晨收款及结算保护"}
        finally{busy=false;onBusyChange(false)}
    }
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(message.isNotBlank())Text(message,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
    current?.let{old->
        Text("本人营业 ${old.own} · 共享营业 ${old.shared}",style=MaterialTheme.typography.titleSmall)
        Text("只修改本人收入与成本，不会修改共享来源。保留原收款人及营业时间；费用归属沿用原记录。",style=MaterialTheme.typography.bodySmall)
        drafts.forEachIndexed{index,row->
            Text(row.name,style=MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                OutlinedTextField(row.wechat,{v->drafts=drafts.mapIndexed{i,d->if(i==index)d.copy(wechat=v.take(10))else d}},
                    label={Text("微信")},enabled=!busy && !attempted,singleLine=true,modifier=Modifier.weight(1f))
                OutlinedTextField(row.alipay,{v->drafts=drafts.mapIndexed{i,d->if(i==index)d.copy(alipay=v.take(10))else d}},
                    label={Text("支付宝")},enabled=!busy && !attempted,singleLine=true,modifier=Modifier.weight(1f))
                OutlinedTextField(row.cash,{v->drafts=drafts.mapIndexed{i,d->if(i==index)d.copy(cash=v.take(10))else d}},
                    label={Text("现金")},enabled=!busy && !attempted,singleLine=true,modifier=Modifier.weight(1f))
            }
        }
        OutlinedTextField(expense,{expense=it.take(10)},enabled=!busy && !attempted,label={Text("本人开销")},singleLine=true,modifier=Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
            OutlinedTextField(opening,{opening=it.take(10)},enabled=!busy && !attempted,label={Text("开摊估值")},singleLine=true,modifier=Modifier.weight(1f))
            OutlinedTextField(closing,{closing=it.take(10)},enabled=!busy && !attempted,label={Text("收摊估值")},singleLine=true,modifier=Modifier.weight(1f))
        }
        val rows=normalized();val e=normalize(expense);val o=normalize(opening);val c=normalize(closing)
        val own=rows?.flatMap{listOf(it.wechat,it.alipay,it.cash)}?.fold(BigDecimal.ZERO){sum,v->sum+BigDecimal(v)}
        if(own!=null){
            Text("本人 ${own.setScale(2).toPlainString()} + 共享 ${old.shared} = ${(own+BigDecimal(old.shared)).setScale(2).toPlainString()}")
        }
        val changed=rows!=old.collectors || e!=old.expense || o!=old.opening || c!=old.closing
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            TextButton(enabled=!busy && !attempted,onClick={confirmDelete=true}){
                Text("删除本人营业",color=MaterialTheme.colorScheme.error)
            }
            Button(enabled=!busy && !attempted && changed && rows!=null && e!=null && o!=null && c!=null,onClick={save(false)}){
                Text("保存本人修改")
            }
        }
        Text("跨账本汇总变更须由服务器原子确认，普通本机录入不受影响。",style=MaterialTheme.typography.bodySmall)
        if(confirmDelete){
            AlertDialog(onDismissRequest={confirmDelete=false},title={Text("删除本人营业？")},
                text={Text("将删除本人收入 ${old.own} 及本人开销、估值；保留全部共享营业 ${old.shared}。")},
                confirmButton={TextButton(onClick={save(true)}){Text("确认删除本人",color=MaterialTheme.colorScheme.error)}},
                dismissButton={TextButton(onClick={confirmDelete=false}){Text("取消")}})
        }
    }
}
