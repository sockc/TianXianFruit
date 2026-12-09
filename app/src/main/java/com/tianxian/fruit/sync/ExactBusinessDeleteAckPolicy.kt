package com.tianxian.fruit.sync

import java.math.BigDecimal
import java.util.UUID
import java.time.LocalDate
import org.json.JSONObject

/** Strict same-version tombstone proof. Missing fields or any non-metadata
 * difference retains the pending task. Never used to acknowledge an UPSERT. */
internal object ExactBusinessDeleteAckPolicy {
    private val metadata=setOf("sync_status","updated_at","modified_by")
    fun fields(p:JSONObject):Map<String,Any?> = p.keys().asSequence().associateWith{
        p.opt(it).let{v->if(v==JSONObject.NULL)null else v}
    }
    private fun number(v:Any?):BigDecimal? = if(v is Number)
        runCatching{BigDecimal(v.toString())}.getOrNull() else null
    private fun same(a:Any?,b:Any?):Boolean {
        if(a is Number || b is Number){
            val x=number(a)?:return false; val y=number(b)?:return false
            return x.compareTo(y)==0
        }
        return (a==null || a is String || a is Boolean) && a==b
    }
    fun samePayload(a:Map<String,Any?>,b:Map<String,Any?>):Boolean {
        val ak=a.keys-metadata; val bk=b.keys-metadata
        return ak==bk && ak.all{same(a[it],b[it])}
    }
    fun matches(localId:String,localVersion:Long,local:Map<String,Any?>,
        remoteId:String,remoteVersion:Long,operation:String,remote:Map<String,Any?>):Boolean {
        if(operation!="DELETE" || localId!=remoteId || localVersion<=1 || localVersion!=remoteVersion)return false
        val day=local["date"] as? String?:return false
        val store=local["store_sync_id"] as? String?:return false
        if(!runCatching{LocalDate.parse(day).toString()==day && UUID.fromString(store).toString()==store}.getOrDefault(false))return false
        val canonical=UUID.nameUUIDFromBytes(("store_daily_record|"+day+"|"+store).toByteArray(Charsets.UTF_8)).toString()
        val required=setOf("sync_id","row_version","deleted","date","store_sync_id","store_name","id",
            "revenue","wechat_income","alipay_income","cash_income","receipt_splits_json","profit",
            "expense","opening_stock_value","stock_left_value","purchase_cost")
        if(canonical!=localId || !local.keys.containsAll(required) || local["sync_id"]!=localId ||
            !same(local["row_version"],localVersion) || !same(local["deleted"],1) ||
            number(local["revenue"])?.signum()!=1)return false
        return samePayload(local,remote)
    }
}
