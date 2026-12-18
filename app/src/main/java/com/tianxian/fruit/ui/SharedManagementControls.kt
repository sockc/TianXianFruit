package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.CloudApiException
import com.tianxian.fruit.sync.CloudSession
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.LedgerBook
import com.tianxian.fruit.sync.SharedManagementSettingsClient as SettingsClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Legacy servers have no master-switch contract; never simulate permissions locally. */
@Composable
internal fun SharedManagementControls(cloud: CloudSyncManager, session: CloudSession,
    book: LedgerBook, business: Boolean, enabled: Boolean = true,
    onChanged: () -> Unit = {}, onContract: (Boolean) -> Unit = {},
    onMutationBusy:(Boolean)->Unit={}) {
    if (book.permission != "OWNER" || book.cloudBookId.isBlank() || !book.cloudEnabled) return
    val client = remember(session, book.cloudBookId) {
        SettingsClient(cloud, session, book.cloudBookId)
    }
    val scope = rememberCoroutineScope()
    var settings by remember(client) { mutableStateOf<SettingsClient.Settings?>(null) }
    var busy by remember(client) { mutableStateOf(false) }
    var error by remember(client) { mutableStateOf("") }
    var retry by remember(client) { mutableIntStateOf(0) }
    val contractCallback by rememberUpdatedState(onContract)
    val changedCallback by rememberUpdatedState(onChanged)
    val mutationCallback by rememberUpdatedState(onMutationBusy)
    LaunchedEffect(client, retry) {
        busy = true
        error = ""
        try {
            settings = withContext(Dispatchers.IO) { client.read() }
            contractCallback(true)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            settings = null
            contractCallback(false)
            if (e !is CloudApiException || e.statusCode !in setOf(404,503))
                error = "共享权限暂未读取，请刷新"
        } finally { busy = false }
    }
    fun set(flag: SettingsClient.Flag, value: Boolean) {
        val prior = settings ?: return
        if(!enabled || busy || cloud.session() != session) return
        busy = true
        mutationCallback(true)
        error = ""
        scope.launch {
            try {
                settings = withContext(Dispatchers.IO) { client.write(prior,flag,value) }
                changedCallback()
            } catch(e: CancellationException) { throw e }
            catch (_: Exception) {
                // Never replay a settings write. Read the latest CAS revision instead.
                settings = null
                error = "权限设置结果待核对"
                changedCallback()
            } finally { busy = false; mutationCallback(false) }
        }
    }
    settings?.let { current ->
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (business) {
                SharedMasterSwitch("开启共享营业",current.businessEnabled,enabled && !busy) {
                    set(SettingsClient.Flag.BUSINESS,it)
                }
            } else {
                SharedMasterSwitch("开启共享采购",current.purchaseEnabled,enabled && !busy) {
                    set(SettingsClient.Flag.PURCHASE,it)
                }
                SharedMasterSwitch("共享库存查看",current.inventoryView,
                    enabled && !busy && current.purchaseEnabled) {
                    set(SettingsClient.Flag.INVENTORY,it)
                }
            }
        }
    }
    if (error.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
        Text(error, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error)
        TextButton(enabled = !busy,onClick = { retry++ }) { Text("刷新") }
    }
}

@Composable
private fun SharedMasterSwitch(label: String, checked: Boolean, enabled: Boolean,
    onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),style = MaterialTheme.typography.bodyMedium)
        Switch(checked=checked,enabled=enabled,onCheckedChange=onChange)
    }
}
