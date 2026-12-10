package com.tianxian.fruit.ui

import android.content.Context
import android.util.AtomicFile
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.tianxian.fruit.sync.CloudApiException
import com.tianxian.fruit.sync.CloudSession
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.LedgerBook
import com.tianxian.fruit.sync.SharedBusinessResetPolicy as Policy
import com.tianxian.fruit.sync.SharedHistoryPeriod
import com.tianxian.fruit.sync.sharedBusinessSessionKey
import com.tianxian.fruit.sync.sharedBusinessSessionUnexpired
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.math.BigDecimal
import java.security.MessageDigest

private data class Grant(val source: String, val recipient: String, val sourceName: String,
    val recipientName: String, val state: String, val revision: Long,
    val editAllowed: Boolean, val editRevision: Long, val historyPeriods:List<SharedHistoryPeriod>)
private data class Target(val id: String, val label: String)
private data class NightOption(val grant:Grant,val day:String,val record:String,val version:Long,val place:String)
private data class Sale(val id: String, val place: String, val amount: BigDecimal, val details: JSONObject)
private data class Snapshot(val source: String, val label: String, val day: String,
    val revision: Long, val rows: List<Sale>, val omitted: Int, val raw: JSONObject)
private data class Display(val available: Boolean = false, val online: Boolean = false,
    val grants: List<Grant> = emptyList(), val snapshots: List<Snapshot> = emptyList(),
    val stale: Boolean = false, val editEnabled: Boolean = false, val serverDay: String = "",
    val issue: String = "", val nightEnabled:Boolean=false, val historyEnabled:Boolean=false)

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
private fun grant(o: JSONObject): Grant = Grant(Policy.uuid(o.getString("source_book_id")),
    Policy.uuid(o.getString("recipient_book_id")), o.optString("source_account_name", o.getString("source_name")),
    o.optString("recipient_account_name", o.getString("recipient_name")), o.getString("state"),
    o.getLong("revision").also { require(it > 0) },
    o.optBoolean("edit_allowed", false), o.optLong("edit_revision", 0L),
    o.optJSONArray("history_periods")?.objects()?.map {
        SharedHistoryPeriod(Policy.day(it.getString("start_day")),
            if(it.isNull("end_day")) null else Policy.day(it.getString("end_day")))
    }.orEmpty())
private fun snapshot(o: JSONObject, book: String, source: String, day: String, revision: Long): Snapshot {
    require(o.getInt("protocol") == 1 && o.getBoolean("complete") &&
        o.getBoolean("read_only") && !o.getBoolean("settlement_eligible"))
    require(o.getString("recipient_book_id") == book && o.getString("source_book_id") == source &&
        o.getString("business_day") == day && o.getLong("grant_revision") == revision)
    val rows = o.getJSONArray("rows").objects().map { r ->
        require(r.getString("source_book_id") == source && r.getString("business_day") == day &&
            r.getLong("row_version") > 0 && r.getBoolean("read_only") && !r.getBoolean("settlement_eligible"))
        Sale(r.getString("original_sync_id").also { require(it.isNotBlank()) },
            r.getString("store_name"), Policy.amount(r.getString("revenue")), r)
    }
    require(rows.map { it.id }.distinct().size == rows.size)
    return Snapshot(source, o.getString("source_name"), day, revision, rows,
        o.getJSONArray("omitted").length(), o)
}

