package com.tianxian.fruit.sync

import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONObject

/** Server evidence only. Native ledger readback is a separate confirmation. */
internal object SharedBusinessReferenceV109 {
    data class Key(val source:String,val record:String)
    data class Item(val key:Key,val grant:Long,val version:Long,val amount:BigDecimal)
    data class NativeProjection(val store:String,val day:String,val payer:Long,val money:Map<String,BigDecimal>,
        val splits:Map<Long,Map<String,BigDecimal>>)
    data class Receipt(val target:String,val version:Long,val hash:String,val generation:Long,val amount:BigDecimal,val mode:String,
        val native:NativeProjection?=null)
    data class Cancellation(val target:String,val version:Long,val deleted:Boolean,val native:NativeProjection?)
    interface NativeAccess {
        fun submit(body:JSONObject):JSONObject
        fun cancel(body:JSONObject):JSONObject = error("单笔取消计入未开放")
        fun cancelled(day:String,proof:Cancellation):Boolean = false
        fun confirmed(day:String,receipt:Receipt):Boolean
        fun cachedConfirmed(day:String,receipt:Receipt):Boolean
        fun scheduleReadback()
        fun automaticBlock():String
    }
    private val moneyFields=listOf("revenue","wechat_income","alipay_income","cash_income","expense","profit",
        "opening_stock_value","stock_left_value","purchase_cost")
    private val splitFields=listOf("amount","wechat_income","alipay_income","cash_income")
    // Server evidence is decimal text; SQLite REAL/INTEGER columns are JSON
    // Numbers. JVM org.json getString() rejects Numbers unlike Android's.
    // Normalize the actual decimal representation without Double conversion
    // or tolerance; malformed/non-finite values remain unconfirmed.
    private fun decimal(o:JSONObject,key:String):BigDecimal {
        val raw=o.get(key)
        require(raw is String || raw is Number)
        return BigDecimal(raw.toString()).stripTrailingZeros()
    }
    private fun numbers(o:JSONObject,fields:List<String>)=fields.associateWith { key ->
        decimal(o,key)
    }
    // Android org.json may coerce decimal strings through Double in getLong().
    // Master identity and versions are exact Int64, not floating-point values.
    private fun integer(o:JSONObject,key:String):Long {
        val raw=o.get(key)
        require(raw is String || raw is Long || raw is Int)
        val value=raw.toString()
        require(value.matches(Regex("0|[1-9][0-9]{0,18}")))
        return value.toLong()
    }
    /** Compare an open edit proof with the exact current source. Never round an Int64. */
    fun matchesEditorProof(proof:JSONObject,item:Item,recipient:String,day:String,editRevision:Long):Boolean = runCatching {
        require(proof.getString("source")==item.key.source && proof.getString("recipient")==recipient &&
            proof.getString("original_record_id")==item.key.record && proof.getString("day")==day &&
            !proof.optBoolean("overnight_only",false))
        require(integer(proof,"row_version")==item.version && integer(proof,"grant_revision")==item.grant &&
            integer(proof,"edit_revision")==editRevision)
        true
    }.getOrDefault(false)
    private fun splitMap(a:JSONArray):Map<Long,Map<String,BigDecimal>> {
        val result=linkedMapOf<Long,Map<String,BigDecimal>>()
        for(i in 0 until a.length()) {
            val row=a.getJSONObject(i)
            val id=integer(row,"partner_id")
            require(id>0 && id !in result)
            result[id]=numbers(row,splitFields)
        }
        return result
    }
    private fun projection(o:JSONObject)=NativeProjection(identity(o.getString("store_sync_id")),
        o.getString("date"),integer(o,"expense_payer_id"),numbers(o.getJSONObject("money"),moneyFields),
        splitMap(o.getJSONArray("splits")))
    /** Server hash binds the original server payload; SQLite uses local numeric row IDs
     * and representation. Compare the server's verified native business projection instead
     * of trying to reproduce Python JSON hashing on a different storage format. */
    fun matchesLocal(day:String,receipt:Receipt,local:JSONObject?):Boolean = runCatching {
        val expected=requireNotNull(receipt.native)
        val row=requireNotNull(local)
        require(expected.day==day && row.getString("date")==day && row.getString("sync_id")==receipt.target &&
            integer(row,"row_version")==receipt.version && integer(row,"deleted")==0L &&
            row.getString("store_sync_id")==expected.store && integer(row,"expense_payer_id")==expected.payer)
        require(numbers(row,moneyFields)==expected.money)
        require(splitMap(JSONArray(row.getString("receipt_splits_json")))==expected.splits)
        true
    }.getOrDefault(false)
    data class Status(val item:Item,val state:String,val reason:String,val receipt:Receipt?,val mappings:Set<Pair<String,String>>,val cancellation:Cancellation?=null)
    data class Report(val manual:Boolean,val auto:Boolean,val rows:Map<Key,Status>,val cancel:Boolean=false)
    private fun identity(value:String):String = value.also { require(it.isNotBlank() && it.length<=80 && it.trim()==it) }
    private fun uuid(value:String):String = java.util.UUID.fromString(value).toString().also { require(it==value) }
    fun request(recipient:String,day:String,device:String,items:List<Item>):JSONObject {
        require(items.size in 1..100 && items.map { it.key }.distinct().size==items.size)
        require(java.time.LocalDate.parse(day).toString()==day && device.length in 8..64)
        return JSONObject().put("recipient",uuid(recipient)).put("day",day).put("day_clock","0500")
            .put("device_id",device).put("items",JSONArray().apply {
                items.forEach { i ->
                    require(i.grant>0 && i.version>0 && i.key.source!=recipient)
                    put(JSONObject().put("source",uuid(i.key.source)).put("record_sync_id",identity(i.key.record))
                        .put("grant_revision",i.grant).put("source_version",i.version))
                }
            })
    }
    private fun scope(raw:JSONObject,recipient:String,day:String) {
        require(raw.getInt("protocol")==1 && raw.getString("recipient_book_id")==recipient && raw.getString("business_day")==day)
    }
    fun cancelRequest(recipient:String,day:String,device:String,item:Item,receipt:Receipt):JSONObject {
        require(receipt.native?.day==day && receipt.amount.compareTo(item.amount)==0)
        require(receipt.version>0 && receipt.generation>0 && receipt.hash.matches(Regex("[0-9a-f]{64}")))
        return request(recipient,day,device,listOf(item)).put("target_record_id",identity(receipt.target))
            .put("target_version",receipt.version).put("target_hash",receipt.hash).put("generation",receipt.generation)
    }
    private fun cancellation(raw:JSONObject,day:String):Cancellation {
        val deleted=raw.get("deleted") as? Boolean ?: error("取消凭据删除标记无效")
        val native=if(deleted) { require(raw.has("native_readback") && raw.isNull("native_readback"));null }
            else projection(raw.getJSONObject("native_readback")).also { require(it.day==day) }
        return Cancellation(identity(raw.getString("target_record_id")),integer(raw,"target_version").also { require(it>0) },deleted,native)
    }
    fun parseCancel(raw:JSONObject,recipient:String,day:String,item:Item,receipt:Receipt):Cancellation {
        scope(raw,recipient,day)
        require(raw.getString("status")=="CANCELLED" && raw.getString("source")==item.key.source &&
            raw.getString("record_sync_id")==item.key.record)
        return cancellation(raw.getJSONObject("cancellation"),day).also {
            require(it.target==receipt.target && it.version>receipt.version)
        }
    }
    fun matchesCancellationLocal(day:String,proof:Cancellation,local:JSONObject?):Boolean = runCatching {
        val row=requireNotNull(local)
        if(proof.deleted) {
            require(proof.native==null && row.getString("date")==day && row.getString("sync_id")==proof.target &&
                integer(row,"row_version")==proof.version && integer(row,"deleted")==1L)
            true
        } else matchesLocal(day,Receipt(proof.target,proof.version,"",0,BigDecimal.ZERO,"MANUAL",proof.native),row)
    }.getOrDefault(false)
    private fun receipt(raw:JSONObject,i:Item,manual:Boolean):Receipt {
        require(integer(raw,"source_version")==i.version && integer(raw,"grant_revision")==i.grant)
        val amount=BigDecimal(raw.getString("amount"))
        require(amount.compareTo(i.amount)==0)
        return Receipt(identity(raw.getString("target_record_id")),integer(raw,"target_version").also { require(it>0) },
            raw.getString("target_hash").also { require(it.matches(Regex("[0-9a-f]{64}"))) },
            integer(raw,"generation").also { require(it>0) },amount,
            (if(manual) "MANUAL" else raw.getString("mode")).also { require(it in setOf("MANUAL","AUTO")) },
            if(manual) null else raw.optJSONObject("native_readback")?.let(::projection))
    }
    // Persist server-issued evidence, not a cached Boolean or inferred amount.
    // Historical rendering must separately match the actual native ledger.
    fun encodeEvidence(status:Status):JSONObject? {
        val r=status.receipt ?: return null
        val n=r.native ?: return null
        if(status.state!="SERVER_COMMITTED")return null
        fun money(values:Map<String,BigDecimal>)=JSONObject().apply {
            values.toSortedMap().forEach { (k,v)->put(k,v.toPlainString()) }
        }
        val splits=JSONArray().apply {
            n.splits.toSortedMap().forEach { (id,values)->put(money(values).put("partner_id",id.toString())) }
        }
        return JSONObject().put("source",status.item.key.source).put("record_sync_id",status.item.key.record)
            .put("source_version",status.item.version).put("grant_revision",status.item.grant)
            .put("receipt",JSONObject().put("source_version",status.item.version).put("grant_revision",status.item.grant)
                .put("target_record_id",r.target).put("target_version",r.version).put("target_hash",r.hash)
                .put("generation",r.generation).put("amount",r.amount.toPlainString()).put("mode",r.mode)
                .put("native_readback",JSONObject().put("store_sync_id",n.store).put("date",n.day)
                    .put("expense_payer_id",n.payer.toString()).put("money",money(n.money)).put("splits",splits)))
    }
    fun decodeEvidence(raw:JSONObject,item:Item,day:String):Receipt?=runCatching {
        require(raw.getString("source")==item.key.source && raw.getString("record_sync_id")==item.key.record)
        require(integer(raw,"source_version")==item.version && integer(raw,"grant_revision")==item.grant)
        val proof=receipt(raw.getJSONObject("receipt"),item,false)
        require(proof.native?.day==day)
        proof
    }.getOrNull()

