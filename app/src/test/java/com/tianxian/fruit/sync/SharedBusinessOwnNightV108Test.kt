package com.tianxian.fruit.sync

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SharedBusinessOwnNightV108Test {
    private val scope=SharedBusinessOwnNightV108.Scope(
        SharedBusinessOwnEditorV108.Scope("book","2026-12-10","sale","device-123"),"partner")
    private fun preview()=JSONObject().put("protocol",1).put("recipient_book_id","book")
        .put("business_day","2026-12-10").put("record_sync_id","sale").put("partner_sync_id","partner")
        .put("expected_version",4).put("expected_generation",2).put("expected_hash","a".repeat(64))
        .put("night_proof","b".repeat(64)).put("following",SharedBusinessOwnNightV108.inputs(listOf("20","","0")).json())
    @Test fun blankAndZeroStayDistinct() {
        val v=SharedBusinessOwnNightV108.inputs(listOf("20","","0"))
        assertEquals(listOf(true,false,true),v.recorded)
        assertEquals(listOf("20.00","","0.00"),v.inputs())
    }
    @Test fun exactProofOnly() {
        val p=SharedBusinessOwnNightV108.parse(preview(),scope)
        val b=p.commit(SharedBusinessOwnNightV108.inputs(listOf("40","","0")))
        assertEquals(4L,b.getLong("expected_version"));assertEquals(2L,b.getLong("expected_generation"))
        assertEquals("b".repeat(64),b.getString("night_proof"));assertFalse(b.has("revenue"))
        assertEquals("40.00",b.getJSONObject("following").getString("wechat"))
    }
    @Test fun differentPartnerRejected() {
        assertTrue(runCatching { SharedBusinessOwnNightV108.parse(preview().put("partner_sync_id","other"),scope) }.isFailure)
    }
    @Test fun differentNativeRowRejected() {
        assertTrue(runCatching { SharedBusinessOwnNightV108.parse(preview().put("record_sync_id","other"),scope) }.isFailure)
    }
    @Test fun fractionalCentRejected() {
        assertTrue(runCatching { SharedBusinessOwnNightV108.inputs(listOf("0.001","","")) }.isFailure)
    }
    @Test fun nonzeroUnconfirmedRejected() {
        val o=preview();o.getJSONObject("following").put("wechat_recorded",false)
        assertTrue(runCatching { SharedBusinessOwnNightV108.parse(o,scope) }.isFailure)
    }
    @Test fun resultMustHaveExactScope() {
        val o=preview().put("result","OWN_UPDATED")
        assertEquals("OWN_UPDATED",SharedBusinessOwnNightV108.result(o,scope))
        assertTrue(runCatching { SharedBusinessOwnNightV108.result(o.put("business_day","2026-12-11"),scope) }.isFailure)
    }
}
