package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.sync.CloudApiException
import com.tianxian.fruit.sync.CloudSession
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.ScopedPurchaseCompletionJournal
import com.tianxian.fruit.sync.ScopedPurchaseCompletionWorker
import com.tianxian.fruit.sync.ScopedPurchaseInvitationClient
import com.tianxian.fruit.sync.ScopedPurchaseWorkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * A scoped external account task view. It never loads the host book into
 * AppDatabase. Even after an offline confirmation, it shows "待服务器确认"
 * until the SAME operation ID has a verified server result.
 */
@Composable
internal fun ScopedPurchaseWorkPanel(
    session: CloudSession,
    invitation: ScopedPurchaseInvitationClient.Invitation,
    fallbackTasks: List<ScopedPurchaseInvitationClient.Task>,
    cloudSyncManager: CloudSyncManager
) {
    val client = remember(session.baseUrl, session.username, session.token) {
        ScopedPurchaseWorkClient(session)
    }
    val ctx = LocalContext.current
    val journal = remember(ctx) { ScopedPurchaseCompletionJournal(ctx) }
    val scope = rememberCoroutineScope()
    var refresh by remember(invitation.sessionId) { mutableIntStateOf(0) }
    var enabled by remember(invitation.sessionId, session.token) { mutableStateOf(false) }
    var loading by remember(invitation.sessionId) { mutableStateOf(false) }
    var formalCompleteEnabled by remember(invitation.sessionId) { mutableStateOf(false) }
    var busy by remember(invitation.sessionId) { mutableStateOf(false) }
    var state by remember(invitation.sessionId) {
        mutableStateOf<ScopedPurchaseWorkClient.WorkState?>(null)
    }
    var error by remember(invitation.sessionId) { mutableStateOf("") }
    var queued by remember(invitation.sessionId, session.username, session.baseUrl) {
        mutableStateOf(journal.pending(session, invitation.sessionId))
    }
    var completeItem by remember(invitation.sessionId) {
        mutableStateOf<ScopedPurchaseWorkClient.WorkItem?>(null)
    }
    var quantity by remember(invitation.sessionId) { mutableStateOf("") }
    var unitPrice by remember(invitation.sessionId) { mutableStateOf("") }
    var weight by remember(invitation.sessionId) { mutableStateOf("0") }

    LaunchedEffect(session.token, invitation.sessionId, refresh) {
        loading = true
        try {
            enabled = withContext(Dispatchers.IO) { client.capabilities() }
            state = if (enabled) withContext(Dispatchers.IO) {
                client.load(invitation.sessionId)
            } else null
            formalCompleteEnabled = if (enabled) runCatching {
                withContext(Dispatchers.IO) { client.completionEnabled() }
            }.getOrDefault(false) else false
        } catch (e: Exception) {
            // On old/disabled servers keep a read-only task list.
            enabled = false
            state = null
            formalCompleteEnabled = false
            error = e.message.orEmpty().take(150)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(session.username, session.baseUrl, queued?.operationId) {
        if (queued != null) {
            // WorkManager survives the screen closing and process recreation.
            runCatching { ScopedPurchaseCompletionWorker.enqueue(ctx) }
        }
    }

    // Resume exactly the same operation after activity/process recreation,
    // account refresh or a transient network error. NEVER invent a new UUID
    // on retry; NEVER clear the journal after HTTP 403/409/timeout.
    LaunchedEffect(session.token, invitation.sessionId, enabled, queued?.operationId) {
        val operation = queued ?: return@LaunchedEffect
        if (!enabled) return@LaunchedEffect
        while (coroutineContext.isActive) {
            try {
                val receipt = withContext(Dispatchers.IO) {
                    // First resolve an ambiguous previous timeout.
                    client.confirmedCompletion(operation) ?: client.complete(operation)
                }
                if (receipt.optBoolean("official_purchase_created", false)) {
                    val cleared = withContext(Dispatchers.IO) {
                        journal.clearConfirmed(session, operation, receipt)
                    }
                    if (cleared || journal.pending(session, operation.sessionId) == null) {
                        queued = null
                        error = "采购已由服务器确认，正式账本将增量同步"
                        refresh++
                    } else {
                        error = "服务器已确认入账，但本机回执保存异常，请核对后处理"
                    }
                    break
                }
                error = "服务器尚未确认正式采购，本机操作保留"
            } catch (e: CloudApiException) {
                if (e.statusCode in listOf(401, 403, 409, 410, 422, 503)) {
                    error = "已保留本机待核对操作：${e.message ?: "需重新检查权限或版本"}"
                    break
                }
                error = "网络暂不可用，本机已保存，稍后使用同一操作编号重试"
            } catch (e: Exception) {
                error = "网络暂不可用，本机已保存，稍后使用同一操作编号重试"
            }
            delay(30_000L)
        }
    }

    Column(
        Modifier.heightIn(max = 390.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("受邀商品", fontWeight = FontWeight.Medium)
            TextButton(onClick = { refresh++ }, enabled = !loading && !busy) {
                Text(if (loading) "查询中" else "刷新")
            }
        }
        if (queued != null) {
            Text(
                "本机已保存一笔待确认采购，操作号：${queued!!.operationId.take(8)}。请勿重复录入。",
                color = MaterialTheme.colorScheme.tertiary,
                style = MaterialTheme.typography.bodySmall
            )
        }
        val items = state?.items
        if (items != null) {
            if (items.isEmpty()) Text("暂无可采购商品")
            items.forEach { item ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "${item.fruitName} · ${item.quantity}${item.unit}",
                        fontWeight = FontWeight.Medium
                    )
                    val status = when {
                        item.status == "COMPLETED" -> "已完成"
                        item.isMine -> "我已认领"
                        item.claimed -> "其他人已认领"
                        else -> "待认领"
                    }
                    Text(status, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (item.canClaim && queued == null) {
                            TextButton(enabled = !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    try {
                                        withContext(Dispatchers.IO) {
                                            client.claim(invitation.sessionId, item,
                                                UUID.randomUUID().toString())
                                        }
                                        error = "认领已确认"
                                    } catch (e: Exception) {
                                        error = "认领结果需刷新核对：${e.message.orEmpty()}"
                                    } finally {
                                        busy = false
                                        refresh++
                                    }
                                }
                            }) { Text("认领") }
                        }
                        if (item.canRelease && queued == null) {
                            TextButton(enabled = !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    try {
                                        withContext(Dispatchers.IO) {
                                            client.release(invitation.sessionId, item,
                                                UUID.randomUUID().toString())
                                        }
                                        error = "已释放认领"
                                    } catch (e: Exception) {
                                        error = "释放结果需刷新核对：${e.message.orEmpty()}"
                                    } finally {
                                        busy = false
                                        refresh++
                                    }
                                }
                            }) { Text("释放") }
                        }
                        if (item.canComplete && formalCompleteEnabled && queued == null) {
                            TextButton(enabled = !busy, onClick = {
                                completeItem = item
                                quantity = item.quantity
                                unitPrice = ""
                                weight = "0"
                            }) { Text("填写实购") }
                        }
                    }
                }
                HorizontalDivider()
            }
            if (!state!!.ownerGrantedClaim) {
                Text("发起账本尚未授权认领，请让发起人先在邀请管理中开启。",
                    style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            } else if (!state!!.ownerGrantedCompletion) {
                Text("可认领商品；正式完成采购仍需发起账本单独授权。",
                    style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
        } else {
            if (fallbackTasks.isEmpty()) Text("暂无商品")
            fallbackTasks.forEach { item ->
                Text("${item.name} · ${item.quantity}${item.unit}",
                    style = MaterialTheme.typography.bodyMedium)
            }
            Text("服务器尚未开放 V78 认领与完成能力，当前仅可查看。",
                style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
        if (error.isNotBlank()) {
            Text(error, style = MaterialTheme.typography.bodySmall,
                color = if (error.contains("已确认")) Color(0xFF13A868)
                    else MaterialTheme.colorScheme.tertiary)
        }
    }

    completeItem?.let { item ->
        val total = remember(quantity, unitPrice) {
            runCatching {
                val q = BigDecimal(quantity)
                val p = BigDecimal(unitPrice)
                require(q > BigDecimal.ZERO && p >= BigDecimal.ZERO)
                require(q.scale() <= 3 && p.scale() <= 2)
                q.multiply(p).setScale(2, RoundingMode.HALF_UP).toPlainString()
            }.getOrNull()
        }
        val validWeight = remember(weight) {
            runCatching {
                val x = BigDecimal(weight)
                x >= BigDecimal.ZERO && x.scale() <= 3
            }.getOrDefault(false)
        }
        AlertDialog(
            onDismissRequest = { if (!busy) completeItem = null },
            title = { Text("确认实购 · ${item.fruitName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = quantity, onValueChange = { quantity = it.take(30) },
                        label = { Text("实际数量（${item.unit}）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = unitPrice, onValueChange = { unitPrice = it.take(30) },
                        label = { Text("单价") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = weight, onValueChange = { weight = it.take(30) },
                        label = { Text("每件重量（斤）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    Text("采购金额：${total ?: "请检查数量与单价"}")
                    Text("先本机可靠保存，再后台使用固定操作 ID 提交；服务器确认前不计入正式采购。",
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = total != null && validWeight && !busy && queued == null,
                    onClick = {
                        val device = cloudSyncManager.scopedPurchaseDeviceId()
                        if (device == null) {
                            error = "当前云端设备未登录，不能创建采购操作"
                        } else {
                            val pending = ScopedPurchaseWorkClient.CompleteRequest(
                                sessionId = invitation.sessionId,
                                itemSyncId = item.syncId,
                                itemVersion = item.itemVersion,
                                planVersion = item.planVersion,
                                collaborationVersion = item.collaborationVersion,
                                claimRevision = item.claimRevision,
                                operationId = UUID.randomUUID().toString(),
                                deviceId = device,
                                actualQuantity = quantity,
                                unitPrice = unitPrice,
                                actualAmount = total!!,
                                unitWeightJin = weight
                            )
                            if (journal.save(session, pending)) {
                                queued = pending
                                runCatching { ScopedPurchaseCompletionWorker.enqueue(ctx) }
                                completeItem = null
                                error = "本机已保存，后台确认采购中"
                            } else {
                                error = "本机未能可靠保存，请检查已有待核对操作"
                            }
                        }
                    }
                ) { Text("确认完成") }
            },
            dismissButton = {
                TextButton(onClick = { completeItem = null }) { Text("取消") }
            }
        )
    }
}
