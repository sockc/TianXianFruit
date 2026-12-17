package com.tianxian.fruit.ui

import android.content.Context
import android.util.AtomicFile
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.tianxian.fruit.sync.CloudApiException
import com.tianxian.fruit.sync.CloudSession
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.LedgerBook
import com.tianxian.fruit.sync.SharedBusinessResetPolicy as Policy
import com.tianxian.fruit.sync.SharedBusinessBilateralClient as Bilateral
import com.tianxian.fruit.sync.SharedBusinessVisibilityPolicy as Visibility
import com.tianxian.fruit.sync.VisibilityIntent
import com.tianxian.fruit.sync.SharedBusinessHistoryDelta
import com.tianxian.fruit.sync.SharedBusinessCachePolicyV129 as CachePolicy
import com.tianxian.fruit.sync.SharedBusinessMappingV108 as Mapping
import com.tianxian.fruit.sync.SharedBusinessReferenceV109 as Reference
import com.tianxian.fruit.sync.SharedBusinessVisibilityQueuePolicy as QueuePolicy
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
    val editAllowed: Boolean, val editRevision: Long, val periods:List<Visibility.Period>,
    val savedEditAllowed:Boolean?=null,val savedEditRevision:Long?=null)
private data class Target(val id: String, val label: String)
private data class BusinessInvitationPrompt(val source:String,val recipient:String,val peerName:String,
    val sending:Boolean,val expectedRevision:Long,val options:Bilateral.Options?) {
    val legacy:Boolean get()=options==null || (!sending && options.offer==null)
}

private data class NightOption(val grant:Grant,val day:String,val record:String,val version:Long,val place:String)
private data class Sale(val id: String, val place: String, val amount: BigDecimal, val details: JSONObject)
private data class Snapshot(val source: String, val label: String, val day: String,
    val revision: Long, val rows: List<Sale>, val omitted: Int, val raw: JSONObject)
private data class Display(val available: Boolean = false, val online: Boolean = false,
    val grants: List<Grant> = emptyList(), val snapshots: List<Snapshot> = emptyList(),
    val stale: Boolean = false, val editEnabled: Boolean = false, val serverDay: String = "",
    val issue: String = "", val nightEnabled:Boolean=false, val historyEnabled:Boolean=false,
    val visibilityEnabled:Boolean=false, val ownVisibility:Visibility.OwnState?=null,
    val visibilityIntents:List<VisibilityIntent> = emptyList(),val visibilityQueueError:String="",
    val initialVisibilityEnabled:Boolean=false, val referenceMappingEnabled:Boolean=false,
    val referenceMappings:Map<String,Mapping.State> = emptyMap(),
    val referenceReport:Reference.Report?=null, val referenceIssue:String="",val referenceAutoBlock:String="")

private fun referenceItem(s:Snapshot,sale:Sale)=Reference.Item(
    Reference.Key(s.source,sale.id),s.revision,sale.details.getLong("row_version"),sale.amount)
