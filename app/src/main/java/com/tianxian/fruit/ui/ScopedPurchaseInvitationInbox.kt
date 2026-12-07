package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tianxian.fruit.sync.CloudSession
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.ScopedPurchaseWorkClient
import com.tianxian.fruit.sync.LedgerBook
import com.tianxian.fruit.sync.ScopedPurchaseInvitationClient
import com.tianxian.fruit.sync.ScopedPurchaseOwnerUiPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Invited-task inbox. Not part of the host book's local ledger data.
 *
 * Never shown on servers without an authenticated V71 capability. No claim,
 * completion, owner invitation, or monetary write operation is exposed until
 * the backend's isolated PostgreSQL race acceptance is complete.
 */
@Composable
internal fun ScopedPurchaseInvitationInbox(
    session: CloudSession?,
    currentBook: LedgerBook,
    purchaseDate: String,
    cloudSyncManager: CloudSyncManager
) {
    val client = remember(session?.baseUrl, session?.username, session?.token) {
        session?.let { ScopedPurchaseInvitationClient(it) }
    }
    val workClient = remember(session?.baseUrl, session?.username, session?.token) {
        session?.let { ScopedPurchaseWorkClient(it) }
    }
    val scope = rememberCoroutineScope()
    var revision by remember(session?.token) { mutableIntStateOf(0) }
    var supported by remember(session?.token) { mutableStateOf(false) }
    var loading by remember(session?.token) { mutableStateOf(false) }
    var working by remember(session?.token) { mutableStateOf(false) }
    var invitations by remember(session?.token) {
        mutableStateOf<List<ScopedPurchaseInvitationClient.Invitation>>(emptyList())
    }
    var message by remember(session?.token) { mutableStateOf("") }
    var selected by remember(session?.token) {
        mutableStateOf<ScopedPurchaseInvitationClient.Invitation?>(null)
    }
    var tasks by remember(session?.token) {
        mutableStateOf<List<ScopedPurchaseInvitationClient.Task>>(emptyList())
    }
    var inviteExpanded by remember(currentBook.id) { mutableStateOf(false) }
    var taskActionsAvailable by remember(session?.token) { mutableStateOf(false) }
    var formalCompleteAvailable by remember(session?.token) { mutableStateOf(false) }
    var ownerGrantTarget by remember(session?.token) {
        mutableStateOf<ScopedPurchaseInvitationClient.SentInvitation?>(null)
    }
    var ownerGrantState by remember(session?.token) {
        mutableStateOf<ScopedPurchaseWorkClient.GrantState?>(null)
    }
    var recipientName by remember(currentBook.id) { mutableStateOf("") }
    var outboxSupported by remember(session?.token, currentBook.id, purchaseDate) {
        mutableStateOf(false)
    }
    var sentInvitations by remember(session?.token, currentBook.id, purchaseDate) {
        mutableStateOf<List<ScopedPurchaseInvitationClient.SentInvitation>>(emptyList())
    }
    // Normal existing ledgers are eligible when the backend admits their
    // exact UUID under V77. Never rely on the human-readable book name.
    // All invite operations still undergo server-side OWNER and UUID checks.
    var ownerServerApproved by remember(session?.token, currentBook.id) {
        mutableStateOf(false)
    }
    val ownerLocallyEligible = ScopedPurchaseOwnerUiPolicy.mayOfferInvites(
        cloudEnabled = currentBook.cloudEnabled,
        bookPermission = currentBook.permission
    )
    val canInvite = ownerLocallyEligible && ownerServerApproved

    LaunchedEffect(client, revision, currentBook.id, purchaseDate, currentBook.permission) {
        if (client == null) {
            supported = false
            invitations = emptyList()
            outboxSupported = false
            sentInvitations = emptyList()
            ownerServerApproved = false
            taskActionsAvailable = false
            formalCompleteAvailable = false
            return@LaunchedEffect
        }
        loading = true
        try {
            val result = withContext(Dispatchers.IO) {
                if (client.isSupported()) {
                    Pair(true, client.listInvitations())
                } else {
                    Pair(false, emptyList())
                }
            }
            supported = result.first
            invitations = result.second
            // Global invitation inbox capability never authorizes sending
            // from this particular host book. V77 checks its immutable UUID.
            val ownerCan = result.first && ownerLocallyEligible &&
                runCatching {
                    withContext(Dispatchers.IO) {
                        client.isOwnerInviteSupported(currentBook.id)
                    }
                }.getOrDefault(false)
            ownerServerApproved = ownerCan
            taskActionsAvailable = false
            formalCompleteAvailable = false
            if (ownerCan && workClient != null) {
                taskActionsAvailable = runCatching {
                    withContext(Dispatchers.IO) { workClient.capabilities() }
                }.getOrDefault(false)
                if (taskActionsAvailable) {
                    formalCompleteAvailable = runCatching {
                        withContext(Dispatchers.IO) { workClient.completionEnabled() }
                    }.getOrDefault(false)
                }
            }
            // V76 outbox is optional, independently gated and OWNER-only.
            outboxSupported = false
            sentInvitations = emptyList()
            if (ownerCan) {
                val enabledOutbox = runCatching {
                    withContext(Dispatchers.IO) { client.isOwnerOutboxSupported() }
                }.getOrDefault(false)
                if (enabledOutbox) {
                    sentInvitations = runCatching {
                        withContext(Dispatchers.IO) {
                            client.listSentInvitations(currentBook.id, purchaseDate)
                        }
                    }.getOrDefault(emptyList())
                    outboxSupported = true
                }
            }
        } catch (error: Exception) {
            // Old/disabled servers should not clutter the ordinary book UI.
            supported = false
            invitations = emptyList()
            outboxSupported = false
            sentInvitations = emptyList()
            ownerServerApproved = false
            taskActionsAvailable = false
            formalCompleteAvailable = false
        } finally {
            loading = false
        }
    }

    if (!supported || session == null || client == null) return

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF3FAF6))
    ) {
        Column(
            Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (canInvite) "跨账本协同采购" else "其他账本邀请我采购",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { revision++ }, enabled = !loading && !working) {
                    Text(if (loading) "查询中" else "刷新", fontSize = 12.sp)
                }
            }
            if (canInvite) {
                TextButton(
                    onClick = { inviteExpanded = !inviteExpanded },
                    enabled = !working
                ) {
                    Text(if (inviteExpanded) "收起邀请" else "邀请其他账本账号", fontSize = 13.sp)
                }
                if (inviteExpanded) {
                    OutlinedTextField(
                        value = recipientName,
                        onValueChange = { recipientName = it.take(64) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("对方的登录账号") },
                        placeholder = { Text("输入其他账本账号") },
                        singleLine = true
                    )
                    Text(
                        "使用现有正常账号即可；须由服务端授权本账本。邀请有效期 24 小时，不共享财务权限。",
                        color = Color.Gray,
                        fontSize = 11.sp
                    )
                    Button(
                        enabled = !working && recipientName.isNotBlank(),
                        onClick = {
                            scope.launch {
                                working = true
                                val name = recipientName.trim()
                                try {
                                    withContext(Dispatchers.IO) {
                                        client.inviteAccount(
                                            currentBook.id, purchaseDate, name
                                        )
                                    }
                                    message = "已向 ${name} 发送采购邀请（24 小时内有效）"
                                    recipientName = ""
                                    inviteExpanded = false
                                    revision++
                                } catch (e: Exception) {
                                    message = e.message ?: "邀请发送失败，请确认账号后重试"
                                } finally {
                                    working = false
                                }
                            }
                        }
                    ) { Text(if (working) "发送中" else "发送邀请") }
                }
            }
            if (canInvite && outboxSupported) {
                Text("我发出的邀请", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                if (sentInvitations.isEmpty()) {
                    Text("这一天暂无已发出的邀请", color = Color.Gray, fontSize = 12.sp)
                }
                sentInvitations.take(10).forEach { sent ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val stateName = when (sent.status) {
                            "PENDING" -> "等待接受"
                            "ACCEPTED" -> "已接受"
                            "REVOKED" -> "已撤销"
                            "REJECTED" -> "已拒绝"
                            else -> "已过期"
                        }
                        Text(
                            "${sent.recipientUsername} · ${stateName}",
                            modifier = Modifier.weight(1f),
                            fontSize = 12.sp
                        )
                        if (sent.status == "ACCEPTED" && taskActionsAvailable && workClient != null) {
                            TextButton(enabled = !working, onClick = {
                                scope.launch {
                                    working = true
                                    try {
                                        ownerGrantState = withContext(Dispatchers.IO) {
                                            workClient.grantState(sent.invitationId)
                                        }
                                        ownerGrantTarget = sent
                                    } catch (e: Exception) {
                                        message = e.message ?: "读取邀请权限失败"
                                    } finally {
                                        working = false
                                    }
                                }
                            }) { Text("授权", fontSize = 12.sp) }
                        }
                        if (sent.status == "PENDING" || sent.status == "ACCEPTED") {
                            TextButton(
                                enabled = !working,
                                onClick = {
                                    scope.launch {
                                        working = true
                                        try {
                                            withContext(Dispatchers.IO) {
                                                client.revokeSentInvitation(sent)
                                            }
                                            message = "已撤销对 ${sent.recipientUsername} 的采购邀请"
                                            revision++
                                        } catch (e: Exception) {
                                            message = e.message ?: "撤销失败，请刷新"
                                        } finally {
                                            working = false
                                        }
                                    }
                                }
                            ) { Text("撤销", fontSize = 12.sp) }
                        }
                    }
                }
            }
            if (invitations.isEmpty()) {
                Text("暂无其他账本的采购邀请", style = MaterialTheme.typography.bodySmall)
            }
            invitations.take(10).forEach { invitation ->
                val statusName = when (invitation.status) {
                    "PENDING" -> "待接受"
                    "ACCEPTED" -> "已接受"
                    "REVOKED" -> "已撤销"
                    "REJECTED" -> "已拒绝"
                    "EXPIRED" -> "已过期"
                    else -> "不可用"
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "${invitation.bookName} · ${invitation.purchaseDate}",
                        maxLines = 1,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            statusName,
                            color = Color.Gray,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        if (invitation.status == "PENDING") {
                            TextButton(enabled = !working, onClick = {
                                scope.launch {
                                    working = true
                                    try {
                                        withContext(Dispatchers.IO) { client.respond(invitation, false) }
                                        message = "已拒绝邀请"
                                        revision++
                                    } catch (e: Exception) {
                                        message = e.message ?: "拒绝失败，请刷新"
                                    } finally {
                                        working = false
                                    }
                                }
                            }) { Text("拒绝", fontSize = 12.sp) }
                            TextButton(enabled = !working, onClick = {
                                scope.launch {
                                    working = true
                                    try {
                                        withContext(Dispatchers.IO) { client.respond(invitation, true) }
                                        message = "已接受邀请"
                                        revision++
                                    } catch (e: Exception) {
                                        message = e.message ?: "接受失败，请刷新"
                                    } finally {
                                        working = false
                                    }
                                }
                            }) { Text("接受", fontSize = 12.sp) }
                        }
                        if (invitation.status == "ACCEPTED") {
                            TextButton(enabled = !working, onClick = {
                                scope.launch {
                                    working = true
                                    try {
                                        tasks = withContext(Dispatchers.IO) {
                                            client.listTasks(invitation)
                                        }
                                        selected = invitation
                                    } catch (e: Exception) {
                                        message = e.message ?: "清单读取失败，请刷新"
                                    } finally {
                                        working = false
                                    }
                                }
                            }) { Text("查看商品", fontSize = 12.sp) }
                        }
                    }
                }
            }
            if (message.isNotBlank()) {
                Text(message, color = Color.Gray, fontSize = 12.sp)
            }
            Text(
                "仅显示受邀商品，不共享发起账本的营业、利润或结算资料",
                color = Color.Gray,
                fontSize = 11.sp
            )
        }
    }

    ownerGrantTarget?.let { target ->
        val grant = ownerGrantState
        val wantsClaim = grant != null && grant.status == "ACCEPTED" &&
            !grant.claimGranted
        val wantsComplete = grant != null && grant.status == "ACCEPTED" &&
            grant.claimGranted && !grant.completionGranted && formalCompleteAvailable
        AlertDialog(
            onDismissRequest = { ownerGrantTarget = null; ownerGrantState = null },
            title = { Text("采购协作权限 · ${target.recipientUsername}") },
            text = {
                Text(when {
                    wantsClaim -> "允许此受邀账号认领本日采购商品。不会自动授予正式入账权限。"
                    wantsComplete -> "允许此受邀账号把自己认领的商品正式完成采购。确认后会通过服务器事务写入发起账本，请核对原付款合伙人和采购计划。"
                    grant?.completionGranted == true -> "该账号已具有认领及正式完成权限。"
                    grant?.claimGranted == true -> "认领已授权，正式采购接口尚未开放，暂不能授权完成。"
                    else -> "邀请状态已改变，请刷新。"
                })
            },
            confirmButton = {
                if ((wantsClaim || wantsComplete) && workClient != null) {
                    TextButton(enabled = !working, onClick = {
                        scope.launch {
                            working = true
                            try {
                                withContext(Dispatchers.IO) {
                                    if (wantsClaim) workClient.authorizeClaim(
                                        target.invitationId, grant!!.revision
                                    ) else workClient.authorizeCompletion(
                                        target.invitationId, grant!!.revision
                                    )
                                }
                                message = if (wantsClaim) "已授予认领权限" else "已单独授予正式完成权限"
                                ownerGrantTarget = null
                                ownerGrantState = null
                                revision++
                            } catch (e: Exception) {
                                message = e.message ?: "授权失败，请刷新"
                            } finally {
                                working = false
                            }
                        }
                    }) { Text(if (wantsClaim) "允许认领" else "允许正式完成") }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    ownerGrantTarget = null
                    ownerGrantState = null
                }) { Text("关闭") }
            }
        )
    }

    selected?.let { invite ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("受邀采购 · ${invite.bookName}") },
            text = {
                ScopedPurchaseWorkPanel(
                    session = session,
                    invitation = invite,
                    fallbackTasks = tasks,
                    cloudSyncManager = cloudSyncManager
                )
            },
            confirmButton = {
                TextButton(onClick = { selected = null }) { Text("关闭") }
            }
        )
    }
}
