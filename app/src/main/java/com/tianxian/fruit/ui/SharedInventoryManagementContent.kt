package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.CloudApiException
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.LedgerBook
import com.tianxian.fruit.sync.SharedInventoryGrantJson
import com.tianxian.fruit.sync.SharedInventoryGrantPolicy as Policy
import com.tianxian.fruit.sync.SharedInventorySnapshot
import com.tianxian.fruit.sync.sharedBusinessSessionKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SharedInventoryManagementContent(cloud: CloudSyncManager, book: LedgerBook) {
    val session = cloud.session()
    val identity = session?.let { sharedBusinessSessionKey(it) }
    val bookId = runCatching { SharedInventorySnapshot.uuid(book.cloudBookId) }.getOrNull()
    if (session == null || identity == null || bookId == null ||
        book.permission != "OWNER" || !book.cloudEnabled) {
        Text("需要有效的云端本人账本", modifier = Modifier.padding(12.dp))
        return
    }
    key(identity, book.id, bookId) {
        var management by remember { mutableStateOf<Policy.Management?>(null) }
        var busy by remember { mutableStateOf(false) }
        var issue by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        suspend fun load(): Policy.Management {
            val result = withContext(Dispatchers.IO) {
                Policy.validate(bookId, SharedInventoryGrantJson.decode(bookId,
                    cloud.sharedInventoryRequest(session, "GET", "/grants?book_id=$bookId")))
            }
            check(cloud.session()?.let { sharedBusinessSessionKey(it) } == identity)
            return result
        }
        fun perform(change: Policy.Change? = null) {
            if (busy) return
            busy = true
            management = null
            issue = ""
            scope.launch {
                try {
                    if (change != null) {
                        withContext(Dispatchers.IO) {
                            cloud.sharedInventoryRequest(session, "POST", "/grant",
                                SharedInventoryGrantJson.encode(change))
                        }
                    }
                    management = load()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A write may have committed even when its response was lost.
                    // Do not replay it; refresh the authoritative grant state first.
                    management = null
                    issue = when ((e as? CloudApiException)?.statusCode) {
                        401, 403 -> "登录或授权已失效"
                        404 -> "库存共享暂未开放"
                        409 -> "授权已变化，请刷新"
                        else -> if (change != null) "操作结果待核对，请刷新" else "无法读取库存共享"
                    }
                } finally {
                    busy = false
                }
            }
        }
        LaunchedEffect(identity, bookId) { perform() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("库存共享", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                TextButton(enabled = !busy, onClick = { perform() }) { Text("刷新") }
            }
            Text("仅共享当前营业日库存及今日采购，不共享成本，不允许修改对方库存。",
                style = MaterialTheme.typography.labelSmall)
            if (busy) Text("正在核对…", style = MaterialTheme.typography.bodySmall)
            if (issue.isNotBlank()) Text(issue, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
            management?.let { value ->
                for ((peer, name) in value.peers) {
                    Text(name, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
                    for (grant in value.grants.filter { it.peer == peer }.sortedBy { it.direction }) {
                        val state = when (grant.state) {
                            "ACTIVE" -> "仅查看"
                            "PENDING" -> "待接受"
                            "REVOKED" -> "已撤销"
                            "REJECTED" -> "已拒绝"
                            else -> "未共享"
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text((if (grant.direction == "OUTGOING") "我的共享" else "接收共享") + " · " + state,
                                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            for (action in grant.actions) {
                                val label = when (action) {
                                    "invite" -> "邀请"
                                    "accept" -> "接受"
                                    "reject" -> "拒绝"
                                    else -> if (grant.state == "PENDING") "取消" else "撤销"
                                }
                                TextButton(enabled = !busy, onClick = {
                                    perform(Policy.change(value, peer, grant.direction, action))
                                }, contentPadding = PaddingValues(horizontal = 5.dp)) { Text(label) }
                            }
                        }
                    }
                    HorizontalDivider()
                }
                if (value.peers.isEmpty()) Text("暂无可共享账本")
            }
        }
    }
}