private fun Display.referenceItems()=snapshots.flatMap { s -> s.rows.map { referenceItem(s,it) } }
private fun Display.referenceStatus(item:Reference.Item):Reference.Status? =
    if(!online || stale) null else referenceReport?.rows?.get(item.key)?.takeIf { it.item==item }

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
private fun grant(o: JSONObject): Grant {
    val expiresAt=if(o.has("expires_at") && !o.isNull("expires_at")) o.getString("expires_at") else null
    val state=Bilateral.effectiveGrantState(o.getString("state"),expiresAt)
    val isActive=state=="ACTIVE"
    val saved=if(!isActive && o.has("saved_edit_allowed") && o.has("saved_edit_revision")) {
        val allowed=o.get("saved_edit_allowed")
        val revision=o.get("saved_edit_revision")
        require(allowed is Boolean && revision is Number && revision.toLong()>=0L &&
            revision.toDouble()==revision.toLong().toDouble())
        allowed to revision.toLong()
    } else null
    require(isActive || (o.has("saved_edit_allowed")==o.has("saved_edit_revision")))
    return Grant(Policy.uuid(o.getString("source_book_id")),
        Policy.uuid(o.getString("recipient_book_id")), o.optString("source_account_name", o.getString("source_name")),
        o.optString("recipient_account_name", o.getString("recipient_name")), state,
        o.getLong("revision").also { require(it > 0) },
        isActive && o.optBoolean("edit_allowed", false),
        if(isActive) o.optLong("edit_revision", 0L) else 0L,
        if(isActive) Visibility.periods(o) else emptyList(),saved?.first,saved?.second)
}
private data class GrantCache(val grants:List<Grant>,val serverDay:String,val history:Boolean)
private fun checkedGrantCache(raw:JSONObject,book:String):GrantCache {
    val grants=raw.getJSONArray("grants").objects().map(::grant)
    require(grants.all { it.source==book || it.recipient==book })
    require(grants.map { it.source to it.recipient }.distinct().size==grants.size)
    val day=Policy.day(raw.getString("business_day"))
    require(!raw.has("day_clock") || raw.getString("day_clock")=="0500")
    return GrantCache(grants,day,raw.optString("day_clock")=="0500" &&
        raw.optBoolean("history_enabled",false) && raw.optBoolean("visibility_enabled",false))
}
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
private class SnapshotCache(context: Context, identity: String, private val book: String) {
    val lock = ResetCacheLocks.locks.getOrPut(identity) { Any() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    private val dir = File(context.noBackupFilesDir, "shared-business-v107-visibility/$hash")
    // Never import old unfiltered RC3 caches into the opt-in history protocol.
    private fun file(source: String, day: String) =
        AtomicFile(File(dir, Policy.uuid(source) + "_" + Policy.day(day) + ".json"))
    private fun files() = dir.listFiles()?.filter { it.name.endsWith(".json") } ?: emptyList()
    private fun read(f: File): Snapshot? = runCatching {
        val raw = JSONObject(AtomicFile(f).readFully().toString(Charsets.UTF_8))
        snapshot(raw, book, raw.getString("source_book_id"), raw.getString("business_day"), raw.getLong("grant_revision"))
    }.getOrNull()
    fun list(day: String) = files().filter { it.name.endsWith("_$day.json") }.mapNotNull(::read)
    fun removeDay(source:String,day:String) { file(source,day).delete() }
    fun needsRefresh(source:String,day:String,revision:Long):Boolean {
        val cached=list(day).firstOrNull { it.source==source && it.revision==revision } ?: return true
        return !snapshotFresh(cached,600)
    }
    fun pruneDates(allowed:(Snapshot)->Boolean) {
        files().forEach { f -> val s=read(f); if(s==null || !allowed(s)) AtomicFile(f).delete() }
    }
    fun store(s: Snapshot) {
        check(dir.exists() || dir.mkdirs())
        val f = file(s.source, s.day)
        val stream = f.startWrite()
        try { stream.write(s.raw.toString().toByteArray(Charsets.UTF_8)); f.finishWrite(stream) }
        catch (e: Exception) { f.failWrite(stream); throw e }
    }
    private fun ownFile(day:String)=AtomicFile(File(dir,"own/${Policy.day(day)}.json"))
    fun storeOwn(day:String,raw:JSONObject,initialEnabled:Boolean) {
        // Confirmed response only. Keep this namespace separate from received sales.
        Visibility.ownState(raw,book,day)
        val f=ownFile(day);val parent=requireNotNull(f.baseFile.parentFile)
        check(parent.exists() || parent.mkdirs())
        val payload=JSONObject().put("verified_at",java.time.Instant.now().toString()).put("state",raw)
            .put("initial_visibility_push_enabled",initialEnabled)
        val stream=f.startWrite()
        try { stream.write(payload.toString().toByteArray(Charsets.UTF_8));f.finishWrite(stream) }
        catch(e:Exception) { f.failWrite(stream);throw e }
    }
    fun cachedOwn(day:String):Visibility.OwnState? = runCatching {
        val payload=JSONObject(ownFile(day).readFully().toString(Charsets.UTF_8))
        val age=java.time.Duration.between(java.time.Instant.parse(payload.getString("verified_at")),java.time.Instant.now()).seconds
        require(age in 0L..900L)
        Visibility.ownState(payload.getJSONObject("state"),book,day)
    }.getOrNull()
    fun cachedInitialCapability(day:String):Boolean = runCatching {
        val payload=JSONObject(ownFile(day).readFully().toString(Charsets.UTF_8))
        val age=java.time.Duration.between(java.time.Instant.parse(payload.getString("verified_at")),java.time.Instant.now()).seconds
        age in 0L..900L && payload.optBoolean("initial_visibility_push_enabled",false)
    }.getOrDefault(false)
    // Last successful authoritative grant response, separate from sale files.
    // Write before pruning so a crash cannot resurrect a revoked source.
    private fun grantsFile()=AtomicFile(File(dir,"authorization/grants.json"))
    fun storeGrants(raw:JSONObject) {
        require(checkedGrantCache(raw,book).history)
        val f=grantsFile()
        val parent=requireNotNull(f.baseFile.parentFile)
        check(parent.exists() || parent.mkdirs())
        val payload=raw.toString().toByteArray(Charsets.UTF_8)
        if(runCatching { f.readFully().contentEquals(payload) }.getOrDefault(false))return
        val stream=f.startWrite()
        try { stream.write(payload);f.finishWrite(stream) }
        catch(e:Exception) { f.failWrite(stream);throw e }
    }
    fun cachedGrants():GrantCache? {
        val f=grantsFile()
        if(!f.baseFile.exists() && !File(f.baseFile.path+".bak").exists())return null
        return checkedGrantCache(JSONObject(f.readFully().toString(Charsets.UTF_8)),book)
    }
    private fun evidenceFile(day:String)=AtomicFile(File(dir,"reference-evidence/${Policy.day(day)}.json"))
    fun storeEvidence(day:String,report:Reference.Report?) {
        val f=evidenceFile(day)
        val rows=report?.rows?.values.orEmpty().mapNotNull(Reference::encodeEvidence)
        val payload=JSONObject().put("protocol",1).put("recipient",book).put("day",day)
            .put("rows",JSONArray().apply { rows.forEach { put(it) } }).toString().toByteArray(Charsets.UTF_8)
        val parent=requireNotNull(f.baseFile.parentFile)
        try {
            check(parent.exists() || parent.mkdirs())
            if(runCatching { f.readFully().contentEquals(payload) }.getOrDefault(false))return
            val stream=f.startWrite()
            try { stream.write(payload);f.finishWrite(stream) }
            catch(e:Exception) { f.failWrite(stream);throw e }
        } catch(e:Exception) {
            // A newer authoritative result must never leave an older positive proof.
            f.delete()
        }
    }
    fun evidence(day:String,items:List<Reference.Item>):Map<Reference.Key,Reference.Receipt> = runCatching {
        val raw=JSONObject(evidenceFile(day).readFully().toString(Charsets.UTF_8))
        require(raw.getInt("protocol")==1 && raw.getString("recipient")==book && raw.getString("day")==day)
        val rows=raw.getJSONArray("rows").objects()
        val grouped=rows.groupBy { Reference.Key(it.getString("source"),it.getString("record_sync_id")) }
        items.mapNotNull { item ->
            grouped[item.key]?.singleOrNull()?.let { Reference.decodeEvidence(it,item,day) }?.let { item.key to it }
        }.toMap()
    }.getOrDefault(emptyMap())
    fun removeOwn(day:String) { ownFile(day).delete() }
    fun clear() { dir.deleteRecursively() }
    fun prune(active: Map<String, Long>) {
        files().forEach { f ->
            val s = read(f)
            if (s == null || !Policy.canDisplay(s.revision, active[s.source])) AtomicFile(f).delete()
        }
    }
    fun removeSource(source: String) {
        // Persist a negative scope before deleting files after explicit revoke/deny.
        // A stale grant list must not resurrect an incoming relationship on restart.
        try {
            val f=grantsFile()
            if(cachedGrants()!=null) {
                val raw=JSONObject(f.readFully().toString(Charsets.UTF_8))
                val kept=raw.getJSONArray("grants").objects().filterNot {
                    it.getString("source_book_id")==source && it.getString("recipient_book_id")==book
                }
                raw.put("grants",JSONArray().apply { kept.forEach { put(it) } })
                storeGrants(raw)
            }
        } catch(e:Exception) { clear();return }
        files().filter { it.name.startsWith(Policy.uuid(source) + "_") }.forEach { AtomicFile(it).delete() }
    }
}

private fun snapshotFresh(s:Snapshot,maxAge:Long):Boolean = runCatching {
    val age=java.time.Duration.between(java.time.Instant.parse(s.raw.getString("snapshot_at")),java.time.Instant.now()).seconds
    age in 0L..maxAge
}.getOrDefault(false)

private class ResetClient(private val cloud: CloudSyncManager, private val session: CloudSession,
    private val book: String, private val cache: SnapshotCache, private val visibilityJournal:SharedBusinessVisibilityJournal,
    private val nativeAccess:Reference.NativeAccess) {
    private var lastOwn:Visibility.OwnState?=null
    private var prefetchCursor=0
    private var deltaEnabled=false
    private var initialEnabled=false
    private var referenceUnavailableUntil=0L
    private var historyReferenceUnavailableUntil=0L
    private var clock0500 = false // set only after server acknowledges the requested protocol
    private fun get(path: String) = cloud.sharedBusinessResetRequest(session, "GET", path)
    private fun mappings(g:Grant,day:String):Mapping.State {
        require(g.recipient==book && g.state=="ACTIVE")
        return Mapping.parse(get("/reference-mappings?source=${g.source}&recipient=$book&day=$day&grant_revision=${g.revision}"),
            g.source,book,day,g.revision)
    }
    fun saveMapping(g:Grant,state:Mapping.State,row:Mapping.Row,target:Mapping.Target):Mapping.State = synchronized(cache.lock) {
        require(stillSignedIn() && g.recipient==book && g.state=="ACTIVE" &&
            state.source==g.source && state.recipient==book && state.grant==g.revision)
        val raw=cloud.sharedBusinessResetRequest(session,"POST","/reference-mappings",Mapping.change(state,row,target))
        Mapping.parse(raw,g.source,book,state.day,g.revision)
    }
    private fun readReferences(day:String,items:List<Reference.Item>):Reference.Report? {
        if(items.isEmpty()) return null
        require(day==BusinessDayClock.currentDay() && stillSignedIn())
        val reports=items.chunked(100).map { batch ->
            val body=Reference.request(book,day,cloud.sharedBusinessResetDeviceId(session),batch)
            Reference.parse(cloud.sharedBusinessResetRequest(session,"POST","/reference-status",body),book,day,batch)
        }
        require(stillSignedIn() && reports.all { it.manual==reports.first().manual && it.auto==reports.first().auto && it.cancel==reports.first().cancel })
        return Reference.Report(reports.first().manual,reports.first().auto,reports.flatMap { it.rows.entries }.associate { it.key to it.value },reports.first().cancel)
    }
    private fun readHistoryReferences(day:String,items:List<Reference.Item>):Reference.Report? {
        if(items.isEmpty())return null
        require(day<BusinessDayClock.currentDay() && stillSignedIn())
        val reports=items.chunked(100).map { batch ->
            val body=Reference.request(book,day,cloud.sharedBusinessResetDeviceId(session),batch)
            Reference.parse(cloud.sharedBusinessResetRequest(session,"POST","/reference-history-status",body),book,day,batch)
        }
        // Historical endpoint is evidence only; reject any advertised write capability.
        require(stillSignedIn() && reports.all { !it.manual && !it.auto && !it.cancel &&
            it.rows.values.all { row -> row.state in setOf("SERVER_COMMITTED","HELD") } })
        return Reference.Report(false,false,reports.flatMap { it.rows.entries }.associate { it.key to it.value })
    }
    fun manualReferences(day:String,items:List<Reference.Item>):List<Reference.Status> = synchronized(cache.lock) {
        require(stillSignedIn() && day==BusinessDayClock.currentDay())
        // Recheck exact selected identities and versions immediately before each request.
        // Do not retry with new versions, cached amounts or a changed account.
        items.chunked(100).flatMap { batch ->
            val fresh=requireNotNull(readReferences(day,batch))
            require(fresh.manual && fresh.rows.values.all { it.state in setOf("READY","SERVER_COMMITTED") })
            val body=Reference.request(book,day,cloud.sharedBusinessResetDeviceId(session),batch)
            Reference.parseManual(nativeAccess.submit(body),book,day,batch).values.toList()
        }
    }
    fun cancelReference(day:String,item:Reference.Item,receipt:Reference.Receipt):Reference.Cancellation = synchronized(cache.lock) {
        require(stillSignedIn() && day==BusinessDayClock.currentDay())
        val fresh=requireNotNull(readReferences(day,listOf(item)))
        val row=fresh.rows.getValue(item.key)
        require(fresh.cancel && row.state=="SERVER_COMMITTED" && row.receipt==receipt &&
            nativeAccess.confirmed(day,receipt)) {"计入凭据已变化，请刷新后核对"}
        val body=Reference.cancelRequest(book,day,cloud.sharedBusinessResetDeviceId(session),item,receipt)
        Reference.parseCancel(nativeAccess.cancel(body),book,day,item,receipt)
    }
    fun confirmCancelledNative(day:String,report:Reference.Report?,retry:Boolean=false):Set<Reference.Key> = synchronized(cache.lock) {
        if(!stillSignedIn() || day!=BusinessDayClock.currentDay() || report==null)return@synchronized emptySet()
        val confirmed=linkedSetOf<Reference.Key>()
        var needsSync=false
        report.rows.forEach { (key,row) ->
            val proof=row.cancellation ?: return@forEach
            val signature=Triple(proof.target,proof.version,"CANCELLED")
            if(nativeAccess.cancelled(day,proof))confirmed.add(key)
            else if(retry || signature !in scheduledProofs) {
                if(scheduledProofs.size>=256)scheduledProofs.clear()
                scheduledProofs.add(signature);needsSync=true
            }
        }
        if(needsSync && stillSignedIn())nativeAccess.scheduleReadback()
        if(stillSignedIn())confirmed else emptySet()
    }
    private val scheduledProofs=linkedSetOf<Triple<String,Long,String>>()
    private var previousFreshSources:List<String>?=null
    private var lastWakeupKey:List<String>?=null
    private var lastWakeupMs=0L
    private fun wakeForSourceChanges(day:String,rows:List<Snapshot>,report:Reference.Report?) {
        if(!stillSignedIn() || day!=BusinessDayClock.currentDay())return
        val signature=rows.flatMap { snap -> listOf(snap.source+":"+snap.revision)+
            snap.rows.map { sale -> snap.source+":"+sale.id+":"+sale.details.getLong("row_version") } }.sorted()
        val changed=previousFreshSources?.let { it!=signature }==true
        previousFreshSources=signature
        val actionable=report?.rows?.values.orEmpty().filter {
            (report?.auto==true && it.state=="READY" && it.cancellation==null) ||
                (it.state=="HELD" && it.reason=="REFERENCE_REFRESH_REQUIRED")
        }.map { it.item.key.source+":"+it.item.key.record+":"+it.item.version+":"+it.item.grant+":"+it.state }.sorted()
        if(!changed && actionable.isEmpty())return
        val key=signature+actionable
        val now=android.os.SystemClock.elapsedRealtime()
        if(key==lastWakeupKey && now-lastWakeupMs<60_000L)return
        lastWakeupKey=key;lastWakeupMs=now
        nativeAccess.scheduleReadback()
    }
    fun confirmNative(day:String,report:Reference.Report?,retry:Boolean=false):Set<Reference.Key> = synchronized(cache.lock) {
        if(!stillSignedIn() || day!=BusinessDayClock.currentDay() || report==null) return@synchronized emptySet()
        val confirmed=linkedSetOf<Reference.Key>()
        var needsSync=false
        report.rows.forEach { (key,status) ->
            val receipt=status.receipt
            if(status.state=="SERVER_COMMITTED" && receipt!=null && receipt.native!=null) {
                val proof=Triple(receipt.target,receipt.version,receipt.hash)
                if(nativeAccess.confirmed(day,receipt)) {
                    confirmed.add(key)
                } else if(retry || proof !in scheduledProofs) {
                    needsSync=true
                    if(scheduledProofs.size>=256)scheduledProofs.clear()
                    scheduledProofs.add(proof)
                }
            }
        }
        if(needsSync && stillSignedIn())nativeAccess.scheduleReadback()
        if(stillSignedIn())confirmed else emptySet()
    }
    fun confirmCachedNative(day:String,items:List<Reference.Item>):Set<Reference.Key> = synchronized(cache.lock) {
        if(!stillSignedIn() || items.isEmpty())return@synchronized emptySet()
        val confirmed=cache.evidence(day,items).filterValues { nativeAccess.cachedConfirmed(day,it) }.keys
        if(stillSignedIn())confirmed else emptySet()
    }
    private fun denied(e: Exception) = e is CloudApiException && e.statusCode in setOf(401, 403, 404)
    private fun stillSignedIn() = cloud.session()?.let {
        sharedBusinessSessionKey(it) != null && sharedBusinessSessionKey(it) == sharedBusinessSessionKey(session)
    } == true
    fun cached(day: String): Display = synchronized(cache.lock) {
        if (!stillSignedIn()) return@synchronized Display()
        // Cache age schedules revalidation; it never expires received display data.
        // Existing V107 cache files were already validated before being stored.
        // Once a grant snapshot exists, its exact revision and date scope are mandatory.
        val authorization=try { cache.cachedGrants() }
            catch(e:Exception) { return@synchronized Display(issue="共享授权缓存需联网核对",stale=true) }
        val active=authorization?.grants?.filter { it.recipient==book && it.state=="ACTIVE" }?.associateBy { it.source }
        val visible=cache.list(day).filter { s ->
            CachePolicy.visible(stillSignedIn(),s.day,s.revision,authorization?.serverDay,
                active?.get(s.source)?.let { g -> CachePolicy.Scope(authorization?.history==true,g.revision,g.periods) },
                manifestExists=authorization!=null)
        }.map { s -> s.copy(label=active?.get(s.source)?.sourceName ?: s.label) }
        // Own visibility has a separate write-admission lease; do not relax it here.
        val own=cache.cachedOwn(day).takeIf { cloud.session()?.let(::sharedBusinessSessionUnexpired)==true }
        if(!stillSignedIn())return@synchronized Display()
        queueStatus(Display(available=visible.isNotEmpty() || own!=null || authorization!=null,
            grants=authorization?.grants.orEmpty(),snapshots=visible,stale=true,
            serverDay=authorization?.serverDay.orEmpty(),historyEnabled=authorization?.history==true || visible.isNotEmpty(),
            ownVisibility=own,visibilityEnabled=own!=null,initialVisibilityEnabled=own!=null && cache.cachedInitialCapability(day)))
    }
    fun queue(intent:VisibilityIntent)=synchronized(cache.lock) {
        require(stillSignedIn() && intent.book==book)
        visibilityJournal.add(intent)
    }
    fun discardFailedVisibility()=synchronized(cache.lock) { require(stillSignedIn()); visibilityJournal.discardFailed() }
    fun queueStatus(display:Display):Display = try {
        if(!stillSignedIn()) Display() else display.copy(visibilityIntents=visibilityJournal.read(),visibilityQueueError="")
    } catch(e:Exception) { display.copy(visibilityIntents=emptyList(),visibilityQueueError="共享开关待同步日志无法读取，禁止新操作") }
    private fun readOwn(day:String):Visibility.OwnState {
        val raw=get("/visibility?book=$book&day=$day")
        val state=Visibility.ownState(raw,book,day)
        if(!stillSignedIn()) { cache.clear();throw CloudApiException(401,"账号已切换") }
        runCatching { cache.storeOwn(day,raw,initialEnabled) }
        return state
    }
    private fun fetchHistory(g:Grant,day:String):Snapshot {
        if(!deltaEnabled) return snapshot(get("/history-snapshot?source=${g.source}&recipient=$book&day=$day&grant_revision=${g.revision}"),book,g.source,day,g.revision)
        val base=cache.list(day).firstOrNull { it.source==g.source && it.revision==g.revision }?.raw
        val known=runCatching { SharedBusinessHistoryDelta.known(base) }.getOrNull()
        val usableBase=if(known==null) null else base
        val request=JSONObject().put("source",g.source).put("recipient",book).put("day",day)
            .put("grant_revision",g.revision).put("known",known ?: JSONArray())
        val delta=cloud.sharedBusinessResetRequest(session,"POST","/history-delta",request)
        val full=SharedBusinessHistoryDelta.apply(usableBase,delta)
        return snapshot(full,book,g.source,day,g.revision)
    }
    private fun flushVisibility() {
        val intents=try { visibilityJournal.read() } catch(e:Exception) { return }
        for(intent in intents.filter { it.error.isEmpty() }) {
            if(!stillSignedIn()) return
            try {
                val state=readOwn(intent.day)
                when(QueuePolicy.decide(intent,state)) {
                    QueuePolicy.Decision.CONFIRMED -> visibilityJournal.finish(intent)
                    QueuePolicy.Decision.CONFLICT -> visibilityJournal.finish(intent,"共享状态或营业日期已变化，请核对后重新设置")
                    QueuePolicy.Decision.SEND -> {
                        if(intent.record==null) setDefault(state,intent.enabled)
                        else setRecord(state,state.records.single { it.recordId==intent.record },intent.enabled)
                        val confirmed=readOwn(intent.day)
                        if(QueuePolicy.decide(intent,confirmed)==QueuePolicy.Decision.CONFIRMED) visibilityJournal.finish(intent)
                        else visibilityJournal.finish(intent,"服务器共享状态未确认，请核对后重新设置")
                    }
                }
            } catch(e:CloudApiException) {
                if(e.statusCode==401 || e.statusCode==403 || e.statusCode==503) return
                if(e.statusCode in setOf(404,409,422)) visibilityJournal.finish(intent,"共享操作未确认，请刷新实际状态后重新设置")
            } catch(e:Exception) {
                // Network/unknown outcome: retain the original intent; never rebase the revision.
                continue
            }
        }
    }
    fun refresh(day: String): Display = synchronized(cache.lock) { queueStatus(refreshLocked(day)) }
    /** One authorized day/source per cycle, after the visible page is refreshed. */
    fun prefetchOne(display:Display,selectedDay:String)=synchronized(cache.lock) {
        if(!display.historyEnabled || !display.online || display.stale || !stillSignedIn()) return@synchronized
        val today=java.time.LocalDate.parse(display.serverDay)
        val candidates=(0L..6L).map { today.minusDays(it).toString() }
            .filter { it!=selectedDay }.flatMap { day ->
                display.grants.filter { it.recipient==book && Visibility.mayPull(day,display.serverDay,it.state=="ACTIVE",it.periods) }
                    .map { it to day }
            }
        if(candidates.isEmpty()) return@synchronized
        val ordered=candidates.indices.map { candidates[(prefetchCursor+it)%candidates.size] }
        val next=ordered.firstOrNull { (g,d)->cache.needsRefresh(g.source,d,g.revision) } ?: return@synchronized
        prefetchCursor=(candidates.indexOf(next)+1)%candidates.size
        val (g,day)=next
        try {
            val s=fetchHistory(g,day)
            if(stillSignedIn()) cache.store(s) else cache.clear()
        } catch(e:CloudApiException) {
            when(CachePolicy.readFailure(e.statusCode)) {
                CachePolicy.ReadFailure.CLEAR_ACCOUNT -> cache.clear()
                CachePolicy.ReadFailure.REMOVE_SOURCE -> cache.removeSource(g.source)
                CachePolicy.ReadFailure.REMOVE_DAY -> cache.removeDay(g.source,day)
                CachePolicy.ReadFailure.KEEP_READ_ONLY -> Unit
            }
        } catch(e:Exception) {
            // Prefetch never interrupts business recording or replaces an intact cache on network failure.
        }
    }
    private fun refreshLocked(day: String): Display {
        if (!stillSignedIn()) return Display(issue = "账号已切换，请重新进入营业表")
        val response = try { get("/grants?book=$book&day_clock=0500") }
        catch (e: Exception) {
            if (CachePolicy.readFailure((e as? CloudApiException)?.statusCode,grantEndpoint=true)==CachePolicy.ReadFailure.CLEAR_ACCOUNT || !stillSignedIn()) { cache.clear();lastOwn=null; return Display(issue = if (e is CloudApiException && e.statusCode == 404) "服务器共享营业未开启或账本未授权" else "账号或账本权限异常") }
            return cached(day).copy(issue = "网络异常，请重试")
        }
        val grants: List<Grant>
        val serverDay: String
        try {
            val verified=checkedGrantCache(response,book)
            grants=verified.grants
            serverDay=verified.serverDay
            clock0500 = response.optString("day_clock") == "0500"
        } catch (e: Exception) {
            lastOwn=null
            return cached(day).copy(issue="服务器共享响应异常，保留上次核对记录")
        }
        val active = grants.filter { it.recipient == book && it.state == "ACTIVE" }.associateBy { it.source }
        val history = clock0500 && response.optBoolean("history_enabled",false) && response.optBoolean("visibility_enabled",false)
        deltaEnabled=history && response.optBoolean("history_delta_enabled",false)
        initialEnabled=history && response.optBoolean("initial_visibility_push_enabled",false)
        val current = Policy.shouldPull(day, serverDay) && day == BusinessDayClock.currentDay()
        fun authorized(g:Grant,d:String)=if(history) Visibility.mayPull(d,serverDay,g.state=="ACTIVE",g.periods) else current && d==day
        if(!stillSignedIn()) { cache.clear();return Display() }
        if (!history) { cache.clear();lastOwn=null }
        else {
            // Persist confirmed scope first, then remove records outside that scope.
            // If durable authorization cannot be saved, fail closed rather than
            // retaining an obsolete manifest that could resurrect revoked data.
            try { cache.storeGrants(response) }
            catch(e:Exception) { cache.clear();lastOwn=null;return Display(issue="本机共享授权保存失败，请重试") }
            cache.prune(active.mapValues { it.value.revision })
            cache.pruneDates { s -> active[s.source]?.let { authorized(it,s.day) } == true }
        }
        var stale=false
        val rows=mutableListOf<Snapshot>()
        for (g in active.values.filter { authorized(it,day) }) {
            try {
                val s=if(history) fetchHistory(g,day)
                    else snapshot(get("/today?source=${g.source}&recipient=$book" + if(clock0500) "&day_clock=0500" else ""),book,g.source,day,g.revision)
                if(!stillSignedIn()) { cache.clear();return Display() }
                if(history) cache.store(s)
                rows.add(s.copy(label=g.sourceName))
            } catch(e:Exception) {
                when(CachePolicy.readFailure((e as? CloudApiException)?.statusCode)) {
                    CachePolicy.ReadFailure.CLEAR_ACCOUNT -> {
                        cache.clear();lastOwn=null
                        return Display(issue="登录状态待核对")
                    }
                    CachePolicy.ReadFailure.REMOVE_SOURCE -> cache.removeSource(g.source)
                    CachePolicy.ReadFailure.REMOVE_DAY -> cache.removeDay(g.source,day)
                    CachePolicy.ReadFailure.KEEP_READ_ONLY -> if(history) {
                        rows.addAll(cached(day).snapshots.filter { it.source==g.source && it.revision==g.revision }.map { it.copy(label=g.sourceName) })
                    }
                }
                stale=true
            }
        }
        if(!stillSignedIn()) { cache.clear();return Display() }
        if(history) flushVisibility()
        if(!stillSignedIn()) { cache.clear();lastOwn=null;return Display() }
        val own=if(history && day<=serverDay) try { readOwn(day).also { lastOwn=it } }
            catch(e:Exception) { stale=true;lastOwn=null
                if(denied(e) || (e is CloudApiException && e.statusCode in setOf(409,422))) cache.removeOwn(day)
                null
            } else null
        val mappingEnabled=history && response.optBoolean("reference_mapping_enabled",false)
        // Use the existing refresh cycle; no independent polling or cache-based financial operation.
        val mappingStates=mutableMapOf<String,Mapping.State>()
        if(mappingEnabled && current) for(g in active.values.filter { authorized(it,serverDay) }) {
            try { mappingStates[g.source]=mappings(g,serverDay) }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { /* Unknown is not complete; management shows a retryable status. */ }
        }
        if(!stillSignedIn()) { cache.clear();lastOwn=null;return Display() }
        var referenceIssue=""
        val references=if(mappingEnabled && current && !stale && rows.any { it.rows.isNotEmpty() }) {
            if(android.os.SystemClock.elapsedRealtime()<referenceUnavailableUntil) {
                referenceIssue="当前服务器尚未开放手动计入及逐笔核对"
                null
            } else try { readReferences(day,rows.flatMap { snap -> snap.rows.map { referenceItem(snap,it) } }) }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                referenceIssue=if(e is CloudApiException && e.statusCode in setOf(404,405))
                    "当前服务器尚未开放手动计入及逐笔核对".also {
                        referenceUnavailableUntil=android.os.SystemClock.elapsedRealtime()+600_000L
                    }
                    else "计入状态未确认，请联网刷新核对"
                null
            }
        } else null
        if(!stillSignedIn()) { cache.clear();lastOwn=null;return Display() }
        // V110 historical proof is optional on V109; keep verified local evidence
        // for previously confirmed sales when the endpoint is unavailable.
        val historyReferences=if(history && mappingEnabled && !current && day<serverDay && !stale &&
            rows.any { it.rows.isNotEmpty() } && android.os.SystemClock.elapsedRealtime()>=historyReferenceUnavailableUntil) {
            try {
                readHistoryReferences(day,rows.flatMap { snap -> snap.rows.map { referenceItem(snap,it) } })
                    ?.also { cache.storeEvidence(day,it) }
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                if(e is CloudApiException && e.statusCode in setOf(404,405))
                    historyReferenceUnavailableUntil=android.os.SystemClock.elapsedRealtime()+600_000L
                else if(e is CloudApiException && e.statusCode in setOf(401,403,409,422)) cache.storeEvidence(day,null)
                null
            }
        } else null
        if(!stillSignedIn()) { cache.clear();lastOwn=null;return Display() }
        if(mappingEnabled && current && !stale && (references!=null || rows.all { it.rows.isEmpty() })) {
            // Only a complete live status refresh may replace the daily evidence.
            cache.storeEvidence(day,references)
            wakeForSourceChanges(day,rows,references)
        }
        val issue=if(current || history) "" else if(!clock0500) "服务器尚未支持凌晨5点营业日，暂不能核对共享营业" else "共享历史暂未开放"
        return Display(true,true,grants,rows,stale,response.optBoolean("edit_enabled",false),serverDay,issue=issue,
            nightEnabled=response.optBoolean("overnight_previous_day_enabled",false),historyEnabled=history,
            visibilityEnabled=history,ownVisibility=own,initialVisibilityEnabled=initialEnabled && own!=null,
            referenceMappingEnabled=mappingEnabled,referenceMappings=mappingStates,referenceReport=references ?: historyReferences,referenceIssue=referenceIssue,
            referenceAutoBlock=if(current && references!=null)nativeAccess.automaticBlock() else "")
    }
    fun setDefault(state:Visibility.OwnState,enabled:Boolean)=synchronized(cache.lock) {
        require(state.book==book)
        cloud.sharedBusinessResetRequest(session,"POST","/visibility-default",JSONObject()
            .put("book",book).put("enabled",enabled).put("expected_revision",state.defaultRevision))
    }
    fun setRecord(state:Visibility.OwnState,row:Visibility.RecordState,enabled:Boolean)=synchronized(cache.lock) {
        require(state.book==book && state.records.any { it==row })
        cloud.sharedBusinessResetRequest(session,"POST","/visibility-record",JSONObject()
            .put("book",book).put("day",state.day).put("original_record_id",row.recordId)
            .put("enabled",enabled).put("expected_revision",row.revision))
    }
    fun consent(g: Grant, allow: Boolean) = synchronized(cache.lock) {
        require(g.source == book && (g.state == "ACTIVE" ||
            (!allow && g.state in setOf("PAUSED","EXPIRED") && g.savedEditAllowed==true &&
                (g.savedEditRevision ?: 0L)>0L)))
        cloud.sharedBusinessResetRequest(session, "POST", "/edit-consent", JSONObject()
            .put("source", g.source).put("recipient", g.recipient).put("expected_revision", g.revision)
            .put("expected_edit_revision", if(g.state=="ACTIVE") g.editRevision else g.savedEditRevision)
            .put("allow_edit", allow))
    }
    private fun scopeRequest(g:Grant,day:String):JSONObject {
        require(g.recipient == book && g.editAllowed && g.editRevision > 0)
        return JSONObject().put("source",g.source).put("recipient",book)
            .put("grant_revision",g.revision).put("edit_revision",g.editRevision)
            .put("day",day).put("device_id",cloud.sharedBusinessResetDeviceId(session))
            .apply { if (clock0500) put("day_clock","0500") }
    }
    private fun previousDay(today:String)=java.time.LocalDate.parse(today).minusDays(1).toString()
    fun nightOptions(g:Grant,today:String):List<NightOption> = synchronized(cache.lock) {
        require(today==BusinessDayClock.currentDay() && today==Policy.today())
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
        require(day==BusinessDayClock.currentDay() && (clock0500 || day==Policy.today()))
        previewExact(g,day,sale.id,sale.details.getLong("row_version"),false)
    }
    fun nightPreview(option:NightOption):JSONObject = synchronized(cache.lock) {
        require(BusinessDayClock.currentDay()==Policy.today() && option.day==previousDay(Policy.today()))
        previewExact(option.grant,option.day,option.record,option.version,true)
    }
    private fun previewExact(g:Grant,day:String,id:String,version:Long,nightOnly:Boolean):JSONObject {
        val request=scopeRequest(g,day).put("original_record_id",id).put("row_version",version)
        val result=cloud.sharedBusinessResetRequest(session,"POST",if(nightOnly) "/overnight-preview" else "/edit-preview",request)
        require(result.optBoolean("overnight_only",false)==nightOnly)
        require(result.optString("day_clock")==request.optString("day_clock"))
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
        if (action == "LEAVE" || action == "DECLINE") cache.removeSource(source)
    }
}

