package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Only an exact selected cloud ledger may open the candidate management UI.
 * No legacy grants or financial posting are inferred from V96 metadata. */
@Composable
internal fun UnifiedSharingHost(session:CloudSession?, book:LedgerBook, module:SharingModule,
    content:@Composable ()->Unit) {
    Column(Modifier.fillMaxSize()) {
        UnifiedSharingEntryPoint(session,book,module)
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}

@Composable
internal fun UnifiedSharingEntryPoint(session:CloudSession?,book:LedgerBook,module:SharingModule?) {
    val client=remember(session?.baseUrl,session?.username,session?.token,book.cloudBookId,book.permission) {
        if(session==null || book.permission!="OWNER" || book.cloudBookId.isBlank()) null
        else runCatching { UnifiedSharingClient(session,book.cloudBookId) }.getOrNull()
    }
    var supported by remember(client) { mutableStateOf(false) }
    var opened by remember(client) { mutableStateOf(false) }
    LaunchedEffect(client) {
        supported=false
        if(client!=null) {
            try { supported=withContext(Dispatchers.IO) { client.supported() } }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { supported=false }
        }
    }
    if(supported) {
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp)) {
            TextButton(onClick={opened=true}) { Text(if(module==null) "共享管理" else "${module.label()}共享 · 管理") }
        }
    }
    if(opened && supported && client!=null) {
        UnifiedSharingDialog(client,module,onDismiss={opened=false})
    }
}

