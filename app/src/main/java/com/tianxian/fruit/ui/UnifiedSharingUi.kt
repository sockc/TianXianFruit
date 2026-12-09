package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.SharingAccess
import com.tianxian.fruit.sync.SharingModule

internal data class SharingModuleRow(
    val otherBookId: String,
    val displayName: String,
    val outgoing: SharingAccess,
    val incoming: SharingAccess,
    val outgoingCost: Boolean,
    val include: Boolean,
    val mappingStatus: String
)

internal fun SharingModule.label(): String = when (this) {
    SharingModule.INVENTORY -> "库存"
    SharingModule.PURCHASE -> "采购"
    SharingModule.BUSINESS -> "营业"
}

private fun SharingAccess.label(): String = when (this) {
    SharingAccess.NONE -> "不共享"
    SharingAccess.VIEW -> "仅查看"
    SharingAccess.EDIT -> "查看及修改"
}

/** Common compact entry for all three tables. Host supplies authoritative count. */
@Composable
internal fun UnifiedSharingEntry(module: SharingModule, count: Int, status: String,
                                 enabled: Boolean, onManage: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (count > 0) "${module.label()}共享 · ${count}人" else "${module.label()}共享",
            style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.weight(1f))
        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onManage, enabled = enabled) {
            Text(if (count > 0) "管理" else "邀请共享")
        }
    }
}

/**
 * The center and table entry consume the same rows and dispatch identical commands.
 * No local permission toggles, fake success, or implicit incoming grants.
 * Host must bind callbacks to verified ledger/recipient/module and server revision,
 * disable during writes, and update rows only from authoritative readback.
 */
@Composable
internal fun UnifiedSharingModuleSettings(
    module: SharingModule,
    rows: List<SharingModuleRow>,
    outgoing: Boolean,
    enabled: Boolean,
    onDirection: (Boolean) -> Unit,
    onAccess: (String, SharingAccess) -> Unit,
    onCost: (String, Boolean) -> Unit,
    onInclude: (String, Boolean) -> Unit,
    onMappings: (String) -> Unit,
    onInvite: () -> Unit,
    onCenter: () -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("${module.label()}共享管理", style = MaterialTheme.typography.titleMedium)
        Row {
            TextButton(onClick = { onDirection(true) }, enabled = !outgoing) { Text("我共享的") }
            TextButton(onClick = { onDirection(false) }, enabled = outgoing) { Text("我接收的") }
        }
        rows.forEach { row ->
            val access = if (outgoing) row.outgoing else row.incoming
            if (outgoing || access != SharingAccess.NONE) {
                HorizontalDivider()
                Text(row.displayName, style = MaterialTheme.typography.titleSmall)
                if (outgoing) {
                    SharingAccess.entries.forEach { option ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = row.outgoing == option,
                                onClick = { onAccess(row.otherBookId, option) }, enabled = enabled)
                            Text(option.label())
                        }
                    }
                    if (module == SharingModule.INVENTORY && access != SharingAccess.NONE) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("成本可见", Modifier.weight(1f))
                            Switch(checked = row.outgoingCost,
                                onCheckedChange = { onCost(row.otherBookId, it) }, enabled = enabled)
                        }
                    }
                } else {
                    Text("对方授权：${access.label()}")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (module == SharingModule.INVENTORY) "归入本账本库存" else "自动入账",
                            Modifier.weight(1f))
                        Switch(checked = row.include,
                            onCheckedChange = { onInclude(row.otherBookId, it) }, enabled = enabled)
                    }
                    TextButton(onClick = { onMappings(row.otherBookId) }, enabled = enabled) {
                        Text((if (module == SharingModule.BUSINESS) "位置及收款人映射" else
                            if (module == SharingModule.INVENTORY) "商品、单位及仓库映射" else
                                "商品、单位及付款人映射") + " · " + row.mappingStatus)
                    }
                }
            }
        }
        Row {
            TextButton(onClick = onInvite, enabled = enabled) { Text("邀请成员") }
            TextButton(onClick = onCenter) { Text("全部共享管理") }
        }
    }
}