internal data class SharedBusinessSection(val hasRecords: Boolean, val content: @Composable () -> Unit,
    val ownVisibility:Visibility.OwnState?=null, val visibilityEnabled:Boolean=false,
    val visibilityBusy:Boolean=false, val onRecordShare:(String,Boolean)->Boolean={_,_->false},
    val visibilityIntents:List<VisibilityIntent> = emptyList(),val initialVisibilityEnabled:Boolean=false,
    val visibilityOnline:Boolean=false,
    val onOpenManagement:(()->Unit)?=null,
    val managementEnabled:Boolean=false,
    val outgoingEditPermission:Boolean?=null,
    val invitationNotices:(@Composable ()->Unit)?=null,
    val invitationDialogs:@Composable ()->Unit={})

/** Owned by TianXianApp, not a tab composition or a process-global singleton.
 * Only one exact account/book/day is retained. No write journal is stored here. */
internal class SharedBusinessPageState {
    private data class ProofInputs(val nativeVersion:Int,val items:List<Reference.Item>,
        val report:Reference.Report?,val live:Boolean)
    private class Retained(val identity:String,val day:String) {
        val displayState=mutableStateOf(Display())
        var initialized=false
        var refreshedAt:Long?=null
        var proofInputs:ProofInputs?=null
        var confirmed:Set<Reference.Key> = emptySet()
    }
    private var retained:Retained?=null
    private fun entry(identity:String,day:String):Retained {
        return retained?.takeIf { it.identity==identity && it.day==day }
            ?: Retained(identity,day).also { retained=it }
    }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun section(cloud: CloudSyncManager, book: LedgerBook,
    selectedDay: String, gate: SharedBusinessInlineGate, nativeVersion:Int,
    nativeAccess:(CloudSession)->Reference.NativeAccess, onRequestEdit: (() -> Unit) -> Unit,
    purchaseManagement:@Composable ((Boolean)->Unit)->Unit,initialManagementTab:Int?=null,
    onManagementClosed:()->Unit={}): SharedBusinessSection {
    // Historical snapshots require the new explicit visibility protocol. Legacy stays today-only.
    val session = cloud.session() ?: run {
        retained=null
        return SharedBusinessSection(false, content = {})
    }
    if (book.permission != "OWNER" || book.cloudBookId.isBlank() || !book.cloudEnabled) {
        retained=null
        return SharedBusinessSection(false, content = {})
    }
    val bookId = runCatching { Policy.uuid(book.cloudBookId) }.getOrNull()
        ?: return SharedBusinessSection(false, content = { SharedBusinessUnavailable("云端账本身份异常") })
    if (runCatching { Policy.day(selectedDay) }.isFailure) return SharedBusinessSection(false, content = { SharedBusinessUnavailable("营业日期异常") })
    val context = LocalContext.current
    val owner = context as? LifecycleOwner
    val identity = (sharedBusinessSessionKey(session) ?: return SharedBusinessSection(false, content = { SharedBusinessUnavailable("登录身份需要重新验证") })) + "\n" + bookId
    return key(identity, selectedDay) {
        val visibilityJournal=remember(identity) { SharedBusinessVisibilityJournal(context.applicationContext,identity,bookId) }
        val client = remember(identity,book) { ResetClient(cloud, session, bookId,
            SnapshotCache(context.applicationContext, identity, bookId),visibilityJournal,nativeAccess(session)) }
        val mutex = remember { Mutex() }
        val scope = rememberCoroutineScope()
        val pageState=remember(identity,selectedDay) {
            entry(identity,selectedDay).also { saved ->
                val now=android.os.SystemClock.elapsedRealtime()
                val limit=if(selectedDay==BusinessDayClock.currentDay()) 15_000L else 60_000L
                val fresh=saved.refreshedAt?.let { now-it in 0L until limit }==true
                if(!sharedBusinessSessionUnexpired(session)) {
                    saved.refreshedAt=null
                    saved.displayState.value=saved.displayState.value.copy(online=false,stale=true,
                        ownVisibility=null,visibilityEnabled=false,initialVisibilityEnabled=false,
                        referenceReport=null,referenceMappings=emptyMap())
                } else if(!fresh) {
                    // Restore visual data immediately, never an expired write admission.
                    saved.displayState.value=saved.displayState.value.copy(online=false,stale=true)
                }
            }
        }
        var display by pageState.displayState
        var manage by remember { mutableStateOf(false) }
        var purchaseManagementBusy by remember { mutableStateOf(false) }
        var businessManagementBusy by remember { mutableStateOf(false) }
        var managementTab by remember { mutableIntStateOf(0) }
        var managementAccount by remember { mutableStateOf<String?>(null) }
        val bilateral=remember(identity,session) { Bilateral(cloud,session,bookId) }
        var invitationPrompt by remember { mutableStateOf<BusinessInvitationPrompt?>(null) }
        var acceptedInvitation by remember { mutableStateOf<Grant?>(null) }
        var coupledManagement by remember { mutableStateOf(true) }
        LaunchedEffect(manage,session,bookId) {
            if(!manage) { coupledManagement=true; return@LaunchedEffect }
            try {
                withContext(Dispatchers.IO) {
                    com.tianxian.fruit.sync.SharedManagementSettingsClient(cloud,session,bookId).read()
                }
                coupledManagement=true
                if(managementTab==2) managementTab=1
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { coupledManagement=!(e is com.tianxian.fruit.sync.CloudApiException &&
                e.statusCode==404 && e.message=="Not Found") }
        }

        var referenceSelection by remember { mutableStateOf<List<Reference.Item>>(emptyList()) }
        var referenceSelectionFromEditor by remember { mutableStateOf(false) }
        var cancelSelection by remember(identity,selectedDay) { mutableStateOf<Pair<Reference.Item,Reference.Receipt>?>(null) }
        var referenceRunning by remember { mutableStateOf<Set<Reference.Key>>(emptySet()) }
        var referenceNote by remember { mutableStateOf("") }
        var referenceFailed by remember { mutableStateOf<Map<Reference.Key,Reference.Status>>(emptyMap()) }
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
        // Revalidate against the current native ledger whenever the ordinary
        // sync/data refresh changes. Clear the prior result immediately on key change.
        val visibleReferenceItems=display.referenceItems()
        val proofInputs=ProofInputs(nativeVersion,visibleReferenceItems,display.referenceReport,
            display.online && !display.stale && selectedDay==BusinessDayClock.currentDay())
        var localConfirmed by remember(pageState,proofInputs) {
            val previous=pageState.proofInputs
            val stable=if(previous!=null && previous.nativeVersion==nativeVersion) {
                visibleReferenceItems.filter { item ->
                    item in previous.items && item.key in pageState.confirmed &&
                        (proofInputs.report?.rows?.get(item.key)==previous.report?.rows?.get(item.key) ||
                            (!proofInputs.live && proofInputs.report==null))
                }.map { it.key }.toSet()
            } else emptySet()
            mutableStateOf(stable)
        }
        LaunchedEffect(client,proofInputs) {
            if(pageState.proofInputs!=proofInputs) {
                val confirmed=withContext(Dispatchers.IO) {
                    if(proofInputs.live && proofInputs.report!=null)
                        client.confirmNative(selectedDay,proofInputs.report)
                    else client.confirmCachedNative(selectedDay,proofInputs.items)
                }
                if(cloud.session()?.let(::sharedBusinessSessionKey)==sharedBusinessSessionKey(session)) {
                    pageState.proofInputs=proofInputs
                    pageState.confirmed=confirmed
                    localConfirmed=confirmed
                }
            }
        }
        var localCancelled by remember(client,proofInputs) { mutableStateOf(emptySet<Reference.Key>()) }
        LaunchedEffect(client,proofInputs) {
            if(proofInputs.live && proofInputs.report?.rows?.values?.any { it.cancellation!=null }==true) {
                val confirmed=withContext(Dispatchers.IO) { client.confirmCancelledNative(selectedDay,proofInputs.report) }
                if(cloud.session()?.let(::sharedBusinessSessionKey)==sharedBusinessSessionKey(session))localCancelled=confirmed
            }
        }
        val latestRequestEdit = rememberUpdatedState(onRequestEdit)
        // Network requests can stall. Fence identity independently; never expire received cache by age.
        LaunchedEffect(client, selectedDay, identity) {
            while(true) {
                delay(10_000)
                val activeSession=cloud.session()
                if(activeSession==null || sharedBusinessSessionKey(activeSession)!=sharedBusinessSessionKey(session)) {
                    pageState.refreshedAt=null
                    pageState.proofInputs=null
                    pageState.confirmed=emptySet()
                    display=Display(issue="登录状态已变化，请重新核对共享")
                    detail=null
                    manage=false
                    managementAccount=null
                    referenceSelection=emptyList()
                    referenceSelectionFromEditor=false
                    cancelSelection=null
                    referenceNote=""
                    referenceFailed=emptyMap()
                } else if(!sharedBusinessSessionUnexpired(activeSession)) {
                    // Expired access token is not a revoked sharing relationship.
                    // Keep read-only cache, disable actions until renewed online.
                    pageState.refreshedAt=null
                    display=display.copy(stale=true,online=false,ownVisibility=null,visibilityEnabled=false,
                        initialVisibilityEnabled=false,referenceReport=null,referenceMappings=emptyMap())
                    referenceSelection=emptyList()
                    referenceSelectionFromEditor=false
                    cancelSelection=null
                }
            }
        }
        LaunchedEffect(client, selectedDay) {
            try {
                pendingEdit = withContext(Dispatchers.IO) { journal.read() }
                journalReady = true
            } catch (e: Exception) { journalError = "未确认操作日志无法读取，请勿重复提交" }
            if(!pageState.initialized) {
                display = withContext(Dispatchers.IO) { client.cached(selectedDay) }
                pageState.initialized=true
            }
            while (true) {
                val interval=if(selectedDay==BusinessDayClock.currentDay()) 15_000L else 60_000L
                val remaining=pageState.refreshedAt?.let {
                    (interval-(android.os.SystemClock.elapsedRealtime()-it)).coerceIn(0L,interval)
                } ?: 0L
                if(remaining>0L) delay(remaining)
                if (owner == null || owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    try {
                        mutex.withLock {
                            display = withContext(Dispatchers.IO) { client.refresh(selectedDay) }
                            pageState.refreshedAt=android.os.SystemClock.elapsedRealtime()
                        }
                        if(!busy && !gate.active) mutex.withLock { withContext(Dispatchers.IO) { client.prefetchOne(display,selectedDay) } }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        pageState.refreshedAt=null
                        display = display.copy(online = false, stale = true)
                    }
                }
                if(pageState.refreshedAt==null || owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED)==false) delay(interval)
            }
        }
        fun perform(action: suspend () -> Unit) {
            if (busy) return
            // An interrupted mutation must force a fresh read on return.
            pageState.refreshedAt=null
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
        // Reference is independent of the draft; bind to the exact open proof.
        fun editorReferenceMatches(items:List<Reference.Item>):Boolean {
            val item=items.singleOrNull() ?: return false
            val draft=gate.draft ?: return false
            val proof=draft.data
            val grant=display.grants.firstOrNull { it.source==item.key.source &&
                it.recipient==bookId && it.state=="ACTIVE" && it.editAllowed } ?: return false
            return gate.active && !gate.overnightOnly && !draft.overnightOnly && !gate.needsRefresh &&
                gate.target==(item.key.source to item.key.record) && display.editEnabled &&
                grant.revision==item.grant && Reference.matchesEditorProof(proof,item,bookId,selectedDay,grant.editRevision)
        }
        fun cancellationReadbackReady(item:Reference.Item):Boolean =
            display.referenceStatus(item)?.cancellation==null || item.key in localCancelled
        fun canOpenEditorReference(item:Reference.Item):Boolean =
            !busy && pendingEdit==null && journalReady && display.online && !display.stale &&
                selectedDay==BusinessDayClock.currentDay() && display.serverDay==selectedDay &&
                display.referenceReport?.manual==true && editorReferenceMatches(listOf(item)) &&
                item.key !in localConfirmed && display.referenceStatus(item)?.state in setOf("READY","MAPPING_REQUIRED") &&
                cancellationReadbackReady(item)
        fun openEditorReference(item:Reference.Item) {
            if(!canOpenEditorReference(item)) return
            referenceNote=""
            referenceSelectionFromEditor=true
            referenceSelection=listOf(item)
        }
        fun canCancelEditorReference(item:Reference.Item,receipt:Reference.Receipt?):Boolean =
            !busy && pendingEdit==null && journalReady && display.online && !display.stale &&
                selectedDay==BusinessDayClock.currentDay() && display.serverDay==selectedDay &&
                display.referenceReport?.cancel==true && editorReferenceMatches(listOf(item)) &&
                item.key in localConfirmed && receipt?.native!=null &&
                display.referenceStatus(item)?.state=="SERVER_COMMITTED" && display.referenceStatus(item)?.receipt==receipt
        fun openCancelEditorReference(item:Reference.Item) {
            val receipt=display.referenceStatus(item)?.receipt ?: return
            if(canCancelEditorReference(item,receipt))cancelSelection=item to receipt
        }
        fun submitCancel(item:Reference.Item,receipt:Reference.Receipt) {
            if(!canCancelEditorReference(item,receipt))return
            cancelSelection=null
            referenceRunning=setOf(item.key)
            referenceNote=""
            perform {
                try {
                    withContext(Dispatchers.IO) { client.cancelReference(selectedDay,item,receipt) }
                    display=withContext(Dispatchers.IO) { client.refresh(selectedDay) }
                } finally { referenceRunning=emptySet() }
            }
        }
        fun submitReferences(items:List<Reference.Item>,fromEditor:Boolean=false) {
            if(busy || (if(fromEditor) !editorReferenceMatches(items) else gate.active) ||
                pendingEdit!=null || !journalReady || !display.online || display.stale ||
                selectedDay!=BusinessDayClock.currentDay() || display.serverDay!=selectedDay ||
                display.referenceReport?.manual!=true || items.isEmpty()) return
            if(items.any { display.referenceStatus(it)?.state !in setOf("READY","SERVER_COMMITTED") ||
                !cancellationReadbackReady(it) }) return
            referenceRunning=items.map { it.key }.toSet()
            referenceFailed=referenceFailed-items.map { it.key }.toSet()
            referenceNote=""
            referenceSelection=emptyList()
            perform {
                try {
                    val result=withContext(Dispatchers.IO) { client.manualReferences(selectedDay,items) }
                    val committed=result.count { it.state=="SERVER_COMMITTED" }
                    val held=result.size-committed
                    referenceFailed=referenceFailed+result.filter { it.state=="HELD" }.associateBy { it.item.key }
                    referenceNote=if(held>0)
                        "服务器确认 $committed 笔；$held 笔计入失败或待核对："+result.filter { it.state=="HELD" }.map { Reference.reason(it.reason) }.distinct().joinToString("；")
                        else ""
                    display=withContext(Dispatchers.IO) { client.refresh(selectedDay) }
                } catch(e:CancellationException) { throw e }
                catch(e:Exception) {
                    referenceNote="计入结果未确认，请刷新核对后重试；不会按共享卡片金额重复入账"
                    throw e
                } finally { referenceRunning=emptySet() }
            }
        }
        fun openReferences(items:List<Reference.Item>) {
            if(busy || gate.active || pendingEdit!=null || !journalReady || !display.online || display.stale ||
                display.referenceReport?.manual!=true || selectedDay!=BusinessDayClock.currentDay() ||
                display.serverDay!=selectedDay || items.isEmpty() || items.any { !cancellationReadbackReady(it) }) return
            latestRequestEdit.value {
                if(!busy && !gate.active && pendingEdit==null && items.all { cancellationReadbackReady(it) && display.referenceStatus(it)?.state in setOf("READY","MAPPING_REQUIRED","SERVER_COMMITTED") }) {
                    referenceSelectionFromEditor=false
                    cancelSelection=null
                    if(items.any { display.referenceStatus(it)?.state=="MAPPING_REQUIRED" }) referenceSelection=items
                    else submitReferences(items)
                }
            }
        }
        fun enqueueVisibility(intent:VisibilityIntent) = perform {
            withContext(Dispatchers.IO) { client.queue(intent) }
            display=withContext(Dispatchers.IO) { client.queueStatus(display) }
            display=withContext(Dispatchers.IO) { client.refresh(selectedDay) }
        }
        fun change(source: String, recipient: String, revision: Long, action: String) = perform {
            withContext(Dispatchers.IO) { client.change(source, recipient, revision, action) }
            display = withContext(Dispatchers.IO) { client.refresh(selectedDay) }
        }

        fun requestInvitation(target:Target) {
            if(busy || gate.active || !display.online || display.stale) return
            val prior=display.grants.firstOrNull { it.source==bookId && it.recipient==target.id }
            if(prior?.state in setOf("INVITED","ACTIVE","PAUSED","EXPIRED")) return
            perform {
                val options=try {
                    withContext(Dispatchers.IO) { bilateral.options(bookId,target.id) }
                } catch(e:CloudApiException) {
                    if(e.statusCode==404 && e.message=="Not Found") null else throw e
                }
                if(options!=null) require(options.forward.revision==(prior?.revision ?: 0L) &&
                    options.forward.state==prior?.state) { "邀请关系已变化，请刷新" }
                invitationPrompt=BusinessInvitationPrompt(bookId,target.id,target.label,true,prior?.revision ?: 0L,options)
            }
        }

        fun requestAcceptance(g:Grant) {
            if(busy || gate.active || !display.online || display.stale ||
                g.recipient!=bookId || g.state!="INVITED" || g !in display.grants) return
            perform {
                val options=try {
                    withContext(Dispatchers.IO) { bilateral.options(g.source,bookId) }
                } catch(e:CloudApiException) {
                    if(e.statusCode==404 && e.message=="Not Found") null else throw e
                }
                if(options!=null) require(options.forward.state=="INVITED" &&
                    options.forward.revision==g.revision) { "邀请关系已变化，请刷新" }
                invitationPrompt=BusinessInvitationPrompt(g.source,bookId,g.sourceName,false,g.revision,options)
            }
        }

        fun submitInvitation(prompt:BusinessInvitationPrompt, shareBack:Boolean, allowEdit:Boolean) {
            if(busy || gate.active || !display.online || display.stale || invitationPrompt!=prompt) return
            val forward=display.grants.firstOrNull { it.source==prompt.source && it.recipient==prompt.recipient }
            val reverse=display.grants.firstOrNull { it.source==prompt.recipient && it.recipient==prompt.source }
            if((forward?.revision ?: 0L)!=prompt.expectedRevision ||
                (prompt.options!=null && (reverse?.revision ?: 0L)!=prompt.options.reverse.revision)) {
                invitationPrompt=null; error="邀请关系已变化，请刷新"; return
            }
            perform {
                try {
                    val saved=withContext(Dispatchers.IO) {
                        if(prompt.legacy) {
                            require(!shareBack && !allowEdit)
                            client.change(prompt.source,prompt.recipient,prompt.expectedRevision,
                                if(prompt.sending) "INVITE" else "ACCEPT")
                            null
                        } else if(prompt.sending) bilateral.invite(requireNotNull(prompt.options),allowEdit)
                        else bilateral.accept(requireNotNull(prompt.options),shareBack,allowEdit)
                    }
                    display=withContext(Dispatchers.IO) { client.refresh(selectedDay) }
                    val confirmed=display.grants.firstOrNull { it.source==prompt.source && it.recipient==prompt.recipient }
                    require(display.online && !display.stale && confirmed!=null &&
                        confirmed.revision==prompt.expectedRevision+1 &&
                        confirmed.state==(if(prompt.sending) "INVITED" else "ACTIVE")) { "邀请结果待核对" }
                    if(saved!=null && !prompt.sending) {
                        require(confirmed.editAllowed==saved.forward.editAllowed &&
                            confirmed.editRevision==saved.forward.editRevision) { "修改权限结果待核对" }
                        val returned=display.grants.firstOrNull { it.source==prompt.recipient && it.recipient==prompt.source }
                        if(saved.reverse.state!=null) require(returned!=null && returned.revision==saved.reverse.revision &&
                            (if(saved.reverse.expired) returned.state=="EXPIRED" && !returned.editAllowed
                            else returned.state==saved.reverse.state && returned.editAllowed==saved.reverse.editAllowed &&
                                returned.editRevision==saved.reverse.editRevision)) { "反向共享结果待核对" }
                    }
                    if(!prompt.sending) {
                        // New flow already selected both directions and modification grants.
                        // Keep the established post-accept settings dialog for legacy only.
                        if(prompt.legacy) acceptedInvitation=confirmed
                        else managementAccount=prompt.source.takeIf { manage }
                    }
                } finally { invitationPrompt=null }
            }
        }

        fun declineInvitation(g:Grant) {
            if(busy || gate.active || !display.online || display.stale ||
                g.recipient!=bookId || g.state!="INVITED" || g !in display.grants) return
            perform {
                withContext(Dispatchers.IO) { client.change(g.source,g.recipient,g.revision,"DECLINE") }
                display=withContext(Dispatchers.IO) { client.refresh(selectedDay) }
                val confirmed=display.grants.firstOrNull { it.source==g.source && it.recipient==bookId }
                require(display.online && !display.stale &&
                    (confirmed==null || confirmed.state!="INVITED")) { "拒绝邀请结果待核对" }
            }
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
        fun openEditor(g: Grant, sale: Sale) {
            if (busy || !journalReady || pendingEdit != null || gate.target == (g.source to sale.id)) return
            latestRequestEdit.value {
                if (!busy && pendingEdit == null) {
                    gate.open(g.source, sale.id)
                    detail = null
                    perform {
                        val loaded = withContext(Dispatchers.IO) { client.preview(g,sale,selectedDay) }
                        gate.draft = SharedBusinessEditDraft(loaded)
                    }
                }
            }
        }
        fun refreshEditor(g: Grant, sale: Sale) = perform {
            val loaded = withContext(Dispatchers.IO) { client.preview(g,sale,selectedDay) }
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
        val openManagement: () -> Unit = {
            latestRequestEdit.value {
                managementTab=0
                managementAccount=null
                manage = true
                if(display.online && !display.stale) perform { targets = withContext(Dispatchers.IO) { client.targets() } }
            }
        }
        LaunchedEffect(initialManagementTab) {
            if(initialManagementTab!=null) {
                managementTab=initialManagementTab
                managementAccount=null
                manage=true
            }
        }
        val render: @Composable () -> Unit = render@{
        val isCurrent = selectedDay == BusinessDayClock.currentDay() && (display.serverDay.isBlank() || display.serverDay == selectedDay)
        if (!isCurrent && !display.historyEnabled && !display.visibilityEnabled && !gate.active && display.issue.isBlank() && pendingEdit == null && display.visibilityIntents.isEmpty()) return@render
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (display.issue.isNotBlank()) Text(display.issue, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error)
                if (error.isNotBlank() && !gate.active) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                if (journalError.isNotBlank()) Text(journalError, color = MaterialTheme.colorScheme.error)
                if(display.visibilityQueueError.isNotBlank()) Text(display.visibilityQueueError,color=MaterialTheme.colorScheme.error)
                if(display.visibilityIntents.isNotEmpty()) {
                    val failed=display.visibilityIntents.count { it.error.isNotEmpty() }
                    if(failed>0) Text("共享开关需核对 $failed 笔",style=MaterialTheme.typography.labelSmall)
                    if(failed>0) TextButton(enabled=!busy,onClick={perform {
                        withContext(Dispatchers.IO) { client.discardFailedVisibility() }
                        display=withContext(Dispatchers.IO) { client.refresh(selectedDay) }
                    }}) { Text("结束失败共享操作") }
                }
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
                var editorRendered = false
                if (isCurrent || display.historyEnabled) display.snapshots.forEach { s ->
                    val total = s.rows.fold(BigDecimal.ZERO) { a, r -> a + r.amount }
                    val canEdit = isCurrent && display.editEnabled && display.online && !display.stale &&
                        display.serverDay == selectedDay && display.grants.any {
                            it.source == s.source && it.recipient == bookId && it.state == "ACTIVE" && it.editAllowed
                        }
                    if (s.rows.isNotEmpty()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${s.label} · ${s.rows.size}笔", modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall)
                        Text("小计 ${sharedMoney(total)}", color = SharedBlue,
                            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                    val canNightEdit = !isCurrent && display.historyEnabled && display.nightEnabled && display.editEnabled &&
                        display.online && !display.stale && display.serverDay==Policy.today() &&
                        selectedDay==java.time.LocalDate.parse(display.serverDay).minusDays(1).toString()
                    s.rows.forEach { sale ->
                        key(s.source, sale.id) {
                            val editing = gate.target == (s.source to sale.id)
                            val g = display.grants.firstOrNull { it.source == s.source && it.recipient == bookId && it.state == "ACTIVE" }
                            val historicalNight = if(canNightEdit && g?.editAllowed==true)
                                NightOption(g,selectedDay,sale.id,sale.details.getLong("row_version"),sale.place) else null
                            val permittedMode=canEdit || historicalNight!=null
                            val item=referenceItem(s,sale)
                            val status=display.referenceStatus(item)
                            val confirmed=item.key in localConfirmed && (status==null || status.state=="SERVER_COMMITTED")
                            val permission=g?.takeIf { it.revision==s.revision }?.editAllowed
                            val abnormal=status?.state=="HELD" || (status?.state!="SERVER_COMMITTED" && referenceFailed[item.key]?.item==item)
                            SharedBusinessRecordCard(sale, editing, confirmed,permission,abnormal) {
                                error = ""
                                if (canEdit && g != null && journalReady && pendingEdit == null && !busy) openEditor(g,sale)
                                else if(historicalNight!=null && journalReady && pendingEdit==null && !busy) openNight(historicalNight)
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
                                            if (!busy && permittedMode && g != null) TextButton(onClick={
                                                if(gate.overnightOnly) historicalNight?.let { refreshNight(it) } else refreshEditor(g,sale)
                                            }) { Text("重试") }
                                            TextButton(enabled=!busy,onClick={gate.close();error=""}) { Text("取消编辑") }
                                        }
                                    } else if (display.online && (g == null || !g.editAllowed || !display.editEnabled)) {
                                        Text("共享修改权限已变化，不能保存。",color=MaterialTheme.colorScheme.error)
                                        TextButton(enabled=!busy,onClick={gate.close();error=""}) { Text("关闭编辑") }
                                    } else {
                                        val sameVersion = draft.data.getLong("row_version") == sale.details.getLong("row_version")
                                        val permitted = (if(gate.overnightOnly) historicalNight!=null else canEdit) && g != null && sameVersion &&
                                            draft.data.getLong("grant_revision") == g.revision &&
                                            draft.data.getLong("edit_revision") == g.editRevision
                                        val note = gate.error.ifBlank {
                                            if (!sameVersion && pendingEdit == null) "来源记录版本已变化，请取消后重新打开；不会覆盖对方的新记录。"
                                            else if (!permitted && pendingEdit == null) "等待联网及授权核对，已保留输入。"
                                            else ""
                                        }
                                        SharedBusinessInlineEditor(draft,s.label,busy,permitted && journalReady && pendingEdit == null,
                                            gate.needsRefresh,note,pendingEdit != null,
                                            onRefresh={ if(gate.overnightOnly) historicalNight?.let { refreshNight(it) }
                                                else if(g != null && canEdit) refreshEditor(g,sale) },
                                            onClose={gate.close();error=""},
                                            onSave=::saveEdit,showIncludeControl=true,
                                            includeConfirmed=confirmed || (status?.cancellation!=null && item.key !in localCancelled),
                                            includeEnabled=permitted && (canOpenEditorReference(item) || canCancelEditorReference(item,status?.receipt)),
                                            includeHint=when {
                                                item.key in referenceRunning -> "正在处理计入状态…"
                                                status?.cancellation!=null && item.key !in localCancelled -> "服务端已取消，等待本机核对"
                                                status?.cancellation!=null -> "已取消计入"
                                                confirmed -> "已计入"
                                                status?.state=="SERVER_COMMITTED" -> "服务端已计入，等待本机核对"
                                                referenceFailed[item.key]?.item==item -> Reference.reason(referenceFailed[item.key]?.reason.orEmpty())
                                                status?.state=="HELD" -> Reference.reason(status.reason)
                                                !display.online || display.stale -> "联网核对后可计入"
                                                display.referenceReport?.manual!=true -> "计入暂不可用，请核对服务端权限"
                                                status?.state=="MAPPING_REQUIRED" -> "首次计入需确认映射"
                                                status?.state=="READY" -> referenceNote
                                                else -> "计入状态待核对"
                                            },
                                            onIncludeChange={ if(it) openEditorReference(item) else openCancelEditorReference(item) })
                                    }
                                }
                            }
                        }
                    }
                    if (s.omitted > 0) Text("${s.omitted} 笔来源异常未显示，金额不完整",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
                if (isCurrent && !display.historyEnabled && selectedDay==Policy.today() && display.nightEnabled && display.online && !display.stale &&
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
                if (isCurrent && !display.historyEnabled && gate.active && gate.overnightOnly) {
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
        }
        }
        // Dialogs are composed at the page root, never in a recycled LazyColumn item.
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
                    Text("营业额：${current.amount.stripTrailingZeros().toPlainString()}")
                    val start=current.details.optString("actual_start_time")
                    val end=current.details.optString("actual_end_time")
                    if(start.isNotBlank() && end.isNotBlank()) Text("营业时间：$start–$end")
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                    listOf("wechat_income" to "微信", "alipay_income" to "支付宝", "cash_income" to "现金", "expense" to "开销")
                        .forEach { (k, name) -> if (current.details.has(k) && !current.details.isNull(k))
                            Text("$name：${sharedMoneyInput(current.details.getString(k))}") }
                } },
                confirmButton = { TextButton(onClick = { detail = null }) { Text("关闭") } })
        }
        cancelSelection?.let { (item,receipt) ->
            val valid=canCancelEditorReference(item,receipt)
            AlertDialog(onDismissRequest={if(!busy)cancelSelection=null},
                title={Text("取消本账本计入")},
                text={Text(if(valid) "只撤回本笔共享营业的计入，不修改来源账本、本人营业或其他共享记录。再次开启才重新计入。"
                    else "账本、来源或计入凭据已变化，请刷新后重试。")},
                confirmButton={TextButton(enabled=valid,onClick={submitCancel(item,receipt)}) { Text("确认取消") }},
                dismissButton={TextButton(onClick={cancelSelection=null}) { Text("返回") }})
        }
        if(referenceSelection.isNotEmpty()) {
            val selected=referenceSelection
            val fromEditor=referenceSelectionFromEditor
            val live=selected.map { display.referenceStatus(it) }
            val valid=display.online && !display.stale && display.referenceReport?.manual==true &&
                display.serverDay==selectedDay && selectedDay==BusinessDayClock.currentDay() &&
                pendingEdit==null && journalReady && (if(fromEditor) editorReferenceMatches(selected) else !gate.active) &&
                selected.all(::cancellationReadbackReady) && live.all { it!=null && it.state in setOf("READY","MAPPING_REQUIRED","SERVER_COMMITTED") }
            AlertDialog(onDismissRequest={if(!busy)referenceSelection=emptyList()},
                title={Text("计入本账本")},
                text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(fromEditor) Text("计入服务器已保存的来源营业；编辑中的输入保持不变，请另行保存共享修改。",
                        style=MaterialTheme.typography.bodySmall)
                    if(live.any { it?.state=="MAPPING_REQUIRED" })
                        Text("首次确认位置及收款人（含费用付款人），以后自动复用。",style=MaterialTheme.typography.bodySmall)
                    if(!valid) Text("来源、权限或网络状态已变化，请关闭后刷新核对。",color=MaterialTheme.colorScheme.error)
                    selected.groupBy { it.key.source }.forEach { (source,items) ->
                        val g=display.grants.firstOrNull { it.source==source && it.recipient==bookId && it.state=="ACTIVE" }
                        val state=display.referenceMappings[source]
                        val required=items.flatMap { display.referenceStatus(it)?.mappings.orEmpty() }.toSet()
                        if(items.any { display.referenceStatus(it)?.state=="MAPPING_REQUIRED" } && g!=null && state!=null && state.grant==g.revision && state.day==selectedDay) {
                            Text(g.sourceName,fontWeight=FontWeight.SemiBold)
                            val filtered=state.copy(rows=state.rows.filter { (it.kind to it.id) in required },held=0)
                            if(filtered.rows.isEmpty() && items.any { display.referenceStatus(it)?.state=="MAPPING_REQUIRED" })
                                Text("映射证据不完整，请刷新或进入共享管理核对")
                            else key(source,state.grant) {
                                SharedBusinessMappingV108Ui(filtered,valid && !busy,initiallyExpanded=true) { row,target ->
                                    perform {
                                        withContext(Dispatchers.IO) { client.saveMapping(g,state,row,target) }
                                        display=withContext(Dispatchers.IO) { client.refresh(selectedDay) }
                                    }
                                }
                            }
                        } else if(items.any { display.referenceStatus(it)?.state=="MAPPING_REQUIRED" })
                            Text("映射资料尚未核对，请刷新")
                    }
                    if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
                }},
                confirmButton={TextButton(enabled=valid && !busy && live.all { it?.state in setOf("READY","SERVER_COMMITTED") },
                    onClick={submitReferences(selected,fromEditor)}) { Text("确认计入") }},
                dismissButton={TextButton(enabled=!busy,onClick={referenceSelection=emptyList()}) { Text("取消") }})
        }
        if (manage && referenceSelection.isEmpty()) SharedManagementPage(
            tab=managementTab,
            onTab={ managementTab=it; managementAccount=null
                if(it==0 && display.online && !display.stale) perform {
                    targets=withContext(Dispatchers.IO) { client.targets() }
                }
            },
            busy=busy || gate.active || purchaseManagementBusy || businessManagementBusy,
            onClose={ manage=false; managementAccount=null; onManagementClosed() },
            onRefresh=if(managementTab==0) ({
                perform {
                    display=withContext(Dispatchers.IO) { client.refresh(selectedDay) }
                    if(display.online && !display.stale) {
                        targets=withContext(Dispatchers.IO) { client.targets() }
                        pageState.refreshedAt=android.os.SystemClock.elapsedRealtime()
                    }
                }
            }) else null,
            purchaseManagement={ purchaseManagement { purchaseManagementBusy=it } },
            inventoryManagement={ SharedInventoryManagementContent(cloud,book) },
            includeInventory=!coupledManagement
        ) {
                val selectedAccount=managementAccount
                val incoming=display.grants.filter { it.recipient==bookId && it.state in setOf("INVITED","ACTIVE","PAUSED","EXPIRED") }
                val outgoing=display.grants.filter { it.source==bookId && it.state in setOf("INVITED","ACTIVE","PAUSED","EXPIRED") }
                val pendingCount=incoming.count { it.state=="INVITED" }
                if(selectedAccount!=null) {
                    val incomingPeer=incoming.firstOrNull { it.source==selectedAccount }
                    val outgoingPeer=outgoing.firstOrNull { it.recipient==selectedAccount }
                    val name=incomingPeer?.sourceName ?: outgoingPeer?.recipientName ?:
                        targets.firstOrNull { it.id==selectedAccount }?.label
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        TextButton(onClick={managementAccount=null},enabled=!busy) { Text("‹ 返回") }
                        Text(name ?: "共享关系已变化",fontWeight=FontWeight.Bold)
                    }
                    if(name!=null) Text(businessRelationshipLabel(incomingPeer,outgoingPeer),
                        style=MaterialTheme.typography.bodySmall)
                } else {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                        SharedManagementCount("接收共享",incoming.count { it.state=="ACTIVE" })
                        SharedManagementCount("我的共享",outgoing.count { it.state=="ACTIVE" })
                        SharedManagementCount("待处理",pendingCount)
                    }
                    HorizontalDivider()
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                val isCurrent=selectedDay==BusinessDayClock.currentDay() && display.serverDay==selectedDay
                if(display.referenceIssue.isNotBlank()) Text(display.referenceIssue,style=MaterialTheme.typography.labelSmall)
                if(referenceNote.isNotBlank()) Text(referenceNote,style=MaterialTheme.typography.labelSmall)
                if(display.referenceAutoBlock.isNotBlank() && (display.referenceReport?.auto==true || display.referenceReport?.rows?.values?.any { it.reason=="REFERENCE_REFRESH_REQUIRED" }==true))
                    Text(display.referenceAutoBlock,style=MaterialTheme.typography.labelSmall)
                val referenceItems=display.referenceItems()
                val referenceAllowed=isCurrent && display.serverDay==selectedDay && display.online && !display.stale &&
                    display.referenceReport?.manual==true && !busy && !gate.active && pendingEdit==null && journalReady
                if(selectedAccount==null && isCurrent && referenceItems.isNotEmpty()) {
                    val total=referenceItems.fold(BigDecimal.ZERO) { a,i -> a+i.amount }
                    val notReferenced=referenceItems.filter { it.key !in localConfirmed && cancellationReadbackReady(it) && display.referenceStatus(it)?.state in setOf("READY","MAPPING_REQUIRED") }
                        .fold(BigDecimal.ZERO) { a,i -> a+i.amount }
                    val referenced=referenceItems.filter { it.key in localConfirmed }
                        .map { it.amount }
                        .fold(BigDecimal.ZERO) { a,v -> a+v }
                    val review=total-notReferenced-referenced
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("共享总额 "+sharedMoney(total),fontWeight=FontWeight.SemiBold)
                            Text("已计入 "+sharedMoney(referenced),color=Color(0xFF16803C),style=MaterialTheme.typography.labelSmall)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("未计入 "+sharedMoney(notReferenced),style=MaterialTheme.typography.bodySmall)
                            Text("待核对 "+sharedMoney(review),style=MaterialTheme.typography.bodySmall)
                        }
                    }
                    val eligible=referenceItems.filter { cancellationReadbackReady(it) && display.referenceStatus(it)?.state in setOf("READY","MAPPING_REQUIRED") }
                    TextButton(enabled=referenceAllowed && eligible.isNotEmpty(),onClick={openReferences(eligible)},
                        modifier=Modifier.fillMaxWidth()) { Text("一键计入全部（"+eligible.size+"笔可处理）") }
                    TextButton(enabled=!busy && !gate.active,onClick={perform {
                        display=withContext(Dispatchers.IO) { client.refresh(selectedDay) }
                        if(display.online && !display.stale) {
                            val report=display.referenceReport
                            localConfirmed=withContext(Dispatchers.IO) { client.confirmNative(selectedDay,report,retry=true) }
                            localCancelled=withContext(Dispatchers.IO) { client.confirmCancelledNative(selectedDay,report,retry=true) }
                            pageState.confirmed=localConfirmed
                            pageState.proofInputs=ProofInputs(nativeVersion,display.referenceItems(),report,
                                selectedDay==BusinessDayClock.currentDay())
                            pageState.refreshedAt=android.os.SystemClock.elapsedRealtime()
                        }
                    }}) {
                        Text("刷新计入状态")
                    }
                }

                if(selectedAccount!=null) display.snapshots.filter { it.source==selectedAccount }.forEach { snap ->
                    Text("共享小计 "+sharedMoney(snap.rows.fold(BigDecimal.ZERO) { a,row -> a+row.amount })+" · ${snap.rows.size}笔",
                        fontWeight=FontWeight.SemiBold)
                    snap.rows.forEach { sale ->
                        val item=referenceItem(snap,sale)
                        val status=display.referenceStatus(item)
                        val confirmed=item.key in localConfirmed && (status==null || status.state=="SERVER_COMMITTED")
                            if(isCurrent && !confirmed) {
                                val running=item.key in referenceRunning
                                val failed=referenceFailed[item.key]?.takeIf { it.item==item && status?.state!="SERVER_COMMITTED" }
                                val label=when {
                                    running -> "处理中"
                                    !cancellationReadbackReady(item) -> "撤回待核对"
                                    status?.state=="READY" && failed!=null -> "计入失败 · 重试"
                                    status?.state=="READY" -> "计入"
                                    status?.state=="MAPPING_REQUIRED" -> "待映射"
                                    status?.state=="SERVER_COMMITTED" -> "待同步核对"
                                    else -> "待核对"
                                }
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                    Text("${snap.label} · ${sale.place}",modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                                    TextButton(enabled=referenceAllowed && cancellationReadbackReady(item) && status?.state in setOf("READY","MAPPING_REQUIRED") && !running,
                                        onClick={openReferences(listOf(item))}) { Text(label) }
                                }
                                val reason=(failed?.let { Reference.reason(it.reason) } ?: status?.let { Reference.reason(it.reason) }).orEmpty()
                                if(reason.isNotBlank()) Text(reason,style=MaterialTheme.typography.labelSmall)
                            } else {
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                                    horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                    Text(sale.place,modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                                    if(confirmed) BusinessShareStatusIcon(Color(0xFF13A868),confirmed=true)
                                    Text(sharedMoney(sale.amount),color=SharedBlue)
                                }
                            }
                    }
                }
                if(selectedAccount==null && display.referenceMappingEnabled && isCurrent && display.online) {
                    val waiting=display.referenceMappings.values.sumOf { it.pending }
                    val held=display.referenceMappings.values.sumOf { it.held }
                    val unchecked=display.grants.count { it.recipient==bookId && it.state=="ACTIVE" && it.source !in display.referenceMappings }
                    if(waiting>0 || held>0 || unchecked>0) TextButton(enabled=!busy && !gate.active,onClick={manage=true;perform { targets=withContext(Dispatchers.IO) { client.targets() } }}) {
                        Text("共享营业：待映射 $waiting 项 · 待核对 $held 笔"+if(unchecked>0) " · $unchecked 个来源待同步" else "")
                    }
                }
                HorizontalDivider()
                if(selectedAccount==null) SharedManagementControls(cloud,session,book,business=true,
                    enabled=!busy && !gate.active,onChanged={
                        perform { display=withContext(Dispatchers.IO) { client.refresh(selectedDay) } }
                    },onMutationBusy={ businessManagementBusy=it })
                if(selectedAccount==null && display.visibilityEnabled) {
                    val own=display.ownVisibility
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("默认开启共享",fontWeight=FontWeight.SemiBold)
                            Text("新营业日生效，不改变已有记录",style=MaterialTheme.typography.labelSmall)
                            own?.effectiveDay?.let { Text("生效日期：$it",style=MaterialTheme.typography.labelSmall) }
                        }
                        val pending=display.visibilityIntents.firstOrNull { it.record==null }
                        Switch(checked=pending?.enabled ?: (own?.defaultEnabled==true),
                            enabled=own!=null && pending==null && !busy && display.visibilityQueueError.isBlank(),
                            onCheckedChange={ enabled -> if(own!=null) enqueueVisibility(VisibilityIntent(bookId,own.serverDay,null,enabled,own.defaultRevision)) })
                        if(pending!=null) Text(if(pending.error.isEmpty()) "待同步" else "需核对",style=MaterialTheme.typography.labelSmall)
                    }
                }
                // One peer card combines the two independently owner-authorized directions.
                val visibleTargets=(incoming.map { Target(it.source,it.sourceName) } +
                    outgoing.map { Target(it.recipient,it.recipientName) } + targets).distinctBy { it.id }
                if(selectedAccount==null) {
                    visibleTargets.forEach { target ->
                        val received=incoming.firstOrNull { it.source==target.id }
                        val sent=outgoing.firstOrNull { it.recipient==target.id }
                        if(received!=null || sent!=null) {
                            SharedBusinessPeerCard(target.label,received,sent,enabled=!busy && !businessManagementBusy,
                                onOpen={managementAccount=target.id})
                        } else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            Text(target.label,Modifier.weight(1f))
                            TextButton(enabled=display.online && !display.stale && !busy,
                                onClick={requestInvitation(target)}) { Text("邀请") }
                        }
                    }
                } else {
                    val g=incoming.firstOrNull { it.source==selectedAccount }
                    val sent=outgoing.firstOrNull { it.recipient==selectedAccount }
                    val target=visibleTargets.firstOrNull { it.id==selectedAccount }
                    Text("接收对方的营业",fontWeight=FontWeight.SemiBold)
                    if(g==null) Text("未接收",style=MaterialTheme.typography.bodySmall)
                    else Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(if(g.state=="INVITED") "等待接受" else if(g.state=="EXPIRED") "已到期" else if(g.state=="PAUSED") "已暂停" else if(g.editAllowed) "可修改" else "仅查看",
                            Modifier.weight(1f))
                        if(g.state=="INVITED") {
                            TextButton(enabled=display.online && !display.stale && !busy && !gate.active,
                                onClick={requestAcceptance(g)}) { Text("接受") }
                            TextButton(enabled=display.online && !display.stale && !busy && !gate.active,
                                onClick={declineInvitation(g)}) { Text("拒绝") }
                        } else TextButton(enabled=display.online && !display.stale && !busy,
                            onClick={change(g.source,g.recipient,g.revision,"LEAVE")}) { Text("退出接收") }
                    }
                    if(g?.state=="ACTIVE" && display.referenceMappingEnabled) {
                        if(!isCurrent) Text("请切换当前营业日配置映射",style=MaterialTheme.typography.labelSmall)
                        else key(g.source,g.revision,display.serverDay) {
                            val mappingState=display.referenceMappings[g.source]
                            SharedBusinessMappingV108Ui(mappingState,display.online && !display.stale && !busy && !gate.active) { row,target ->
                                if(mappingState!=null) perform {
                                    val saved=withContext(Dispatchers.IO) { client.saveMapping(g,mappingState,row,target) }
                                    display=display.copy(referenceMappings=display.referenceMappings+(g.source to saved))
                                    display=withContext(Dispatchers.IO) { client.refresh(selectedDay) }
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    Text("向对方共享我的营业",fontWeight=FontWeight.SemiBold)
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(when(sent?.state) {
                            "ACTIVE" -> "已共享"
                            "INVITED" -> "等待对方接受"
                            "EXPIRED" -> "已到期"
                            "PAUSED" -> "已暂停"
                            else -> "未共享"
                        },Modifier.weight(1f))
                        if(sent!=null) TextButton(enabled=display.online && !display.stale && !busy,
                            onClick={change(bookId,sent.recipient,sent.revision,"REVOKE")}) {
                            Text(when(sent.state) { "ACTIVE","PAUSED" -> "停止共享"; "EXPIRED" -> "解除到期授权"; else -> "取消邀请" })
                        } else if(target!=null) TextButton(enabled=display.online && !display.stale && !busy &&
                            g?.state!="INVITED",onClick={requestInvitation(target)}) { Text("邀请") }
                    }
                    if(sent!=null && sent.state in setOf("ACTIVE","PAUSED","EXPIRED") &&
                        (display.editEnabled || !display.online)) Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("允许对方修改我的营业",Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                        val saved=if(sent.state=="ACTIVE") sent.editAllowed else sent.savedEditAllowed==true
                        Switch(checked=saved,enabled=display.online && !display.stale && !busy &&
                            (sent.state=="ACTIVE" || (saved && (sent.savedEditRevision ?: 0L)>0L)),
                            onCheckedChange={allow->perform {
                                withContext(Dispatchers.IO) { client.consent(sent,allow) }
                                display=withContext(Dispatchers.IO) { client.refresh(selectedDay) }
                            }})
                    }
                    if(sent?.state in setOf("PAUSED","EXPIRED") && sent?.savedEditAllowed==true)
                        Text("共享已暂停；原修改授权仍保留，可在此关闭。暂停期间对方无法查看或修改。",
                            style=MaterialTheme.typography.labelSmall)
                }
                Text("仅显示授权期间已开启共享的记录；双方可独立停止自己的授权。",
                    style=MaterialTheme.typography.labelSmall)
        }
        val pendingInvitations=display.grants.filter { it.recipient==bookId && it.state=="INVITED" }
        val noticeContent: @Composable ()->Unit = {
                SharedInvitationNotices(
                    pendingInvitations.map { SharedInvitationNotice(it.source,it.sourceName,it.revision) },
                    "营业",display.online && !display.stale && !busy && !gate.active,business=true,
                    onAccept={ notice -> pendingInvitations.firstOrNull { it.source==notice.id && it.revision==notice.revision }
                        ?.let { requestAcceptance(it) } },
                    onReject={ notice -> pendingInvitations.firstOrNull { it.source==notice.id && it.revision==notice.revision }
                        ?.let { declineInvitation(it) } })
        }
        val invitationDialog: @Composable ()->Unit = {
            invitationPrompt?.let { prompt ->
                key(prompt.source,prompt.recipient,prompt.expectedRevision,prompt.sending) {
                    BusinessInvitationPermissionDialog(prompt,busy,
                        display.online && !display.stale && !gate.active,
                        onDismiss={invitationPrompt=null},
                        onConfirm={shareBack,allowEdit->submitInvitation(prompt,shareBack,allowEdit)})
                }
            }
            acceptedInvitation?.let { accepted ->
                val stillActive=display.grants.any { it.source==accepted.source && it.recipient==bookId && it.state=="ACTIVE" }
                val own=display.ownVisibility
                val pendingDefault=display.visibilityIntents.firstOrNull { it.record==null }
                val reverse=display.grants.firstOrNull { it.source==bookId && it.recipient==accepted.source && it.state=="ACTIVE" }
                val canChange=stillActive && display.online && !display.stale && !busy && !gate.active
                AlertDialog(onDismissRequest={if(!busy) acceptedInvitation=null},
                    title={Text("营业共享已接受")},
                    text={
                        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(if(reverse!=null) "已与 ${accepted.sourceName} 建立双向营业共享；两边的修改权限独立管理。"
                                else "已接受 ${accepted.sourceName} 的营业共享，本次仅接收。",
                                style=MaterialTheme.typography.bodySmall)
                            if(!stillActive) Text("共享关系已变化，请刷新核对。",color=MaterialTheme.colorScheme.error)
                            SharedManagementControls(cloud,session,book,business=true,enabled=canChange,
                                onChanged={ perform { display=withContext(Dispatchers.IO) { client.refresh(selectedDay) } } })

                            if(display.visibilityEnabled && own!=null) {
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("默认共享新营业记录")
                                        Text("沿用原生规则，新营业日生效",style=MaterialTheme.typography.labelSmall)
                                    }
                                    Switch(checked=pendingDefault?.enabled ?: own.defaultEnabled,
                                        enabled=canChange && pendingDefault==null && display.visibilityQueueError.isBlank(),
                                        onCheckedChange={ enabled ->
                                            enqueueVisibility(VisibilityIntent(bookId,own.serverDay,null,enabled,own.defaultRevision))
                                        })
                                }
                            }
                            if(reverse!=null && display.editEnabled) Row(verticalAlignment=Alignment.CenterVertically) {
                                Text("允许对方修改我的营业",Modifier.weight(1f))
                                Switch(checked=reverse.editAllowed,enabled=canChange,onCheckedChange={ allow ->
                                    perform {
                                        withContext(Dispatchers.IO) { client.consent(reverse,allow) }
                                        display=withContext(Dispatchers.IO) { client.refresh(selectedDay) }
                                    }
                                })
                            } else if(reverse==null) Text("你仍可在共享管理中向对方共享营业。",
                                style=MaterialTheme.typography.labelSmall)
                            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
                        }
                    },
                    confirmButton={TextButton(enabled=!busy,onClick={
                        acceptedInvitation=null; openManagement()
                    }) { Text("共享管理") }},
                    dismissButton={TextButton(enabled=!busy,onClick={acceptedInvitation=null}) { Text("完成") }})
            }
        }
        val hasRecords = (display.historyEnabled || (selectedDay == BusinessDayClock.currentDay() &&
            (display.serverDay.isBlank() || display.serverDay == selectedDay))) &&
            display.snapshots.any { it.rows.isNotEmpty() }
        SharedBusinessSection(hasRecords, render, display.ownVisibility,display.visibilityEnabled,busy || gate.active || display.visibilityQueueError.isNotBlank(),
            onRecordShare={ id,enabled ->
                val own=display.ownVisibility
                val row=own?.records?.firstOrNull { it.recordId==id }
                if(own!=null && row!=null && !busy && !gate.active && display.visibilityQueueError.isBlank() && display.visibilityIntents.none { it.record==id && it.day==own.day }) {
                    enqueueVisibility(VisibilityIntent(bookId,own.day,id,enabled,row.revision))
                    true
                } else false
            }, visibilityIntents=display.visibilityIntents,initialVisibilityEnabled=display.initialVisibilityEnabled,
            visibilityOnline=display.online && !display.stale && display.ownVisibility!=null,
            onOpenManagement=if(selectedDay==BusinessDayClock.currentDay() || display.historyEnabled || display.visibilityEnabled) openManagement else null,
            managementEnabled=(display.online || display.visibilityEnabled || display.grants.isNotEmpty()) && !busy && !gate.active,
            outgoingEditPermission=display.grants.filter { it.source==bookId && it.state=="ACTIVE" &&
                (if(display.historyEnabled) it.periods.any { p -> p.includes(selectedDay) }
                else selectedDay==display.serverDay) }.takeIf { it.isNotEmpty() }?.any { it.editAllowed },
            invitationNotices=noticeContent.takeIf { pendingInvitations.isNotEmpty() },invitationDialogs=invitationDialog)
    }
}

}

