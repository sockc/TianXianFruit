package com.tianxian.fruit.sync
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
class ExactBusinessDeleteAckPolicyTest {
    private val day="2026-12-09"
    private val store="ec4d5393-dbd5-431e-b6e5-4c6e5406b1c9"
    private val id=UUID.nameUUIDFromBytes(("store_daily_record|"+day+"|"+store).toByteArray(Charsets.UTF_8)).toString()
    private val local=mapOf("date" to day,"store_sync_id" to store,"store_name" to "高山","id" to 3L,
        "sync_id" to id,"row_version" to 2L,"deleted" to 1L,"revenue" to 800.0,
        "wechat_income" to 600.0,"alipay_income" to 200.0,"cash_income" to 0.0,
        "receipt_splits_json" to "[exact]","profit" to 800.0,"expense" to 0.0,
        "opening_stock_value" to 0.0,"stock_left_value" to 0.0,"purchase_cost" to 0.0,
        "updated_at" to 123L,"modified_by" to "local")
    private val remote=local+mapOf("updated_at" to 456L,"modified_by" to "server","sync_status" to 0,"revenue" to 800)
    private fun check(r:Map<String,Any?> = remote,op:String="DELETE",ver:Long=2L,rid:String=id) =
        ExactBusinessDeleteAckPolicy.matches(id,2L,local,rid,ver,op,r)
    @Test fun exactAckOnly(){
        assertTrue(check())
        assertFalse(check(op="UPSERT"))
        assertFalse(check(ver=3L))
        assertFalse(check(rid="different"))
    }
    @Test fun allBusinessFieldsMustAgree(){
        assertFalse(check(remote+("deleted" to 0)))
        assertFalse(check(remote+("revenue" to 801)))
        assertFalse(check(remote+("receipt_splits_json" to "[different]")))
        assertFalse(check(remote- "profit"))
        assertFalse(check(remote+("unknown" to 1)))
        assertFalse(check(remote+("store_sync_id" to "other")))
    }
}
