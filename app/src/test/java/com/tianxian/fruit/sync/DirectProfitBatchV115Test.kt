package com.tianxian.fruit.sync
import org.junit.Assert.*
import org.junit.Test
class DirectProfitBatchV115Test {
    private val s=DirectBusinessV115.Scope("session","12345678-1234-1234-1234-123456789012","2026-12-13","device")
    private val start="2026-12-12"
    private val op="12345678-1234-1234-1234-123456789013"
    private val expected="a".repeat(64)
    private fun row(day:String,amount:Long)=mapOf("date" to day,"partner_id" to "1","name" to "A","earned" to amount,"settled" to 0L,"pending" to amount)
    private fun item(day:String,amount:Long)=mapOf("profit_date" to day,"partner_id" to "1","partner_name" to "A","profit_amount" to amount)
    private val raw=mapOf("protocol" to 115L,"book_id" to s.book,"day" to s.day,"start" to start,"end" to s.day,"identity_kind" to "NATIVE_PARTNER_ID",
        "all_devices_synced" to false,"rows" to listOf(row(start,10000),row(s.day,-3000)),"net" to mapOf("1" to 7000L),
        "payable" to listOf("1"),"items" to listOf(item(start,10000),item(s.day,-3000)),"total" to 7000L,
        "missing_days" to emptyList<String>(),"complete" to true,"can_commit" to true,"state" to "PREVIEW_READY","expected" to expected)
    private fun parse(r:Map<*,*> = raw)=DirectProfitBatchV115.parse(s,start,s.day,listOf("1"),r)
    @Test fun lossRetainedAndExactJournal(){
        val p=parse();assertEquals(7000L,p.total);assertEquals(listOf(10000L,-3000L),p.items.map{it.amount})
        val c=DirectProfitBatchV115.command(p,op)
        assertEquals("profit_batch",c.kind);assertFalse(c.wireBody().containsKey("local_items"))
        assertEquals("profit_batch",c.expiryRequest(s.copy(day="2026-12-14"))["kind"])
    }
    @Test fun cannotDropLossOrClaimFinality(){
        assertThrows(IllegalArgumentException::class.java){parse(raw+("items" to listOf(item(start,10000))))}
        assertThrows(IllegalArgumentException::class.java){parse(raw+("all_devices_synced" to true))}
    }
    @Test fun blockedCannotSubmit(){
        val p=parse(raw+mapOf("missing_days" to listOf(s.day),"complete" to false,"can_commit" to false,"state" to "BLOCKED","expected" to null))
        assertFalse(p.ready);assertThrows(IllegalArgumentException::class.java){DirectProfitBatchV115.command(p)}
    }
    @Test fun resultMustMatchEverySignedItem(){
        val c=DirectProfitBatchV115.command(parse(),op)
        fun event(t:String,id:String,p:Map<String,Any?>,n:Int)=mapOf("table_name" to t,"sync_id" to id,"payload" to p,"row_version" to 1L,"cursor" to n,"operation" to "UPSERT")
        val parent=event("profit_settlement_batch",op,mapOf("id" to 10L,"settlement_date" to s.day,"period_start" to start,"period_end" to s.day,"note" to "","total_amount" to 70.0),1)
        fun i(day:String,a:Double,id:Long,n:Int)=event("profit_settlement_item","12345678-1234-1234-1234-12345678901"+n,mapOf("id" to id,"batch_id" to 10L,"profit_date" to day,"partner_id" to 1L,"partner_name" to "A","profit_amount" to a),n)
        val output=listOf(parent,i(start,100.0,11,4),i(s.day,-30.0,12,5))
        val receipt=mapOf("status" to "committed","protocol" to 115L,"kind" to "profit_batch","book_id" to s.book,"day" to s.day,"device_id" to s.device,
            "operation_id" to op,"expected" to expected,"partners" to listOf("1"),"start" to start,"end" to s.day,"total" to 7000L,"batch_id" to 10L,"item_count" to 2L,"output_events" to output)
        DirectProfitBatchV115.verifyResult(s.copy(day="2026-12-14"),c,receipt)
        assertThrows(IllegalArgumentException::class.java){DirectProfitBatchV115.verifyResult(s,c,receipt+("output_events" to listOf(parent,output[1])))}
    }
}