@Composable
internal fun rememberSharedBusinessResetSection(cloud: CloudSyncManager,book:LedgerBook,
    selectedDay:String,gate:SharedBusinessInlineGate,nativeVersion:Int,
    nativeAccess:(CloudSession)->Reference.NativeAccess,onRequestEdit:(()->Unit)->Unit,
    pageState:SharedBusinessPageState,purchaseManagement:@Composable ((Boolean)->Unit)->Unit,
    initialManagementTab:Int?=null,onManagementClosed:()->Unit={}):SharedBusinessSection =
    pageState.section(cloud,book,selectedDay,gate,nativeVersion,nativeAccess,onRequestEdit,purchaseManagement,
        initialManagementTab,onManagementClosed)

/** Full-screen secondary management page, separate from the daily business list. */
@Composable
private fun SharedManagementPage(tab:Int,onTab:(Int)->Unit,busy:Boolean,onClose:()->Unit,
    onRefresh:(()->Unit)?,purchaseManagement:@Composable ()->Unit,
    inventoryManagement:@Composable ()->Unit,includeInventory:Boolean=true,businessManagement:@Composable ()->Unit) {
    Dialog(onDismissRequest={if(!busy)onClose()},properties=DialogProperties(
        usePlatformDefaultWidth=false,dismissOnClickOutside=false,dismissOnBackPress=!busy)) {
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    TextButton(onClick=onClose,enabled=!busy) { Text("‹ 返回") }
                    Text("共享管理",modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,
                        fontWeight=FontWeight.Bold)
                    if(onRefresh!=null) TextButton(onClick=onRefresh,enabled=!busy) { Text("刷新") }
                }
                val visibleTab=if(!includeInventory && tab==2) 1 else tab
                TabRow(selectedTabIndex=visibleTab) {
                    (if(includeInventory) listOf("营业共享","采购共享","库存共享") else listOf("营业共享","采购共享")).forEachIndexed { index,label ->
                        Tab(selected=visibleTab==index,onClick={if(!busy)onTab(index)},enabled=!busy,
                            text={Text(label,maxLines=1)})
                    }
                }
                when(visibleTab) {
                    0 -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) { businessManagement() }
                    1 -> Box(Modifier.weight(1f).fillMaxWidth()) { purchaseManagement() }
                    else -> Box(Modifier.weight(1f).fillMaxWidth()) { inventoryManagement() }
                }
            }
        }
    }
}

