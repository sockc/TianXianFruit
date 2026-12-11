package com.tianxian.fruit.sync

import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SharedBusinessReferenceV109Test {
    private val source="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val recipient="bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private val day="2026-12-11"
    private val item=SharedBusinessReferenceV109.Item(SharedBusinessReferenceV109.Key(source,"record-a"),2,9,BigDecimal("600"))
    private val items=listOf(item)
    private fun row(state:String="READY")=JSONObject().put("source",source).put("record_sync_id","record-a")
        .put("source_version",9).put("grant_revision",2).put("status",state)
        .put("mappings",JSONArray()).put("reason","AUTO_DEFAULT_OFF").put("receipt",JSONObject.NULL)
    private fun response(vararg rows:JSONObject)=JSONObject().put("protocol",1).put("recipient_book_id",recipient)
        .put("business_day",day).put("manual_enabled",true).put("auto_enabled",false)
        .put("items",JSONArray().apply { rows.forEach { put(it) } })
    private fun parse(raw:JSONObject)=SharedBusinessReferenceV109.parse(raw,recipient,day,items)
    private fun proof()=JSONObject().put("target_record_id","target-a").put("target_version",4)
        .put("target_hash","a".repeat(64)).put("generation",2).put("source_version",9)
        .put("grant_revision",2).put("amount","600.00").put("mode","MANUAL")
    @Test fun exactRequestNoClientAmounts() {
        val body=SharedBusinessReferenceV109.request(recipient,day,"device-123",items)
        val i=body.getJSONArray("items").getJSONObject(0)
        assertEquals(setOf("source","record_sync_id","source_version","grant_revision"),i.keys().asSequence().toSet())
        assertEquals("0500",body.getString("day_clock"))
        assertEquals(recipient,body.getString("recipient"))
        assertFalse(i.has("amount"))
    }
    @Test fun offAutomaticStillManualReady() {
        val report=parse(response(row()))
        assertTrue(report.manual)
        assertFalse(report.auto)
        assertEquals("READY",report.rows.getValue(item.key).state)
        assertNull(report.rows.getValue(item.key).receipt)
    }
    @Test fun serverCommitIsEvidenceNotLocalConfirmation() {
        val report=parse(response(row("SERVER_COMMITTED").put("receipt",proof())))
        val status=report.rows.getValue(item.key)
        assertEquals("SERVER_COMMITTED",status.state)
        assertEquals(4L,status.receipt!!.version)
    }
    @Test fun mappingIdentityNotName() {
        val r=row("MAPPING_REQUIRED").put("mappings",JSONArray().put(JSONObject().put("kind","COLLECTOR").put("source_sync_id","collector-a")))
        assertEquals(setOf("COLLECTOR" to "collector-a"),parse(response(r)).rows.getValue(item.key).mappings)
    }
    @Test(expected=IllegalArgumentException::class) fun duplicateRequestRejected() {
        SharedBusinessReferenceV109.request(recipient,day,"device-123",listOf(item,item))
    }
    @Test(expected=IllegalArgumentException::class) fun wrongDayRejected() { parse(response(row()).put("business_day","2026-12-12")) }
    @Test(expected=IllegalArgumentException::class) fun wrongBookRejected() { parse(response(row()).put("recipient_book_id",source)) }
    @Test(expected=IllegalArgumentException::class) fun omittedRowRejected() { parse(response()) }
    @Test(expected=IllegalArgumentException::class) fun wrongVersionRejected() { parse(response(row().put("source_version",8))) }
    @Test(expected=IllegalArgumentException::class) fun wrongGrantRejected() { parse(response(row().put("grant_revision",1))) }
    @Test(expected=IllegalArgumentException::class) fun mismatchedAmountRejected() { parse(response(row("SERVER_COMMITTED").put("receipt",proof().put("amount","700")))) }
    @Test(expected=IllegalArgumentException::class) fun invalidHashRejected() { parse(response(row("SERVER_COMMITTED").put("receipt",proof().put("target_hash","wrong")))) }
    @Test(expected=IllegalArgumentException::class) fun readyCannotCarryReceipt() { parse(response(row().put("receipt",proof()))) }
    @Test fun manualReceiptWithoutModeAccepted() {
        val p=proof().apply { remove("mode") }
        val result=SharedBusinessReferenceV109.parseManual(response(row("SERVER_COMMITTED").put("receipt",p)),recipient,day,items)
        assertEquals("MANUAL",result.getValue(item.key).receipt!!.mode)
    }
}
