package com.tianxian.fruit.sync

import org.json.JSONObject

/** Explicit route and exact receipt validation for the sealed initial operation. */
internal object InitialBusinessShareUploadPolicy {
    const val ATOMIC_PATH="/api/v1/sync/push-visibility-v107"
    const val TOMBSTONE_PATH="/api/v1/sync/push"

    fun mayReplay(currentDeleted:Boolean,initialUpsert:Boolean,enabled:Boolean):Boolean =
        !currentDeleted || !initialUpsert || !enabled

    fun route(request:JSONObject,record:String,enabled:Boolean):String {
        val changes=request.getJSONArray("changes")
        require(changes.length()==1)
        val item=changes.getJSONObject(0)
        require(item.getString("table_name")=="store_daily_record" && item.getString("sync_id")==record)
        require(item.getLong("row_version")>0)
        val payload=item.getJSONObject("payload")
        return when(item.getString("operation")) {
            "UPSERT" -> {
                require(request.has("initial_share_enabled") && request.getBoolean("initial_share_enabled")==enabled)
                require(payload.optInt("deleted",0)==0)
                ATOMIC_PATH
            }
            "DELETE" -> {
                require(!request.has("initial_share_enabled") && payload.optInt("deleted",0)==1)
                TOMBSTONE_PATH
            }
            else -> error("初始共享操作类型异常")
        }
    }
    /** The ordinary event stream can prove the exact business write, not a new share permission.
     *  Compare structurally (not object key order or decimal formatting). */
    internal fun sameJson(a:Any?,b:Any?):Boolean {
        if(a==null || a===JSONObject.NULL) return b==null || b===JSONObject.NULL
        if(a is JSONObject && b is JSONObject) {
            val keys=a.keys().asSequence().toSet()
            return keys==b.keys().asSequence().toSet() && keys.all { sameJson(a.get(it),b.get(it)) }
        }
        if(a is org.json.JSONArray && b is org.json.JSONArray)
            return a.length()==b.length() && (0 until a.length()).all { sameJson(a.get(it),b.get(it)) }
        if(a is Number && b is Number)
            return runCatching { a.toString().toBigDecimal().compareTo(b.toString().toBigDecimal())==0 }.getOrDefault(false)
        return a::class==b?.let { it::class } && a==b
    }
    fun exactEvent(request:JSONObject,table:String,record:String,version:Long,operation:String,payload:JSONObject,device:String):Boolean = runCatching {
        val changes=request.getJSONArray("changes")
        require(changes.length()==1)
        val expected=changes.getJSONObject(0)
        table=="store_daily_record" && table==expected.getString("table_name") &&
            record==expected.getString("sync_id") && version==expected.getLong("row_version") &&
            operation==expected.getString("operation") && device==request.getString("device_id") &&
            sameJson(expected.getJSONObject("payload"),payload)
    }.getOrDefault(false)

    fun exactReceipt(request:JSONObject,response:JSONObject):Boolean = runCatching {
        val expected=request.getJSONArray("changes").getJSONObject(0)
        val accepted=response.getJSONArray("accepted")
        require(accepted.length()==1 && response.getJSONArray("conflicts").length()==0)
        val receipt=accepted.getJSONObject(0)
        receipt.getString("table_name")=="store_daily_record" &&
            receipt.getString("sync_id")==expected.getString("sync_id") &&
            receipt.getLong("row_version")==expected.getLong("row_version") &&
            receipt.getString("status") in setOf("accepted","already_applied")
    }.getOrDefault(false)
}
