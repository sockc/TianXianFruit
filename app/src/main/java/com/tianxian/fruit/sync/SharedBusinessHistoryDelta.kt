package com.tianxian.fruit.sync

import org.json.JSONArray
import org.json.JSONObject

/** Reconstruct a complete server-authorized snapshot, or reject the entire delta. */
internal object SharedBusinessHistoryDelta {
    private val tokenPattern=Regex("[0-9a-f]{64}")
    private fun tokens(o:JSONObject):Map<String,String> {
        val t=o.getJSONObject("row_tokens")
        require(t.length()<=1000)
        return t.keys().asSequence().associateWith { k ->
            require(k.isNotBlank() && k.length<=80)
            t.getString(k).also { require(tokenPattern.matches(it)) }
        }
    }
    private fun rows(o:JSONObject):Map<String,JSONObject> {
        val a=o.getJSONArray("rows")
        require(a.length()<=1000)
        val r=(0 until a.length()).map { a.getJSONObject(it) }
        return r.associateBy { it.getString("original_sync_id") }.also { require(it.size==r.size) }
    }
    private val identity=listOf("source_book_id","recipient_book_id","business_day")
    fun known(base:JSONObject?):JSONArray = JSONArray().apply {
        if(base!=null && base.optInt("delta_protocol")==1) {
            val t=tokens(base)
            require(rows(base).keys==t.keys)
            t.toSortedMap().forEach { (id,token)->put(JSONObject().put("record_id",id).put("token",token)) }
        }
    }
    fun apply(base:JSONObject?,delta:JSONObject):JSONObject {
        require(delta.getInt("delta_protocol")==1 && delta.getBoolean("complete"))
        val old=base?.takeIf { it.optInt("delta_protocol")==1 }
        if(old!=null) {
            require(identity.all { old.getString(it)==delta.getString(it) })
            require(old.getLong("grant_revision")==delta.getLong("grant_revision"))
        }
        val oldTokens=old?.let(::tokens).orEmpty()
        val oldRows=old?.let(::rows).orEmpty()
        require(oldTokens.keys==oldRows.keys)
        val manifest=tokens(delta)
        val changed=rows(delta)
        val removed=delta.getJSONArray("removed_ids").let { a ->
            (0 until a.length()).map { a.getString(it) }.also { require(it.distinct().size==it.size) }.toSet()
        }
        require(removed==oldTokens.keys-manifest.keys)
        require(changed.keys==manifest.filter { (id,token)->oldTokens[id]!=token }.keys)
        val result=JSONArray()
        manifest.keys.sorted().forEach { id -> result.put(changed[id] ?: requireNotNull(oldRows[id])) }
        return JSONObject(delta.toString()).put("rows",result).apply { remove("removed_ids") }
    }
}
