package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.data.AppDatabase
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal

/** RC17G: owner-only raw receipt correction, one collector per atomic operation. */
@Composable
internal fun SharedOvernightEditPanel(db:AppDatabase,client:UnifiedSharingClient,day:String,store:String,
    source:Boolean,expected:SharedOwnSummary?,onChanged:()->Unit,onBusyChange:(Boolean)->Unit) {
    val context=LocalContext.current.applicationContext
    val runtime=remember(context){SharedImportRecoveryRuntime.get(context)}
    val scope=rememberCoroutineScope()
    var snapshot by remember(client,day,store,source){mutableStateOf<UnifiedSharingClient.OvernightSnapshot?>(null)}
    var chosen by remember(client,day,store,source){mutableStateOf<UnifiedSharingClient.OvernightCollector?>(null)}
    var natural by remember(client,day,store,source){mutableStateOf<List<String>>(emptyList())}
    var following by remember(client,day,store,source){mutableStateOf<List<String>>(emptyList())}
    var recorded by remember(client,day,store,source){mutableStateOf<List<Boolean>>(emptyList())}
    var busy by remember(client,day,store,source){mutableStateOf(false)}
    var attempted by remember(client,day,store,source){mutableStateOf(false)}
    var message by remember(client,day,store,source){mutableStateOf("")}
    val labels=listOf("微信","支付宝","现金")
    fun activeBook():LedgerBook?=runtime.ledgerManager.currentBook().takeIf{
        client.sameSession(runtime.cloud.session()) && it.cloudEnabled && it.permission=="OWNER" &&
            it.id==client.book && it.cloudBookId==client.book && !V69ReadOnlyPolicy.isDedicated(it.name) && db.ledgerId==client.book
    }
    fun amount(v:String):String?=if(v.matches(Regex("(0|[1-9][0-9]{0,6})([.][0-9]{0,2})?")))
        runCatching{BigDecimal(v.removeSuffix(".")).setScale(2).toPlainString()}.getOrNull() else null
    fun normalized(values:List<String>):List<String>?{
        if(values.size!=3)return null
        return values.map{amount(it)?:return null}
    }
    fun select(row:UnifiedSharingClient.OvernightCollector){
        chosen=row;natural=row.natural;following=row.following;recorded=row.recorded;message=""
    }
    LaunchedEffect(client,day,store,source,expected?.version){
        busy=true;onBusyChange(true)
        try{
            val result=withContext(Dispatchers.IO){
                check(activeBook()!=null)
                CustomerCloudBridge.withCleanOvernightEdit(context,db,client.book){
                    client.readOvernightEdit(day,store,runtime.cloud.unifiedSharingDeviceId(client),source,expected)
                }
            }
            if(activeBook()!=null){
                snapshot=result
                if(result.collectors.size==1)select(result.collectors.single())
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){message="暂不能联动修改：请先同步本机数据，并确认原始来源、当日及次日账务保护。"}
        finally{busy=false;onBusyChange(false)}
    }
    fun save(){
        val old=snapshot?:return;val row=chosen?:return
        val n=normalized(natural)?:return;val f=normalized(following)?:return;val flags=recorded.toList()
        if(busy || attempted || activeBook()==null)return
        attempted=true;busy=true;onBusyChange(true);message=""
        scope.launch{
            try{
                withContext(Dispatchers.IO){
                    check(activeBook()!=null)
                    CustomerCloudBridge.withCleanOvernightEdit(context,db,client.book){
                        client.commitOvernightEdit(day,store,runtime.cloud.unifiedSharingDeviceId(client),old,row,n,f,flags){
                            activeBook()!=null
                        }
                    }
                    activeBook()?.let{runtime.cloud.scheduleAutoSync(it)}
                }
                if(activeBook()!=null)onChanged()
            }catch(e:CancellationException){throw e}
            catch(_:Exception){
                snapshot=null;chosen=null
                message="操作未确认，请关闭后同步核对；不会自动重试或覆盖本机数据。"
                activeBook()?.let{runtime.cloud.scheduleAutoSync(it)}
            }finally{busy=false;onBusyChange(false)}
        }
    }
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(message.isNotBlank())Text(message,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
    snapshot?.let{old->
        Text(if(source)"原始营业 ${old.own} · 关联入账位置 ${old.linkedCount}" else "本人营业 ${old.own} · 共享营业 ${old.shared}",
            style=MaterialTheme.typography.titleSmall)
        Text("按收款人修正原始收款。原有当日凌晨扣减不修改；次日已有营业或结算时禁止修改。",style=MaterialTheme.typography.bodySmall)
        if(old.collectors.size>1)old.collectors.forEach{row->
            TextButton(enabled=!busy && !attempted,onClick={select(row)}){
                Text((if(chosen?.id==row.id)"✓ " else "")+row.name)
            }
        }
        chosen?.let{row->
            Text(row.name,style=MaterialTheme.typography.titleSmall)
            Text("自然日原始收款",style=MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                labels.forEachIndexed{i,label->
                    OutlinedTextField(natural[i],{v->natural=natural.mapIndexed{j,x->if(j==i)v.take(10)else x}},
                        label={Text(label)},enabled=!busy && !attempted,singleLine=true,modifier=Modifier.weight(1f))
                }
            }
            Text("当日凌晨扣减（只读）："+labels.indices.joinToString(" · "){i->labels[i]+" "+if(row.deduct[i])row.previous[i]else "0.00"},
                style=MaterialTheme.typography.bodySmall)
            Text("次日凌晨收款",style=MaterialTheme.typography.bodySmall)
            labels.forEachIndexed{i,label->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    Checkbox(checked=recorded[i],enabled=!busy && !attempted,onCheckedChange={value->
                        recorded=recorded.mapIndexed{j,x->if(j==i)value else x}
                        if(!value)following=following.mapIndexed{j,x->if(j==i)"0.00" else x}
                    })
                    OutlinedTextField(following[i],{v->following=following.mapIndexed{j,x->if(j==i)v.take(10)else x}},
                        enabled=!busy && !attempted && recorded[i],label={Text(label)},singleLine=true,modifier=Modifier.weight(1f))
                }
            }
            TextButton(enabled=!busy && !attempted,onClick={following=List(3){"0.00"};recorded=List(3){false}}){
                Text("清除次日凌晨收款")
            }
            val n=normalized(natural);val f=normalized(following)
            fun net(a:List<String>,b:List<String>)=a.indices.map{i->
                BigDecimal(a[i])-(if(row.deduct[i])BigDecimal(row.previous[i])else BigDecimal.ZERO)+BigDecimal(b[i])
            }
            val values=if(n!=null && f!=null)net(n,f)else null
            val valid=values!=null && values.all{it.signum()>=0} && values.fold(BigDecimal.ZERO){a,b->a+b}.signum()>0 &&
                f!=null && f.indices.all{recorded[it] || BigDecimal(f[it]).signum()==0}
            val before=net(row.natural,row.following).fold(BigDecimal.ZERO){a,b->a+b}
            val after=values?.fold(BigDecimal.ZERO){a,b->a+b}
            if(valid && after!=null){
                val own=BigDecimal(old.own)-before+after
                Text("修正后本人营业 ${own.setScale(2).toPlainString()}"+
                    if(source)" · 原有接收账本同步变化" else " · 共享 ${old.shared} 不变",
                    style=MaterialTheme.typography.bodyMedium)
            }
            Button(enabled=!busy && !attempted && valid && after!=null &&
                (n!=row.natural || f!=row.following || recorded!=row.recorded),onClick={save()},modifier=Modifier.fillMaxWidth()){
                Text("保存联动修正")
            }
        }
    }
}
