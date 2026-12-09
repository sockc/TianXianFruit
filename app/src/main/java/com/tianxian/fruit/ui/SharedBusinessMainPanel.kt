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
import kotlinx.coroutines.withContext

private data class MainSharedPosition(val name:String,val id:String,val summary:SharedOwnSummary?)
private data class MainSharedReport(val positions:List<MainSharedPosition>,val unresolved:Int)

/** RC17C: read-only posted amounts in the main business table, on explicit request.
 * These amounts are already included in the local ledger when synced; never add
 * them to todayRecords, derive a new sale, or silently alter a receipt draft. */
@Composable
internal fun SharedBusinessMainPanel(session:CloudSession?,book:LedgerBook,day:String,dataVersion:Int) {
    val client=remember(session,book.id,book.cloudBookId,book.permission,book.name,book.cloudEnabled) {
        if(session==null || !book.cloudEnabled || book.permission!="OWNER" ||
            !book.name.startsWith("iOS_TEST_") || book.id!=book.cloudBookId) null
        else runCatching { UnifiedSharingClient(session,book.cloudBookId) }.getOrNull()
    } ?: return
    val context=LocalContext.current.applicationContext
    val runtime=remember(context){SharedImportRecoveryRuntime.get(context)}
    var expanded by remember(client,day,dataVersion){mutableStateOf(false)}
    var reload by remember(client,day,dataVersion){mutableIntStateOf(0)}
    var report by remember(client,day,dataVersion){mutableStateOf<MainSharedReport?>(null)}
    var error by remember(client,day,dataVersion){mutableStateOf("")}
    var busy by remember(client,day,dataVersion){mutableStateOf(false)}
    fun stillActive():Boolean {
        val selected=runtime.ledgerManager.currentBook()
        return client.sameSession(runtime.cloud.session()) && selected.cloudEnabled &&
            selected.permission=="OWNER" && selected.id==client.book &&
            selected.cloudBookId==client.book && selected.name.startsWith("iOS_TEST_")
    }
    LaunchedEffect(client,day,dataVersion,expanded,reload) {
        if(!expanded) return@LaunchedEffect
        busy=true;report=null;error=""
        try {
            val next=withContext(Dispatchers.IO) {
                check(stillActive())
                check(client.isolatedPromotionSupported()) { "当前服务器未开启共享营业入账核对" }
                val device=runtime.ledgerManager.deviceId
                check(client.backgroundAdmission(device)==day) { "仅支持服务器当前营业日的入账核对" }
                val grants=client.center().grants.filter {
                    it.recipient==client.book && it.module==SharingModule.BUSINESS && it.state=="ACTIVE"
                }
                check(grants.size<=12) { "共享成员较多，请在共享管理中逐个核对" }
                val targets=linkedMapOf<String,String>()
                var unresolved=0
                for(g in grants) {
                    check(stillActive())
                    val rows=client.businessDay(g,day)
                    unresolved+=rows.blocked
                    unresolved+=rows.rows.count{!it.mapped || it.targetStoreId==null}
                    val mapped=rows.rows.filter{it.mapped}.mapNotNull{it.targetStoreId}.distinct()
                    if(mapped.isEmpty()) continue
                    val names=client.businessMappings(g).targets.getValue("LOCATION").associate{it.id to it.name}
                    for(id in mapped) {
                        val name=checkNotNull(names[id]) { "位置映射已变化，请刷新" }
                        check(targets[id]==null || targets[id]==name) { "位置资料已变化，请刷新" }
                        targets[id]=name
                    }
                    check(targets.size<=24) { "共享位置较多，请在共享管理中逐个核对" }
                }
                MainSharedReport(targets.entries.sortedBy{it.value}.map { (id,name) ->
                    check(stillActive())
                    val summary=try { client.readOwnSummary(day,id,device) }
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){null}
                    MainSharedPosition(name,id,summary)
                },unresolved)
            }
            if(stillActive()) report=next
        } catch(e:CancellationException){throw e}
        catch(_:Exception){error="共享入账暂不能核对，请确认当前营业日、服务器能力及网络后刷新"}
        finally{busy=false}
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        TextButton(onClick={expanded=!expanded}){Text(if(expanded)"收起共享营业分项" else "查看本人／共享营业分项")}
        if(expanded) TextButton(enabled=!busy,onClick={reload++}){Text("刷新")}
    }
    if(expanded) {
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        report?.let{r->
            Text("服务器已入账分项 · 不再叠加到营业表合计",style=MaterialTheme.typography.bodySmall)
            if(r.positions.isEmpty())Text("暂无可核对的映射位置",style=MaterialTheme.typography.bodySmall)
            r.positions.forEach{p->
                key(p.id){
                    val s=p.summary
                    Text(p.name,style=MaterialTheme.typography.titleSmall)
                    if(s==null)Text("尚未入账、记录受保护或读取失败",style=MaterialTheme.typography.bodySmall)
                    else{
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            Text("本人 ${s.own}",style=MaterialTheme.typography.bodySmall)
                            Text("共享 ${s.shared}",style=MaterialTheme.typography.bodySmall)
                            Text("合计 ${s.total}",style=MaterialTheme.typography.bodySmall)
                        }
                        if(!s.current)Text("来源已有变化，以上仅为已入账金额",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if(r.unresolved>0)Text("${r.unresolved} 条来源尚需映射或核对",style=MaterialTheme.typography.bodySmall)
        }
    }
}
