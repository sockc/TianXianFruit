package com.tianxian.fruit.ui

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Regression: an unchanged Compose state list must not serialize an empty overnight edit. */
class SharedBusinessOrdinaryEditTest {
    private fun morning(wechat:String="0.00", recorded:Boolean=false)=JSONObject()
        .put("wechat",wechat).put("alipay","0.00").put("cash","0.00")
        .put("wechat_recorded",recorded).put("alipay_recorded",false).put("cash_recorded",false)
    private fun preview(linked:Boolean=true, previous:String="0.00", nightOnly:Boolean=false):JSONObject {
        val prev=morning(previous,previous!="0.00")
        val person=JSONObject().put("partner_sync_id","collector").put("name","收款人")
        val net=JSONObject(person.toString()).put("wechat","300.00").put("alipay","300.00").put("cash","100.00")
        val night=JSONObject().put("partner_sync_id","collector")
            .put("wechat",java.math.BigDecimal("300.00").add(java.math.BigDecimal(previous)).toPlainString())
            .put("alipay","300.00").put("cash","100.00")
            .put("deduct_wechat",true).put("deduct_alipay",false).put("deduct_cash",false)
            .put("deduction_editable",!nightOnly).put("previous_editable",false).put("following_editable",nightOnly)
            .put("previous_revision",if(previous!="0.00") 1 else 0).put("following_revision",0)
            .put("previous",prev).put("following",morning())
        return JSONObject().put("source","s").put("recipient","r").put("original_record_id","sale")
            .put("day","2026-12-11").put("device_id","device-test").put("proof","a".repeat(64))
            .put("grant_revision",1).put("edit_revision",1).put("row_version",1)
            .put("store_name","高山").put("linked",linked).put("overnight_only",nightOnly)
            .put("collectors",JSONArray().put(net)).put("partners",JSONArray().put(person))
            .put("expense","0.00").put("payer_sync_id","").put("start","16:00").put("end","24:00")
            .put("new_customer",0).put("old_customer",0)
            .apply { if(linked) put("overnight",JSONArray().put(night)) }
    }

    @Test fun realDraftNormalEditOmitsOvernightPayload() {
        val d=SharedBusinessEditDraft(preview())
        assertFalse(d.overnight.getValue("collector").changed())
        d.collectors[0]=d.collectors[0].copy(wechat="400.0",alipay="400.0",cash="200.00")
        val body=requireNotNull(d.request())
        assertFalse(body.has("overnight_changes"))
        assertFalse(body.has("overnight_only"))
        assertEquals(0,java.math.BigDecimal("1000").compareTo(d.total()))
        val c=body.getJSONArray("collectors").getJSONObject(0)
        assertEquals("400.00",java.math.BigDecimal(c.getString("wechat")).setScale(2).toPlainString())
        assertFalse(d.overnight.getValue("collector").changed())
    }

    @Test fun repeatedOrdinaryChannelEditsStaySeparate() {
        val d=SharedBusinessEditDraft(preview())
        d.collectors[0]=d.collectors[0].copy(wechat="400.00")
        assertFalse(requireNotNull(d.request()).has("overnight_changes"))
        d.collectors[0]=d.collectors[0].copy(alipay="400.00")
        assertFalse(requireNotNull(d.request()).has("overnight_changes"))
        d.collectors[0]=d.collectors[0].copy(cash="200.00")
        val body=requireNotNull(d.request())
        assertFalse(body.has("overnight_changes"))
        assertFalse(body.has("overnight_only"))
        assertFalse(d.overnight.getValue("collector").changed())
        assertEquals(0,java.math.BigDecimal("1000").compareTo(d.total()))
    }

    @Test fun nonfinancialEditAlsoOmitsOvernightPayload() {
        val d=SharedBusinessEditDraft(preview())
        d.newCount="3"
        assertFalse(requireNotNull(d.request()).has("overnight_changes"))
    }

    @Test fun genuineDeductionChangeIsSentAndUndoIsNot() {
        val d=SharedBusinessEditDraft(preview(previous="50.00"))
        val night=d.overnight.getValue("collector")
        night.flags[0]=false
        val change=requireNotNull(d.request()).getJSONArray("overnight_changes").getJSONObject(0)
        assertFalse(change.getBoolean("deduct_wechat"))
        assertFalse(change.has("previous"))
        assertFalse(change.has("following"))
        assertFalse(change.has("deduct_cash"))
        night.flags[0]=true
        assertFalse(requireNotNull(d.request()).has("overnight_changes"))
    }

    @Test fun confirmedZeroAndBlankAreDifferentOnlyWhenActuallyEdited() {
        val d=SharedBusinessEditDraft(preview(nightOnly=true))
        assertNull(d.request())
        val night=d.overnight.getValue("collector")
        night.following.values[0]="0"
        val body=requireNotNull(d.request())
        assertTrue(body.getBoolean("overnight_only"))
        assertTrue(body.getJSONArray("overnight_changes").getJSONObject(0).getJSONObject("following").getBoolean("wechat_recorded"))
        night.following.values[0]=""
        assertNull(d.request())
    }

    @Test fun oldServerStillUsesOrdinaryRequest() {
        val d=SharedBusinessEditDraft(preview(linked=false))
        d.collectors[0]=d.collectors[0].copy(cash="200")
        assertFalse(requireNotNull(d.request()).has("overnight_changes"))
    }
}
