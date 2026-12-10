package com.tianxian.fruit.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SharedBusinessHistoryDeltaTest {
    private val a="a".repeat(64)
    private val b="b".repeat(64)
    private val c="c".repeat(64)
    private fun row(id:String,v:Int)=JSONObject().put("original_sync_id",id).put("row_version",v)
    private fun response(manifest:Map<String,String>,rows:List<JSONObject>,removed:List<String> = emptyList())=
        JSONObject().put("source_book_id","source").put("recipient_book_id","recipient")
            .put("business_day","2026-12-10").put("grant_revision",2).put("complete",true).put("delta_protocol",1)
            .put("row_tokens",JSONObject(manifest)).put("rows",JSONArray(rows)).put("removed_ids",JSONArray(removed))
    @Test fun fullThenNoopThenUpdateAndRemoval() {
        val first=SharedBusinessHistoryDelta.apply(null,response(mapOf("a" to a,"b" to b),listOf(row("a",1),row("b",1))))
        assertEquals(2,SharedBusinessHistoryDelta.known(first).length())
        val noop=SharedBusinessHistoryDelta.apply(first,response(mapOf("a" to a,"b" to b),emptyList()))
        assertEquals(2,noop.getJSONArray("rows").length())
        val updated=SharedBusinessHistoryDelta.apply(noop,response(mapOf("b" to c),listOf(row("b",2)),listOf("a")))
        assertEquals("b",updated.getJSONArray("rows").getJSONObject(0).getString("original_sync_id"))
        assertEquals(2,updated.getJSONArray("rows").getJSONObject(0).getInt("row_version"))
        val empty=SharedBusinessHistoryDelta.apply(updated,response(emptyMap(),emptyList(),listOf("b")))
        assertEquals(0,empty.getJSONArray("rows").length())
    }
    @Test fun rejectIncompleteCrossGrantOrDuplicateDelta() {
        val first=SharedBusinessHistoryDelta.apply(null,response(mapOf("a" to a),listOf(row("a",1))))
        assertTrue(runCatching { SharedBusinessHistoryDelta.apply(first,response(mapOf("a" to b),emptyList())) }.isFailure)
        assertTrue(runCatching { SharedBusinessHistoryDelta.apply(first,response(emptyMap(),emptyList())) }.isFailure)
        assertTrue(runCatching { SharedBusinessHistoryDelta.apply(first,response(mapOf("a" to a),emptyList()).put("grant_revision",3)) }.isFailure)
        assertTrue(runCatching { SharedBusinessHistoryDelta.apply(first,response(mapOf("a" to b),listOf(row("a",2),row("a",2)))) }.isFailure)
    }
}
