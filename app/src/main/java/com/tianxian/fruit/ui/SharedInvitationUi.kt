package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.data.PartnerOption
import com.tianxian.fruit.sync.CloudSession
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.LedgerBook
import com.tianxian.fruit.sync.ScopedPurchaseInvitationClient
import com.tianxian.fruit.sync.SharedPurchaseBindingPolicy
import com.tianxian.fruit.sync.SimpleSharedPurchaseClient
import com.tianxian.fruit.sync.SharedPurchaseImportBridge
import com.tianxian.fruit.sync.SharedPurchaseRefreshBus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SharedInvitationNotice(
    val id: String,
    val name: String,
    val revision: Long
)

@Composable
internal fun SharedInvitationNotices(
    notices: List<SharedInvitationNotice>,
    label: String,
    enabled: Boolean,
    business: Boolean = false,
    onAccept: (SharedInvitationNotice) -> Unit,
    onReject: (SharedInvitationNotice) -> Unit
) {
    if (notices.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val tint = if (business) Color(0xFFEAF1FC) else Color(0xFFEAF6EE)
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = tint)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)) {
            val visible = if (expanded) notices else notices.take(1)
            visible.forEach { notice ->
                key(notice.id, notice.revision) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${notice.name} 邀请你共享$label", Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF253B31), fontWeight = FontWeight.Medium)
                        TextButton(enabled = enabled, onClick = { onAccept(notice) },
                            contentPadding = PaddingValues(horizontal = 6.dp)) { Text("接受") }
                        TextButton(enabled = enabled, onClick = { onReject(notice) },
                            contentPadding = PaddingValues(horizontal = 6.dp)) { Text("拒绝") }
                    }
                }
            }
            if (notices.size > 1) TextButton(onClick = { expanded = !expanded },
                contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(if (expanded) "收起" else "还有 ${notices.size - 1} 条邀请")
            }
            if (!enabled) Text("待联网核对", style = MaterialTheme.typography.labelSmall,
                color = Color.DarkGray)
        }
    }
}

/** Same native, revision-checked acceptance as the existing management page. */
internal suspend fun acceptNativePurchaseInvitation(
    session: CloudSession, book: LedgerBook, cloud: CloudSyncManager,
    api: SimpleSharedPurchaseClient, invitation: ScopedPurchaseInvitationClient.Invitation,
    partners: List<PartnerOption>, reverseBuyer: Long, mayShareOwn: Boolean
) = withContext(Dispatchers.IO) {
    val owned = cloud.listCloudBooks().filter {
        it.role == "OWNER" && it.ownerUsername.equals(session.username, ignoreCase = true)
    }
    val active = cloud.session()
    check(active?.username == session.username && active.baseUrl == session.baseUrl && active.token == session.token) {
        "登录账号已变化，请重新接受"
    }
    val currentId = book.cloudBookId.ifBlank { book.id }
    val binding = SharedPurchaseBindingPolicy.resolve(currentId, owned.map { it.id }.toSet(), mayShareOwn)
    if (binding.requiresLedger) {
        if (mayShareOwn && owned.isEmpty()) cloud.scheduleAutoSync(book, purchasePriority = true)
        error("请先同步或切换到要共享的本人云端账本，再接受邀请")
    }
    api.acceptDay(invitation, binding.bookId,
        reverseBuyer.takeIf { selected -> binding.bookId != null && partners.any { it.id == selected } })
}

internal data class PurchaseInvitationUi(
    val hasNotices: Boolean = false,
    val notices: @Composable () -> Unit = {},
    val dialogs: @Composable () -> Unit = {}
)

/**
 * Account/book-bound notices reuse the existing coordinator's single network
 * poll. No second polling loop, no automatic acceptance or accounting write.
 */