@Composable
private fun SharedManagementCount(label:String,count:Int) {
    Column(horizontalAlignment=Alignment.CenterHorizontally) {
        Text(count.toString(),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        Text(label,style=MaterialTheme.typography.labelSmall)
    }
}

private fun businessRelationshipLabel(incoming:Grant?,outgoing:Grant?):String = when {
    incoming?.state=="ACTIVE" && outgoing?.state=="ACTIVE" -> "双向共享"
    incoming?.state=="INVITED" -> "待接受邀请"
    outgoing?.state=="INVITED" -> "等待接受"
    incoming?.state=="ACTIVE" -> "接收共享"
    outgoing?.state=="ACTIVE" -> "向对方共享"
    incoming?.state=="PAUSED" || outgoing?.state=="PAUSED" -> "共享暂停"
    incoming?.state=="EXPIRED" || outgoing?.state=="EXPIRED" -> "授权到期"
    else -> "未共享"
}

@Composable
private fun SharedBusinessPeerCard(name:String,incoming:Grant?,outgoing:Grant?,enabled:Boolean,onOpen:()->Unit) {
    Surface(shape=RoundedCornerShape(8.dp),color=MaterialTheme.colorScheme.surfaceVariant,
        modifier=Modifier.fillMaxWidth().clickable(enabled=enabled,onClick=onOpen)) {
        Row(Modifier.padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(name,modifier=Modifier.weight(1f),fontWeight=FontWeight.Medium)
            if(incoming?.state=="ACTIVE") BusinessSharePermissionIcon(SharedBlue,incoming.editAllowed)
            if(outgoing?.state=="ACTIVE") BusinessSharePermissionIcon(Color(0xFF13A868),outgoing.editAllowed)
            Text(businessRelationshipLabel(incoming,outgoing),style=MaterialTheme.typography.labelSmall)
            Text("›")
        }
    }
}

@Composable
private fun BusinessInvitationPermissionDialog(prompt:BusinessInvitationPrompt,busy:Boolean,
    permitted:Boolean,onDismiss:()->Unit,onConfirm:(Boolean,Boolean)->Unit) {
    val opts=prompt.options
    val existingReverse=opts?.reverse?.let { it.state=="ACTIVE" && !it.expired }==true
    val expiredReverse=opts?.reverse?.expired==true
    val expiredOffer=opts?.offer?.expired==true
    var shareBack by remember { mutableStateOf(!prompt.sending && !prompt.legacy && !expiredReverse) }
    var allowEdit by remember { mutableStateOf(false) }
    val editable=permitted && !busy
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},
        title={Text(if(prompt.sending) "邀请 ${prompt.peerName} 共享营业" else "接受 ${prompt.peerName} 的营业邀请")},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                if(prompt.legacy) {
                    Text("该邀请仅支持单向授权。",fontWeight=FontWeight.Medium)
                    Text(if(prompt.sending) "对方接受后可查看你的营业；修改权限可在共享管理中设置。"
                        else "接受后只能查看对方授权的营业，不会向对方共享你的营业。",
                        style=MaterialTheme.typography.bodySmall)
                } else if(prompt.sending) {
                    Text("共享我的营业",fontWeight=FontWeight.Medium)
                    Text("对方接受后生效；对方可选择同时共享自己的营业。",style=MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("允许对方修改我的营业",Modifier.weight(1f))
                        Switch(checked=allowEdit,enabled=editable && opts?.editEnabled==true,
                            onCheckedChange={allowEdit=it})
                    }
                    Text("有效期365天，从接受时开始。",style=MaterialTheme.typography.bodySmall)
                } else {
                    Text(if(opts?.offer?.senderAllowEdit==true) "对方允许你查看和修改营业" else "对方允许你查看营业",
                        fontWeight=FontWeight.Medium)
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("同时共享我的营业",Modifier.weight(1f))
                        Switch(checked=shareBack,enabled=editable && !existingReverse && !expiredReverse,
                            onCheckedChange={shareBack=it;if(!it)allowEdit=false})
                    }
                    if(existingReverse) Text("已存在反向授权，保持原有权限。",style=MaterialTheme.typography.bodySmall)
                    else if(expiredReverse) Text("反向授权已到期，本次仅接收；请在共享管理中处理原授权。",
                        style=MaterialTheme.typography.bodySmall)
                    else if(shareBack) Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("允许对方修改我的营业",Modifier.weight(1f))
                        Switch(checked=allowEdit,enabled=editable && opts?.editEnabled==true,
                            onCheckedChange={allowEdit=it})
                    }
                    Text("新授权从接受日生效，有效期365天。",style=MaterialTheme.typography.bodySmall)
                }
                if(expiredOffer) Text("此邀请已到期，请让对方重新邀请。",color=MaterialTheme.colorScheme.error)
            }
        },confirmButton={
            TextButton(enabled=editable && !expiredOffer,onClick={
                onConfirm(if(prompt.sending || prompt.legacy) false else shareBack,
                    if(prompt.legacy || existingReverse && !prompt.sending) false else allowEdit)
            }) { Text(if(prompt.sending) (if(prompt.legacy) "发送单向邀请" else "发送邀请")
                else if(prompt.legacy) "仅接受" else "确认接受") }
        },dismissButton={TextButton(enabled=!busy,onClick=onDismiss) { Text("取消") }})
}

