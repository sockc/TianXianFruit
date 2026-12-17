package com.tianxian.fruit.sync

import org.json.JSONObject
import org.junit.Test
import java.time.Instant

class SharedBusinessBilateralClientTest {
    private val a="00000000-0000-0000-0000-000000000001"
    private val b="00000000-0000-0000-0000-000000000002"
    private fun direction(state:Any=JSONObject.NULL,revision:Long=0,edit:Boolean=false,
        editRev:Long=0,expired:Boolean=false)=JSONObject()
        .put("state",state).put("revision",revision).put("edit_allowed",edit)
        .put("edit_revision",editRev).put("expired",expired)
    private fun raw()=JSONObject().put("contract",1).put("duration_days",365)
        .put("source",a).put("recipient",b)
        .put("forward",direction("INVITED",1)).put("reverse",direction())
        .put("offer",JSONObject().put("sender_allow_edit",true).put("expired",false))
        .put("edit_enabled",true)
    private fun rejected(body:JSONObject) {
        check(runCatching { SharedBusinessBilateralClient.decode(body,a,b) }.isFailure)
    }
    @Test fun cachedNewTermExpiresAtServerBoundaryWithoutNetwork() {
        val expiry="2027-12-17T07:00:00Z"
        val before=Instant.parse("2027-12-17T06:59:59Z")
        val end=Instant.parse(expiry)
        check(SharedBusinessBilateralClient.effectiveGrantState("ACTIVE",expiry,before)=="ACTIVE")
        check(SharedBusinessBilateralClient.effectiveGrantState("ACTIVE",expiry,end)=="EXPIRED")
        check(SharedBusinessBilateralClient.effectiveGrantState("ACTIVE",null,end)=="ACTIVE")
        check(SharedBusinessBilateralClient.effectiveGrantState("PAUSED",expiry,before)=="PAUSED")
        check(runCatching { SharedBusinessBilateralClient.effectiveGrantState("ACTIVE","bad",end) }.isFailure)
    }
    @Test fun exactDirectionalOptions() {
        val opts=SharedBusinessBilateralClient.decode(raw(),a,b)
        check(opts.forward.state=="INVITED" && opts.forward.revision==1L)
        check(opts.reverse.state==null && opts.offer?.senderAllowEdit==true)
    }
    @Test fun wrongBookWrongTermMalformedGrantRejected() {
        rejected(raw().put("recipient",a))
        rejected(raw().put("duration_days",30))
        rejected(raw().put("forward",direction("ACTIVE",1)))
        rejected(raw().put("reverse",direction("ACTIVE",0)))
        rejected(raw().put("reverse",direction("ACTIVE",2,true,0)))
        rejected(raw().put("reverse",direction().put("revision","0")))
        rejected(raw().also { it.remove("offer") })
    }
    @Test fun explicitLegacyOfferAbsenceAndActiveReverse() {
        val opts=SharedBusinessBilateralClient.decode(raw().put("offer",JSONObject.NULL)
            .put("reverse",direction("ACTIVE",7,true,2)),a,b)
        check(opts.offer==null && opts.reverse.editAllowed && opts.reverse.editRevision==2L)
    }
}
