package com.tianxian.fruit.sync

import org.json.JSONObject
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

internal data class UnifiedMember(val lo:String,val hi:String,val inviter:String,val state:String,val revision:Long) {
    fun other(book:String):String = when(book) { lo -> hi; hi -> lo; else -> error("成员不属于当前账本") }
}
internal data class UnifiedGrant(val source:String,val recipient:String,val module:SharingModule,
    val state:String,val access:SharingAccess,val cost:Boolean,val revision:Long) {
    fun other(book:String):String = when(book) { source -> recipient; recipient -> source; else -> error("授权不属于当前账本") }
}
internal data class UnifiedAccountInvite(val id:String,val source:String,val sourceName:String,
    val recipientName:String,val direction:String,val revision:Long)
internal data class UnifiedCenter(val members:List<UnifiedMember>,val grants:List<UnifiedGrant>,
    val accountInvites:List<UnifiedAccountInvite>,val labels:Map<String,String>)
internal data class SharedBusinessRow(val id:String,val store:String,val revenue:String,
    val version:Long,val mapped:Boolean,val targetStoreId:String?=null,
    val referenceRecordId:String?=null,val referenceSourceVersion:Long?=null,val referenceKnown:Boolean=false,
    val directOriginal:Boolean=false)
internal data class SharedBusinessDay(val rows:List<SharedBusinessRow>,val blocked:Int)
internal data class SharedBusinessTarget(val id:String,val name:String)
internal data class SharedBusinessMapping(val kind:String,val sourceId:String,val name:String,
    val targetId:String?,val revision:Long,val previousTargetId:String?=null,val previousGrantRevision:Long?=null)
internal data class SharedBusinessMappings(val rows:List<SharedBusinessMapping>,
    val targets:Map<String,List<SharedBusinessTarget>>)

internal data class BusinessPostingPreference(val enabled:Boolean,val effectiveDay:String,val revision:Long)
internal data class BusinessPostingPreviewRow(val id:String,val version:Long,val clear:Boolean,val reasons:List<String>)
internal data class BusinessPostingPreview(val preferenceRevision:Long,val rows:List<BusinessPostingPreviewRow>,val blocked:Int)

internal data class SharedBusinessSyncPage(val updated:Int,val held:Int,val nextStore:String?)

internal data class SharedEditCollector(val id:String,val name:String,val wechat:String,val alipay:String,val cash:String)
internal data class SharedEditSnapshot(val rowId:String,val version:Long,val collectors:List<SharedEditCollector>,val revenue:String,val deleteOnly:Boolean=false)

internal data class SharedOwnSummary(val version:Long,val hasOwn:Boolean,val own:String,val shared:String,val total:String,
    val current:Boolean,val sources:Int,val collectors:List<SharedBusinessTarget>,val closedReference:Boolean=false)