/** Compact editor switch; the caller owns draft persistence. */
@Composable
internal fun BusinessRecordVisibilityToggle(checked:Boolean,enabled:Boolean,pendingLabel:String="",onChange:(Boolean)->Unit) {
    val label=pendingLabel.ifBlank { "共享" }
    val activeColor=Color(0xFF13A868)
    val trackColor=(if(checked) activeColor else MaterialTheme.colorScheme.outline)
        .copy(alpha=if(enabled) 1f else 0.45f)
    // Only the visual track is small. The entire label/control is a 48dp target.
    Column(Modifier.width(48.dp).heightIn(min=48.dp)
        .semantics { contentDescription=label }
        .toggleable(value=checked,enabled=enabled,role=Role.Switch,onValueChange=onChange),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        Text(label,style=MaterialTheme.typography.labelSmall,
            color=if(checked) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1)
        Spacer(Modifier.height(5.dp))
        Canvas(Modifier.size(width=32.dp,height=18.dp)) {
            drawRoundRect(trackColor,size=Size(size.width,size.height),
                cornerRadius=CornerRadius(size.height/2f))
            val radius=7.dp.toPx()
            drawCircle(Color.White.copy(alpha=if(enabled) 1f else 0.8f),radius=radius,
                center=Offset(if(checked) size.width-size.height/2f else size.height/2f,size.height/2f))
        }
    }
}