@Composable
internal fun rememberPurchaseInvitationUi(
    session: CloudSession?, book: LedgerBook, date: String, cloud: CloudSyncManager,
    state: DailySharedPurchaseState, partners: List<PartnerOption>, ownBuyerId: Long,
    onOwnBuyerChange: (Long) -> Unit, onOpenManagement: () -> Unit
): PurchaseInvitationUi {
    if (session == null || book.permission != "OWNER" || !book.cloudEnabled || book.cloudBookId.isBlank())
        return PurchaseInvitationUi()
    val api = remember(session, book.cloudBookId) { SimpleSharedPurchaseClient(session) }
    val invites = remember(session) { ScopedPurchaseInvitationClient(session) }
    val scope = rememberCoroutineScope()
    var working by remember(session, book.cloudBookId) { mutableStateOf(false) }
    var selected by remember(session, book.cloudBookId) { mutableStateOf<ScopedPurchaseInvitationClient.Invitation?>(null) }
    var resolved by remember(session, book.cloudBookId) { mutableStateOf<Set<Pair<String,Long>>>(emptySet()) }
    var reverseBuyer by remember(session, book.cloudBookId) { mutableLongStateOf(0L) }
    var ownBuyer by remember(session, book.cloudBookId) { mutableLongStateOf(0L) }
    var accepted by remember(session, book.cloudBookId) { mutableStateOf(false) }
    var error by remember(session, book.cloudBookId) { mutableStateOf("") }
    var importPref by remember(session, book.cloudBookId) { mutableStateOf<SimpleSharedPurchaseClient.ImportPreference?>(null) }
    var importChoice by remember(session, book.cloudBookId) { mutableStateOf(false) }
    var importLoading by remember(session, book.cloudBookId) { mutableStateOf(false) }
    val pending = state.invitations.pendingInvitations.filter {
        (it.invitationId to it.revision) !in resolved
    }
    val online = state.invitations.ownerAllowed && state.invitations.daily && !state.stale &&
        cloud.session() == session && state.viewerBookId == book.cloudBookId
    fun current(notice: SharedInvitationNotice) = pending.firstOrNull {
        it.invitationId == notice.id && it.revision == notice.revision
    }
    fun decide(inv: ScopedPurchaseInvitationClient.Invitation, accept: Boolean) {
        if (!online || working || inv !in pending) return
        if (accept && (partners.none { it.id == ownBuyer } || partners.none { it.id == reverseBuyer })) return
        working = true
        error = ""
        scope.launch {
            try {
                check(cloud.session() == session) { "登录账号已变化" }
                if (accept) {
                    acceptNativePurchaseInvitation(session, book, cloud, api, inv, partners, reverseBuyer, true)
                } else withContext(Dispatchers.IO) {
                    invites.respond(inv, false)
                    check(invites.listInvitations().none {
                        it.invitationId == inv.invitationId && it.status == "PENDING"
                    }) { "拒绝结果待核对" }
                }
                check(cloud.session() == session) { "登录账号已变化" }
                resolved = resolved + (inv.invitationId to inv.revision)
                selected = null
                if (accept) {
                    // Preserve existing buyer preference; new choice is explicit.
                    onOwnBuyerChange(ownBuyer)
                    accepted = true
                    importPref = null
                    importLoading = state.invitations.importSettingsSupported
                    if (importLoading) {
                        try {
                            val prior = withContext(Dispatchers.IO) { api.importPreference(book.cloudBookId) }
                            importPref = prior
                            importChoice = prior.enabled
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = "邀请已接受，入账偏好暂未读取，请进入共享管理核对" }
                        finally { importLoading = false }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error = e.message ?: "操作结果待核对，请刷新后重试"
                selected = null
            } finally {
                // A lost response is not permission to replay a mutation.
                state.refresh()
                working = false
            }
        }
    }
    fun finish(openManagement: Boolean) {
        val prior = importPref
        if (prior == null || prior.enabled == importChoice) {
            accepted = false
            if (openManagement) onOpenManagement()
            return
        }
        if (working || cloud.session() != session) return
        working = true
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    api.setImportPreference(book.cloudBookId, importChoice, prior.revision)
                }
                check(saved.enabled == importChoice && cloud.session() == session)
                importPref = saved
                if (saved.enabled) {
                    SharedPurchaseImportBridge.requestRefresh(session, book.cloudBookId)
                    SharedPurchaseRefreshBus.publish(session, book.cloudBookId, date)
                    cloud.scheduleAutoSync(book, purchasePriority = true)
                }
                accepted = false
                if (openManagement) onOpenManagement()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                // Disable replay; the server may already have applied the preference.
                importPref = null
                error = "接受已完成，入账设置结果待核对，请进入共享管理"
            } finally {
                state.refresh()
                working = false
            }
        }
    }
    return PurchaseInvitationUi(
        hasNotices = pending.isNotEmpty() || error.isNotBlank() && !accepted && selected == null,
        notices = {
            SharedInvitationNotices(pending.map {
                SharedInvitationNotice(it.invitationId, it.bookName, it.revision)
            }, "采购", online && !working,
                onAccept = { notice ->
                    current(notice)?.let {
                        error = ""
                        reverseBuyer = 0L
                        ownBuyer = ownBuyerId.takeIf { id -> partners.any { p -> p.id == id } } ?: 0L
                        selected = it
                    }
                },
                onReject = { notice -> current(notice)?.let { decide(it, false) } })
            if (error.isNotBlank() && !accepted && selected == null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(error, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { error = ""; state.refresh() }) { Text("刷新") }
            }
        },
        dialogs = {
            selected?.let { inv ->
                AlertDialog(onDismissRequest = { if (!working) selected = null },
                    title = { Text("接受采购共享") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${inv.bookName} · 接受后共享双方采购清单。")
                            InvitationBuyerSelector("本人采购人", partners, ownBuyer) { ownBuyer = it }
                            InvitationBuyerSelector("邀请方对应采购人", partners, reverseBuyer) { reverseBuyer = it }
                            if (!online || inv !in pending) Text("邀请或账本状态已变化，请刷新核对。",
                                color = MaterialTheme.colorScheme.error)
                        }
                    },
                    confirmButton = { TextButton(enabled = online && !working && inv in pending &&
                        partners.any { it.id == ownBuyer } && partners.any { it.id == reverseBuyer },
                        onClick = { decide(inv, true) }) { Text(if (working) "处理中" else "接受") } },
                    dismissButton = { TextButton(enabled = !working, onClick = { selected = null }) { Text("取消") } })
            }
            if (accepted) AlertDialog(
                onDismissRequest = { if (!working) { accepted = false; error = "" } },
                title = { Text("采购共享已接受") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SharedManagementControls(cloud,session,book,business=false,enabled=!working,
                            onChanged={ state.refresh() })
                        if (importLoading) Text("正在读取现有权限…")
                        importPref?.let { prior ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("对方采购计入本账本")
                                    if (!prior.automaticAvailable) Text("服务器自动入账尚未开放",
                                        style = MaterialTheme.typography.labelSmall)
                                }
                                Switch(checked = importChoice, onCheckedChange = { importChoice = it },
                                    enabled = !working)
                            }
                        }
                        Text("付款人对应及其他共享权限可在共享管理中设置。", style = MaterialTheme.typography.bodySmall)
                        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = { TextButton(enabled = !working && !importLoading,
                    onClick = { finish(true) }) { Text("共享管理") } },
                dismissButton = { TextButton(enabled = !working && !importLoading,
                    onClick = { finish(false) }) { Text("完成") } })
        }
    )
}

@Composable
private fun InvitationBuyerSelector(label: String, partners: List<PartnerOption>, chosen: Long,
    onChoose: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text("$label：${partners.firstOrNull { it.id == chosen }?.name ?: "请选择"}")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            partners.forEach { p -> DropdownMenuItem(text = { Text(p.name) },
                onClick = { onChoose(p.id); open = false }) }
        }
    }
}
