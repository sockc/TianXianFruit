package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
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
        error=""
        scope.launch {
            try {
                val result=withContext(Dispatchers.IO) {
                    check(client.businessReadSupported())
                    action?.invoke()
                    client.businessDay(grant,requested) to client.businessMappings(grant)
                }
                report=result.first
                mappings=result.second
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) {
                error=if(action==null) "读取失败或授权已变化，请返回刷新" else "映射操作结果待核对，请刷新，不会自动重试"
            } finally { working=false }
        }
    }
    TextButton(enabled=enabled && !working,onClick={
        expanded=!expanded
        if(expanded) read() else {report=null;mappings=null;error=""}
    }) { Text(if(expanded) "收起共享营业" else "查看营业及映射") }
    if(expanded) {
        OutlinedTextField(value=day,onValueChange={day=it.take(10);report=null;error=""},
            enabled=!working && enabled,label={Text("营业日期 YYYY-MM-DD")},singleLine=true)
        TextButton(enabled=enabled && !working,onClick={read()}) {Text("刷新营业")}
        if(working) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
        report?.let { data ->
            Text("共享营业 · 仅查看 · 不计入本账本",style=MaterialTheme.typography.bodySmall)
            if(data.rows.isEmpty()) Text("本日暂无可显示的营业记录")
            data.rows.forEach { row ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(row.store,Modifier.weight(1f))
                    Text(row.revenue)
                }
                Text(if(row.mapped) "映射完成 · 暂不入账" else "待完成映射",
                    style=MaterialTheme.typography.bodySmall)
            }
            if(data.blocked>0) Text("${data.blocked} 条记录需核对，未显示",
                color=MaterialTheme.colorScheme.error)
        }
        mappings?.let { data ->
            HorizontalDivider()
            Text("位置及收款人映射",style=MaterialTheme.typography.titleSmall)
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