private val SharedBlue = Color(0xFF2468A5)
private fun sharedMoney(value: BigDecimal): String =
    "¥" + value.stripTrailingZeros().toPlainString()
private fun sharedDisplayMoney(details: JSONObject, key: String): String =
    if (!details.has(key) || details.isNull(key)) "—" else
        runCatching { sharedMoney(Policy.amount(details.getString(key))) }.getOrDefault("—")

/** Small display-only status icons. Neither changes sharing nor performs an accounting write. */
@Composable
internal fun BusinessShareStatusIcon(color:Color, confirmed:Boolean=false) {
    Canvas(Modifier.size(14.dp).semantics {
        contentDescription=if(confirmed) "已计入本账本" else "共享营业"
    }) {
        val w=size.width
        val h=size.height
        val stroke=1.5.dp.toPx()
        if(confirmed) {
            drawCircle(color,radius=w*0.42f,style=Stroke(stroke))
            drawLine(color,Offset(w*0.27f,h*0.50f),Offset(w*0.44f,h*0.67f),stroke)
            drawLine(color,Offset(w*0.44f,h*0.67f),Offset(w*0.74f,h*0.33f),stroke)
        } else {
            val left=Offset(w*0.22f,h*0.50f)
            val top=Offset(w*0.76f,h*0.20f)
            val bottom=Offset(w*0.76f,h*0.80f)
            drawLine(color,left,top,stroke)
            drawLine(color,left,bottom,stroke)
            listOf(left,top,bottom).forEach { drawCircle(color,radius=w*0.13f,center=it) }
        }
    }
}

