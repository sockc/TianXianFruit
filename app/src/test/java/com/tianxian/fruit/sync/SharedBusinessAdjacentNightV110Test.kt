package com.tianxian.fruit.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SharedBusinessAdjacentNightV110Test {
    private val scope = SharedBusinessOwnNightV108.Scope(
        SharedBusinessOwnEditorV108.Scope("book", "2026-12-10", "left", "device-123"), "partner")
    private fun value(vararg s: String) = SharedBusinessOwnNightV108.inputs(s.toList())
    private fun row(day: String, record: String) = JSONObject().put("business_day", day)
        .put("record_sync_id", record).put("target_version", 4).put("generation", 2)
        .put("target_hash", "a".repeat(64))
    private fun response() = JSONObject().put("protocol", 1).put("recipient_book_id", "book")
        .put("business_day", "2026-12-10").put("calendar_day", "2026-12-11")
        .put("record_sync_id", "left").put("partner_sync_id", "partner")
        .put("adjacent_proof", "b".repeat(64)).put("morning_revision", 3)
        .put("following", value("20", "", "0").json())
        .put("days", JSONArray().put(row("2026-12-10", "left")).put(row("2026-12-11", "right")))
    @Test fun localMorningRequiresExactRevisionAndFlags() {
        val p=SharedBusinessAdjacentNightV110.parse(response(),scope)
        assertTrue(SharedBusinessAdjacentNightV110.matchesLocalMorning(p,3,listOf(20.0,null,0.0)))
        assertFalse(SharedBusinessAdjacentNightV110.matchesLocalMorning(p,2,listOf(20.0,null,0.0)))
        assertFalse(SharedBusinessAdjacentNightV110.matchesLocalMorning(p,3,listOf(20.0,0.0,0.0)))
        assertFalse(SharedBusinessAdjacentNightV110.matchesLocalMorning(p,3,listOf(20.01,null,0.0)))
        assertFalse(SharedBusinessAdjacentNightV110.matchesLocalMorning(p,3,null))
    }
    @Test fun noEvidenceIsNotConfirmedZero() {
        val p=SharedBusinessAdjacentNightV110.parse(response().put("morning_revision",0)
            .put("following",value("","","").json()),scope)
        assertTrue(SharedBusinessAdjacentNightV110.matchesLocalMorning(p,0,null))
        assertFalse(SharedBusinessAdjacentNightV110.matchesLocalMorning(p,0,listOf(null,null,0.0)))
        assertNotEquals(SharedBusinessAdjacentNightV110.fingerprint(value("","","")),
            SharedBusinessAdjacentNightV110.fingerprint(value("0","","")))
    }
    @Test fun rolloverRouting() {
        assertTrue(SharedBusinessAdjacentNightV110.isAdjacentDay("2026-12-10", "2026-12-11", "2026-12-11"))
        assertFalse(SharedBusinessAdjacentNightV110.isAdjacentDay("2026-12-10", "2026-12-10", "2026-12-11"))
        assertFalse(SharedBusinessAdjacentNightV110.isAdjacentDay("2026-12-09", "2026-12-11", "2026-12-11"))
        assertFalse(SharedBusinessAdjacentNightV110.isAdjacentDay("bad", "2026-12-11", "2026-12-11"))
    }
    @Test fun exactWireAndConfirmation() {
        val p = SharedBusinessAdjacentNightV110.parse(response(), scope)
        assertEquals(listOf("20.00", "", "0.00"), p.following.inputs())
        val b = p.commit(value("50", "", "0"))
        assertEquals("b".repeat(64), b.getString("adjacent_proof"))
        assertEquals("0500", b.getString("day_clock"))
        assertEquals("device-123", b.getString("device_id"))
        assertEquals("50.00", b.getJSONObject("following").getString("wechat"))
        assertFalse(b.has("days")); assertFalse(b.has("revenue")); assertFalse(b.has("expected_version"))
    }
    @Test fun wrongScopeAndDateRejected() {
        for ((key, wrong) in listOf("partner_sync_id" to "other", "recipient_book_id" to "other",
            "record_sync_id" to "other", "calendar_day" to "2026-12-12")) {
            assertTrue(runCatching { SharedBusinessAdjacentNightV110.parse(response().put(key, wrong), scope) }.isFailure)
        }
    }
    @Test fun duplicateOrMissingDayRejected() {
        val o = response()
        o.getJSONArray("days").getJSONObject(1).put("record_sync_id", "left")
        assertTrue(runCatching { SharedBusinessAdjacentNightV110.parse(o, scope) }.isFailure)
        assertTrue(runCatching { SharedBusinessAdjacentNightV110.parse(response().put("days", JSONArray()), scope) }.isFailure)
    }
    @Test fun invalidProofAndFlagsRejected() {
        assertTrue(runCatching { SharedBusinessAdjacentNightV110.parse(response().put("adjacent_proof", "x"), scope) }.isFailure)
        val o = response(); o.getJSONObject("following").put("wechat_recorded", false)
        assertTrue(runCatching { SharedBusinessAdjacentNightV110.parse(o, scope) }.isFailure)
    }
    @Test fun exactCommitReadback() {
        val p = SharedBusinessAdjacentNightV110.parse(response(), scope)
        val o = response().put("result", "ADJACENT_UPDATED").put("following", value("50", "", "0").json())
        assertEquals("ADJACENT_UPDATED", SharedBusinessAdjacentNightV110.result(o, p, value("50", "", "0")))
        assertTrue(runCatching { SharedBusinessAdjacentNightV110.result(o, p, value("51", "", "0")) }.isFailure)
        o.getJSONArray("days").getJSONObject(1).put("record_sync_id", "wrong")
        assertTrue(runCatching { SharedBusinessAdjacentNightV110.result(o, p, value("50", "", "0")) }.isFailure)
    }
    @Test fun staleReadbackRejected() {
        val p = SharedBusinessAdjacentNightV110.parse(response(), scope)
        val o = response().put("result", "NOOP")
        o.getJSONArray("days").getJSONObject(1).put("target_version", 3)
        assertTrue(runCatching { SharedBusinessAdjacentNightV110.result(o, p, p.following) }.isFailure)
    }
}
