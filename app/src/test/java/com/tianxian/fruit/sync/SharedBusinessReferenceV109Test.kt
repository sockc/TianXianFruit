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
    @Test fun editorProofRequiresExactScopeAndInt64Versions() {
        val exact=item.copy(version=9007199254740993L,grant=9007199254740995L)
        fun proof()=JSONObject().put("source",source).put("recipient",recipient)
            .put("original_record_id",item.key.record).put("day",day)
            .put("row_version",exact.version.toString()).put("grant_revision",exact.grant)
            .put("edit_revision",7L)
        val p=SharedBusinessReferenceV109
        assertTrue(p.matchesEditorProof(proof(),exact,recipient,day,7))
        assertFalse(p.matchesEditorProof(proof().put("row_version",9007199254740992L),exact,recipient,day,7))
        assertFalse(p.matchesEditorProof(proof().put("grant_revision",exact.grant.toDouble()),exact,recipient,day,7))
        assertFalse(p.matchesEditorProof(proof().put("edit_revision",8),exact,recipient,day,7))
        assertFalse(p.matchesEditorProof(proof().put("source",recipient),exact,recipient,day,7))
        assertFalse(p.matchesEditorProof(proof().put("recipient",source),exact,recipient,day,7))
        assertFalse(p.matchesEditorProof(proof().put("original_record_id","other"),exact,recipient,day,7))
        assertFalse(p.matchesEditorProof(proof().put("day","2026-12-10"),exact,recipient,day,7))
        assertFalse(p.matchesEditorProof(proof().put("overnight_only",true),exact,recipient,day,7))
    }
    @Test fun cancellationCapabilityAndReadbackAreExact() {
        val p=SharedBusinessReferenceV109
        assertFalse(parse(response(row())).cancel)
        val prior=receipt()
        val body=p.cancelRequest(recipient,day,"device-123",item,prior)
        assertEquals(prior.version,body.getLong("target_version"))
        assertEquals(prior.hash,body.getString("target_hash"))
        assertFalse(body.has("amount"))
        val evidence=JSONObject().put("target_record_id","target-a").put("target_version",5)
            .put("deleted",true).put("native_readback",JSONObject.NULL)
        val report=parse(response(row().put("cancellation",evidence)).put("cancel_enabled",true))
        assertTrue(report.cancel)
        val cancel=report.rows.getValue(item.key).cancellation!!
        assertFalse(p.matchesCancellationLocal(day,cancel,local()))
        assertFalse(p.matchesCancellationLocal(day,cancel,null))
        assertTrue(p.matchesCancellationLocal(day,cancel,local().put("row_version",5).put("deleted",1)))
        val raw=JSONObject().put("protocol",1).put("recipient_book_id",recipient).put("business_day",day)
            .put("source",source).put("record_sync_id","record-a").put("status","CANCELLED").put("cancellation",evidence)
        assertEquals(cancel,p.parseCancel(raw,recipient,day,item,prior))
        assertTrue(runCatching { p.parseCancel(raw,recipient,day,item,prior.copy(version=5)) }.isFailure)
        val active=JSONObject().put("target_record_id","target-a").put("target_version",6)
            .put("deleted",false).put("native_readback",nativeProof().getJSONObject("native_readback"))
        val retained=parse(response(row().put("cancellation",active))).rows.getValue(item.key).cancellation!!
        assertTrue(p.matchesCancellationLocal(day,retained,local().put("row_version",6)))
        assertFalse(p.matchesCancellationLocal(day,retained,local().put("row_version",6).put("revenue",999)))
    }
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
    private val nativeMoneyKeys=listOf("revenue","wechat_income","alipay_income","cash_income","expense","profit",
        "opening_stock_value","stock_left_value","purchase_cost")
    private fun money()=JSONObject().apply {
        nativeMoneyKeys.forEach { put(it,"0.00") }
        put("revenue","1600.00");put("wechat_income","1600.00");put("profit","1590.00");put("expense","10.00")
    }
    private fun parts()=JSONArray().put(JSONObject().put("partner_id","42").put("amount","1600.00")
        .put("wechat_income","1600").put("alipay_income","0").put("cash_income","0"))
    private fun nativeProof()=proof().put("native_readback",JSONObject().put("date",day)
        .put("store_sync_id","store-a").put("expense_payer_id","42").put("money",money()).put("splits",parts()))
    private fun receipt()=parse(response(row("SERVER_COMMITTED").put("receipt",nativeProof()))).rows.getValue(item.key).receipt!!
    private fun local()=money().put("sync_id","target-a").put("row_version",4).put("deleted",0)
        .put("date",day).put("store_sync_id","store-a").put("expense_payer_id",42)
        .put("receipt_splits_json",parts().toString())
    private fun historicalEvidence():JSONObject {
        val status=parse(response(row("SERVER_COMMITTED").put("receipt",nativeProof()))).rows.getValue(item.key)
        return SharedBusinessReferenceV109.encodeEvidence(status)!!
    }
    @Test fun historicalEvidenceRoundTripsWithExactNativeReadback() {
        val evidence=JSONObject(historicalEvidence().toString())
        val decoded=SharedBusinessReferenceV109.decodeEvidence(evidence,item,day)!!
        assertEquals(receipt(),decoded)
        assertTrue(SharedBusinessReferenceV109.matchesLocal(day,decoded,local()))
    }
    @Test fun historicalEvidenceRejectsChangedSourceGrantVersionAndAmount() {
        val evidence=historicalEvidence()
        for(changed in listOf(item.copy(key=item.key.copy(source=recipient)),
            item.copy(key=item.key.copy(record="other")),item.copy(grant=3),item.copy(version=10),
            item.copy(amount=BigDecimal("601")))) {
            assertNull(SharedBusinessReferenceV109.decodeEvidence(evidence,changed,day))
        }
        assertNull(SharedBusinessReferenceV109.decodeEvidence(evidence,item,"2026-12-12"))
    }
    @Test fun cachedProofDoesNotConfirmDeletedOrUpdatedNativeRow() {
        val decoded=SharedBusinessReferenceV109.decodeEvidence(historicalEvidence(),item,day)!!
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,decoded,local().put("deleted",1)))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,decoded,local().put("row_version",5)))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,decoded,local().put("revenue","600")))
    }
    @Test fun noHistoricalEvidenceForReadyOrProjectionMissing() {
        assertNull(SharedBusinessReferenceV109.encodeEvidence(parse(response(row())).rows.getValue(item.key)))
        assertNull(SharedBusinessReferenceV109.encodeEvidence(parse(response(row("SERVER_COMMITTED")
            .put("receipt",proof()))).rows.getValue(item.key)))
    }
    @Test fun corruptedHistoricalReceiptNeverConfirms() {
        val evidence=historicalEvidence()
        evidence.getJSONObject("receipt").put("target_hash","bad")
        assertNull(SharedBusinessReferenceV109.decodeEvidence(evidence,item,day))
    }
    @Test fun exactNativeCombinedRevenueConfirmed() {
        assertTrue(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("revenue",1600.0)))
        assertEquals(0,receipt().amount.compareTo(BigDecimal("600")))
    }
    @Test fun nativeSqliteNumericColumnsAndNumericSplitsMatchExactly() {
        val row=local()
        nativeMoneyKeys.forEach { key -> row.put(key,BigDecimal(row.getString(key)).toDouble()) }
        row.put("receipt_splits_json",JSONArray().put(JSONObject().put("partner_id",42L)
            .put("amount",1600.0).put("wechat_income",1600.0)
            .put("alipay_income",0).put("cash_income",0L)).toString())
        assertTrue(SharedBusinessReferenceV109.matchesLocal(day,receipt(),row))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),row.put("revenue",1600.01)))
    }
    @Test fun malformedOrMissingMoneyNeverConfirms() {
        for (bad in listOf<Any>(true,JSONObject.NULL,"NaN","Infinity","not-a-number",JSONObject(),JSONArray())) {
            assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("revenue",bad)))
        }
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().apply { remove("revenue") }))
    }
    @Test fun nativeWrongVersionOrIdentityRejected() {
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("row_version",3)))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("row_version",5)))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("sync_id","other")))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("date","2026-12-12")))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("store_sync_id","other")))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("deleted",1)))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),null))
    }
    @Test fun nativeSameVersionWrongAmountsOrSplitsRejected() {
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("revenue","600.00")))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("profit","1591.00")))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("expense_payer_id",43)))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("receipt_splits_json","[]")))
        val altered=parts().apply { getJSONObject(0).put("partner_id","43") }
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("receipt_splits_json",altered.toString())))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,receipt(),local().put("receipt_splits_json","invalid")))
    }
    @Test fun exactInt64PayerAndCollectorDoNotRound() {
        val huge="99703647000000059"
        val different="99703647000000060"
        val native=nativeProof()
        val projection=native.getJSONObject("native_readback")
        projection.put("expense_payer_id",huge)
        projection.getJSONArray("splits").getJSONObject(0).put("partner_id",huge)
        val expected=parse(response(row("SERVER_COMMITTED").put("receipt",native))).rows.getValue(item.key).receipt!!
        val localParts=parts().apply { getJSONObject(0).put("partner_id",huge.toLong()) }
        val local=local().put("expense_payer_id",huge.toLong()).put("receipt_splits_json",localParts.toString())
        assertTrue(SharedBusinessReferenceV109.matchesLocal(day,expected,local))
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,expected,local.put("expense_payer_id",different.toLong())))
        local.put("expense_payer_id",huge.toLong())
        localParts.getJSONObject(0).put("partner_id",different.toLong())
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,expected,local.put("receipt_splits_json",localParts.toString())))
    }
    @Test(expected=IllegalArgumentException::class) fun floatingVersionRejected() {
        parse(response(row().put("source_version",9.0)))
    }
    @Test fun serverReceiptWithoutNativeProjectionNeverConfirms() {
        val p=parse(response(row("SERVER_COMMITTED").put("receipt",proof()))).rows.getValue(item.key).receipt!!
        assertFalse(SharedBusinessReferenceV109.matchesLocal(day,p,local()))
    }
    @Test fun manualReceiptWithoutModeAccepted() {
        val p=proof().apply { remove("mode") }
        val result=SharedBusinessReferenceV109.parseManual(response(row("SERVER_COMMITTED").put("receipt",p)),recipient,day,items)
        assertEquals("MANUAL",result.getValue(item.key).receipt!!.mode)
    }
}