/** Permission is an authorization indicator, not a financial-edit admission. */
@Composable
internal fun BusinessSharePermissionIcon(color:Color,allowEdit:Boolean,abnormal:Boolean=false) {
    Canvas(Modifier.size(14.dp).semantics {
        contentDescription=if(abnormal) "共享事项需要处理" else if(allowEdit) "允许修改" else "仅查看"
    }) {
        val w=size.width
        val h=size.height
        val stroke=1.5.dp.toPx()
        if(abnormal) {
            drawCircle(color,radius=w*0.42f,style=Stroke(stroke))
            drawLine(color,Offset(w*0.5f,h*0.25f),Offset(w*0.5f,h*0.56f),stroke)
            drawCircle(color,radius=stroke/2,center=Offset(w*0.5f,h*0.72f))
        } else if(allowEdit) {
            val path=androidx.compose.ui.graphics.Path().apply {
                moveTo(w*0.18f,h*0.82f)
                lineTo(w*0.25f,h*0.52f)
                lineTo(w*0.68f,h*0.09f)
                lineTo(w*0.91f,h*0.32f)
                lineTo(w*0.48f,h*0.75f)
                close()
            }
            drawPath(path,color,style=Stroke(stroke))
            drawLine(color,Offset(w*0.58f,h*0.20f),Offset(w*0.80f,h*0.42f),stroke)
        } else {
            val path=androidx.compose.ui.graphics.Path().apply {
                moveTo(w*0.06f,h*0.50f)
                quadraticBezierTo(w*0.50f,-h*0.12f,w*0.94f,h*0.50f)
                quadraticBezierTo(w*0.50f,h*1.12f,w*0.06f,h*0.50f)
                close()
            }
            drawPath(path,color,style=Stroke(stroke))
            drawCircle(color,radius=w*0.15f,style=Stroke(stroke))
        }
    }
}

/** Shared snapshots remain separate from native business records and settlement. */
@Composable
private fun SharedBusinessRecordCard(sale: Sale, editing: Boolean,
    confirmed:Boolean, permission:Boolean?, abnormal:Boolean, onOpen: () -> Unit) {
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = if (editing) Color(0xFFE1EEFC) else Color(0xFFF1F6FC))) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(sale.place, modifier = Modifier.weight(1f,fill=false), fontWeight = FontWeight.Bold,
                        color = Color(0xFF202124), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BusinessShareStatusIcon(SharedBlue)
                    if(permission!=null) BusinessSharePermissionIcon(SharedBlue,permission)
                    if(confirmed) BusinessShareStatusIcon(Color(0xFF13A868),confirmed=true)
                    if(abnormal) BusinessSharePermissionIcon(Color(0xFFD97706),false,abnormal=true)
                }
                Text(sharedMoney(sale.amount), color = SharedBlue, fontWeight = FontWeight.SemiBold)
            }
            Text("微信 ${sharedDisplayMoney(sale.details, "wechat_income")}   支付宝 ${sharedDisplayMoney(sale.details, "alipay_income")}   现金 ${sharedDisplayMoney(sale.details, "cash_income")}",
                style = MaterialTheme.typography.bodySmall, color = Color.DarkGray)
        }
    }
}

