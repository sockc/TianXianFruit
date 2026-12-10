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