/** Dedicated display cache; never touches AppDatabase, sync records or settlement. */
private object ResetCacheLocks {
    val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()
}
private class SnapshotCache(context: Context, identity: String, private val book: String, private val history:Boolean=false) {
    val lock = ResetCacheLocks.locks.getOrPut(identity) { Any() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    // Legacy today-only snapshots never become authorized historical data.
    private val dir = File(context.noBackupFilesDir, (if(history) "shared-business-v107/" else "shared-business-v2/")+hash)
    private fun file(source: String, day: String) =
        AtomicFile(File(dir, Policy.uuid(source) + "_" + Policy.day(day) + ".json"))
    private fun files() = dir.listFiles()?.filter { it.name.endsWith(".json") } ?: emptyList()
    private fun read(f: File): Snapshot? = runCatching {
        val raw = JSONObject(AtomicFile(f).readFully().toString(Charsets.UTF_8))
        snapshot(raw, book, raw.getString("source_book_id"), raw.getString("business_day"), raw.getLong("grant_revision"))
    }.getOrNull()
    fun list(day: String) = files().filter { it.name.endsWith("_$day.json") }.mapNotNull(::read)
    fun store(s: Snapshot) {
        check(dir.exists() || dir.mkdirs())
        val f = file(s.source, s.day)
        val stream = f.startWrite()
        try { stream.write(s.raw.toString().toByteArray(Charsets.UTF_8)); f.finishWrite(stream) }
        catch (e: Exception) { f.failWrite(stream); throw e }
    }
    fun clear() { dir.deleteRecursively() }
    fun prune(active: Map<String, Long>, allowed: (Snapshot)->Boolean = { true }) {
        files().forEach { f ->
            val s = read(f)
            if (s == null || !Policy.canDisplay(s.revision, active[s.source]) || !allowed(s)) AtomicFile(f).delete()
        }
    }
    fun removeSource(source: String) {
        files().filter { it.name.startsWith(Policy.uuid(source) + "_") }.forEach { AtomicFile(it).delete() }
    }
}

private class ResetClient(private val cloud: CloudSyncManager, private val session: CloudSession,
    private val book: String, private val cache: SnapshotCache, private val historyCache:SnapshotCache) {
    private fun get(path: String) = cloud.sharedBusinessResetRequest(session, "GET", path)
    private fun denied(e: Exception) = e is CloudApiException && e.statusCode in setOf(401, 403, 404)
    private fun stillSignedIn() = cloud.session()?.let {
        sharedBusinessSessionKey(it) != null && sharedBusinessSessionKey(it) == sharedBusinessSessionKey(session)
    } == true
    fun cached(day: String): Display = synchronized(cache.lock) {
        if (!stillSignedIn() || cloud.session()?.let(::sharedBusinessSessionUnexpired)!=true || day>Policy.today()) return@synchronized Display()
        val scoped=historyCache.list(day)
        val rows=if(scoped.isNotEmpty()) scoped else if(day==Policy.today()) cache.list(day) else emptyList()
        Display(available=rows.isNotEmpty(),snapshots=rows,stale=true,historyEnabled=scoped.isNotEmpty())
    }
    fun refresh(day: String): Display = synchronized(cache.lock) { refreshLocked(day) }
    private fun refreshLocked(day: String): Display {
        if (!stillSignedIn()) return Display(issue = "账号已切换，请重新进入营业表")
        val response = try { get("/grants?book=$book") }
        catch (e: Exception) {
            if (denied(e) || !stillSignedIn()) { cache.clear(); historyCache.clear(); return Display(issue = if (e is CloudApiException && e.statusCode == 404) "服务器共享营业未开启或账本未授权" else "账号或账本权限异常") }
            return cached(day).copy(issue = "网络异常，请重试")
        }
        val grants: List<Grant>
        val serverDay: String
        try {
            grants = response.getJSONArray("grants").objects().map(::grant)
            require(grants.all { it.source == book || it.recipient == book })
            serverDay = Policy.day(response.getString("business_day"))
        } catch (e: Exception) {
            historyCache.clear()
            return cached(day).copy(issue = "服务器共享响应异常")
        }
        val active = grants.filter { it.recipient == book && it.state == "ACTIVE" }.associateBy { it.source }
        val historyEnabled=response.optBoolean("history_enabled",false)
        cache.prune(active.mapValues { it.value.revision })
        if(historyEnabled) {
            // Purge cached days no longer authorized, even on unrelated date refresh.
            historyCache.prune(active.mapValues { it.value.revision }) { s ->
                Policy.allowsHistory(s.day,serverDay,active[s.source]?.historyPeriods.orEmpty())
            }
            cache.clear()
        } else historyCache.clear()
        var stale = false
        val eligible=if(historyEnabled) active.values.filter { Policy.allowsHistory(day,serverDay,it.historyPeriods) }
            else if(Policy.shouldPull(day,serverDay)) active.values.toList() else emptyList()
        val target=if(historyEnabled) historyCache else cache
        for (g in eligible) {
            try {
                val endpoint=if(historyEnabled) "/history-snapshot?source=${g.source}&recipient=$book&day=$day&grant_revision=${g.revision}"
                    else "/today?source=${g.source}&recipient=$book"
                val o=get(endpoint)
                val s=snapshot(o,book,g.source,day,g.revision)
                if(!stillSignedIn()) return Display()
                target.store(s)
            } catch (e:Exception) {
                if(denied(e)) { cache.removeSource(g.source);historyCache.removeSource(g.source) }
                stale=true
            }
        }
        if (!stillSignedIn()) return Display()
        val rows = target.list(day).filter { s ->
            Policy.canDisplay(s.revision,active[s.source]?.revision) &&
                eligible.any { it.source==s.source }
        }.map { it.copy(label = active.getValue(it.source).sourceName) }
        return Display(true, true, grants, rows, stale, response.optBoolean("edit_enabled", false), serverDay,
            nightEnabled=response.optBoolean("overnight_previous_day_enabled",false),historyEnabled=historyEnabled)
    }
    fun consent(g: Grant, allow: Boolean) = synchronized(cache.lock) {
        require(g.source == book && g.state == "ACTIVE")
        cloud.sharedBusinessResetRequest(session, "POST", "/edit-consent", JSONObject()
            .put("source", g.source).put("recipient", g.recipient).put("expected_revision", g.revision)
            .put("expected_edit_revision", g.editRevision).put("allow_edit", allow))
    }
    private fun scopeRequest(g:Grant,day:String):JSONObject {
        require(g.recipient == book && g.editAllowed && g.editRevision > 0)
        return JSONObject().put("source",g.source).put("recipient",book)
            .put("grant_revision",g.revision).put("edit_revision",g.editRevision)
            .put("day",day).put("device_id",cloud.sharedBusinessResetDeviceId(session))
    }
    private fun previousDay(today:String)=java.time.LocalDate.parse(today).minusDays(1).toString()
    fun nightOptions(g:Grant,today:String):List<NightOption> = synchronized(cache.lock) {
        require(today==Policy.today())
        val day=previousDay(today)
        val request=scopeRequest(g,day)
        val result=cloud.sharedBusinessResetRequest(session,"POST","/overnight-options",request)
        for(k in listOf("source","recipient","day")) require(result.getString(k)==request.getString(k))
        for(k in listOf("grant_revision","edit_revision")) require(result.getLong(k)==request.getLong(k))
        val rows=result.getJSONArray("options").objects()
        require(rows.size<=50)
        rows.map { NightOption(g,day,it.getString("original_record_id").also { id->require(id.isNotBlank()) },
            it.getLong("row_version").also { v->require(v>0) },it.getString("store_name")) }
            .also { require(it.map { option->option.record }.distinct().size==it.size) }
    }
    fun preview(g:Grant,sale:Sale,day:String):JSONObject = synchronized(cache.lock) {
        require(day==Policy.today())
        previewExact(g,day,sale.id,sale.details.getLong("row_version"),false)
    }
    fun nightPreview(option:NightOption):JSONObject = synchronized(cache.lock) {
        require(option.day==previousDay(Policy.today()))
        previewExact(option.grant,option.day,option.record,option.version,true)
    }
    private fun previewExact(g:Grant,day:String,id:String,version:Long,nightOnly:Boolean):JSONObject {
        val request=scopeRequest(g,day).put("original_record_id",id).put("row_version",version)
        val result=cloud.sharedBusinessResetRequest(session,"POST",if(nightOnly) "/overnight-preview" else "/edit-preview",request)
        require(result.optBoolean("overnight_only",false)==nightOnly)
        for (k in listOf("source", "recipient", "original_record_id", "day"))
            require(result.getString(k) == request.getString(k))
        for (k in listOf("grant_revision", "edit_revision", "row_version"))
            require(result.getLong(k) == request.getLong(k))
        require(result.getString("proof").matches(Regex("[0-9a-f]{64}")))
        return JSONObject(result.toString()).put("device_id", request.getString("device_id"))
    }
    fun submit(request: JSONObject, lookup: Boolean): JSONObject = synchronized(cache.lock) {
        require(request.getString("recipient") == book && request.getString("device_id") == cloud.sharedBusinessResetDeviceId(session))
        val endpoint=if (lookup) "/edit-result" else if (request.optBoolean("overnight_only",false)) "/overnight-commit" else "/edit-commit"
        val result = cloud.sharedBusinessResetRequest(session, "POST", endpoint, request)
        require(result.getString("operation_id") == request.getString("operation_id"))
        if (lookup && result.getString("status") == "not_found") return@synchronized result
        require(result.getString("status") in setOf("committed", "already_committed") &&
            result.getBoolean("shared_business_reset_edit_v2"))
        for (k in listOf("source", "recipient", "original_record_id", "day"))
            require(result.getString(k) == request.getString(k))
        require(result.getLong("row_version") == request.getLong("row_version") + 1)
        result
    }
    fun targets(): List<Target> = get("/targets?book=$book").getJSONArray("targets").objects()
        .map { Target(Policy.uuid(it.getString("book_id")), it.getString("account_name") + " · " + it.getString("book_name")) }
    fun change(source: String, recipient: String, revision: Long, action: String) = synchronized(cache.lock) {
        require(source == book || recipient == book)
        val body = JSONObject().put("source", source).put("recipient", recipient).put("expected_revision", revision)
        val endpoint = if (action == "INVITE") "/invite" else "/decision".also { body.put("action", action) }
        cloud.sharedBusinessResetRequest(session, "POST", endpoint, body)
        if (action == "LEAVE" || action == "DECLINE") { cache.removeSource(source); historyCache.removeSource(source) }
    }
}

internal data class SharedBusinessSection(val hasRecords: Boolean, val content: @Composable () -> Unit)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun rememberSharedBusinessResetSection(cloud: CloudSyncManager, book: LedgerBook,
    selectedDay: String, gate: SharedBusinessInlineGate, onRequestEdit: (() -> Unit) -> Unit): SharedBusinessSection {
    // V107 history is capability-gated and limited to the selected day.
    // Future days never display shared data; an open draft still needs recovery controls.
    if (selectedDay > Policy.today() && !gate.active) return SharedBusinessSection(false) {}
    val session = cloud.session() ?: return SharedBusinessSection(false) { SharedBusinessUnavailable("请先登录云端账号") }
    if (book.permission != "OWNER" || book.cloudBookId.isBlank() || !book.cloudEnabled)
        return SharedBusinessSection(false) { SharedBusinessUnavailable("仅已同步的自有云端账本可使用") }
    val bookId = runCatching { Policy.uuid(book.cloudBookId) }.getOrNull()
        ?: return SharedBusinessSection(false) { SharedBusinessUnavailable("云端账本身份异常") }
    if (runCatching { Policy.day(selectedDay) }.isFailure) return SharedBusinessSection(false) { SharedBusinessUnavailable("营业日期异常") }
    val context = LocalContext.current
    val owner = context as? LifecycleOwner
    val identity = (sharedBusinessSessionKey(session) ?: return SharedBusinessSection(false) { SharedBusinessUnavailable("登录身份需要重新验证") }) + "\n" + bookId
    return key(identity, selectedDay) {
        val client = remember(identity) { ResetClient(cloud, session, bookId,
            SnapshotCache(context.applicationContext, identity, bookId),
            SnapshotCache(context.applicationContext, identity, bookId,history=true)) }
        val mutex = remember { Mutex() }
        val scope = rememberCoroutineScope()
        var display by remember { mutableStateOf(Display()) }
        var manage by remember { mutableStateOf(false) }
        var targets by remember { mutableStateOf(emptyList<Target>()) }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        var detail by remember { mutableStateOf<Pair<String, String>?>(null) }
        val journal = remember(identity) { SharedBusinessEditJournal(context.applicationContext, identity) }
        var pendingEdit by remember { mutableStateOf<JSONObject?>(null) }
        var journalReady by remember { mutableStateOf(false) }
        var journalError by remember { mutableStateOf("") }
        var editNote by remember { mutableStateOf("") }
        var rejected by remember { mutableStateOf(false) }
        var nightOptions by remember { mutableStateOf(emptyList<NightOption>()) }
        var nightListed by remember { mutableStateOf(false) }
        var nightTarget by remember { mutableStateOf<NightOption?>(null) }
        val latestRequestEdit = rememberUpdatedState(onRequestEdit)
        LaunchedEffect(client, selectedDay) {
            try {
                pendingEdit = withContext(Dispatchers.IO) { journal.read() }
                journalReady = true
            } catch (e: Exception) { journalError = "未确认操作日志无法读取，请勿重复提交" }
            display = withContext(Dispatchers.IO) { client.cached(selectedDay) }
            while (true) {
                if (owner == null || owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    try {
                        mutex.withLock { display = withContext(Dispatchers.IO) { client.refresh(selectedDay) } }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { display = display.copy(online = false, stale = true) }
                }
                delay(if(selectedDay==Policy.today()) 15_000 else 60_000)
            }
        }
        fun perform(action: suspend () -> Unit) {
            if (busy) return
            busy = true
            gate.busy = gate.active
            if (gate.active) gate.error = ""
            error = ""
            scope.launch {
                try { mutex.withLock { action() } }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    val message = (e as? CloudApiException)?.message
                    error = if (message?.contains("Background device identity unavailable") == true)
                        "设备身份校验失败，请重新验证云端账号"
                    else message?.take(160) ?: "网络异常，操作未确认，请刷新后重试"
                    if (gate.active) gate.error = error
                    try { mutex.withLock { display = withContext(Dispatchers.IO) { client.refresh(selectedDay) } } }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { display = display.copy(online = false, stale = true) }
                } finally { busy = false; gate.busy = false }
            }
        }
        fun change(source: String, recipient: String, revision: Long, action: String) = perform {
            withContext(Dispatchers.IO) { client.change(source, recipient, revision, action) }
            display = withContext(Dispatchers.IO) { client.refresh(selectedDay) }
        }
        fun saveEdit(request: JSONObject) = perform {
            withContext(Dispatchers.IO) { journal.save(request) }
            pendingEdit = request
            rejected = false
            try {
                withContext(Dispatchers.IO) { client.submit(request, false) }
                withContext(Dispatchers.IO) { journal.clear() }
                pendingEdit = null
                gate.complete()
                nightOptions=emptyList();nightListed=false;nightTarget=null
                editNote = "修改成功，正在刷新来源记录"
                display = withContext(Dispatchers.IO) { client.refresh(selectedDay) }
            } catch (e: CloudApiException) {
                rejected = e.statusCode in setOf(409, 422)
                throw e
            }
        }
        fun recoverEdit(retry: Boolean) = perform {
            val request = pendingEdit ?: return@perform
            val result = withContext(Dispatchers.IO) { client.submit(request, true) }
            if (result.getString("status") == "not_found") {
                if (!retry) { editNote = "服务端尚无确认结果；可以重试原请求，不会创建第二笔"; return@perform }
                try { withContext(Dispatchers.IO) { client.submit(request, false) } }
                catch (e: CloudApiException) { rejected = e.statusCode in setOf(409,422); throw e }
            }
            withContext(Dispatchers.IO) { journal.clear() }
            pendingEdit = null
            rejected = false
            gate.complete()
            nightOptions=emptyList();nightListed=false;nightTarget=null
            editNote = "原修改已确认"
            display = withContext(Dispatchers.IO) { client.refresh(selectedDay) }
        }
        fun openEditor(g: Grant, sale: Sale,nightOnly:Boolean=false) {
            if (busy || !journalReady || pendingEdit != null || gate.target == (g.source to sale.id)) return
            latestRequestEdit.value {
                if (!busy && pendingEdit == null) {
                    gate.open(g.source, sale.id,nightOnly=nightOnly)
                    detail = null
                    perform {
                        val loaded = withContext(Dispatchers.IO) {
                            if(nightOnly) client.nightPreview(NightOption(g,selectedDay,sale.id,sale.details.getLong("row_version"),sale.place))
                            else client.preview(g,sale,selectedDay)
                        }
                        gate.draft = SharedBusinessEditDraft(loaded)
                    }
                }
            }
        }
        fun refreshEditor(g: Grant, sale: Sale) = perform {
            val loaded = withContext(Dispatchers.IO) {
                if(gate.overnightOnly) client.nightPreview(NightOption(g,selectedDay,sale.id,sale.details.getLong("row_version"),sale.place))
                else client.preview(g,sale,selectedDay)
            }
            val draft = gate.draft
            if (draft == null) gate.draft = SharedBusinessEditDraft(loaded)
            else if (!draft.refreshProof(loaded)) {
                gate.error = "来源记录或权限已变化，已保留输入；请取消后重新打开记录核对，不能覆盖新版本。"
                return@perform
            }
            gate.needsRefresh = false
        }
        fun nightGrant(option:NightOption):Grant? = display.grants.firstOrNull {
            it.source==option.grant.source && it.recipient==bookId && it.state=="ACTIVE" && it.editAllowed &&
                it.revision==option.grant.revision && it.editRevision==option.grant.editRevision
        }
        fun loadNightOptions() = perform {
            require(display.nightEnabled && display.online && !display.stale && display.serverDay==selectedDay)
            val candidates=display.grants.filter { it.recipient==bookId && it.state=="ACTIVE" && it.editAllowed }
            nightOptions=withContext(Dispatchers.IO) { candidates.flatMap { client.nightOptions(it,selectedDay) } }
            nightListed=true
        }
        fun openNight(option:NightOption) {
            if (busy || !journalReady || pendingEdit!=null || nightGrant(option)==null) return
            latestRequestEdit.value {
                if (!busy && pendingEdit==null && nightGrant(option)!=null) {
                    gate.open(option.grant.source,option.record,nightOnly=true)
                    nightTarget=option
                    detail=null
                    perform { gate.draft=SharedBusinessEditDraft(withContext(Dispatchers.IO) { client.nightPreview(option) }) }
                }
            }
        }
        fun refreshNight(option:NightOption)=perform {
            val loaded=withContext(Dispatchers.IO) { client.nightPreview(option) }
            val draft=gate.draft
            if (draft==null) gate.draft=SharedBusinessEditDraft(loaded)
            else if (!draft.refreshProof(loaded)) {
                gate.error="昨夜来源或权限已变化，请关闭后重新核对。已保留输入。"
                return@perform
            }
            gate.needsRefresh=false
        }
        val render: @Composable () -> Unit = render@{
        val isCurrent = selectedDay == Policy.today() && (display.serverDay.isBlank() || display.serverDay == selectedDay)
        val isHistorical=display.historyEnabled && selectedDay<Policy.today() &&
            (display.serverDay.isBlank() || selectedDay<display.serverDay)
        val canShowDay=isCurrent || isHistorical
        val isPreviousNight=isHistorical && display.serverDay.isNotBlank() &&
            java.time.LocalDate.parse(display.serverDay).minusDays(1).toString()==selectedDay
        if (!canShowDay && !gate.active) return@render
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("共享营业", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(if (!display.online || display.stale) "未同步" else "已同步",
                        style = MaterialTheme.typography.labelSmall)
                    TextButton(enabled = display.online && !busy && !gate.active, onClick = {
                        manage = true
                        perform { targets = withContext(Dispatchers.IO) { client.targets() } }
                    }) { Text("管理") }
                }
                if (display.issue.isNotBlank()) Text(display.issue, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error)
                if (!display.available && display.issue.isBlank()) Text("正在检查共享营业授权…", style = MaterialTheme.typography.labelSmall)
                if (error.isNotBlank() && !gate.active) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                if (journalError.isNotBlank()) Text(journalError, color = MaterialTheme.colorScheme.error)
                if (editNote.isNotBlank()) Text(editNote, style = MaterialTheme.typography.labelSmall)
                if (pendingEdit != null) {
                    Text("有一笔未确认的共享修改", style = MaterialTheme.typography.labelSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(enabled = !busy, onClick = { recoverEdit(false) }) { Text("核对结果") }
                        TextButton(enabled = !busy, onClick = { recoverEdit(true) }) { Text("重试原请求") }
                        if (rejected) TextButton(enabled = !busy, onClick = { perform {
                            val request = pendingEdit ?: return@perform
                            val r = withContext(Dispatchers.IO) { client.submit(request, true) }
                            require(r.getString("status") == "not_found")
                            withContext(Dispatchers.IO) { journal.clear() }
                            pendingEdit = null; rejected = false
                            gate.needsRefresh = gate.active
                            editNote = "原请求已被拒绝；未提交输入仍保留，可重新核对"
                        } }) { Text("结束失败操作") }
                    }
                }
                val pending = display.grants.count { it.recipient == bookId && it.state == "INVITED" }
                if (pending > 0) Text("有 $pending 个待接受邀请", style = MaterialTheme.typography.labelSmall)
                if (display.snapshots.isEmpty()) Text("暂无共享营业记录", style = MaterialTheme.typography.bodySmall)
                var editorRendered = false
                if (canShowDay) display.snapshots.forEach { s ->
                    val total = s.rows.fold(BigDecimal.ZERO) { a, r -> a + r.amount }
                    val canEdit = display.editEnabled && display.online && !display.stale &&
                        (isCurrent || (isPreviousNight && display.nightEnabled)) && display.grants.any {
                            it.source == s.source && it.recipient == bookId && it.state == "ACTIVE" && it.editAllowed
                        }
                    if (s.rows.size > 1) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${s.label} · ${s.rows.size}笔", modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall)
                        Text("共享小计 ${sharedMoney(total)}", color = SharedBlue,
                            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                    s.rows.forEach { sale ->
                        key(s.source, sale.id) {
                            val editing = gate.target == (s.source to sale.id)
                            val g = display.grants.firstOrNull { it.source == s.source && it.recipient == bookId && it.state == "ACTIVE" }
                            SharedBusinessRecordCard(sale, s.label, canEdit, display.stale || !display.online, editing,isPreviousNight) {
                                error = ""
                                if (canEdit && g != null && journalReady && pendingEdit == null && !busy) openEditor(g,sale,nightOnly=isPreviousNight)
                                else if (!editing && !gate.active && !busy) detail = s.source to sale.id
                            }
                            if (editing) {
                                editorRendered = true
                                val requester = remember { BringIntoViewRequester() }
                                LaunchedEffect(gate.draft) { delay(120); requester.bringIntoView() }
                                Column(Modifier.fillMaxWidth().bringIntoViewRequester(requester)) {
                                    val draft = gate.draft
                                    if (draft == null) {
                                        Text(if (gate.error.isNotBlank()) gate.error else "正在核对来源记录…",
                                            color = if (gate.error.isNotBlank()) MaterialTheme.colorScheme.error else SharedBlue,
                                            style = MaterialTheme.typography.bodySmall)
                                        Row {
                                            if (!busy && canEdit && g != null) TextButton(onClick={refreshEditor(g,sale)}) { Text("重试") }
                                            TextButton(enabled=!busy,onClick={gate.close();error=""}) { Text("取消编辑") }
                                        }
                                    } else if (display.online && (g == null || !g.editAllowed || !display.editEnabled)) {
                                        Text("共享修改权限已变化，不能保存。",color=MaterialTheme.colorScheme.error)
                                        TextButton(enabled=!busy,onClick={gate.close();error=""}) { Text("关闭编辑") }
                                    } else {
                                        val sameVersion = draft.data.getLong("row_version") == sale.details.getLong("row_version")
                                        val permitted = canEdit && g != null && sameVersion && gate.overnightOnly==isPreviousNight &&
                                            draft.data.getLong("grant_revision") == g.revision &&
                                            draft.data.getLong("edit_revision") == g.editRevision
                                        val note = gate.error.ifBlank {
                                            if (!sameVersion && pendingEdit == null) "来源记录版本已变化，请取消后重新打开；不会覆盖对方的新记录。"
                                            else if (!permitted && pendingEdit == null) "等待联网及授权核对，已保留输入。"
                                            else ""
                                        }
                                        SharedBusinessInlineEditor(draft,s.label,busy,permitted && journalReady && pendingEdit == null,
                                            gate.needsRefresh,note,pendingEdit != null,
                                            onRefresh={ if (g != null && canEdit && gate.overnightOnly==isPreviousNight) refreshEditor(g,sale) },
                                            onClose={gate.close();error=""},
                                            onSave=::saveEdit)
                                    }
                                }
                            }
                        }
                    }
                    if (s.omitted > 0) Text("${s.omitted} 笔来源异常未显示，金额不完整",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
                if (isCurrent && !display.historyEnabled && display.nightEnabled && display.online && !display.stale &&
                    display.grants.any { it.recipient==bookId && it.state=="ACTIVE" && it.editAllowed } && !gate.active) {
                    TextButton(enabled=!busy && journalReady && pendingEdit==null,onClick={loadNightOptions()}) {
                        Text("补录昨夜凌晨",color=SharedBlue)
                    }
                    if (nightListed) {
                        val eligible=nightOptions.filter { nightGrant(it)!=null && it.day==java.time.LocalDate.parse(selectedDay).minusDays(1).toString() }
                        if (eligible.isEmpty()) Text("暂无可补录的昨夜凌晨来源",style=MaterialTheme.typography.labelSmall)
                        eligible.forEach { option ->
                            Row(Modifier.fillMaxWidth().clickable(enabled=!busy && pendingEdit==null) { openNight(option) }.padding(vertical=5.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                Text("${option.grant.sourceName} · ${option.place}",modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                                Text("登记 ›",color=SharedBlue,style=MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                if (isCurrent && gate.active && gate.overnightOnly) {
                    val option=nightTarget
                    if (option!=null && gate.target==(option.grant.source to option.record)) {
                        editorRendered=true
                        val draft=gate.draft
                        val allowed=display.nightEnabled && display.online && !display.stale && nightGrant(option)!=null &&
                            option.day==java.time.LocalDate.parse(selectedDay).minusDays(1).toString()
                        val requester=remember { BringIntoViewRequester() }
                        LaunchedEffect(gate.draft) { delay(120);requester.bringIntoView() }
                        Column(Modifier.fillMaxWidth().bringIntoViewRequester(requester)) {
                            if (draft==null) {
                                Text(gate.error.ifBlank { "正在核对昨夜凌晨来源…" },style=MaterialTheme.typography.bodySmall)
                                Row {
                                    TextButton(enabled=allowed && !busy,onClick={refreshNight(option)}) { Text("重试") }
                                    TextButton(enabled=!busy,onClick={gate.close();error=""}) { Text("取消编辑") }
                                }
                            } else if (display.online && nightGrant(option)==null) {
                                Text("共享权限已变化，不能保存。",color=MaterialTheme.colorScheme.error)
                                TextButton(enabled=!busy,onClick={gate.close();error=""}) { Text("关闭编辑") }
                            } else SharedBusinessInlineEditor(draft,option.grant.sourceName,busy,
                                allowed && journalReady && pendingEdit==null,gate.needsRefresh,
                                gate.error.ifBlank { if(!allowed && pendingEdit==null) "等待联网及权限核对" else "" },pendingEdit!=null,
                                onRefresh={if(allowed)refreshNight(option)},onClose={gate.close();error=""},onSave=::saveEdit)
                        }
                    }
                }
                if (gate.active && !editorRendered) {
                    Text(if (!isCurrent) "已跨营业日，不能继续修改；已发送请求仍可核对。"
                        else "原记录暂不可用，不能保存；已发送请求仍会保留。",
                        color=MaterialTheme.colorScheme.error, style=MaterialTheme.typography.bodySmall)
                    TextButton(enabled=!busy,onClick={gate.close();error=""}) { Text("关闭编辑") }
                }
                Text("共享记录不参与本人营业、统计或结算", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        detail?.let { (source, saleId) ->
            // Exact source identity, not display name; never show revoked/removed records.
            val sourceSnapshot = display.snapshots.firstOrNull { it.source == source }
            val current = sourceSnapshot?.rows?.firstOrNull { it.id == saleId }
            val label = sourceSnapshot?.label.orEmpty()
            if (current != null) AlertDialog(onDismissRequest = { detail = null },
                title = { Text("共享营业详情") },
                text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("来源：$label")
                    Text("日期：$selectedDay")
                    Text("位置：${current.place}")
                    Text("营业额：${current.amount.toPlainString()}")
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                    listOf("wechat_income" to "微信", "alipay_income" to "支付宝", "cash_income" to "现金", "expense" to "开销")
                        .forEach { (k, name) -> if (current.details.has(k) && !current.details.isNull(k))
                            Text("$name：${current.details.getString(k)}") }
                } },
                confirmButton = { TextButton(onClick = { detail = null }) { Text("关闭") } })
        }
        if (manage) AlertDialog(onDismissRequest = { if (!busy) manage = false },
            title = { Text("营业共享管理") },
            text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                Text("接收对方的营业", fontWeight = FontWeight.SemiBold)
                display.grants.filter { it.recipient == bookId && it.state in setOf("INVITED", "ACTIVE") }.forEach { g ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(g.sourceName, modifier = Modifier.weight(1f))
                        if (g.state == "INVITED") {
                            TextButton(enabled = display.online && !busy, onClick = { change(g.source,g.recipient,g.revision,"ACCEPT") }) { Text("接受") }
                            TextButton(enabled = display.online && !busy, onClick = { change(g.source,g.recipient,g.revision,"DECLINE") }) { Text("拒绝") }
                        } else {
                            Text(if (g.editAllowed) "可修改" else "仅查看", style = MaterialTheme.typography.labelSmall)
                            TextButton(enabled = display.online && !busy, onClick = { change(g.source,g.recipient,g.revision,"LEAVE") }) { Text("退出") }
                        }
                    }
                }
                Text("向对方共享我的营业", fontWeight = FontWeight.SemiBold)
                targets.forEach { t ->
                    val g = display.grants.firstOrNull { it.source == bookId && it.recipient == t.id }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.label, modifier = Modifier.weight(1f))
                        when (g?.state) {
                            "ACTIVE", "INVITED" -> TextButton(enabled = display.online && !busy,
                                onClick = { change(bookId,t.id,g.revision,"REVOKE") }) { Text(if (g.state == "ACTIVE") "撤销" else "取消邀请") }
                            else -> TextButton(enabled = display.online && !busy,
                                onClick = { change(bookId,t.id,g?.revision ?: 0L,"INVITE") }) { Text("邀请") }
                        }
                    }
                    if (g?.state == "ACTIVE" && display.editEnabled) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("允许对方修改我的营业", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Switch(checked = g.editAllowed, enabled = display.online && !busy, onCheckedChange = { allow ->
                            perform {
                                withContext(Dispatchers.IO) { client.consent(g,allow) }
                                display = withContext(Dispatchers.IO) { client.refresh(selectedDay) }
                            }
                        })
                    }
                }
                Text(if(display.historyEnabled) "仅同步已授权营业日期；单向授权，不自动反向共享。" else "仅同步当天；单向授权，不自动反向共享。", style = MaterialTheme.typography.labelSmall)
            } },
            confirmButton = { TextButton(enabled = !busy, onClick = { manage = false }) { Text("关闭") } })
        }
        val hasRecords = (selectedDay==Policy.today() || (display.historyEnabled && selectedDay<Policy.today())) &&
            (display.serverDay.isBlank() || selectedDay<=display.serverDay) &&
            display.snapshots.any { it.rows.isNotEmpty() }
        SharedBusinessSection(hasRecords, render)
    }
}

private val SharedBlue = Color(0xFF2468A5)
private fun sharedMoney(value: BigDecimal): String =
    "¥" + if (value.stripTrailingZeros().scale() <= 0) value.setScale(0).toPlainString() else value.setScale(2).toPlainString()
private fun sharedDisplayMoney(details: JSONObject, key: String): String =
    if (!details.has(key) || details.isNull(key)) "—" else
        runCatching { sharedMoney(Policy.amount(details.getString(key))) }.getOrDefault("—")

/** Same compact header / amount / channel hierarchy as the local business card.
 *  The separate type deliberately cannot be passed to local business editing or settlement. */
@Composable
private fun SharedBusinessRecordCard(sale: Sale, source: String, canEdit: Boolean, stale: Boolean,
    editing: Boolean,nightOnly:Boolean, onOpen: () -> Unit) {
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = if (editing) Color(0xFFE1EEFC) else Color(0xFFF1F6FC))) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(sale.place, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold,
                    color = Color(0xFF202124), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("营业额 ${sharedMoney(sale.amount)}", color = SharedBlue, fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(color = Color(0xFFDCEBFA), shape = RoundedCornerShape(4.dp)) {
                    Text("共享", color = SharedBlue, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall)
                }
                Text("来源：$source", modifier = Modifier.weight(1f), color = Color(0xFF40566A),
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (editing) "正在编辑" else if (stale) "待同步" else if (canEdit && nightOnly) "可登记凌晨" else if (canEdit) "可修改" else "仅查看", color = SharedBlue,
                    style = MaterialTheme.typography.labelSmall)
            }
            Text("微信 ${sharedDisplayMoney(sale.details, "wechat_income")}   支付宝 ${sharedDisplayMoney(sale.details, "alipay_income")}   现金 ${sharedDisplayMoney(sale.details, "cash_income")}",
                style = MaterialTheme.typography.bodySmall, color = Color.DarkGray, maxLines = 2)
            val start = sale.details.optString("actual_start_time").takeIf { it.isNotBlank() }
            val end = sale.details.optString("actual_end_time").takeIf { it.isNotBlank() }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("开销 ${sharedDisplayMoney(sale.details, "expense")}" +
                    if (start != null && end != null) "   ·   $start–$end" else "",
                    modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = Color.DarkGray)
                Text("›", color = SharedBlue, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
