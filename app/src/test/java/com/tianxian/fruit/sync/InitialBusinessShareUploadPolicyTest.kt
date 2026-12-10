package com.tianxian.fruit.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InitialBusinessShareUploadPolicyTest {
    private val policy=InitialBusinessShareUploadPolicy
    private fun request(enabled:Boolean?,deleted:Boolean=false):JSONObject {
        val item=JSONObject().put("table_name","store_daily_record").put("sync_id","record")
            .put("row_version",7).put("operation",if(deleted) "DELETE" else "UPSERT")
            .put("payload",JSONObject().put("deleted",if(deleted) 1 else 0))
        return JSONObject().put("changes",JSONArray().put(item)).apply { if(enabled!=null) put("initial_share_enabled",enabled) }
    }
    private fun receipt(status:String="accepted",version:Long=7,sid:String="record",conflict:Boolean=false)=
        JSONObject().put("accepted",JSONArray().put(JSONObject().put("table_name","store_daily_record")
            .put("sync_id",sid).put("row_version",version).put("status",status)))
            .put("conflicts",JSONArray().apply { if(conflict) put(JSONObject()) })

    @Test fun explicitOffAndOnBothRequireAtomicPath() {
        assertEquals(InitialBusinessShareUploadPolicy.ATOMIC_PATH,policy.route(request(false),"record",false))
        assertEquals(InitialBusinessShareUploadPolicy.ATOMIC_PATH,policy.route(request(true),"record",true))
        assertTrue(runCatching { policy.route(request(null),"record",false) }.isFailure)
        assertTrue(runCatching { policy.route(request(false),"record",true) }.isFailure)
    }
    @Test fun neverSentTombstoneCannotBecomeNormalUpsert() {
        assertEquals(InitialBusinessShareUploadPolicy.TOMBSTONE_PATH,policy.route(request(null,true),"record",false))
        assertTrue(runCatching { policy.route(request(false,true),"record",false) }.isFailure)
        assertTrue(runCatching { policy.route(request(false),"other",false) }.isFailure)
        assertFalse(policy.mayReplay(true,true,true))
        assertTrue(policy.mayReplay(true,true,false))
        assertTrue(policy.mayReplay(false,true,true))
    }
    @Test fun exactReceiptOrKeepSealedOperation() {
        val req=request(false)
        assertTrue(policy.exactReceipt(req,receipt()))
        assertTrue(policy.exactReceipt(req,receipt("already_applied")))
        assertFalse(policy.exactReceipt(req,receipt(version=8)))
        assertFalse(policy.exactReceipt(req,receipt(sid="different")))
        assertFalse(policy.exactReceipt(req,receipt(conflict=true)))
        assertFalse(policy.exactReceipt(req,receipt(status="unknown")))
        assertFalse(policy.exactReceipt(req,JSONObject()))
    }
}
