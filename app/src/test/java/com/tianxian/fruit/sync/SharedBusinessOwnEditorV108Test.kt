package com.tianxian.fruit.sync

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SharedBusinessOwnEditorV108Test {
    private val scope=SharedBusinessOwnEditorV108.Scope("book","2026-12-10","record","device-123")
    private fun common()=JSONObject().put("protocol",1).put("recipient_book_id","book")
        .put("business_day","2026-12-10").put("record_sync_id","record").put("expected_version",4)
    private fun form()=SharedBusinessOwnEditorV108.Form(listOf(
        SharedBusinessOwnEditorV108.Collector("partner-a","100","20","0")
    ),"10","partner-a","0","0","16:00","23:00")
    private fun managed()=common().put("mode","MANAGED").put("expected_generation",2)
        .put("expected_hash","a".repeat(64)).put("own",form().json())
    @Test fun ordinaryCannotSubmit() {
        val p=SharedBusinessOwnEditorV108.parse(common().put("mode","ORDINARY"),scope)
        assertFalse(p.managed);assertNull(p.form)
        assertTrue(runCatching { p.commit("delete",null) }.isFailure)
    }
    @Test fun nativeFormAndExactProof() {
        val p=SharedBusinessOwnEditorV108.parse(managed(),scope)
        assertTrue(p.managed);assertEquals("100.00",p.form!!.collectors.single().wechat)
        val body=p.commit("save",form())
        assertEquals(4L,body.getLong("expected_version"))
        assertEquals(2L,body.getLong("expected_generation"))
        assertFalse(body.has("revenue"));assertFalse(body.getJSONObject("own").has("profit"))
    }
    @Test fun pureSharedCanAddOwn() {
        val p=SharedBusinessOwnEditorV108.parse(managed().put("own",JSONObject.NULL),scope)
        assertTrue(p.managed);assertNull(p.form);assertEquals("save",p.commit("save",form()).getString("action"))
    }
    @Test fun wrongScopeRejected() {
        assertTrue(runCatching { SharedBusinessOwnEditorV108.parse(managed().put("recipient_book_id","other"),scope) }.isFailure)
    }
    @Test fun unknownModeRejected() {
        assertTrue(runCatching { SharedBusinessOwnEditorV108.parse(common().put("mode","UNKNOWN"),scope) }.isFailure)
    }
    @Test fun noFractionalCent() {
        assertTrue(runCatching { SharedBusinessOwnEditorV108.money("0.001") }.isFailure)
    }
    @Test fun stalePageFenceRemainsUntilReadback() {
        val f=SharedBusinessOwnEditorV108.fences(JSONObject("""{"reference_edit_fences":["r"],"reference_edit_ordinary":{"r":4}}"""))!!
        assertTrue("r" in f.protectedIds);assertEquals(4L,f.ordinary["r"])
    }
    @Test fun oldServerMetadataAbsent() {
        assertNull(SharedBusinessOwnEditorV108.fences(JSONObject()))
    }
}