@Composable
private fun UnifiedSharingDialog(client:UnifiedSharingClient,initialModule:SharingModule?,onDismiss:()->Unit) {
    var module by remember(client,initialModule) { mutableStateOf(initialModule) }
    var direction by remember(client) { mutableStateOf("OUT") }
    var snapshot by remember(client) { mutableStateOf<UnifiedCenter?>(null) }
    var busy by remember(client) { mutableStateOf(true) }
    var message by remember(client) { mutableStateOf("") }
    var target by remember(client) { mutableStateOf("") }
    var confirmation by remember(client) { mutableStateOf<Pair<String,()->Unit>?>(null) }
    val scope=rememberCoroutineScope()
    fun perform(action:(()->Unit)?=null) {
        if(busy) return
        busy=true
        snapshot=null
        message=""
        scope.launch {
            try {
                val next=withContext(Dispatchers.IO) {
                    check(client.supported()) { "共享服务尚未启用" }
                    action?.invoke()
                    client.center()
                }
                snapshot=next
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { message=if(action==null) "读取失败，请刷新" else "操作结果待核对，请刷新后确认；不会自动重试" }
            finally { busy=false }
        }
    }
    LaunchedEffect(client) { busy=false; perform() }
    fun confirm(label:String,action:()->Unit) { confirmation=label to action }
    fun stateLabel(value:String)=when(value) {
        "INVITED","OFFERED"->"等待接受"
        "REQUESTED"->"待原始所有者授权"
        "ACTIVE"->"已生效"
        "DECLINED","REJECTED"->"已拒绝"
        "CLOSED","REVOKED"->"已停止"
        else->"未知"
    }
    AlertDialog(onDismissRequest={if(!busy) onDismiss()},title={Text("共享管理")},
        text={
            Column(Modifier.fillMaxWidth().heightIn(max=530.dp).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(initialModule==null) Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton(onClick={module=null}) {Text("全部")}
                    SharingModule.entries.forEach { m -> TextButton(onClick={module=m}) {Text(m.label())} }
                }
                Text(if(module==null) "全部模块" else "${module?.label()}共享")
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton(onClick={direction="OUT"}) {Text("我共享的")}
                    TextButton(onClick={direction="IN"}) {Text("我接收的")}
                    TextButton(onClick={direction="PENDING"}) {Text("待授权")}
                }
                Text("当前："+when(direction) {"OUT"->"我共享的";"IN"->"我接收的";else->"待授权"})
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(message.isNotBlank()) Text(message,color=MaterialTheme.colorScheme.error)
                snapshot?.let { data ->
                    data.accountInvites.filter { (direction=="OUT" && it.direction=="OUT") ||
                        (direction=="PENDING" && it.direction=="IN") }.forEach { invite ->
                        HorizontalDivider()
                        Text(if(invite.direction=="IN") "${invite.sourceName} 邀请你加入共享" else "邀请 ${invite.recipientName} · 待接受")
                        Row {
                            if(invite.direction=="IN") {
                                TextButton(onClick={confirm("确认将当前账本绑定至此共享关系？"){client.accountDecision(invite,"ACCEPT")}}) {Text("接受")}
                                TextButton(onClick={perform{client.accountDecision(invite,"DECLINE")}}) {Text("拒绝")}
                            } else TextButton(onClick={perform{client.accountDecision(invite,"CANCEL")}}) {Text("取消邀请")}
                        }
                    }
                    val people=(data.members.filter { it.state in setOf("INVITED","ACTIVE") }.map {it.other(client.book)}+
                        data.grants.filter { it.state in setOf("REQUESTED","OFFERED","ACTIVE") }.map {it.other(client.book)}).distinct().sorted()
                    if(people.isEmpty()) Text("暂无共享成员")
                    people.forEach { other ->
                        val member=data.members.singleOrNull { it.other(client.book)==other }
                        val rows=data.grants.filter { it.other(client.book)==other }
                        val pending=member!=null && member.state=="INVITED" && member.inviter!=client.book
                        val shown=rows.filter { (module==null || it.module==module) && when(direction) {
                            "OUT"->it.source==client.book
                            "IN"->it.recipient==client.book && it.state in setOf("OFFERED","ACTIVE")
                            else->(it.source==client.book && it.state=="REQUESTED") || (it.recipient==client.book && it.state=="OFFERED")
                        } }
                        val connected=member?.state=="ACTIVE" || rows.any {it.state=="ACTIVE"}
                        if(direction!="PENDING" || pending || shown.isNotEmpty()) {
                            HorizontalDivider()
                            Text(data.labels[other] ?: "共享账户",style=MaterialTheme.typography.titleSmall)
                            Text("账本 …${other.takeLast(8)}",style=MaterialTheme.typography.bodySmall)
                            if(member!=null) Text("成员：${stateLabel(member.state)}")
                            if(pending) Row {
                                TextButton(onClick={perform{client.memberDecision(other,"ACCEPT",member!!.revision)}}) {Text("接受邀请")}
                                TextButton(onClick={perform{client.memberDecision(other,"DECLINE",member!!.revision)}}) {Text("拒绝")}
                            }
                            if(direction=="OUT") (module?.let{listOf(it)}?:SharingModule.entries.toList()).forEach { m ->
                                val g=shown.singleOrNull{it.module==m}
                                Text("${m.label()} · ${g?.let{stateLabel(it.state)}?:"未共享"}")
                                if(connected || g?.state in setOf("REQUESTED","OFFERED")) {
                                    Row {
                                        TextButton(onClick={perform{client.offer(other,m,SharingAccess.VIEW,g?.cost?:false,g?.revision?:0L)}}) {Text("仅查看")}
                                        TextButton(onClick={perform{client.offer(other,m,SharingAccess.EDIT,g?.cost?:false,g?.revision?:0L)}}) {Text("可修改")}
                                    }
                                }
                                if(g!=null && g.state in setOf("REQUESTED","OFFERED","ACTIVE")) {
                                    if(m==SharingModule.INVENTORY && g.state!="REQUESTED") Row {
                                        Text("成本可见")
                                        Switch(checked=g.cost,onCheckedChange={v->perform{client.offer(other,m,g.access,v,g.revision)}})
                                    }
                                    TextButton(onClick={confirm("停止该模块共享？"){client.decide(g,"REVOKE")}}) {Text("停止共享")}
                                }
                            } else shown.forEach { g ->
                                Text("${g.module.label()} · ${stateLabel(g.state)} · ${if(g.access==SharingAccess.EDIT)"可修改" else "仅查看"}")
                                if(g.source==client.book && g.state=="REQUESTED") {
                                    Row {
                                        TextButton(onClick={perform{client.offer(other,g.module,SharingAccess.VIEW,false,g.revision)}}) {Text("授权查看")}
                                        TextButton(onClick={perform{client.offer(other,g.module,SharingAccess.EDIT,false,g.revision)}}) {Text("授权修改")}
                                        TextButton(onClick={perform{client.decide(g,"DENY")}}) {Text("拒绝")}
                                    }
                                } else if(g.state=="OFFERED") Row {
                                    TextButton(onClick={perform{client.decide(g,"ACCEPT")}}) {Text("接受")}
                                    TextButton(onClick={perform{client.decide(g,"DECLINE")}}) {Text("拒绝")}
                                } else if(g.state=="ACTIVE") {
                                    if(g.module==SharingModule.BUSINESS) {
                                        SharedBusinessReadPanel(client,g,java.time.LocalDate.now().toString(),!busy)
                                    } else Text("入账、映射及业务数据暂未开放",style=MaterialTheme.typography.bodySmall)
                                    TextButton(onClick={confirm("停止接收该模块共享？"){client.decide(g,"LEAVE")}}) {Text("停止接收")}
                                }
                            }
                            if(module==null && direction=="OUT" && (connected || member?.state=="INVITED"))
                                TextButton(onClick={confirm("解除双方统一共享关系？其他成员独立授权及原共享采购不受影响。"){client.memberDecision(other,"CLOSE",member?.revision?:0L)}}) {Text("解除成员关系")}
                        }
                    }
                    if(direction=="OUT") {
                        HorizontalDivider()
                        Text("输入对方完整账号。对方接受时自行选择账本，成员关系不会自动开放任何数据。",style=MaterialTheme.typography.bodySmall)
                        OutlinedTextField(value=target,onValueChange={target=it.take(64)},label={Text("对方账号")},singleLine=true)
                        TextButton(enabled=target.trim().isNotBlank(),
                            onClick={val name=target.trim();perform{client.inviteAccount(name)}}) {Text("邀请成员")}
                    }
                }
            }
        },
        confirmButton={TextButton(enabled=!busy,onClick={perform()}) {Text("刷新")}},
        dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text("关闭")}})
    confirmation?.let { (label,action) ->
        AlertDialog(onDismissRequest={confirmation=null},title={Text("确认操作")},text={Text(label)},
            confirmButton={TextButton(onClick={confirmation=null;perform(action)}){Text("确认")}},
            dismissButton={TextButton(onClick={confirmation=null}){Text("取消")}})
    }
}