    private fun parseRows(raw:JSONObject,items:List<Item>,manual:Boolean):Map<Key,Status> {
        val expected=items.associateBy { it.key }
        require(expected.size==items.size)
        val rows=raw.getJSONArray("items")
        require(rows.length()==expected.size)
        val result=linkedMapOf<Key,Status>()
        for (n in 0 until rows.length()) {
            val row=rows.getJSONObject(n)
            val key=Key(row.getString("source"),row.getString("record_sync_id"))
            val item=requireNotNull(expected[key])
            require(key !in result)
            if(!manual) require(integer(row,"source_version")==item.version && integer(row,"grant_revision")==item.grant)
            val state=row.getString("status")
            require(state in if(manual) setOf("SERVER_COMMITTED","HELD") else setOf("READY","MAPPING_REQUIRED","SERVER_COMMITTED","HELD"))
            val proof=if(state=="SERVER_COMMITTED") receipt(row.getJSONObject("receipt"),item,manual) else {
                require(row.isNull("receipt"));null
            }
            val refs=linkedSetOf<Pair<String,String>>()
            if(!manual) {
                val a=row.getJSONArray("mappings")
                for(k in 0 until a.length()) {
                    val m=a.getJSONObject(k)
                    val kind=m.getString("kind").also { require(it in setOf("LOCATION","COLLECTOR")) }
                    require(refs.add(kind to identity(m.getString("source_sync_id"))))
                }
            }
            val reason=if(row.isNull("reason")) "" else row.getString("reason").take(80)
            val withdrawn=if(!manual && !row.isNull("cancellation")) {
                require(state!="SERVER_COMMITTED")
                cancellation(row.getJSONObject("cancellation"),raw.getString("business_day"))
            } else null
            result[key]=Status(item,state,reason,proof,refs,withdrawn)
        }
        return result
    }
    fun parse(raw:JSONObject,recipient:String,day:String,items:List<Item>):Report {
        scope(raw,recipient,day)
        return Report(raw.getBoolean("manual_enabled"),raw.getBoolean("auto_enabled"),parseRows(raw,items,false),raw.opt("cancel_enabled")==true)
    }
    fun parseManual(raw:JSONObject,recipient:String,day:String,items:List<Item>):Map<Key,Status> {
        scope(raw,recipient,day)
        return parseRows(raw,items,true)
    }
    fun reason(code:String):String = when(code) {
        "" -> ""
        "AUTO_DEFAULT_OFF" -> "自动引用未开启，可手动引用"
        "MAPPING_REQUIRED","TARGET_INVALID","TARGET_MASTER_INVALID","MAPPING_GRANT_UNVERIFIED" -> "位置或收款人映射待确认"
        "SOURCE_OR_GRANT_CHANGED" -> "来源记录或授权已变化，请刷新"
        "SOURCE_NOT_VISIBLE_OR_AUTHORIZED","SOURCE_NOT_AUTHORIZED_OR_TARGET_HELD" -> "来源授权或可见性待核对"
        "MANUAL_GATE_CLOSED" -> "服务器暂未开启手动引用"
        "REFERENCE_REFRESH_REQUIRED" -> "原引用版本变化，请先同步核对"
        "DAY_CHANGED" -> "营业日已变化，请重新进入"
        "CANCEL_PROOF_CHANGED","CANCEL_READBACK_REQUIRED","EXCLUDED_RECEIPT_CONFLICT" -> "取消计入凭据待核对，请刷新后重试"
        "FINANCE_PROTECTED" -> "已结算或资金数据受保护，不能引用"
        "FINANCE_HISTORY_REVIEW_REQUIRED" -> "财务历史需核验，暂不能计入"
        "CUSTOMER_HISTORY_REVIEW_REQUIRED" -> "客户历史需核验，暂不能计入"
        "FINANCE_DATE_RULE_REVIEW_REQUIRED" -> "营业日期规则需核验，暂不能计入"
        "FINANCE_REVIEW_REQUIRED" -> "财务凭据待核验，暂不能计入"
        "GRANT_CHANGED","SOURCE_SCOPE_CHANGED","BOOK_SCOPE_CHANGED" -> "账本或授权已变化"
        "NATIVE_LOCATION_CONFLICT","COPY_TARGET_ALIAS","DUPLICATE_TARGET" -> "目标营业位置存在冲突"
        "LINKED_WORKFLOW_REQUIRED","MORNING_EVIDENCE_INVALID","MORNING_NET_INVALID","NATURAL_PROOF_REQUIRED","PREVIOUS_BINDINGS_REQUIRED" -> "凌晨收款或关联营业凭据需核对"
        "MULTIPLE_EXPENSE_PAYERS_NATIVE_LIMIT","EXPENSE_PAYER_MASTER_INVALID","INVALID_EXPENSE_PAYER" -> "费用付款人需核对"
        "DERIVED_SOURCE","SELF_REFERENCE","LEGACY_DERIVED","LEGACY_SOURCE_REQUIRES_REVIEW" -> "来源为引用记录或历史来源，需核对"
        "COPY_GROUP_UNVERIFIED","NATIVE_READBACK_MISMATCH","MANUAL_RECEIPT_UNVERIFIED","TARGET_NOT_CONFIRMED" -> "目标营业与引用凭据未核实"
        else -> "需核对（"+code.take(80)+"）"
    }
}
