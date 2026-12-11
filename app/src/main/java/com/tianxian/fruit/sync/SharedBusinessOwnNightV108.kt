package com.tianxian.fruit.sync

import org.json.JSONObject
import java.math.BigDecimal

/** Own-only following morning, authorized by the existing native row and evidence proof. */
internal object SharedBusinessOwnNightV108 {
    data class Scope(val native:SharedBusinessOwnEditorV108.Scope,val partner:String) {
        fun body():JSONObject=native.body().put("partner_sync_id",partner)
    }
    data class Value(val amounts:List<String>,val recorded:List<Boolean>) {
        init { require(amounts.size==3 && recorded.size==3) }
        fun json():JSONObject {
            val o=JSONObject()
            channels.forEachIndexed { i,k ->
                val v=SharedBusinessOwnEditorV108.money(amounts[i])
                require(BigDecimal(v)<=BigDecimal("100000000") && (recorded[i] || v=="0.00"))
                o.put(k,v).put(k+"_recorded",recorded[i])
            }
            return o
        }
        fun inputs():List<String> = amounts.mapIndexed { i,v -> if(recorded[i])v else "" }
    }
    private val channels=listOf("wechat","alipay","cash")
    fun inputs(values:List<String>):Value {
        require(values.size==3)
        return Value(values.map { SharedBusinessOwnEditorV108.money(it.trim()) },
            values.map { it.isNotBlank() }).also { it.json() }
    }
    data class Preview(val scope:Scope,val version:Long,val generation:Long,val hash:String,
        val proof:String,val following:Value) {
        fun commit(value:Value):JSONObject=scope.body().put("expected_version",version)
            .put("expected_generation",generation).put("expected_hash",hash)
            .put("night_proof",proof).put("following",value.json())
    }
    private fun checkScope(o:JSONObject,s:Scope) {
        require(o.getInt("protocol")==1 && o.getString("recipient_book_id")==s.native.book &&
            o.getString("business_day")==s.native.day && o.getString("record_sync_id")==s.native.record &&
            o.getString("partner_sync_id")==s.partner)
    }
    fun parse(o:JSONObject,s:Scope):Preview {
        checkScope(o,s)
        val version=o.getLong("expected_version").also { require(it>0) }
        val generation=o.getLong("expected_generation").also { require(it>0) }
        val hash=o.getString("expected_hash").also { require(it.matches(Regex("[0-9a-f]{64}"))) }
        val proof=o.getString("night_proof").also { require(it.matches(Regex("[0-9a-f]{64}"))) }
        val v=o.getJSONObject("following")
        val following=Value(channels.map { SharedBusinessOwnEditorV108.money(v.getString(it)) },
            channels.map { (v.get(it+"_recorded") as? Boolean) ?: error("凌晨确认状态异常") }).also { it.json() }
        return Preview(s,version,generation,hash,proof,following)
    }
    fun result(o:JSONObject,s:Scope):String {
        checkScope(o,s)
        return o.getString("result").also { require(it in setOf("OWN_UPDATED","NOOP")) }
    }
}
