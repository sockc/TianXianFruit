package com.tianxian.fruit.sync

import java.time.LocalDate
import org.json.JSONObject

/** Server-authoritative visibility; never infer permission from a local default. */
internal object SharedBusinessVisibilityPolicy {
    data class Period(val start: String, val end: String?) {
        init {
            require(LocalDate.parse(start).toString()==start)
            require(end==null || (LocalDate.parse(end).toString()==end && end>=start))
        }
        fun includes(day:String):Boolean = day>=start && (end==null || day<end)
    }
    fun periods(grant: JSONObject):List<Period> {
        val arr=grant.optJSONArray("history_periods") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val p=arr.getJSONObject(i)
            Period(p.getString("start_day"),if (p.isNull("end_day")) null else p.getString("end_day"))
        }
    }
    fun mayPull(day:String, serverDay:String, active:Boolean, periods:List<Period>):Boolean {
        require(LocalDate.parse(day).toString()==day && LocalDate.parse(serverDay).toString()==serverDay)
        return active && day<=serverDay && periods.any { it.includes(day) }
    }
    data class RecordState(val recordId:String, val rowVersion:Long, val enabled:Boolean, val revision:Long) {
        init { require(recordId.isNotBlank() && rowVersion>0 && revision>=0 && (!enabled || revision>0)) }
    }
    data class OwnState(val book:String,val day:String,val serverDay:String,val defaultEnabled:Boolean,
        val currentDefaultEnabled:Boolean,val defaultRevision:Long,val effectiveDay:String?,val records:List<RecordState>)
    fun ownState(raw:JSONObject,expectedBook:String,expectedDay:String):OwnState {
        require(raw.getString("book_id")==expectedBook && raw.getString("business_day")==expectedDay)
        val serverDay=raw.getString("server_day")
        require(LocalDate.parse(serverDay).toString()==serverDay && LocalDate.parse(expectedDay).toString()==expectedDay && expectedDay<=serverDay)
        val records=raw.getJSONArray("records").let { a -> (0 until a.length()).map { i ->
            a.getJSONObject(i).let { r -> RecordState(r.getString("original_record_id"),r.getLong("row_version"),r.getBoolean("enabled"),r.getLong("revision")) }
        } }
        require(records.map { it.recordId }.distinct().size==records.size)
        val revision=raw.getLong("default_revision")
        val effective=if (raw.isNull("effective_day")) null else raw.getString("effective_day")
        require(revision>=0 && (revision==0L)==(effective==null))
        require(effective==null || LocalDate.parse(effective).toString()==effective)
        val default=raw.getBoolean("default_enabled")
        val current=raw.getBoolean("current_default_enabled")
        require(revision>0 || (!default && !current))
        return OwnState(expectedBook,expectedDay,serverDay,default,current,revision,effective,records)
    }
}
