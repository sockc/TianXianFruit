package com.tianxian.fruit.sync

import java.time.LocalDate
import org.json.JSONObject

/** Owner's durable intent, separate from official business records. */
internal data class VisibilityIntent(val book:String,val day:String,val record:String?,val enabled:Boolean,
    val expectedRevision:Long,val error:String="") {
    init {
        require(book.isNotBlank() && LocalDate.parse(day).toString()==day && expectedRevision>=0)
        require(record==null || record.isNotBlank())
    }
    val key:String get()=record?.let { "$day/$it" } ?: "default"
    fun json()=JSONObject().put("book",book).put("day",day).put("record",record ?: JSONObject.NULL)
        .put("enabled",enabled).put("revision",expectedRevision).put("error",error)
    companion object {
        fun read(o:JSONObject)=VisibilityIntent(o.getString("book"),o.getString("day"),
            if(o.isNull("record")) null else o.getString("record"),o.getBoolean("enabled"),
            o.getLong("revision"),o.optString("error"))
    }
}

internal object SharedBusinessVisibilityQueuePolicy {
    enum class Decision { CONFIRMED, SEND, CONFLICT }
    fun decide(intent:VisibilityIntent, state:SharedBusinessVisibilityPolicy.OwnState):Decision {
        if(intent.book!=state.book || intent.day!=state.day) return Decision.CONFLICT
        val row=if(intent.record!=null) state.records.firstOrNull { it.recordId==intent.record } else null
        if(intent.record!=null && row==null) return Decision.CONFLICT
        val revision=row?.revision ?: state.defaultRevision
        val enabled=row?.enabled ?: state.defaultEnabled
        if(revision<intent.expectedRevision) return Decision.CONFLICT
        // Confirm the current desired state, not an unobserved write receipt.
        if(enabled==intent.enabled) return Decision.CONFIRMED
        // Do not silently move an unconfirmed default change to a later business day.
        if(intent.record==null && state.serverDay!=intent.day) return Decision.CONFLICT
        return if(revision==intent.expectedRevision) Decision.SEND else Decision.CONFLICT
    }
}
