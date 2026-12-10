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
import java.util.UUID

/** RC15: edit the original, not an imported aggregate. Server-confirmed only.
 * The existing local-first ordinary ledger editor is unchanged. */
@Composable
internal fun SharedOriginalEditor(client:UnifiedSharingClient,grant:UnifiedGrant,day:String,
    row:SharedBusinessRow,enabled:Boolean,onChanged:()->Unit,onBusyChange:(Boolean)->Unit={},startDelete:Boolean=false,deletePreviewOnly:Boolean=false,
    preDeleteCheck:(()->Boolean)?=null) {
    val context=LocalContext.current.applicationContext
    val runtime=remember(context) { SharedImportRecoveryRuntime.get(context) }
    var snapshot by remember(client,grant,day,row.id,row.version) { mutableStateOf<SharedEditSnapshot?>(null) }
    var drafts by remember(client,grant,day,row.id,row.version) { mutableStateOf<List<SharedEditCollector>>(emptyList()) }
    var busy by remember(client,grant,day,row.id,row.version) { mutableStateOf(false) }
    var message by remember(client,grant,day,row.id,row.version) { mutableStateOf("") }
    var deleteSupported by remember(client,grant,day,row.id,row.version) { mutableStateOf(false) }
    var confirmDelete by remember(client,grant,day,row.id,row.version) { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    fun activeBook():LedgerBook? = runtime.ledgerManager.currentBook().takeIf {
        client.sameSession(runtime.cloud.session()) && it.cloudEnabled && it.permission=="OWNER" &&
            it.cloudBookId==client.book && it.id==client.book && !V69ReadOnlyPolicy.isDedicated(it.name)
    }
    fun normalized(value:String):String? = if(value.matches(Regex("(0|[1-9][0-9]{0,6})([.][0-9]{0,2})?")))
        runCatching { BigDecimal(value.removeSuffix(".")).setScale(2).toPlainString() }.getOrNull() else null
    fun normalizedDrafts():List<SharedEditCollector>? {
        val out=mutableListOf<SharedEditCollector>()
        for(d in drafts) out+=d.copy(wechat=normalized(d.wechat)?:return null,
            alipay=normalized(d.alipay)?:return null,cash=normalized(d.cash)?:return null)
        return out
    }
    val sourceOwner=grant.source==client.book
    if(!enabled || (!sourceOwner && grant.access!=SharingAccess.EDIT) || activeBook()==null) return
    fun readOriginal() {
            if(!busy && activeBook()!=null) {
                busy=true;onBusyChange(true);message=""
                scope.launch {
                    try {
                        val original=withContext(Dispatchers.IO) {
                            check(activeBook()!=null)
                            val original=client.readSharedEdit(grant,day,row,runtime.cloud.unifiedSharingDeviceId(client))
                            if(deletePreviewOnly) check(startDelete && original.version==row.version &&
                                java.math.BigDecimal(original.revenue).compareTo(java.math.BigDecimal(row.revenue))==0){"原始营业金额或版本变化"}
                            original to client.sharedOriginalLifecycleSupported()
                        }
                        if(activeBook()!=null) {snapshot=original.first;drafts=original.first.collectors;deleteSupported=original.second;confirmDelete=startDelete && original.second}
                    } catch(e:CancellationException) {throw e}
                    catch(e:CloudApiException) {message=when(e.statusCode){
                        404 -> "该营业尚未共享入账或共享授权已变化"
                        409 -> e.message ?: "营业版本、凌晨收款或结算保护未通过核对，请刷新"
                        else -> "读取原始营业失败（HTTP "+e.statusCode+"）"
                    }}
                    catch(_:Exception) {message="读取原始营业失败，请检查网络后刷新"}
                    finally {busy=false;onBusyChange(false)}
                }
            }
    }
    LaunchedEffect(client,grant,day,row.id,row.version,startDelete,deletePreviewOnly){readOriginal()}
    if(snapshot==null) {
        if(!busy && message.isNotBlank()) TextButton(onClick={readOriginal()}) {Text("重试")}
    } else {
        val old=snapshot!!
        Text("原始收款明细 · 原营业额 ${old.revenue}",style=MaterialTheme.typography.titleSmall)
        if(old.deleteOnly) Text("该笔关联凌晨来源。修改请使用原始凌晨收款修正入口；此处仅支持安全删除，保留真实凌晨收款。",style=MaterialTheme.typography.bodySmall)
        if(deletePreviewOnly) Text("仅删除核对模式，不提供修改金额或收款人的操作。",style=MaterialTheme.typography.bodySmall)
        if(!old.deleteOnly && !deletePreviewOnly) drafts.forEachIndexed { index,c ->
            Text(c.name,style=MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(value=c.wechat,onValueChange={v->drafts=drafts.mapIndexed{i,d->if(i==index)d.copy(wechat=v.take(10)) else d}},
                    enabled=!busy,singleLine=true,label={Text("微信")},modifier=Modifier.weight(1f))
                OutlinedTextField(value=c.alipay,onValueChange={v->drafts=drafts.mapIndexed{i,d->if(i==index)d.copy(alipay=v.take(10)) else d}},
                    enabled=!busy,singleLine=true,label={Text("支付宝")},modifier=Modifier.weight(1f))
                OutlinedTextField(value=c.cash,onValueChange={v->drafts=drafts.mapIndexed{i,d->if(i==index)d.copy(cash=v.take(10)) else d}},
                    enabled=!busy,singleLine=true,label={Text("现金")},modifier=Modifier.weight(1f))
            }
        }
        val normalized=normalizedDrafts()
        val total=normalized?.flatMap{listOf(it.wechat,it.alipay,it.cash)}
            ?.fold(BigDecimal.ZERO){a,b->a+BigDecimal(b)}
        if(!old.deleteOnly && !deletePreviewOnly && total!=null) Text("修改后原营业额 ${total.setScale(2).toPlainString()}")
        Text("保存后由服务器同时更新关联入账；任何账本受保护时整笔拒绝。",style=MaterialTheme.typography.bodySmall)
        Row {
            TextButton(enabled=!busy,onClick={snapshot=null;drafts=emptyList();message="";confirmDelete=false}) {Text("取消")}
            if(!old.deleteOnly && !deletePreviewOnly) TextButton(enabled=!busy && !confirmDelete && normalized!=null && normalized!=old.collectors && total!=null && total.signum()>0,
                onClick={
                    val outgoing=normalized?:return@TextButton
                    if(activeBook()==null) return@TextButton
                    val operation=UUID.randomUUID().toString()
                    busy=true;onBusyChange(true);message=""
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                check(activeBook()!=null)
                                client.commitSharedEdit(grant,day,old,outgoing,runtime.cloud.unifiedSharingDeviceId(client),operation)
                                // Do not insert or modify local aggregate rows here.
                                activeBook()?.let { runtime.cloud.scheduleAutoSync(it) }
                            }
                            snapshot=null;drafts=emptyList()
                            if(activeBook()!=null) {message="原始营业已更新";onChanged()}
                        } catch(e:CancellationException) {throw e}
                        catch(_:Exception) {
                            // An uncertain POST must never be silently repeated.
                            // Refresh original version/readback before another edit.
                            snapshot=null;drafts=emptyList()
                            message="操作未确认，请先刷新共享营业核对；不会自动重试"
                            activeBook()?.let { runtime.cloud.scheduleAutoSync(it) }
                        } finally {busy=false;onBusyChange(false)}
                    }
                }) {Text(if(busy)"正在保存…" else "保存原始营业")}
        }
        if(deleteSupported) {
            if(!confirmDelete) {
                TextButton(enabled=!busy,onClick={confirmDelete=true}) {
                    Text("删除原始营业",color=MaterialTheme.colorScheme.error)
                }
            } else {
                Text(if(old.deleteOnly) "删除原始营业及全部共享入账，仅清空其自然日来源，真实凌晨收款与其他营业保留；已确认结算或实际转账仍禁止删除。" else "删除原始营业后，所有已入账接收方的共享部分会同步撤销，本人独立营业保留。此操作不等同于仅移除显示。",
                    color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                Row {
                    TextButton(enabled=!busy,onClick={confirmDelete=false}) {Text("取消删除")}
                    TextButton(enabled=!busy,onClick={
                        if(activeBook()==null)return@TextButton
                        val operation=UUID.randomUUID().toString()
                        busy=true;onBusyChange(true);message=""
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    check(activeBook()!=null)
                                    check(preDeleteCheck?.invoke()!=false){"本机遗留删除任务已变化，请重新核对"}
                                    client.deleteSharedOriginal(grant,day,old,runtime.cloud.unifiedSharingDeviceId(client),operation)
                                    activeBook()?.let {runtime.cloud.scheduleAutoSync(it)}
                                }
                                snapshot=null;drafts=emptyList();confirmDelete=false
                                if(activeBook()!=null){message="原始营业及共享入账已撤销";onChanged()}
                            }catch(e:CancellationException){throw e}
                            catch(e:Exception){
                                snapshot=null;drafts=emptyList();confirmDelete=false
                                message=if(e is CloudApiException && e.statusCode==409)
                                    "删除未通过核对（HTTP 409）："+(e.message ?: "请核对财务及原始记录")
                                    else "删除结果未确认，请先同步核对；不会自动重试"
                                activeBook()?.let{runtime.cloud.scheduleAutoSync(it)}
                            }finally{busy=false;onBusyChange(false)}
                        }
                    }){Text("确认删除",color=MaterialTheme.colorScheme.error)}
                }
            }
        }
    }
    if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if(message.isNotBlank()) Text(message,style=MaterialTheme.typography.bodySmall)
}
