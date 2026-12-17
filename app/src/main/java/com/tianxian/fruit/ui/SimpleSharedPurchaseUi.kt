package com.tianxian.fruit.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tianxian.fruit.data.PartnerOption
import com.tianxian.fruit.sync.CloudSession
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.LedgerBook
import com.tianxian.fruit.sync.SharedPurchaseBindingPolicy
import com.tianxian.fruit.sync.ScopedPurchaseInvitationClient
import com.tianxian.fruit.sync.SimplePurchaseJournal
import com.tianxian.fruit.sync.SimplePurchaseSyncWorker
import com.tianxian.fruit.sync.SimpleSharedPurchaseClient
import com.tianxian.fruit.sync.SharedPurchaseImportBridge
import com.tianxian.fruit.sync.SharedPurchaseRefreshBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.util.UUID

/**
 * Use the ORIGINAL purchase_plan_item as the sole status source.
 * Invite a normal account once; no claim/release or extra grant dialogs.
 */
@Composable
internal fun SimpleSharedPurchaseCard(
    session: CloudSession,
    currentBook: LedgerBook,
    date: String,
    partners: List<PartnerOption>,
    cloudSyncManager: CloudSyncManager,
    inlineBoard: Boolean = false,
    onDailyChanged: () -> Unit = {},
    sharedState: DailySharedPurchaseState? = null,
    ownBuyerId: Long = 0L,
    onOwnBuyerChange: ((Long) -> Unit)? = null,
    managementRequest: Int = 0,
    compactManagementOnly: Boolean = false,
    onManagementClosed: () -> Unit = {},
    onManagementBusyChange: (Boolean) -> Unit = {}
) {
    val api = remember(session.baseUrl, session.username, session.token) {
        SimpleSharedPurchaseClient(session)
    }
    val invites = remember(session.baseUrl, session.username, session.token) {
        ScopedPurchaseInvitationClient(session)
    }
    val scope = rememberCoroutineScope()
    var serial by remember(session.token, currentBook.id, date) { mutableIntStateOf(0) }
    var standalone by remember(session.token, currentBook.id, date) { mutableStateOf(DailyInviteSnapshot()) }
    val snapshot = sharedState?.invitations ?: standalone
    val enabled = snapshot.enabled
    val dailySupported = snapshot.daily
    val ownerAllowed = snapshot.ownerAllowed
    val periodSupported = snapshot.periodSupported
    val importSettingsSupported = snapshot.importSettingsSupported
    val incoming = snapshot.incoming
    val outgoing = snapshot.outgoing
    var working by remember(session.token) { mutableStateOf(false) }
    var message by remember(session.token) { mutableStateOf("") }
    var expanded by remember(session.token, currentBook.id) { mutableStateOf(false) }
    var managementOpen by remember(session.token, currentBook.id, date) { mutableStateOf(false) }
    var ownBuyerMenu by remember(session.token, currentBook.id) { mutableStateOf(false) }
    LaunchedEffect(managementRequest) { if (managementRequest > 0) managementOpen = true }
    val context = LocalContext.current
    val prefs = remember(context, session.baseUrl, session.username, currentBook.id) {
        context.getSharedPreferences("shared_purchase_invites", android.content.Context.MODE_PRIVATE)
    }
    val preferenceKey = remember(session.baseUrl, session.username, currentBook.id) {
        "${session.baseUrl}|${session.username}|${currentBook.id}"
    }
    // New invitations are always annual on the period-capable server. Existing invitations are not rewritten.
    val durationDays = 365
    var importEnabled by remember(preferenceKey) { mutableStateOf(prefs.getBoolean("$preferenceKey:import", false)) }
    var importPreference by remember(preferenceKey, session.token) { mutableStateOf<SimpleSharedPurchaseClient.ImportPreference?>(null) }
    var settingBusy by remember(preferenceKey, session.token) { mutableStateOf(false) }
    var preferenceRefresh by remember(preferenceKey, session.token) { mutableIntStateOf(0) }
    var settingError by remember(preferenceKey, session.token) { mutableStateOf("") }
    var childMutations by remember(preferenceKey,session.token) { mutableStateOf<Set<String>>(emptySet()) }
    val latestManagementBusy by rememberUpdatedState(onManagementBusyChange)
    val managementBusy = working || settingBusy || childMutations.isNotEmpty()
    SideEffect { latestManagementBusy(managementBusy) }
    DisposableEffect(preferenceKey,session.token) { onDispose { latestManagementBusy(false) } }
    fun childMutation(key:String, active:Boolean) {
        childMutations=if(active) childMutations+key else childMutations-key
    }
    val settingBook = currentBook.cloudBookId.ifBlank { currentBook.id }
    LaunchedEffect(preferenceKey, session.token, ownerAllowed, importSettingsSupported, managementOpen, preferenceRefresh) {
        if (!ownerAllowed || !importSettingsSupported || (inlineBoard && !managementOpen)) return@LaunchedEffect
        settingBusy = true
        settingError = ""
        try {
            val result = withContext(Dispatchers.IO) { api.importPreference(settingBook) }
            importPreference = result
            importEnabled = result.enabled
            prefs.edit().putBoolean("$preferenceKey:import", result.enabled).apply()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { importPreference = null; settingError = "设置读取失败，显示上次保存的选择" }
        finally { settingBusy = false }
    }
    fun wakeImport() {
        if (cloudSyncManager.session() != session) return
        SharedPurchaseImportBridge.requestRefresh(session, settingBook)
        SharedPurchaseRefreshBus.publish(session, settingBook, date)
        cloudSyncManager.scheduleAutoSync(currentBook, purchasePriority = true)
    }
    fun setImportEnabled(value: Boolean) {
        val prior = importPreference ?: return
        if (settingBusy) return
        settingBusy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { api.setImportPreference(settingBook, value, prior.revision) }
                importPreference = result
                importEnabled = result.enabled
                prefs.edit().putBoolean("$preferenceKey:import", result.enabled).apply()
                if (result.enabled && result.effectiveEnabled != false) wakeImport()
                settingError = ""
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                importPreference = null
                settingError = "设置结果待核对，请重新打开管理或刷新"
            } finally { settingBusy = false }
        }
    }
    var recipient by remember(preferenceKey) { mutableStateOf(prefs.getString("$preferenceKey:recipient", "").orEmpty()) }
    var buyerId by remember(preferenceKey) {
        mutableStateOf(prefs.getLong("$preferenceKey:buyer", 0L).takeIf { saved ->
            partners.any { it.id == saved }
        } ?: partners.firstOrNull()?.id ?: 0L)
    }
    var accounts by remember(preferenceKey) {
        mutableStateOf(runCatching {
            val data = org.json.JSONArray(prefs.getString("$preferenceKey:accounts", "[]"))
            (0 until data.length()).map { i ->
                val row = data.getJSONObject(i)
                SimpleSharedPurchaseClient.InviteAccount(row.getString("username"), row.optString("display_name"))
            }
        }.getOrDefault(emptyList()))
    }
    var accountMenu by remember(preferenceKey) { mutableStateOf(false) }
    var loadingAccounts by remember(preferenceKey) { mutableStateOf(false) }
    fun refreshAccounts() {
        if (loadingAccounts) return
        scope.launch {
            loadingAccounts = true
            try {
                val loaded = withContext(Dispatchers.IO) { api.inviteAccounts(currentBook.cloudBookId.ifBlank { currentBook.id }) }
                accounts = loaded
                val data = org.json.JSONArray()
                loaded.forEach { data.put(org.json.JSONObject().put("username", it.username).put("display_name", it.displayName)) }
                prefs.edit().putString("$preferenceKey:accounts", data.toString()).apply()
                if (loaded.none { it.username == recipient }) recipient = ""
                message = ""
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { message = "账号列表读取失败，请刷新；已记住的账号仍可邀请" }
            finally { loadingAccounts = false }
        }
    }
    LaunchedEffect(ownerAllowed, expanded, preferenceKey) {
        if (ownerAllowed && expanded && accounts.isEmpty() && recipient.isBlank()) refreshAccounts()
    }
    var buyerMenu by remember { mutableStateOf(false) }
    var opened by remember(session.token) {
        mutableStateOf<ScopedPurchaseInvitationClient.Invitation?>(null)
    }

    // The ordinary purchase page uses the hoisted coordinator. Only the old
    // standalone screen needs its own invitation refresh.
    LaunchedEffect(session.token, currentBook.id, currentBook.cloudBookId, date, serial, sharedState) {
        if (sharedState != null) return@LaunchedEffect
        while (true) {
            try {
                standalone = withContext(Dispatchers.IO) {
                    val caps = api.capabilities()
                    if (!caps.enabled) DailyInviteSnapshot()
                    else {
                        val bookId = currentBook.cloudBookId.ifBlank { currentBook.id }
                        val owner = currentBook.permission == "OWNER" && currentBook.cloudEnabled &&
                            invites.isOwnerInviteSupported(bookId)
                        DailyInviteSnapshot(true, caps.daily, owner,
                            invites.listInvitations().filter {
                                it.covers(date) && it.status in setOf("PENDING", "ACCEPTED")
                            }, if (owner) api.sent(bookId, date, caps.period) else emptyList(), caps.period, caps.importSettings, caps.payerMappings, caps.productMappings, caps.importPreview, caps.autoProductResolution)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                if (e is com.tianxian.fruit.sync.CloudApiException && e.statusCode in setOf(401, 403, 404, 410, 503)) {
                    standalone = DailyInviteSnapshot()
                }
                message = "共享采购同步暂不可用，稍后重试"
            }
            delay(30_000)
        }
    }

    if (!enabled) return

    val activeOutgoing = outgoing.filter { it.status == "ACCEPTED" || it.status == "PENDING" }
    val activeIncoming = incoming.filter { it.status == "ACCEPTED" || it.status == "PENDING" }
    val currentCloudId = currentBook.cloudBookId.ifBlank { currentBook.id }.takeIf { currentBook.cloudEnabled }
    val reciprocalNeeded = dailySupported && activeIncoming.any {
        it.status == "ACCEPTED" && it.recipientBookId == null && currentBook.permission == "OWNER"
    }
    val elsewhere = dailySupported && activeIncoming.any {
        it.status == "ACCEPTED" && SharedPurchaseBindingPolicy.boundElsewhere(it.recipientBookId, currentCloudId)
    }
    val waitingCount = activeIncoming.count { it.status == "PENDING" }
    val linkedCount = activeOutgoing.count { it.effectiveOn(date) } +
        activeIncoming.count { it.effectiveOn(date) && it.recipientBookId != null && it.recipientBookId == currentCloudId }
    val canQuickInvite = ownerAllowed && activeOutgoing.isEmpty() && recipient.isNotBlank() &&
        partners.any { it.id == buyerId } && !working

    fun sendInvitation() {
        if (working || recipient.isBlank() || partners.none { it.id == buyerId }) return
        scope.launch {
            working = true
            try {
                withContext(Dispatchers.IO) { api.invite(currentBook.cloudBookId.ifBlank { currentBook.id }, date, recipient, buyerId,
                    if (periodSupported) durationDays else 1) }
                prefs.edit().putString("$preferenceKey:recipient", recipient.trim())
                    .putLong("$preferenceKey:buyer", buyerId).apply()
                message = "已发送邀请"
                expanded = false
                serial++
                onDailyChanged()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                message = e.message ?: "发送邀请失败"
                managementOpen = true
            } finally { working = false }
        }
    }

    if (inlineBoard && dailySupported) {
        if (!compactManagementOnly) Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF3FAF6))) {
            Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(when {
                    waitingCount > 0 -> "共享采购 · ${waitingCount}条邀请"
                    reciprocalNeeded -> "共享采购 · 待双向绑定"
                    elsewhere -> "共享采购 · 已绑定其他账本"
                    linkedCount > 0 -> "共享中 · " + (activeOutgoing.filter { it.effectiveOn(date) }.joinToString("、") { it.username }.ifBlank { "${linkedCount}个连接" })
                    activeOutgoing.any { it.status == "ACCEPTED" && !it.effectiveOn(date) } ||
                        activeIncoming.any { it.status == "ACCEPTED" && !it.effectiveOn(date) } -> "共享采购 · 已暂停或日期未授权"
                    activeIncoming.any { it.status == "ACCEPTED" } -> "共享采购 · 单向查看"
                    activeOutgoing.isNotEmpty() -> "共享采购 · 待接受"
                    else -> "共享采购"
                }, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold, color = Color(0xFF187B52), maxLines = 1)
                if (canQuickInvite) TextButton(onClick = { sendInvitation() },
                    contentPadding = PaddingValues(horizontal = 6.dp)) { Text("邀请 $recipient", maxLines = 1) }
                TextButton(onClick = { managementOpen = true },
                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(if (waitingCount > 0 || reciprocalNeeded || elsewhere) "处理" else "管理")
                }
            }
        }
        if (!managementOpen) return
    }

    val managementContent: @Composable () -> Unit = {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF3FAF6))) {
        Column(
            Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("共享待采购", fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = { serial++; onDailyChanged() }, enabled = !working) {
                    Text("刷新")
                }
            }
            if (onOwnBuyerChange != null && partners.isNotEmpty()) {
                Box {
                    TextButton(onClick = { ownBuyerMenu = true }) {
                        Text("本人采购人：" + (partners.firstOrNull { it.id == ownBuyerId }?.name ?: "请选择"))
                    }
                    DropdownMenu(expanded = ownBuyerMenu, onDismissRequest = { ownBuyerMenu = false }) {
                        partners.forEach { partner ->
                            DropdownMenuItem(text = { Text(partner.name) }, onClick = {
                                onOwnBuyerChange(partner.id)
                                ownBuyerMenu = false
                            })
                        }
                    }
                }
            }
            if (ownerAllowed) {
                SharedManagementControls(cloudSyncManager, session, currentBook, business=false,
                    enabled=!working && !settingBusy, onChanged={ preferenceRefresh++; serial++; onDailyChanged() },
                    onMutationBusy={ childMutation("settings",it) })
                if (importSettingsSupported) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("对方采购计入本账本", style = MaterialTheme.typography.bodyMedium)
                            Text(when {
                                importPreference?.purchaseEnabled == false -> "共享采购已暂停，入账选择已保留"
                                importPreference?.automaticAvailable == true -> "关闭不删除已入账采购"
                                else -> "选择将记住；自动入账功能尚未启用"
                            },
                                style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                        Switch(checked = importEnabled, onCheckedChange = ::setImportEnabled,
                            enabled = !settingBusy && importPreference != null)
                    }
                    if (settingError.isNotBlank()) Text(settingError, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                    if (snapshot.autoProductResolution && importEnabled)
                        Text("商品同名自动识别，缺失自动新增，无需对应商品。",
                            style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    if (snapshot.payerMappingSupported && sharedState != null) {
                        val sources = sharedState.sources
                        if (sources.isEmpty()) Text(if (sharedState.stale) "共享授权待刷新" else "暂无有效的双向共享账本",
                            style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        sources.forEach { source ->
                            key(preferenceKey, session.token, date, source.sourceBookId, source.invitationId) {
                                var previewVersion by remember { mutableIntStateOf(0) }
                                val sourceRows = sharedState.rows.filter { it.sourceBookId == source.sourceBookId }
                                SharedPayerMappingSection(api, settingBook, date, source, sourceRows, partners,
                                    onSaved = { previewVersion++; wakeImport() },
                                    onMutationBusy={ childMutation("payer:${source.invitationId}",it) })
                                if (importEnabled && snapshot.productMappingSupported && !snapshot.autoProductResolution)
                                    SharedProductMappingSection(api, settingBook, date, source, onSaved = { previewVersion++; wakeImport() },
                                        onMutationBusy={ childMutation("product:${source.invitationId}",it) })
                                if (importEnabled && snapshot.importPreviewSupported && sourceRows.any { it.item.status == "COMPLETED" })
                                    SharedImportPreviewSection(api, settingBook, date, source, previewVersion)
                            }
                        }
                    }
                }
                TextButton(
                    onClick = { expanded = !expanded },
                    enabled = !working
                ) {
                    Text(if (expanded) "收起邀请" else if (recipient.isNotBlank()) "邀请 $recipient" else "邀请账号")
                }
                if (expanded) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            OutlinedButton(onClick = { accountMenu = true },
                                enabled = !loadingAccounts, modifier = Modifier.fillMaxWidth()) {
                                val account = accounts.firstOrNull { it.username == recipient }
                                Text(account?.displayName?.takeIf { it.isNotBlank() }?.let { "$it · $recipient" }
                                    ?: recipient.ifBlank { "选择邀请账号" })
                            }
                            DropdownMenu(expanded = accountMenu, onDismissRequest = { accountMenu = false }) {
                                accounts.forEach { account ->
                                    DropdownMenuItem(
                                        text = { Text(account.displayName.ifBlank { account.username } + " · " + account.username) },
                                        onClick = { recipient = account.username; accountMenu = false }
                                    )
                                }
                            }
                        }
                        TextButton(onClick = { refreshAccounts() }, enabled = !loadingAccounts) {
                            Text(if (loadingAccounts) "读取中" else "刷新账号")
                        }
                    }
                    Box {
                        OutlinedButton(onClick = { buyerMenu = true }) {
                            Text("对应本账本采购人：" +
                                (partners.firstOrNull { it.id == buyerId }?.name ?: "请选择"))
                        }
                        DropdownMenu(
                            expanded = buyerMenu,
                            onDismissRequest = { buyerMenu = false }
                        ) {
                            partners.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text(p.name) },
                                    onClick = {
                                        buyerId = p.id
                                        buyerMenu = false
                                    }
                                )
                            }
                        }
                    }
                    Text(if (periodSupported) "邀请一次，有效期内每日共享原采购清单。"
                        else "邀请一次即可查看并完成这一天的原采购清单；无需认领、无需新增账号。",
                        style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    Button(
                        enabled = !working && recipient.trim().isNotBlank() && partners.any { it.id == buyerId },
                        onClick = { sendInvitation() }
                    ) { Text(if (working) "发送中" else "发送邀请") }
                }
                outgoing.forEach { inv ->
                    Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()) {
                        val state = when(inv.status) {
                            "ACCEPTED" -> if (inv.effectiveOn(date)) "已接受" else "已暂停或日期未授权"
                            "PENDING" -> "待接受"
                            "REVOKED" -> "已撤销"
                            "REJECTED" -> "已拒绝"
                            else -> "已过期"
                        }
                        Text("${inv.username} · $state", modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall)
                        if (inv.status in setOf("PENDING", "ACCEPTED")) {
                            TextButton(enabled = !working, onClick = {
                                scope.launch {
                                    working = true
                                    try {
                                        withContext(Dispatchers.IO) { api.revoke(inv) }
                                        onDailyChanged()
                                        message = "已撤销邀请"
                                        serial++
                                    } catch (e: Exception) {
                                        message = e.message ?: "撤销失败"
                                    } finally {
                                        working = false
                                    }
                                }
                            }) { Text("撤销") }
                        }
                    }
                }
            }
            incoming.forEach { inv ->
                key(inv.invitationId) {
                val mayShareOwn = dailySupported && currentBook.permission == "OWNER"
                val reverseKey = "$preferenceKey:reverse:${inv.inviterUserId.ifBlank { inv.bookName }}"
                var reverseBuyer by remember(reverseKey) {
                    mutableLongStateOf(prefs.getLong(reverseKey, 0L))
                }
                var reverseMenu by remember(reverseKey) { mutableStateOf(false) }
                val canBind = mayShareOwn && inv.recipientBookId == null
                Column(Modifier.fillMaxWidth()) {
                    if (canBind && inv.status in setOf("PENDING", "ACCEPTED") && partners.isNotEmpty()) {
                        Box {
                            TextButton(onClick = { reverseMenu = true }, enabled = !working) {
                                Text("邀请方对应采购人：" +
                                    (partners.firstOrNull { it.id == reverseBuyer }?.name ?: "未指定"))
                            }
                            DropdownMenu(expanded = reverseMenu, onDismissRequest = { reverseMenu = false }) {
                                DropdownMenuItem(text = { Text("未指定") }, onClick = {
                                    reverseBuyer = 0L
                                    prefs.edit().remove(reverseKey).apply()
                                    reverseMenu = false
                                })
                                partners.forEach { partner ->
                                    DropdownMenuItem(text = { Text(partner.name) }, onClick = {
                                        reverseBuyer = partner.id
                                        prefs.edit().putLong(reverseKey, partner.id).apply()
                                        reverseMenu = false
                                    })
                                }
                            }
                        }
                    }
                    Text(inv.bookName,
                        style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (inv.status == "ACCEPTED") {
                            when {
                                !dailySupported -> "已接受共享"
                                inv.recipientBookId == null && mayShareOwn -> "单向共享 · 请补齐绑定"
                                inv.recipientBookId == null -> "单向共享 · 仅协助采购"
                                SharedPurchaseBindingPolicy.boundElsewhere(inv.recipientBookId, currentCloudId) ->
                                    "已绑定其他账本 · 切换至对应账本"
                                !inv.effectiveOn(date) -> "已暂停或日期未授权"
                                else -> "本账本双向绑定已确认"
                            }
                        } else "等待接受",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        if (inv.status == "PENDING" || (inv.status == "ACCEPTED" && canBind)) {
                            if (inv.status == "PENDING") TextButton(enabled = !working, onClick = {
                                scope.launch {
                                    working = true
                                    try {
                                        withContext(Dispatchers.IO) { invites.respond(inv, false) }
                                        serial++
                                        onDailyChanged()
                                    } catch(e:Exception){ message = e.message ?: "拒绝失败" }
                                    finally { working = false }
                                }
                            }) { Text("拒绝") }
                            TextButton(enabled = !working, onClick = {
                                scope.launch {
                                    working = true
                                    try {
                                        withContext(Dispatchers.IO) {
                                            if (dailySupported) {
                                                acceptNativePurchaseInvitation(session, currentBook, cloudSyncManager,
                                                    api, inv, partners, reverseBuyer, mayShareOwn)
                                            } else invites.respond(inv, true)
                                        }
                                        message = if (dailySupported) "已核对服务器邀请绑定结果" else "已接受邀请"
                                        onDailyChanged()
                                        serial++
                                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                    catch(e:Exception){
                                        message = e.message ?: "接受结果待核对"
                                        // A response or its readback can be lost after a committed POST.
                                        // Reload the authoritative invitation before another attempt.
                                        onDailyChanged()
                                        serial++
                                    }
                                    finally { working = false }
                                }
                            }) { Text(if (inv.status == "ACCEPTED") "共享本账本" else if (mayShareOwn) "接受并共享本账本" else "接受") }
                        } else if (!inlineBoard && !dailySupported) {
                            TextButton(onClick = { opened = inv }) { Text("查看采购清单") }
                        }
                    }
                }
                }
            }
            if (message.isNotBlank()) Text(message,
                style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            Text("双方共享原待采购和已完成状态，不共享营业、利润及结算数据。",
                style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
    }

    }
    if (inlineBoard && dailySupported) {
        Dialog(onDismissRequest = { if (!managementBusy) { managementOpen = false; onManagementClosed() } },
            properties = DialogProperties(usePlatformDefaultWidth = false,
                dismissOnClickOutside = false, dismissOnBackPress = !managementBusy)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize().systemBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { managementOpen = false; onManagementClosed() }, enabled = !managementBusy) { Text("‹ 返回") }
                        Text("共享管理", style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp)) { managementContent() }
                }
            }
        }
    } else managementContent()

    if (inlineBoard && !dailySupported) {
        incoming.filter { it.effectiveOn(date) }.forEach { invitation ->
            key(invitation.sessionId) {
                SimpleSharedPurchaseBoard(session, invitation, cloudSyncManager, onDismiss = {}, inline = true)
            }
        }
    }
    opened?.let { invitation ->
        SimpleSharedPurchaseBoard(
            session = session, invitation = invitation,
            cloudSyncManager = cloudSyncManager,
            onDismiss = { opened = null }
        )
    }
}

