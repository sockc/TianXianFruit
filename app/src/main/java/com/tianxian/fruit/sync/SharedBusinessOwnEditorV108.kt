package com.tianxian.fruit.sync

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal

/** Native business editor contract. No financial totals or aggregate payload accepted. */
internal object SharedBusinessOwnEditorV108 {
    data class Scope(val book:String,val day:String,val record:String,val device:String) {
        fun body()=JSONObject().put("recipient",book).put("day",day).put("day_clock","0500")
            .put("record_sync_id",record).put("device_id",device)
    }
    data class Collector(val stableId:String,val wechat:String,val alipay:String,val cash:String)
    data class Form(val collectors:List<Collector>,val expense:String,val payer:String?,
        val opening:String,val closing:String,val start:String,val end:String) {
        fun json():JSONObject {
            require(collectors.size in 1..12 && collectors.map { it.stableId }.distinct().size==collectors.size)
            val rows=JSONArray()
            collectors.forEach { c ->
                require(c.stableId.isNotBlank() && listOf(c.wechat,c.alipay,c.cash).map(::decimal).reduce(BigDecimal::add)>BigDecimal.ZERO)
                rows.put(JSONObject().put("partner_sync_id",c.stableId).put("wechat",money(c.wechat))
                    .put("alipay",money(c.alipay)).put("cash",money(c.cash)))
            }
            require((decimal(expense)>BigDecimal.ZERO)==(payer!=null))
            return JSONObject().put("collectors",rows).put("expense",money(expense))
                .put("expense_payer_sync_id",payer ?: JSONObject.NULL)
                .put("opening_stock_value",money(opening)).put("stock_left_value",money(closing))
                .put("actual_start_time",start).put("actual_end_time",end)
        }
    }
    data class Preview(val scope:Scope,val version:Long,val generation:Long?,val hash:String?,val form:Form?) {
        val managed:Boolean get()=generation!=null
        fun commit(action:String,own:Form?):JSONObject {
            require(managed && hash!=null && action in setOf("save","delete") && (action=="save")== (own!=null))
            return scope.body().put("expected_version",version).put("expected_generation",generation)
                .put("expected_hash",hash).put("action",action).put("own",own?.json() ?: JSONObject.NULL)
        }
    }
    private fun decimal(s:String):BigDecimal = s.ifBlank { "0" }.let {
        require(it.matches(Regex("[0-9]{1,20}(\\.[0-9]{1,2})?")))
        BigDecimal(it).also { v -> require(v.signum()>=0) }
    }
    fun money(s:String):String=decimal(s).setScale(2).toPlainString()
    private fun identity(raw:JSONObject,key:String):String=raw.getString(key).also { require(it.isNotBlank() && it.length<=80 && it.trim()==it) }
    private fun scopeMatches(raw:JSONObject,s:Scope) {
        require(raw.getInt("protocol")==1 && raw.getString("recipient_book_id")==s.book &&
            raw.getString("business_day")==s.day && raw.getString("record_sync_id")==s.record)
    }
    fun parse(raw:JSONObject,s:Scope):Preview {
        scopeMatches(raw,s)
        val version=raw.getLong("expected_version").also { require(it>0) }
        return when(raw.getString("mode")) {
            "ORDINARY" -> {
                require(!raw.has("own") && !raw.has("expected_generation") && !raw.has("expected_hash"))
                Preview(s,version,null,null,null)
            }
            "MANAGED" -> {
                val generation=raw.getLong("expected_generation").also { require(it>0) }
                val hash=raw.getString("expected_hash").also { require(it.matches(Regex("[0-9a-f]{64}"))) }
                require(raw.has("own"))
                val form=if(raw.isNull("own"))null else raw.getJSONObject("own").let { o ->
                    val a=o.getJSONArray("collectors")
                    Form((0 until a.length()).map { i -> a.getJSONObject(i).let {
                        Collector(identity(it,"partner_sync_id"),money(it.getString("wechat")),money(it.getString("alipay")),money(it.getString("cash")))
                    } },money(o.getString("expense")),if(o.isNull("expense_payer_sync_id"))null else identity(o,"expense_payer_sync_id"),
                        money(o.getString("opening_stock_value")),money(o.getString("stock_left_value")),
                        o.getString("actual_start_time"),o.getString("actual_end_time")).also { it.json() }
                }
                Preview(s,version,generation,hash,form)
            }
            else -> error("未知营业编辑类型")
        }
    }
    fun result(raw:JSONObject,s:Scope):String {
        scopeMatches(raw,s)
        return raw.getString("result").also { require(it in setOf("OWN_CREATED","OWN_UPDATED","OWN_DELETED","NOOP")) }
    }
    /** Only opt-in sync metadata, never inferred from revenue or names. */
    data class Fences(val protectedIds:Set<String>,val ordinary:Map<String,Long>)
    fun fences(raw:JSONObject):Fences? {
        if(!raw.has("reference_edit_fences") && !raw.has("reference_edit_ordinary"))return null
        val a=raw.getJSONArray("reference_edit_fences")
        val ids=(0 until a.length()).map { a.getString(it).also { id -> require(id.isNotBlank() && id.length<=80) } }
        require(ids.distinct().size==ids.size)
        val o=raw.getJSONObject("reference_edit_ordinary")
        val ordinary=o.keys().asSequence().associateWith { id -> o.getLong(id).also { require(id.isNotBlank() && id.length<=80 && it>0) } }
        // A stale event and its exact ordinary restoration may share a page.
        // Preserve the fence until the client verifies the ordinary row.
        return Fences(ids.toSet(),ordinary)
    }
}