internal class UnifiedSharingClient(private val session:CloudSession, bookId:String) {
    val book = canonical(bookId)
    companion object {
        fun canonical(value:String):String = UUID.fromString(value).toString().also {
            require(it.equals(value,ignoreCase=true)) { "账本身份无效" }
        }
    }
    private fun request(method:String,path:String,body:JSONObject?=null):JSONObject {
        require(path.startsWith("/api/v1/unified-sharing/"))
        val base=session.baseUrl.trim().trimEnd('/')
        require(base.startsWith("https://") || base.startsWith("http://"))
        val conn=URL(base+path).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects=false
            conn.requestMethod=method
            conn.connectTimeout=8000
            conn.readTimeout=12000
            conn.setRequestProperty("Authorization","Bearer ${session.token}")
            conn.setRequestProperty("Accept","application/json")
            if(body!=null) {
                conn.doOutput=true
                conn.setRequestProperty("Content-Type","application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status=conn.responseCode
            if(status !in 200..299) {
                // Show only reviewed, static server diagnostics. Never expose an arbitrary body.
                val reason=if(status==409) runCatching{
                    val raw=conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use{ reader ->
                        val buf=CharArray(2048)
                        val n=reader.read(buf)
                        if(n in 1..2047)String(buf,0,n) else ""
                    }.orEmpty()
                    sharedBusinessConflictReason(JSONObject(raw).optString("detail"))
                }.getOrNull() else null
                throw CloudApiException(status,reason ?: when(status) {
                    401 -> "登录已过期，请重新登录"
                    403,404 -> "当前账本未获得共享管理权限"
                    409 -> "共享配置或账务核对未通过（HTTP 409），请核对原始记录"
                    else -> "共享服务 HTTP $status"
                })
            }
            val raw=conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return JSONObject(raw)
        } finally { conn.disconnect() }
    }
    private val prefix="/api/v1/unified-sharing"
    fun supported():Boolean = try {
        val c=request("GET","$prefix/capabilities")
        c.optInt("version")==2 && c.optBoolean("grant_management") && c.optBoolean("member_management") && c.optBoolean("account_invites")
    } catch(e:CloudApiException) { if(e.statusCode in setOf(403,404,503)) false else throw e }
    fun formalBusinessSupported():Boolean = try {
        val c=request("GET","$prefix/capabilities")
        c.optInt("version")==2 && c.optBoolean("business_formal_v96") && c.optBoolean("business_isolated_promote")
    }catch(e:CloudApiException){if(e.statusCode in setOf(403,404,503))false else throw e}
    private fun <T> rows(array:JSONArray,parse:(JSONObject)->T):List<T> =
        (0 until array.length()).map { parse(array.getJSONObject(it)) }
    fun center():UnifiedCenter {
        val c=request("GET","$prefix/center?book=$book")
        val members=rows(c.getJSONArray("members")) { j ->
            UnifiedMember(canonical(j.getString("book_lo")),canonical(j.getString("book_hi")),
                canonical(j.getString("inviter_book_id")),j.getString("state"),j.getLong("revision")).also {
                require(it.lo<it.hi && it.other(book)!=book && it.inviter in setOf(it.lo,it.hi) &&
                    it.revision>0 && it.state in setOf("INVITED","ACTIVE","DECLINED","CLOSED"))
            }
        }
        val grants=rows(c.getJSONArray("grants")) { j ->
            UnifiedGrant(canonical(j.getString("source_book_id")),canonical(j.getString("recipient_book_id")),
                SharingModule.valueOf(j.getString("module")),j.getString("state"),
                SharingAccess.valueOf(j.getString("access_level")),j.getBoolean("cost_visible"),j.getLong("revision")).also {
                require(it.other(book)!=book && it.revision>0 && it.access!=SharingAccess.NONE &&
                    it.state in setOf("REQUESTED","OFFERED","ACTIVE","REJECTED","REVOKED") &&
                    (!it.cost || it.module==SharingModule.INVENTORY) &&
                    (it.state!="REQUESTED" || it.source==book))
            }
        }
        require(members.distinctBy { it.other(book) }.size==members.size)
        require(grants.distinctBy { Triple(it.source,it.recipient,it.module) }.size==grants.size)
        val invites=rows(c.getJSONArray("account_invites")) { j ->
            UnifiedAccountInvite(canonical(j.getString("id")),canonical(j.getString("source_book_id")),
                j.getString("source_username"),j.getString("recipient_username"),j.getString("direction"),j.getLong("revision")).also {
                require(it.revision>0 && j.getString("state")=="PENDING" &&
                    ((it.direction=="OUT" && it.source==book) || (it.direction=="IN" && it.source!=book)))
            }
        }
        require(invites.distinctBy { it.id }.size==invites.size)
        val allowed=(members.map{it.other(book)}+grants.map{it.other(book)}).toSet()
        val names=c.getJSONObject("member_labels")
        val labels=names.keys().asSequence().associate { key ->
            canonical(key).also { require(it in allowed) } to names.getString(key)
        }
        return UnifiedCenter(members,grants,invites,labels)
    }
    private fun scope(source:String,recipient:String,module:SharingModule,revision:Long):JSONObject {
        require(source!=recipient && (source==book || recipient==book) && revision>=0)
        return JSONObject().put("source",canonical(source)).put("recipient",canonical(recipient))
            .put("module",module.name).put("expected_revision",revision)
    }
    fun inviteAccount(username:String) {
        val name=username.trim()
        require(name.isNotBlank() && name.length<=64)
        request("POST","$prefix/accounts/invite",JSONObject().put("book",book).put("username",name))
    }
    fun accountDecision(invite:UnifiedAccountInvite,action:String) {
        require(if(invite.direction=="OUT") action=="CANCEL" && invite.source==book
            else invite.direction=="IN" && action in setOf("ACCEPT","DECLINE"))
        request("POST","$prefix/accounts/decision",JSONObject().put("book",book)
            .put("invitation",invite.id).put("action",action).put("expected_revision",invite.revision))
    }
    fun memberDecision(other:String,action:String,revision:Long) {
        require(canonical(other)!=book && revision>=0 && action in setOf("ACCEPT","DECLINE","CLOSE"))
        request("POST","$prefix/members/decision",JSONObject().put("book",book)
            .put("other",canonical(other)).put("action",action).put("expected_revision",revision))
    }
    fun offer(other:String,module:SharingModule,access:SharingAccess,cost:Boolean,revision:Long) {
        require(access!=SharingAccess.NONE && (!cost || module==SharingModule.INVENTORY))
        request("POST","$prefix/offer",scope(book,canonical(other),module,revision)
            .put("access",access.name).put("cost_visible",cost))
    }
    fun decide(grant:UnifiedGrant,action:String) {
        require(if(grant.source==book) action in setOf("DENY","REVOKE")
            else grant.recipient==book && action in setOf("ACCEPT","DECLINE","LEAVE"))
        request("POST","$prefix/decision",scope(grant.source,grant.recipient,grant.module,grant.revision)
            .put("action",action))
    }
    fun historicalBusinessSupported(day:String,serverDay:String):Boolean {
        val age=java.time.temporal.ChronoUnit.DAYS.between(
            java.time.LocalDate.parse(day),java.time.LocalDate.parse(serverDay))
        if(age !in 1L..366L)return false
        val c=request("GET","$prefix/capabilities")
        return c.optInt("version")==2 && c.optBoolean("business_historical_lifecycle_v101")
    }

    fun directBusinessCapabilities():Pair<Boolean,Boolean> {
        val c=request("GET","$prefix/capabilities")
        val read=c.optInt("version")==2 && c.optBoolean("business_data") && c.optBoolean("business_direct_access_v101")
        return read to (read && c.optBoolean("business_direct_edit_v101"))
    }
    fun businessReadSupported():Boolean {
        val c=request("GET","$prefix/capabilities")
        return c.optInt("version")==2 && c.optBoolean("business_data") && c.optBoolean("business_mapping")
    }
    private fun businessQuery(g:UnifiedGrant):String {
        require(g.recipient==book && g.source!=book && g.module==SharingModule.BUSINESS &&
            g.state=="ACTIVE" && g.revision>0)
        return "source=${canonical(g.source)}&recipient=$book&grant_revision=${g.revision}"
    }
    private fun checkedBusiness(g:UnifiedGrant,result:JSONObject):JSONObject {
        require(canonical(result.getString("source_book_id"))==g.source &&
            canonical(result.getString("recipient_book_id"))==book && result.getLong("grant_revision")==g.revision)
        return result
    }
    fun businessDay(g:UnifiedGrant,date:String):SharedBusinessDay {
        require(java.time.LocalDate.parse(date).toString()==date)
        val j=checkedBusiness(g,request("GET","$prefix/business/day?${businessQuery(g)}&day=$date"))
        require(j.getString("date")==date && !j.getBoolean("posting_supported") && !j.getBoolean("edit_supported"))
        val data=rows(j.getJSONArray("rows")) { row ->
            require(canonical(row.getString("source_book_id"))==g.source && row.getString("date")==date)
            require(!row.getBoolean("posting_allowed") && !row.getBoolean("edit_allowed"))
            SharedBusinessRow(row.getString("original_record_id"),row.getString("store_name"),
                row.getString("revenue"),row.getLong("row_version"),row.getBoolean("mappings_complete"),
                if(row.isNull("target_store_sync_id")) null else row.getString("target_store_sync_id"),
                if(row.isNull("reference_record_id")) null else row.getString("reference_record_id"),
                if(row.isNull("reference_source_version")) null else row.getLong("reference_source_version"),
                row.has("reference_record_id") && row.has("reference_source_version") && row.has("direct_original"),
                row.optBoolean("direct_original",false)).also {
                require(it.id.isNotBlank() && it.version>0 &&
                    it.revenue.matches(Regex("[0-9]{1,12}\\.[0-9]{2}")))
                require((it.referenceRecordId==null)==(it.referenceSourceVersion==null))
                if(it.referenceRecordId!=null) require(it.referenceKnown && canonical(it.referenceRecordId)==it.referenceRecordId && it.referenceSourceVersion!! in 1..it.version)
            }
        }
        require(data.distinctBy{it.id}.size==data.size)
        return SharedBusinessDay(data,j.getInt("blocked_count").also{require(it>=0)})
    }
    private fun parseMappings(g:UnifiedGrant,j:JSONObject):SharedBusinessMappings {
        checkedBusiness(g,j)
        val kinds=listOf("LOCATION","COLLECTOR")
        val targets=kinds.associateWith { kind ->
            rows(j.getJSONObject("targets").getJSONArray(kind)) {
                SharedBusinessTarget(it.getString("sync_id"),it.getString("name")).also { t->require(t.id.isNotBlank()) }
            }.also { list->require(list.distinctBy{it.id}.size==list.size) }
        }
        val data=rows(j.getJSONArray("rows")) { row ->
            SharedBusinessMapping(row.getString("kind"),row.getString("source_sync_id"),row.getString("source_name"),
                if(row.isNull("target_sync_id")) null else row.getString("target_sync_id"),row.getLong("revision"),
                if(row.isNull("previous_target_sync_id")) null else row.getString("previous_target_sync_id"),
                if(row.isNull("previous_grant_revision")) null else row.getLong("previous_grant_revision")).also {
                require(it.kind in kinds && it.sourceId.isNotBlank() && it.revision>=0)
                require(it.targetId==null || targets.getValue(it.kind).any { t->t.id==it.targetId })
                val previous=it.previousTargetId
                val previousGrant=it.previousGrantRevision
                require((previous==null)==(previousGrant==null))
                if(previous!=null) require(it.targetId==null && it.revision>0 &&
                    previousGrant!=null && previousGrant in 1L until g.revision &&
                    targets.getValue(it.kind).any { t->t.id==previous })
            }
        }
        require(data.distinctBy{it.kind to it.sourceId}.size==data.size)
        return SharedBusinessMappings(data,targets)
    }
    fun businessMappings(g:UnifiedGrant):SharedBusinessMappings =
        parseMappings(g,request("GET","$prefix/business/mappings?${businessQuery(g)}"))

    fun mappingRenewSupported():Boolean {
        val c=request("GET","$prefix/capabilities")
        return c.optInt("version")==2 && c.optBoolean("business_mapping_renew_v101")
    }

    /** Explicitly confirm previous stable IDs. No preference change or automatic POST retry. */
    fun renewBusinessMappings(g:UnifiedGrant,old:SharedBusinessMappings):SharedBusinessMappings {
        businessQuery(g)
        check(mappingRenewSupported()){"服务器未开放原映射确认"}
        val candidates=old.rows.filter{it.previousTargetId!=null}
        require(candidates.size in 1..100 && candidates.distinctBy{it.kind to it.sourceId}.size==candidates.size)
        val items=JSONArray()
        for(r in candidates){
            val target=requireNotNull(r.previousTargetId)
            val previousGrant=requireNotNull(r.previousGrantRevision)
            require(r.targetId==null && r.revision>0 && previousGrant in 1L until g.revision &&
                old.targets.getValue(r.kind).any{it.id==target})
            items.put(JSONObject().put("kind",r.kind).put("source_sync_id",r.sourceId)
                .put("target_sync_id",target).put("expected_revision",r.revision)
                .put("previous_grant_revision",previousGrant))
        }
        val result=parseMappings(g,request("POST","$prefix/business/mappings/renew",
            JSONObject().put("source",g.source).put("recipient",book).put("grant_revision",g.revision).put("items",items)))
        require(candidates.all{r->result.rows.singleOrNull{it.kind==r.kind && it.sourceId==r.sourceId}
            ?.let{it.targetId==r.previousTargetId && it.revision==r.revision+1 && it.previousTargetId==null}==true})
        return result
    }

    fun setBusinessMapping(g:UnifiedGrant,row:SharedBusinessMapping,target:SharedBusinessTarget):SharedBusinessMappings {
        businessQuery(g)
        require(row.kind in setOf("LOCATION","COLLECTOR") && row.revision>=0)
        return parseMappings(g,request("POST","$prefix/business/mappings",
            JSONObject().put("source",g.source).put("recipient",book).put("grant_revision",g.revision)
                .put("kind",row.kind).put("source_sync_id",row.sourceId).put("target_sync_id",target.id)
                .put("expected_revision",row.revision)))
    }

    fun businessPlanSupported():Boolean {
        val c=request("GET","$prefix/capabilities")
        return c.optInt("version")==2 && c.optBoolean("business_posting_plan") &&
            !c.optBoolean("business_posting")
    }

    private fun parsePostingPreference(g:UnifiedGrant,j:JSONObject):BusinessPostingPreference {
        checkedBusiness(g,j)
        require(!j.getBoolean("posting_supported"))
        return BusinessPostingPreference(j.getBoolean("enabled"),j.getString("effective_day"),j.getLong("revision")).also {
            require(java.time.LocalDate.parse(it.effectiveDay).toString()==it.effectiveDay && it.revision>=0)
            require(!it.enabled || it.revision>0)
        }
    }

    fun postingPreference(g:UnifiedGrant):BusinessPostingPreference =
        parsePostingPreference(g,request("GET","$prefix/business/posting-preference?${businessQuery(g)}"))

    fun savePostingPreference(g:UnifiedGrant,old:BusinessPostingPreference,enabled:Boolean,day:String):BusinessPostingPreference {
        businessQuery(g)
        require(java.time.LocalDate.parse(day).toString()==day && old.revision>=0)
        return parsePostingPreference(g,request("POST","$prefix/business/posting-preference",
            JSONObject().put("source",g.source).put("recipient",book).put("grant_revision",g.revision)
                .put("enabled",enabled).put("effective_day",day).put("expected_revision",old.revision)))
    }

    fun postingPreview(g:UnifiedGrant,day:String):BusinessPostingPreview {
        require(java.time.LocalDate.parse(day).toString()==day)
        val j=checkedBusiness(g,request("GET","$prefix/business/posting-preview?${businessQuery(g)}&day=$day"))
        require(j.getString("date")==day && !j.getBoolean("posting_supported"))
        val data=rows(j.getJSONArray("rows")) { row ->
            require(!row.getBoolean("posting_allowed"))
            val reasonArray=row.getJSONArray("reasons")
            BusinessPostingPreviewRow(row.getString("original_record_id"),row.getLong("row_version"),
                row.getBoolean("preflight_clear"),(0 until reasonArray.length()).map{reasonArray.getString(it)}).also {
                require(it.id.isNotBlank() && it.version>0 && it.clear==it.reasons.isEmpty())
            }
        }
        require(data.distinctBy{it.id}.size==data.size)
        return BusinessPostingPreview(j.getLong("preference_revision").also{require(it>=0)},data,j.getInt("blocked_count").also{require(it>=0)})
    }

    internal data class FencePage(val rows:List<JSONObject>,val nextAfter:String?)
    /** RC17E: identity-only snapshot; never infer release from absent rows. */
    fun fenceSnapshot(deviceId:String,after:String):FencePage? {
        require(deviceId.length in 8..64 && (after.isEmpty() || canonical(after)==after))
        val encoded=java.net.URLEncoder.encode(deviceId,"UTF-8")
        val j=try {
            request("GET","$prefix/business/isolated-fence-snapshot?book=$book&device_id=$encoded&after=$after&limit=50")
        }catch(e:CloudApiException){if(e.statusCode in setOf(403,404))return null;throw e}
        require(j.getBoolean("isolated_only") && j.getInt("version")==1 && j.getString("book")==book)
        val records=rows(j.getJSONArray("rows")){it}
        require(records.size<=50)
        var previous=after
        records.forEach{f->
            val id=f.getString("record")
            require(canonical(id)==id && id>previous && f.getString("book")==book)
            require(f.getLong("version")>0 && f.getString("state") in setOf("PROTECTED","RELEASED"))
            val day=f.getString("day");val store=f.getString("store")
            require(java.time.LocalDate.parse(day).toString()==day && store.isNotBlank() && store.length<=80 && store==store.trim())
            require(UUID.nameUUIDFromBytes(("store_daily_record|"+day+"|"+store).toByteArray(Charsets.UTF_8)).toString()==id)
            previous=id
        }
        val next=if(j.isNull("next_after"))null else j.getString("next_after")
        require(next==null || (records.isNotEmpty() && next==previous))
        return FencePage(records,next)
    }

    /** RC14 isolated background admission. Never falls back to the manual
     * posting routes, and never sends client-side financial amounts. */
    fun backgroundAdmission(deviceId:String):String? {
        require(deviceId.length in 8..64)
        val encoded=java.net.URLEncoder.encode(deviceId,"UTF-8")
        val j=try {
            request("GET","$prefix/business/isolated-sync-admission?recipient=$book&device_id=$encoded")
        } catch(e:CloudApiException) {
            if(e.statusCode in setOf(403,404)) return null
            throw e
        }
        require(j.getBoolean("isolated_only") && j.getBoolean("background_sync") &&
            j.getInt("version")==1 && canonical(j.getString("recipient"))==book)
        val day=j.getString("day")
        require(java.time.LocalDate.parse(day).toString()==day)
        return day
    }
    fun backgroundPage(deviceId:String,day:String,after:String):SharedBusinessSyncPage {
        require(deviceId.length in 8..64 && after.length<=80 &&
            java.time.LocalDate.parse(day).toString()==day)
        val j=request("POST","$prefix/business/isolated-sync",
            JSONObject().put("recipient",book).put("device_id",deviceId).put("day",day)
                .put("after_store",after).put("limit",10))
        require(j.getBoolean("isolated_only") && j.getInt("version")==1 &&
            canonical(j.getString("recipient"))==book && j.getString("day")==day)
        val statuses=setOf("committed","retracted","unchanged","blocked","failed",
            "closed_pure_shared","pending_own_sale","pending_target_tombstone","pending_rc7_reconciliation")
        val data=rows(j.getJSONArray("results")) {
            val store=it.getString("target_store")
            val status=it.getString("status")
            require(store.length in 1..80 && store!=after && status in statuses)
            store to status
        }
        require(data.size<=10 && data.distinctBy{it.first}.size==data.size)
        val cursor=if(j.isNull("next_store")) null else j.getString("next_store")
        require(cursor==null || (data.size==10 && cursor==data.last().first && cursor!=after))
        return SharedBusinessSyncPage(data.count{it.second in setOf("committed","retracted")},
            data.count{it.second !in setOf("committed","retracted","unchanged","closed_pure_shared")},cursor)
    }

    fun sameSession(current:CloudSession?):Boolean = current==session
    fun isolatedSharedEditSupported():Boolean {
        val c=request("GET","$prefix/capabilities")
        return c.optInt("version")==2 && c.optBoolean("business_isolated_edit") && !c.optBoolean("business_edit")
    }
    // V100: only a server advertising the guarded deletion contract admits
    // source-owner edits. Incoming edits retain the existing EDIT grant check.
    fun sharedOriginalLifecycleSupported():Boolean {
        val c=request("GET","$prefix/capabilities")
        return c.optInt("version")==2 && c.optBoolean("business_isolated_edit") &&
            c.optBoolean("business_shared_delete_v100") && !c.optBoolean("business_edit")
    }
    private fun editBody(g:UnifiedGrant,day:String,rowId:String,deviceId:String):JSONObject {
        if(g.source==book) {
            require(g.module==SharingModule.BUSINESS && g.state=="ACTIVE" && g.recipient!=book &&
                g.access!=SharingAccess.NONE && g.revision>0)
            check(sharedOriginalLifecycleSupported()) { "服务器尚未开启原始营业更正" }
        } else {
            businessQuery(g)
            require(g.access==SharingAccess.EDIT)
        }
        require(rowId.length in 1..80 && deviceId.length in 8..64 &&
            java.time.LocalDate.parse(day).toString()==day)
        return JSONObject().put("source",g.source).put("recipient",g.recipient).put("grant_revision",g.revision)
            .put("day",day).put("original_record_id",rowId).put("device_id",deviceId)
    }
    private fun checkEditScope(j:JSONObject,g:UnifiedGrant,day:String,rowId:String) {
        require(j.getBoolean("isolated_only") && canonical(j.getString("source"))==g.source &&
            canonical(j.getString("recipient"))==g.recipient && j.getLong("grant_revision")==g.revision &&
            j.getString("day")==day && j.getString("original_record_id")==rowId)
    }
    fun readSharedEdit(g:UnifiedGrant,day:String,row:SharedBusinessRow,deviceId:String):SharedEditSnapshot {
        val j=request("POST","$prefix/business/isolated-shared-edit-read",editBody(g,day,row.id,deviceId))
        checkEditScope(j,g,day,row.id)
        val version=j.getLong("row_version")
        // Source-owner candidates are local identity hints only; accept the
        // authoritative positive version after the server proves exact posting.
        require(version>0 && (version==row.version || (g.source==book && row.version==0L)))
        val collectors=rows(j.getJSONArray("collectors")) { c ->
            SharedEditCollector(c.getString("partner_sync_id"),c.getString("name"),c.getString("wechat_income"),
                c.getString("alipay_income"),c.getString("cash_income")).also {
                require(it.id.length in 1..80)
                listOf(it.wechat,it.alipay,it.cash).forEach { amount -> checkedEditMoney(amount) }
            }
        }
        require(collectors.size in 1..12 && collectors.distinctBy{it.id}.size==collectors.size)
        val revenue=j.getString("revenue")
        require(checkedEditMoney(revenue)==collectors.flatMap{listOf(it.wechat,it.alipay,it.cash)}
            .fold(java.math.BigDecimal.ZERO){total,amount->total+checkedEditMoney(amount)}.setScale(2))
        val deleteOnly=j.optBoolean("delete_only",false)
        require(!deleteOnly || g.source==book)
        return SharedEditSnapshot(row.id,version,collectors,revenue,deleteOnly)
    }
    private fun checkedEditMoney(value:String):java.math.BigDecimal {
        require(value.matches(Regex("(0|[1-9][0-9]{0,6})\\.[0-9]{2}")))
        return java.math.BigDecimal(value)
    }
    fun commitSharedEdit(g:UnifiedGrant,day:String,old:SharedEditSnapshot,collectors:List<SharedEditCollector>,
                         deviceId:String,operation:String):Long {
        require(!old.deleteOnly && collectors.map{it.id}==old.collectors.map{it.id} && collectors.size in 1..12 && old.version>0)
        val total=collectors.flatMap{listOf(it.wechat,it.alipay,it.cash)}
            .fold(java.math.BigDecimal.ZERO){sum,amount->sum+checkedEditMoney(amount)}.setScale(2)
        require(total.signum()>0)
        val body=editBody(g,day,old.rowId,deviceId).put("row_version",old.version)
            .put("operation_id",canonical(operation)).put("collectors",JSONArray().also { array ->
                collectors.forEach { c -> array.put(JSONObject().put("partner_sync_id",c.id)
                    .put("wechat_income",c.wechat).put("alipay_income",c.alipay).put("cash_income",c.cash)) }
            })
        val j=request("POST","$prefix/business/isolated-shared-edit-commit",body)
        checkEditScope(j,g,day,old.rowId)
        require(j.getBoolean("isolated_shared_edit") && j.getString("status") in setOf("committed","already_committed") &&
            canonical(j.getString("operation_id"))==canonical(operation) && checkedEditMoney(j.getString("revenue"))==total)
        return j.getLong("row_version").also { require(it==old.version+1L) }
    }

    fun deleteSharedOriginal(g:UnifiedGrant,day:String,old:SharedEditSnapshot,deviceId:String,
                             operation:String):Long {
        check(sharedOriginalLifecycleSupported()) { "服务器尚未开启原始营业删除" }
        require(old.version>0)
        val body=editBody(g,day,old.rowId,deviceId).put("row_version",old.version)
            .put("operation_id",canonical(operation))
        val j=request("POST","$prefix/business/isolated-shared-delete-commit",body)
        require(j.getBoolean("shared_original_deleted_v100") && j.getBoolean("deleted") &&
            j.getString("status") in setOf("committed","already_committed") &&
            canonical(j.getString("operation_id"))==canonical(operation) &&
            canonical(j.getString("source"))==g.source && canonical(j.getString("recipient"))==g.recipient &&
            j.getString("day")==day && j.getString("original_record_id")==old.rowId)
        return j.getLong("row_version").also { require(it==old.version+1L) }
    }

    internal data class OwnLifecycleSnapshot(val version:Long,val own:String,val shared:String,
        val total:String,val collectors:List<SharedEditCollector>,val expense:String,val opening:String,val closing:String)
    fun isolatedOwnLifecycleSupported():Boolean {
        val c=request("GET","$prefix/capabilities")
        return c.optInt("version")==2 && c.optBoolean("business_isolated_own_lifecycle") && !c.optBoolean("business_posting")
    }
    private fun checkOwnLifecycleScope(j:JSONObject,day:String,store:String,version:Long) {
        require(j.getBoolean("isolated_only") && canonical(j.getString("recipient"))==book &&
            j.getString("day")==day && j.getString("target_store")==store && j.getLong("target_version")==version)
    }
    fun readOwnLifecycle(day:String,store:String,device:String,expected:SharedOwnSummary):OwnLifecycleSnapshot {
        require(expected.hasOwn && expected.current)
        val j=request("POST","$prefix/business/isolated-own-lifecycle-read",ownScope(day,store,device))
        checkOwnLifecycleScope(j,day,store,expected.version)
        require(j.getBoolean("has_own"))
        val own=j.getString("own_revenue");val shared=j.getString("shared_revenue");val total=j.getString("aggregate_revenue")
        require(own==expected.own && shared==expected.shared && total==expected.total &&
            checkedEditMoney(own)+checkedEditMoney(shared)==checkedEditMoney(total))
        val cs=rows(j.getJSONArray("collectors")) {
            SharedEditCollector(it.getString("partner_sync_id"),it.getString("name"),
                it.getString("wechat_income"),it.getString("alipay_income"),it.getString("cash_income"))
        }
        require(cs.size in 1..12 && cs.distinctBy{it.id}.size==cs.size && cs.all{it.id.length in 1..80})
        val sum=cs.flatMap{listOf(it.wechat,it.alipay,it.cash)}.fold(java.math.BigDecimal.ZERO){a,v->a+checkedEditMoney(v)}
        require(sum.compareTo(checkedEditMoney(own))==0)
        val e=j.getString("expense");val o=j.getString("opening_stock_value");val f=j.getString("stock_left_value")
        listOf(e,o,f).forEach{checkedEditMoney(it)}
        return OwnLifecycleSnapshot(expected.version,own,shared,total,cs,e,o,f)
    }
    fun commitOwnLifecycle(day:String,store:String,device:String,old:OwnLifecycleSnapshot,
        delete:Boolean,collectors:List<SharedEditCollector>,expense:String,opening:String,closing:String,
        stillActive:()->Boolean):Long {
        val op=UUID.randomUUID().toString()
        val body=ownScope(day,store,device).put("target_version",old.version).put("operation_id",op)
            .put("action",if(delete)"DELETE" else "EDIT")
        val own=if(delete)java.math.BigDecimal.ZERO else {
            require(collectors.map{it.id}==old.collectors.map{it.id} && collectors.size in 1..12)
            listOf(expense,opening,closing).forEach{checkedEditMoney(it)}
            body.put("expense",expense).put("opening_stock_value",opening).put("stock_left_value",closing)
            body.put("collectors",JSONArray().also{a->collectors.forEach{c->
                a.put(JSONObject().put("partner_sync_id",c.id).put("wechat_income",c.wechat)
                    .put("alipay_income",c.alipay).put("cash_income",c.cash))
            }})
            collectors.fold(java.math.BigDecimal.ZERO){sum,c->
                val net=checkedEditMoney(c.wechat)+checkedEditMoney(c.alipay)+checkedEditMoney(c.cash)
                require(net.signum()>0);sum+net
            }
        }
        val shared=checkedEditMoney(old.shared);val total=own+shared
        check(stillActive())
        val p=request("POST","$prefix/business/isolated-own-lifecycle-preview",body)
        checkOwnLifecycleScope(p,day,store,old.version)
        require(p.getBoolean("has_own")==!delete &&
            checkedEditMoney(p.getString("own_revenue")).compareTo(own)==0 &&
            checkedEditMoney(p.getString("shared_revenue")).compareTo(shared)==0 &&
            checkedEditMoney(p.getString("aggregate_revenue")).compareTo(total)==0)
        val proof=p.getString("expected_digest");require(proof.matches(Regex("[0-9a-f]{64}")))
        check(stillActive())
        val result=request("POST","$prefix/business/isolated-own-lifecycle-commit",body.put("expected_digest",proof))
        require(result.getBoolean("isolated_only") && result.getString("status")=="committed" &&
            canonical(result.getString("book_id"))==book && canonical(result.getString("operation_id"))==op &&
            java.math.BigDecimal(result.getString("revenue")).compareTo(total)==0)
        val sid=UUID.nameUUIDFromBytes(("store_daily_record|"+day+"|"+store).toByteArray(Charsets.UTF_8)).toString()
        require(result.getString("record_sync_id")==sid)
        return result.getLong("row_version").also{require(it==old.version+1)}
    }

    // RC17G: exact owner-only natural / following-morning source workflow.
    internal data class OvernightCollector(val id:String,val name:String,val naturalRevision:Long,
        val previousRevision:Long,val followingRevision:Long,val natural:List<String>,
        val previous:List<String>,val deduct:List<Boolean>,val following:List<String>,val recorded:List<Boolean>)
    internal data class OvernightSnapshot(val version:Long,val own:String,val shared:String,
        val linkedCount:Int,val collectors:List<OvernightCollector>,val source:Boolean)
    private val overnightChannels=listOf("wechat","alipay","cash")
    fun isolatedOvernightEditSupported():Boolean {
        val c=request("GET","$prefix/capabilities")
        return c.optInt("version")==2 && c.optBoolean("business_isolated_own_overnight_edit") && !c.optBoolean("business_posting")
    }
    private fun overnightScope(day:String,store:String,device:String,source:Boolean):JSONObject =
        ownScope(day,store,device).apply{if(source){remove("recipient");put("source",book)}}
    private fun overnightPath(source:Boolean,action:String)=
        "$prefix/business/isolated-"+(if(source)"source" else "own")+"-overnight-"+action
    private fun verifyOvernightScope(j:JSONObject,day:String,store:String,source:Boolean) {
        require(j.getBoolean("isolated_only") && canonical(j.getString(if(source)"source" else "recipient"))==book &&
            j.getString("day")==day && j.getString("target_store")==store)
    }
    private fun readOvernightAmounts(j:JSONObject):List<String> =
        overnightChannels.map{j.getString(it).also{v->checkedEditMoney(v)}}
    private fun overnightNet(n:List<String>,p:List<String>,deduct:List<Boolean>,f:List<String>):List<java.math.BigDecimal> {
        require(n.size==3 && p.size==3 && deduct.size==3 && f.size==3)
        return (0..2).map{i->(checkedEditMoney(n[i])-(if(deduct[i])checkedEditMoney(p[i])else java.math.BigDecimal.ZERO)+checkedEditMoney(f[i]))
            .also{require(it.signum()>=0);checkedEditMoney(it.setScale(2).toPlainString())}}
    }
    private fun netTotal(v:List<java.math.BigDecimal>)=v.fold(java.math.BigDecimal.ZERO){a,b->a+b}
    fun readOvernightEdit(day:String,store:String,device:String,source:Boolean,expected:SharedOwnSummary?):OvernightSnapshot {
        require(source==(expected==null) && (expected==null || expected.hasOwn && expected.current))
        val j=request("POST",overnightPath(source,"read"),overnightScope(day,store,device,source))
        verifyOvernightScope(j,day,store,source)
        val version=j.getLong("target_version").also{require(it>0)}
        val own=j.getString("own_revenue").also{checkedEditMoney(it)}
        val shared=if(source)"0.00" else j.getString("shared_revenue").also{checkedEditMoney(it)}
        val links=if(source)j.getInt("linked_count").also{require(it in 1..64)}else 0
        if(expected!=null)require(version==expected.version && own==expected.own && shared==expected.shared &&
            checkedEditMoney(j.getString("aggregate_revenue"))==checkedEditMoney(own)+checkedEditMoney(shared))
        val cs=rows(j.getJSONArray("collectors")){r->
            val following=r.getJSONObject("following")
            OvernightCollector(canonical(r.getString("partner_sync_id")),r.getString("name"),
                r.getLong("natural_revision").also{require(it>0)},r.getLong("previous_revision").also{require(it>=0)},
                r.getLong("following_revision").also{require(it>=0)},readOvernightAmounts(r.getJSONObject("natural")),
                readOvernightAmounts(r.getJSONObject("previous")),overnightChannels.map{r.getJSONObject("deduct").getBoolean(it)},
                readOvernightAmounts(following),overnightChannels.map{following.getBoolean(it+"_recorded")}).also{v->
                require(v.following.indices.all{v.recorded[it] || checkedEditMoney(v.following[it]).signum()==0})
                require(netTotal(overnightNet(v.natural,v.previous,v.deduct,v.following)).signum()>0)
            }
        }
        require(cs.size in 1..12 && cs.distinctBy{it.id}.size==cs.size &&
            cs.fold(java.math.BigDecimal.ZERO){a,v->a+netTotal(overnightNet(v.natural,v.previous,v.deduct,v.following))}<=checkedEditMoney(own))
        return OvernightSnapshot(version,own,shared,links,cs,source)
    }
    fun commitOvernightEdit(day:String,store:String,device:String,old:OvernightSnapshot,collector:OvernightCollector,
        natural:List<String>,following:List<String>,recorded:List<Boolean>,stillActive:()->Boolean):Long {
        require(collector in old.collectors && natural.size==3 && following.size==3 && recorded.size==3)
        require(following.indices.all{recorded[it] || checkedEditMoney(following[it]).signum()==0})
        val before=netTotal(overnightNet(collector.natural,collector.previous,collector.deduct,collector.following))
        val after=netTotal(overnightNet(natural,collector.previous,collector.deduct,following))
        require(after.signum()>0)
        val own=checkedEditMoney(old.own)-before+after
        val shared=checkedEditMoney(old.shared)
        val total=own+shared
        require(own.signum()>0)
        val op=UUID.randomUUID().toString()
        fun amounts(v:List<String>)=JSONObject().also{j->overnightChannels.forEachIndexed{i,k->j.put(k,v[i])}}
        val body=overnightScope(day,store,device,old.source).put("target_version",old.version)
            .put("operation_id",op).put("partner_sync_id",collector.id)
            .put("natural_revision",collector.naturalRevision).put("previous_revision",collector.previousRevision)
            .put("following_revision",collector.followingRevision).put("natural",amounts(natural))
        if(following!=collector.following || recorded!=collector.recorded)
            body.put("following",amounts(following).also{j->overnightChannels.forEachIndexed{i,k->j.put(k+"_recorded",recorded[i])}})
        check(stillActive())
        val p=request("POST",overnightPath(old.source,"preview"),body)
        verifyOvernightScope(p,day,store,old.source)
        require(p.getLong("target_version")==old.version && checkedEditMoney(p.getString("own_revenue")).compareTo(own)==0)
        if(old.source)require(p.getInt("linked_count")==old.linkedCount)
        else require(checkedEditMoney(p.getString("shared_revenue")).compareTo(shared)==0 &&
            checkedEditMoney(p.getString("aggregate_revenue")).compareTo(total)==0)
        val proof=p.getString("expected_digest");require(proof.matches(Regex("[0-9a-f]{64}")))
        check(stillActive())
        val result=request("POST",overnightPath(old.source,"commit"),body.put("expected_digest",proof))
        require(result.getBoolean("isolated_only") && result.getString("status")=="committed" &&
            canonical(result.getString("operation_id"))==op && java.math.BigDecimal(result.getString("revenue")).compareTo(total)==0)
        if(old.source){
            verifyOvernightScope(result,day,store,true)
            require(result.getInt("linked_count")==old.linkedCount)
        }else{
            require(canonical(result.getString("book_id"))==book &&
                result.getString("record_sync_id")==UUID.nameUUIDFromBytes(("store_daily_record|"+day+"|"+store).toByteArray(Charsets.UTF_8)).toString())
        }
        return result.getLong("row_version").also{require(it==old.version+1)}
    }

    fun referenceWithdrawalSupported():Boolean {
        val c=request("GET","$prefix/capabilities")
        return c.optInt("version")==2 && c.optBoolean("business_formal_v96") && c.optBoolean("business_reference_withdraw_v101")
    }
    fun closedReferenceOwnSupported():Boolean {
        val c=request("GET","$prefix/capabilities")
        return c.optInt("version")==2 && c.optBoolean("business_formal_v96") && c.optBoolean("business_closed_own_v101")
    }
    fun isolatedPromotionSupported():Boolean {
        val c=request("GET","$prefix/capabilities")
        return c.optInt("version")==2 && c.optBoolean("business_isolated_promote") && !c.optBoolean("business_posting")
    }
    private fun ownScope(day:String,store:String,device:String):JSONObject {
        require(java.time.LocalDate.parse(day).toString()==day && store.length in 1..80 && device.length in 8..64)
        return JSONObject().put("recipient",book).put("day",day).put("target_store",store).put("device_id",device)
    }
    fun readOwnSummary(day:String,store:String,device:String):SharedOwnSummary {
        val j=request("POST","$prefix/business/isolated-own-summary",ownScope(day,store,device))
        require(j.getBoolean("isolated_only") && canonical(j.getString("recipient"))==book &&
            j.getString("day")==day && j.getString("target_store")==store)
        val own=j.getString("own_revenue");val shared=j.getString("shared_posted_revenue");val total=j.getString("aggregate_revenue")
        require(checkedEditMoney(own)+checkedEditMoney(shared)==checkedEditMoney(total))
        val collectors=rows(j.getJSONArray("available_collectors")) {
            SharedBusinessTarget(it.getString("partner_sync_id"),it.getString("name")).also { c->require(c.id.length in 1..80) }
        }
        val hasOwn=j.getBoolean("has_own")
        require(collectors.size<=100 && collectors.distinctBy{it.id}.size==collectors.size &&
            (!hasOwn || collectors.isEmpty()) && (hasOwn || checkedEditMoney(own).signum()==0))
        val closed=j.optBoolean("closed_reference",false)
        val count=j.getInt("source_count")
        if(closed) require(count==0 && !hasOwn && checkedEditMoney(total).signum()==0 && checkedEditMoney(shared).signum()==0 && j.getBoolean("up_to_date"))
        else require(count in 1..24)
        return SharedOwnSummary(j.getLong("target_version").also{require(it>0)},hasOwn,own,shared,total,
            j.getBoolean("up_to_date"),count,collectors,closed)
    }
    fun promoteOwn(day:String,store:String,device:String,old:SharedOwnSummary,collectors:List<SharedEditCollector>,
                   expense:String,opening:String,closing:String,start:String,end:String,stillActive:()->Boolean):Long {
        require(!old.hasOwn && old.current && collectors.size in 1..12 &&
            collectors.distinctBy{it.id}.size==collectors.size && collectors.all{c->old.collectors.any{it.id==c.id}})
        val total=collectors.fold(java.math.BigDecimal.ZERO) { sum,c ->
            val net=checkedEditMoney(c.wechat)+checkedEditMoney(c.alipay)+checkedEditMoney(c.cash)
            require(net.signum()>0);sum+net
        }
        listOf(expense,opening,closing).forEach {checkedEditMoney(it)}
        require((start.isEmpty() && end.isEmpty()) || (start.length==5 && end.length==5))
        val operation=UUID.randomUUID().toString()
        val body=ownScope(day,store,device).put("target_version",old.version).put("operation_id",operation)
            .put("expense",expense).put("opening_stock_value",opening).put("stock_left_value",closing)
            .put("actual_start_time",start).put("actual_end_time",end).put("collectors",JSONArray().also { a->
                collectors.forEach{c->a.put(JSONObject().put("partner_sync_id",c.id).put("wechat_income",c.wechat)
                    .put("alipay_income",c.alipay).put("cash_income",c.cash))}
            })
        check(stillActive())
        val p=request("POST","$prefix/business/isolated-own-promote-preview",body)
        val combined=total+checkedEditMoney(old.shared)
        fun exact(j:JSONObject,k:String,n:java.math.BigDecimal)=java.math.BigDecimal(j.getString(k)).compareTo(n)==0
        require(p.getBoolean("isolated_only") && exact(p,"own_revenue",total) && exact(p,"revenue",combined))
        val digest=p.getString("expected_digest");require(digest.matches(Regex("[0-9a-f]{64}")))
        check(stillActive())
        val result=request("POST","$prefix/business/isolated-own-promote-commit",body.put("expected_digest",digest))
        require(result.getBoolean("isolated_only") && result.getString("status")=="committed" &&
            canonical(result.getString("book_id"))==book && canonical(result.getString("operation_id"))==operation &&
            exact(result,"revenue",combined))
        return result.getLong("row_version").also { require(it==old.version+1) }
    }

}
