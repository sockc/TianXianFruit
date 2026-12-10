package com.tianxian.fruit.sync

import org.json.JSONObject

/** V108 mapping configuration only. Never writes business or settlement records. */
internal object SharedBusinessMappingV108 {
    data class Target(val id: String, val name: String)
    data class Row(val kind: String, val id: String, val name: String, val target: String?,
        val revision: Long, val status: String, val suggestion: String?)
    data class State(val source: String, val recipient: String, val day: String, val grant: Long,
        val rows: List<Row>, val targets: Map<String,List<Target>>, val held: Int) {
        val pending: Int get() = rows.count { it.status != "MAPPED" }
    }
    private val kinds = setOf("LOCATION","COLLECTOR")
    private val statuses = setOf("MAPPED","MAPPING_REQUIRED","TARGET_INVALID","OWNER_CHANGED")
    private fun id(v:String):String = v.also { require(it.isNotBlank() && it.length <= 80 && it.trim()==it) }
    private fun JSONObject.optionalId(key:String):String? = if(isNull(key)) null else id(getString(key))
    fun parse(raw:JSONObject,source:String,recipient:String,day:String,grant:Long):State {
        require(raw.getBoolean("mapping_only") && raw.getString("source_book_id")==source &&
            raw.getString("recipient_book_id")==recipient && raw.getString("business_day")==day &&
            raw.getLong("grant_revision")==grant && grant>0)
        val t=raw.getJSONObject("targets")
        val targets=kinds.associateWith { kind ->
            val a=t.getJSONArray(kind)
            (0 until a.length()).map { i -> a.getJSONObject(i).let { Target(id(it.getString("sync_id")),it.getString("name").also { n -> require(n.isNotBlank()) }) } }
                .also { items -> require(items.map { it.id }.distinct().size==items.size) }
        }
        val a=raw.getJSONArray("rows")
        val rows=(0 until a.length()).map { i ->
            val o=a.getJSONObject(i)
            val kind=o.getString("kind").also { require(it in kinds) }
            val status=o.getString("status").also { require(it in statuses) }
            val target=o.optionalId("target_sync_id")
            val suggestion=o.optionalId("suggested_target_sync_id")
            val rev=o.getLong("revision").also { require(it>=0) }
            require((status=="MAPPED")==(target!=null))
            require(target==null || (rev>0 && targets.getValue(kind).any { it.id==target }))
            require(suggestion==null || targets.getValue(kind).any { it.id==suggestion })
            Row(kind,id(o.getString("source_sync_id")),o.getString("source_name").also { require(it.isNotBlank()) },
                target,rev,status,suggestion)
        }
        require(rows.map { it.kind to it.id }.distinct().size==rows.size)
        return State(source,recipient,day,grant,rows,targets,raw.getInt("held_count").also { require(it>=0) })
    }
    fun change(state:State,row:Row,target:Target):JSONObject {
        require(row in state.rows && row.status!="OWNER_CHANGED" && target in state.targets.getValue(row.kind))
        return JSONObject().put("source",state.source).put("recipient",state.recipient)
            .put("day",state.day).put("grant_revision",state.grant).put("kind",row.kind)
            .put("source_sync_id",row.id).put("target_sync_id",target.id).put("expected_revision",row.revision)
    }
}