@Composable
private fun SimpleSharedPurchaseBoard(
    session: CloudSession,
    invitation: ScopedPurchaseInvitationClient.Invitation,
    cloudSyncManager: CloudSyncManager,
    onDismiss: () -> Unit,
    inline: Boolean = false
) {
    val api = remember(session.baseUrl, session.username, session.token) {
        SimpleSharedPurchaseClient(session)
    }
    val context = LocalContext.current
    val journal = remember(context) { SimplePurchaseJournal(context) }
    val scope = rememberCoroutineScope()
    var serial by remember(invitation.sessionId) { mutableIntStateOf(0) }
    var board by remember(invitation.sessionId) {
        mutableStateOf<SimpleSharedPurchaseClient.Board?>(null)
    }
    var warning by remember(invitation.sessionId) { mutableStateOf("") }
    var saving by remember(invitation.sessionId) { mutableStateOf(false) }
    var itemToComplete by remember(invitation.sessionId) {
        mutableStateOf<SimpleSharedPurchaseClient.Item?>(null)
    }
    var quantity by remember(invitation.sessionId) { mutableStateOf("") }
    var amount by remember(invitation.sessionId) { mutableStateOf("") }
    var weight by remember(invitation.sessionId) { mutableStateOf("0") }
    var pending by remember(invitation.sessionId) {
        mutableStateOf(journal.pending(session, invitation.sessionId))
    }

    LaunchedEffect(session.token, invitation.sessionId, serial) {
        try {
            board = withContext(Dispatchers.IO) { api.board(invitation.sessionId) }
            warning = ""
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) {
            if (e is com.tianxian.fruit.sync.CloudApiException && e.statusCode in setOf(401, 403, 404, 410, 503)) board = null
            warning = e.message ?: "无法查看共享采购清单"
        }
    }
    LaunchedEffect(invitation.sessionId, session.token) {
        while (true) {
            delay(15_000)
            pending = journal.pending(session, invitation.sessionId)
            serial++
        }
    }
    LaunchedEffect(session.token, invitation.sessionId, pending?.operationId) {
        if (pending != null) {
            runCatching { SimplePurchaseSyncWorker.enqueue(context) }
        }
    }

    val boardContent: @Composable () -> Unit = {
                if (pending != null) {
                    Text("本机已有一笔待服务器确认的采购（${pending!!.operationId.take(8)}），请勿重复提交。",
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        runCatching { SimplePurchaseSyncWorker.enqueue(context) }
                        serial++
                    }) { Text("重试同步") }
                }
                if (board == null) {
                    Text("读取原采购清单中……")
                } else {
                    val data = board!!
                    val myPending = data.items.filter { it.status=="PENDING" && it.mine }
                    val otherPending = data.items.filter { it.status=="PENDING" && !it.mine }
                    val completed = data.items.filter { it.status=="COMPLETED" }
                    Text("我负责的待采购（${myPending.size}）",
                        fontWeight = FontWeight.SemiBold)
                    if (myPending.isEmpty()) Text("暂无分配给我的商品",
                        style = MaterialTheme.typography.bodySmall)
                    myPending.forEach { item ->
                        SimpleSharedPurchaseRow(item, pending == null) {
                            itemToComplete = item
                            quantity = item.quantity
                            amount = ""
                            weight = "0"
                        }
                    }
                    if (otherPending.isNotEmpty()) {
                        Text("其他待采购（${otherPending.size}）", fontWeight = FontWeight.SemiBold)
                        otherPending.forEach { item ->
                            SimpleSharedPurchaseRow(item, pending == null) {
                                itemToComplete = item
                                quantity = item.quantity
                                amount = ""
                                weight = "0"
                            }
                        }
                    }
                    if (completed.isNotEmpty()) {
                        Text("已完成（${completed.size}）", fontWeight = FontWeight.SemiBold)
                        completed.forEach { item ->
                            Column {
                                Text("${item.name} · ${item.actualQuantity}${item.unit} · ${item.actualAmount}",
                                    style = MaterialTheme.typography.bodyMedium)
                                Text("采购人：${item.buyerName.ifBlank { "未指定" }} · ${item.completedBy}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray)
                            }
                        }
                    }
                }
                if (warning.isNotBlank()) Text(warning, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
    }
    if (inline) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("共享采购 · ${invitation.bookName}", fontWeight = FontWeight.SemiBold)
            boardContent()
        }
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("共享采购 · ${invitation.bookName}") },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) { boardContent() }
            },
            confirmButton = { TextButton(onClick = { serial++ }) { Text("刷新") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
        )
    }

    itemToComplete?.let { item ->
        val qtyValid = remember(quantity) {
            runCatching { BigDecimal(quantity) > BigDecimal.ZERO &&
                BigDecimal(quantity).scale() <= 3 }.getOrDefault(false)
        }
        val amountValid = remember(amount) {
            runCatching { BigDecimal(amount) >= BigDecimal.ZERO &&
                BigDecimal(amount).scale() <= 2 }.getOrDefault(false)
        }
        val weightValid = remember(weight) {
            runCatching { BigDecimal(weight) >= BigDecimal.ZERO &&
                BigDecimal(weight).scale() <= 3 }.getOrDefault(false)
        }
        AlertDialog(
            onDismissRequest = { if (!saving) itemToComplete = null },
            title = { Text("完成采购 · ${item.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("计划：${item.quantity}${item.unit} · 采购人：${item.buyerName.ifBlank { "按邀请分配" }}")
                    OutlinedTextField(quantity, { quantity = it.take(24) },
                        label={ Text("实际数量（${item.unit}）") },
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),
                        singleLine=true)
                    OutlinedTextField(amount, { amount = it.take(24) },
                        label={ Text("实购总价") },
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),
                        singleLine=true)
                    OutlinedTextField(weight, { weight = it.take(24) },
                        label={ Text("每件重量（斤，可为0）") },
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),
                        singleLine=true)
                    Text("先本机保存，后台静默同步；服务器确认前不会记成已采购。",
                        style=MaterialTheme.typography.bodySmall,color=Color.Gray)
                }
            },
            confirmButton = {
                Button(
                    enabled = qtyValid && amountValid && weightValid && !saving && pending == null,
                    onClick = {
                        saving = true
                        val device = cloudSyncManager.simplePurchaseDeviceId()
                        val current = board
                        if (device == null || current == null || current.planVersion < 1) {
                            warning = "账号设备或采购计划尚未同步"
                        } else {
                            val operation = SimpleSharedPurchaseClient.Completion(
                                invitation.sessionId, item.syncId, item.itemVersion,
                                current.planVersion, item.collaborationVersion,
                                UUID.randomUUID().toString(), device, quantity, amount, weight
                            )
                            if (journal.save(session, operation)) {
                                pending = operation
                                itemToComplete = null
                                warning = "本机已保存，后台同步中"
                                runCatching { SimplePurchaseSyncWorker.enqueue(context) }
                            } else {
                                warning = "本机保存失败或尚有待核对操作"
                            }
                        }
                        saving = false
                    }
                ) { Text("确认完成") }
            },
            dismissButton = {
                TextButton(onClick = { itemToComplete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SimpleSharedPurchaseRow(
    item: SimpleSharedPurchaseClient.Item,
    enabled: Boolean,
    onComplete: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("${item.name} · ${item.quantity}${item.unit}",
                style = MaterialTheme.typography.bodyMedium)
            Text("采购人：${item.buyerName.ifBlank { "未指定" }}" +
                if (item.remark.isNotBlank()) " · ${item.remark}" else "",
                color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        }
        TextButton(enabled = enabled, onClick = onComplete) { Text("完成") }
    }
}

@Composable
private fun SharedPayerMappingSection(api: SimpleSharedPurchaseClient, book: String,
    date: String, source: SimpleSharedPurchaseClient.DailySource,
    sourceRows: List<SimpleSharedPurchaseClient.DailyRow>, partners: List<PartnerOption>, onSaved: () -> Unit,
    onMutationBusy:(Boolean)->Unit={}) {
    var data by remember { mutableStateOf<SimpleSharedPurchaseClient.PayerMappings?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var serial by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf<String?>(null) }
    var buyerMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(serial, sourceRows.map { Triple(it.item.status,it.item.buyerName,it.item.syncId) }) {
        busy = true
        try {
            data = withContext(Dispatchers.IO) { api.payerMappings(source.invitationId, book, source.sourceBookId, date) }
            error = ""
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { data = null; error = e.message ?: "付款人对应关系读取失败" }
        finally { busy = false }
    }
    fun save(mapping: SimpleSharedPurchaseClient.PayerMapping, target: String?) {
        if (busy) return
        menu = null
        busy = true
        onMutationBusy(true)
        scope.launch {
            try {
                data = withContext(Dispatchers.IO) {
                    api.setPayerMapping(source.invitationId, book, source.sourceBookId, date, mapping, target)
                }
                error = ""
                onSaved()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { data = null; error = e.message ?: "对应关系待核对，请刷新" }
            finally { busy = false; onMutationBusy(false) }
        }
    }
    fun saveBuyer(current: SimpleSharedPurchaseClient.PayerMappings, buyer: Long) {
        val prior = current.management ?: return
        if (busy || partners.none { it.id == buyer }) return
        buyerMenu = false
        busy = true
        onMutationBusy(true)
        scope.launch {
            try {
                data = withContext(Dispatchers.IO) {
                    api.setOwnBuyer(source.invitationId,book,source.sourceBookId,date,prior,buyer)
                }
                error = ""
                onSaved()
            } catch(e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) {
                data = null
                error = "采购人对应结果待核对，正在刷新"
                serial++
                onSaved()
            } finally { busy = false; onMutationBusy(false) }
        }
    }
    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("付款人对应 · ${source.sourceBookName}", modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        TextButton(onClick = { serial++ }, enabled = !busy) { Text("刷新") }
    }
    Text("可提前设置共享采购人，实际付款人仍按正式采购单核对；未匹配不入账。",
        style = MaterialTheme.typography.bodySmall, color = Color.Gray)
    if (busy && data == null) Text("读取中", style = MaterialTheme.typography.bodySmall)
    if (error.isNotBlank()) Text(error, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error)
    data?.let { current ->
        current.management?.let { controls ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("本人账本对应采购人",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                Box {
                    TextButton(enabled=!busy && partners.isNotEmpty(),onClick={buyerMenu=true}) {
                        Text(controls.own?.name ?: "未设置")
                    }
                    DropdownMenu(expanded=buyerMenu,onDismissRequest={buyerMenu=false}) {
                        partners.forEach { partner ->
                            DropdownMenuItem(text={Text(partner.name)},onClick={saveBuyer(current,partner.id)})
                        }
                    }
                }
            }
        }

        if (current.payers.isEmpty()) Text("暂无已授权且身份可核对的采购人；旧版服务器可能仅支持完成后映射。",
            style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        if (current.unresolved > 0) Text("${current.unresolved}笔来源付款人尚未核对，请对方修正原采购单。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        current.payers.forEach { payer ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(payer.sourceName, modifier = Modifier.weight(1f))
                Box {
                    TextButton(onClick = { menu = payer.sourceId }, enabled = !busy) {
                        Text(if (payer.valid) payer.targetName ?: "未设置" else "待匹配")
                    }
                    DropdownMenu(expanded = menu == payer.sourceId, onDismissRequest = { menu = null }) {
                        DropdownMenuItem(text = { Text("未设置") }, onClick = { save(payer, null) })
                        current.targets.forEach { target ->
                            DropdownMenuItem(text = { Text(target.name) }, onClick = { save(payer, target.syncId) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SharedProductMappingSection(api: SimpleSharedPurchaseClient, book: String,
    date: String, source: SimpleSharedPurchaseClient.DailySource, onSaved: () -> Unit,
    onMutationBusy:(Boolean)->Unit={}) {
    var data by remember { mutableStateOf<SimpleSharedPurchaseClient.ProductMappings?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var serial by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf<Pair<String, String>?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(serial) {
        busy = true
        try {
            data = withContext(Dispatchers.IO) { api.productMappings(source.invitationId, book, source.sourceBookId, date) }
            error = ""
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { data = null; error = e.message ?: "商品对应关系读取失败" }
        finally { busy = false }
    }
    fun save(mapping: SimpleSharedPurchaseClient.ProductMapping, target: String?) {
        if (busy) return
        menu = null
        busy = true
        onMutationBusy(true)
        scope.launch {
            try {
                data = withContext(Dispatchers.IO) {
                    api.setProductMapping(source.invitationId, book, source.sourceBookId, date, mapping, target)
                }
                error = ""
                onSaved()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { data = null; error = e.message ?: "商品对应关系待核对" }
            finally { busy = false; onMutationBusy(false) }
        }
    }
    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("商品对应", modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium,
            style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { serial++ }, enabled = !busy) { Text("刷新") }
    }
    Text("仅首次匹配；保留原采购单位、数量与金额，不自动换算。请选择单位含义相同的本账本商品。",
        style = MaterialTheme.typography.bodySmall, color = Color.Gray)
    if (busy && data == null) Text("读取中", style = MaterialTheme.typography.bodySmall)
    if (error.isNotBlank()) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    data?.let { current ->
        if (current.unresolved > 0) Text("${current.unresolved}项来源商品或单位未核对",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        current.products.forEach { product ->
            val key = product.sourceId to product.unit
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${product.sourceName} · ${product.unit}", modifier = Modifier.weight(1f))
                Box {
                    TextButton(onClick = { menu = key }, enabled = !busy) {
                        Text(if (product.valid) product.targetName ?: "未设置" else "待匹配")
                    }
                    DropdownMenu(expanded = menu == key, onDismissRequest = { menu = null }) {
                        DropdownMenuItem(text = { Text("未设置") }, onClick = { save(product, null) })
                        current.targets.forEach { target ->
                            DropdownMenuItem(text = { Text(target.name) }, onClick = { save(product, target.syncId) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SharedImportPreviewSection(api: SimpleSharedPurchaseClient, book: String,
    date: String, source: SimpleSharedPurchaseClient.DailySource, version: Int) {
    var candidates by remember { mutableStateOf<List<SimpleSharedPurchaseClient.ImportCandidate>?>(null) }
    var serial by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(version, serial) {
        busy = true
        try {
            candidates = withContext(Dispatchers.IO) { api.importCandidates(source.invitationId, book, source.sourceBookId, date) }
            error = ""
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { candidates = null; error = e.message ?: "待入账状态读取失败" }
        finally { busy = false }
    }
    fun label(status: String) = when (status) {
        "READY_FOR_IMPORT" -> "满足预检 · 尚未入账"
        "READY_FOR_CORRECTION" -> "原采购已修改 · 等待更正"
        "READY_FOR_RETRACTION" -> "来源已删除 · 等待撤销入账"
        "ALREADY_RETRACTED" -> "已撤销入账"
        "SOURCE_RESTORED_REVIEW" -> "来源曾撤销后恢复 · 待核对"
        "ALREADY_IMPORTED" -> "已入账"
        "DISABLED" -> "未开启"
        "SETTLEMENT_PROTECTED" -> "已有结算 · 禁止自动追加"
        "HISTORICAL_OR_UNVERIFIED" -> "历史采购或时间待核对"
        "PAYER_UNVERIFIED", "PAYER_MAPPING_REQUIRED" -> "付款人待核对"
        "PRODUCT_UNVERIFIED", "PRODUCT_MAPPING_REQUIRED" -> "商品待核对"
        "PRODUCT_IDENTITY_REVIEW" -> "商品名称或编号异常 · 待核对"
        "ORDER_TOTAL_MISMATCH", "ORDER_NOT_FULLY_SYNCED" -> "采购明细待同步核对"
        "SOURCE_NOT_FINALIZED" -> "等待来源设备整单同步确认"
        "SOURCE_CHANGED_REVIEW", "SOURCE_MISSING_REVIEW" -> "来源采购已变化或删除 · 待核对"
        "SOURCE_CHANGED_PROTECTED_REVIEW" -> "来源已变化 · 结算或开关保护"
        "SOURCE_MEMBERSHIP_CHANGED_REVIEW" -> "采购明细身份异常 · 待核对"
        "TARGET_CHANGED_REVIEW", "TARGET_ID_REVIEW" -> "本账本采购已变化 · 待核对"
        "POSSIBLE_EXISTING_PURCHASE_REVIEW" -> "可能已手工入账 · 待核对"
        else -> "待核对"
    }
    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("入账预检", modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium,
            style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { serial++ }, enabled = !busy) { Text("刷新") }
    }
    if (error.isNotBlank()) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    if (busy && candidates == null) Text("读取中", style = MaterialTheme.typography.bodySmall)
    candidates?.groupBy { it.status }?.forEach { (status, items) ->
        Text("${label(status)} · ${items.size}笔", style = MaterialTheme.typography.bodySmall,
            color = if (status == "ALREADY_IMPORTED") Color(0xFF16834A) else Color.Gray)
    }
}

