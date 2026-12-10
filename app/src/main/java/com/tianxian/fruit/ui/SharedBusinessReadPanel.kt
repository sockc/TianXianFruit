package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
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
import java.time.LocalDate

/** RC5: authorized projection and mapping only; does not create local business rows. */
@Composable
internal fun SharedBusinessReadPanel(client:UnifiedSharingClient, grant:UnifiedGrant,
                                     initialDay:String, enabled:Boolean) {
    var expanded by remember(client,grant) { mutableStateOf(false) }
    var day by remember(client,grant,initialDay) { mutableStateOf(initialDay) }
    var report by remember(client,grant) { mutableStateOf<SharedBusinessDay?>(null) }
    var mappings by remember(client,grant) { mutableStateOf<SharedBusinessMappings?>(null) }
    var preference by remember(client,grant) { mutableStateOf<BusinessPostingPreference?>(null) }
    var preview by remember(client,grant) { mutableStateOf<BusinessPostingPreview?>(null) }
    var effective by remember(client,grant) { mutableStateOf("") }
    var editSupported by remember(client,grant) { mutableStateOf(false) }
    var promotionSupported by remember(client,grant) { mutableStateOf(false) }
    var withdrawalSupported by remember(client,grant) { mutableStateOf(false) }
    var confirmDisable by remember(client,grant) { mutableStateOf(false) }
    var renewSupported by remember(client,grant){mutableStateOf(false)}
    var confirmRenew by remember(client,grant){mutableStateOf(false)}
    var working by remember(client,grant) { mutableStateOf(false) }
    var error by remember(client,grant) { mutableStateOf("") }
    val scope=rememberCoroutineScope()
    fun read(action:(()->Unit)?=null) {
        if(working || !enabled) return
        val requested=runCatching { LocalDate.parse(day).toString() }.getOrNull()
        if(requested==null || requested!=day) { error="请输入有效营业日期"; return }
        working=true
        report=null
        mappings=null
        preference=null
        preview=null
        editSupported=false
        promotionSupported=false
        withdrawalSupported=false
        confirmDisable=false
        renewSupported=false
        confirmRenew=false
        error=""
        scope.launch {
            try {
                val result=withContext(Dispatchers.IO) {
                    check(client.businessReadSupported())
                    action?.invoke()
                    val dayData=client.businessDay(grant,requested)
                    val mapData=client.businessMappings(grant)
                    val plan=if(client.businessPlanSupported()) {
                        val p=client.postingPreference(grant)
                        val v=client.postingPreview(grant,requested)
                        check(v.preferenceRevision==p.revision)
                        check(v.rows.map{it.id to it.version}.toSet()==dayData.rows.map{it.id to it.version}.toSet())
                        p to v
                    } else null
                    Triple(dayData,mapData,plan) to (Triple(grant.access==SharingAccess.EDIT && client.isolatedSharedEditSupported(),client.isolatedPromotionSupported(),client.referenceWithdrawalSupported()) to client.mappingRenewSupported())
                }
                report=result.first.first
                mappings=result.first.second
                preference=result.first.third?.first
                preview=result.first.third?.second
                editSupported=result.second.first.first
                promotionSupported=result.second.first.second
                withdrawalSupported=result.second.first.third
                renewSupported=result.second.second
                effective=preference?.effectiveDay.orEmpty()
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) {
                error=if(action==null) "读取失败或授权已变化，请返回刷新" else "设置操作结果待核对，请刷新，不会自动重试"
            } finally { working=false }
        }
    }
    TextButton(enabled=enabled && !working,onClick={
        expanded=!expanded
        if(expanded) read() else {report=null;mappings=null;preference=null;preview=null;editSupported=false;promotionSupported=false;renewSupported=false;confirmRenew=false;error=""}
    }) { Text(if(expanded) "收起共享营业" else "查看营业及映射") }
    if(expanded) {
        OutlinedTextField(value=day,onValueChange={day=it.take(10);report=null;preview=null;error=""},
            enabled=!working && enabled,label={Text("营业日期 YYYY-MM-DD")},singleLine=true)
        TextButton(enabled=enabled && !working,onClick={read()}) {Text("刷新营业")}
        if(working) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
        report?.let { data ->
            Text("共享营业来源明细 · 不在此重复计入合计",style=MaterialTheme.typography.bodySmall)
            if(data.rows.isEmpty()) Text("本日暂无可显示的营业记录")
            data.rows.forEach { row ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(row.store,Modifier.weight(1f))
                    Text(row.revenue)
                }
                Text(if(row.mapped) "映射完成" else "待完成映射",
                    style=MaterialTheme.typography.bodySmall)
                if(editSupported) key(grant.source,row.id,row.version) {
                    SharedOriginalEditor(client,grant,day,row,enabled && !working,onChanged={read()})
                }
            }
            if(promotionSupported) data.rows.mapNotNull { it.targetStoreId }.distinct().forEach { target ->
                val name=mappings?.targets?.get("LOCATION")?.singleOrNull{it.id==target}?.name ?: target
                key(day,target) { SharedOwnPositionPanel(client,day,target,name,enabled && !working,onChanged={read()}) }
            }
            if(data.blocked>0) Text("${data.blocked} 条记录需核对，未显示",
                color=MaterialTheme.colorScheme.error)
        }
        preference?.let { pref ->
            HorizontalDivider()
            Text(if(withdrawalSupported) "引用共享营业参与结算" else if(promotionSupported) "自动入账设置（隔离测试）" else "自动入账预设（尚不执行入账）",style=MaterialTheme.typography.titleSmall)
            Text(if(pref.enabled) "引用设置已开启" else "引用设置已关闭")
            OutlinedTextField(value=effective,onValueChange={effective=it.take(10)},
                enabled=enabled && !working,label={Text("生效日期")},singleLine=true)
            Row {
                TextButton(enabled=enabled && !working,onClick={
                    val selected=effective
                    read{client.savePostingPreference(grant,pref,true,selected)}
                }) {Text(if(withdrawalSupported) "开启引用" else "保存开启预设")}
                TextButton(enabled=enabled && !working && pref.enabled,onClick={
                    if(withdrawalSupported)confirmDisable=true
                    else read{client.savePostingPreference(grant,pref,false,pref.effectiveDay)}
                }) {Text(if(withdrawalSupported) "关闭引用" else "关闭预设")}
            }
            if(confirmDisable && withdrawalSupported){
                AlertDialog(onDismissRequest={confirmDisable=false},title={Text("关闭结算引用？")},
                    text={Text("撤回当前营业日的共享入账，保留本人营业及历史账务。已付款或受保护的记录可能阻止操作；查看及修改权限不变。")},
                    confirmButton={TextButton(onClick={confirmDisable=false;read{client.savePostingPreference(grant,pref,false,pref.effectiveDay)}}){Text("确认关闭")}},
                    dismissButton={TextButton(onClick={confirmDisable=false}){Text("取消")}})
            }
            preview?.let { p ->
                Text("入账预检：${p.rows.count{it.clear}}/${p.rows.size} 条无已知拦截项")
                val labels=mapOf(
                    "PREFERENCE_DISABLED" to "未开启入账预设",
                    "BEFORE_EFFECTIVE_DAY" to "早于生效日期",
                    "MAPPING_REQUIRED" to "映射未完成",
                    "SOURCE_HISTORY_PROTECTED" to "源账本历史账务受保护",
                    "RECIPIENT_HISTORY_PROTECTED" to "本账本历史账务受保护",
                    "ALREADY_BOUND" to "已有入账绑定",
                    "IMPORTED_SOURCE_NO_REEXPORT" to "禁止重复转共享入账",
                    "MULTIPLE_SOURCE_ROWS_SAME_LOCATION" to "多条来源营业映射至同一位置",
                    "RECIPIENT_LOCATION_OCCUPIED" to "本账本该日位置已有记录或删除历史"
                )
                p.rows.forEach { row ->
                    val name=report?.rows?.singleOrNull{it.id==row.id && it.version==row.version}?.store
                    Text((name ?: "营业记录") + "："+ (
                        if(row.clear) "预检无已知拦截，尚未入账"
                        else row.reasons.joinToString("；"){labels[it] ?: "需专项核对"}),
                        style=MaterialTheme.typography.bodySmall)
                }
                if(p.blocked>0) Text("${p.blocked} 条原始记录未通过读取校验")
            }
            Text(if(withdrawalSupported) "开启后由后台同步入账；关闭时由服务器核对并撤回当天已引用金额。查看及修改权限独立，历史账务不自动撤回。" else if(promotionSupported) "设置保存后由后台同步执行；实际金额以位置入账核对为准。" else "仅保存接收方设置；不产生营业额，不修改结算。",style=MaterialTheme.typography.bodySmall)
        }
        mappings?.let { data ->
            HorizontalDivider()
            Text("位置及收款人映射",style=MaterialTheme.typography.titleSmall)
            val renewal=data.rows.filter{it.previousTargetId!=null}
            if(renewSupported && renewal.isNotEmpty()){
                Text("重新授权后有 ${renewal.size} 项原映射待确认，未确认前不参与入账。",
                    style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
                TextButton(enabled=enabled && !working && renewal.size<=100,onClick={confirmRenew=true}){
                    Text("一键确认原映射（${renewal.size}项）")
                }
                if(confirmRenew){
                    AlertDialog(onDismissRequest={confirmRenew=false},title={Text("确认沿用原有映射？")},
                        text={Column(Modifier.heightIn(max=280.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Text("仅恢复这次授权下的原位置和收款人映射，不改变已有营业、历史收款人或引用开关。若当前已开启引用，之后符合条件的新入账可能继续同步。")
                            renewal.forEach{r->
                                val name=data.targets.getValue(r.kind).single{it.id==r.previousTargetId}.name
                                Text(r.name+" → "+name,style=MaterialTheme.typography.bodySmall)
                            }
                        }},
                        confirmButton={TextButton(enabled=enabled && !working,onClick={
                            confirmRenew=false;read{client.renewBusinessMappings(grant,data)}
                        }){Text("确认全部")}},
                        dismissButton={TextButton(onClick={confirmRenew=false}){Text("取消")}})
                }
            }
            data.rows.forEach { row ->
                val options=data.targets.getValue(row.kind)
                var menu by remember(grant,row) { mutableStateOf(false) }
                Text((if(row.kind=="LOCATION") "位置：" else "收款人：")+row.name)
                Box {
                    TextButton(enabled=enabled && !working && options.isNotEmpty(),
                        onClick={menu=true}) {
                        Text(options.singleOrNull{it.id==row.targetId}?.name ?: "选择本账本对应资料")
                    }
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                        options.forEach { target ->
                            DropdownMenuItem(text={Text("${target.name} · …${target.id.takeLast(6)}")},
                                onClick={menu=false;read{client.setBusinessMapping(grant,row,target)}})
                        }
                    }
                }
            }
            if(data.rows.isEmpty()) Text("暂无可映射的共享营业资料")
            Text("仅保存映射，不修改原营业记录或利润结算。",style=MaterialTheme.typography.bodySmall)
        }
    }
}
