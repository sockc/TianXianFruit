package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.SharedBusinessMappingV108 as Mapping

/** Existing management dialog only; no card-level import or new posting switch. */
@Composable
internal fun SharedBusinessMappingV108Ui(state:Mapping.State?,enabled:Boolean,
    initiallyExpanded:Boolean=false, onSave:(Mapping.Row,Mapping.Target)->Unit) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    if(state==null) {
        Text("位置及收款人映射待核对",style=MaterialTheme.typography.labelSmall)
        return
    }
    val caption=when {
        state.rows.isEmpty() && state.held==0 -> "暂无可映射营业"
        state.pending>0 || state.held>0 -> "待映射 ${state.pending} 项 · 待核对 ${state.held} 笔"
        else -> "映射完成 ${state.rows.size} 项"
    }
    TextButton(onClick={expanded=!expanded},modifier=Modifier.fillMaxWidth()) {
        Text("位置及收款人映射 · "+caption+if(expanded) " ▴" else " ▾")
    }
    if(!expanded)return
    Text("一次配置，账本永久记忆；不改变结算规则。",style=MaterialTheme.typography.labelSmall)
    if(!enabled) Text("当前未联网核对，暂不能修改",style=MaterialTheme.typography.labelSmall)
    state.rows.forEach { row ->
        key(row.kind,row.id,row.revision) {
            val targets=state.targets.getValue(row.kind)
            val selected=targets.firstOrNull { it.id==row.target }
            val suggested=targets.firstOrNull { it.id==row.suggestion }
            var menu by remember { mutableStateOf(false) }
            var choice by remember { mutableStateOf<Mapping.Target?>(null) }
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text((if(row.kind=="LOCATION") "位置：" else "收款人：")+row.name,
                        modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                    Box {
                        TextButton(enabled=enabled && row.status!="OWNER_CHANGED" && targets.isNotEmpty(),
                            onClick={menu=true}) { Text(selected?.name ?: "选择本账本资料") }
                        DropdownMenu(expanded=menu && enabled,onDismissRequest={menu=false}) {
                            targets.forEach { target ->
                                DropdownMenuItem(text={Text(target.name)},onClick={
                                    menu=false
                                    if(target.id!=row.target)choice=target
                                })
                            }
                        }
                    }
                }
                if(row.status=="OWNER_CHANGED") Text("所有者变化，需人工核对",color=MaterialTheme.colorScheme.error)
                else if(row.status=="TARGET_INVALID") Text("原映射资料已停用或删除",color=MaterialTheme.colorScheme.error)
                else if(suggested!=null) Text("旧映射建议：${suggested.name}（需确认）",style=MaterialTheme.typography.labelSmall)
                if(targets.isEmpty()) Text("请先在本账本新增有效资料",style=MaterialTheme.typography.labelSmall)
                choice?.let { target ->
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("确认映射至 ${target.name}",modifier=Modifier.weight(1f))
                        TextButton(onClick={choice=null}) { Text("取消") }
                        TextButton(enabled=enabled,onClick={choice=null;onSave(row,target)}) { Text("保存") }
                    }
                }
            }
        }
    }
}
