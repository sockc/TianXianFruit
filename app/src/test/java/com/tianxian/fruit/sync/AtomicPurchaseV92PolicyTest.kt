package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class AtomicPurchaseV92PolicyTest {
    private val p = AtomicPurchaseV92Policy
    private fun group(): List<AtomicPurchaseV92Policy.Row> {
        fun row(t: String, n: Int, fields: Map<String, Any?>): AtomicPurchaseV92Policy.Row {
            val id = "00000000-0000-0000-0000-00000000000$n"
            return AtomicPurchaseV92Policy.Row(AtomicPurchaseV92Policy.Key(t,id,1),"UPSERT",
                fields + mapOf("id" to n.toLong(),"sync_id" to id,"row_version" to 1L,"deleted" to 0L))
        }
        val order = row("purchase_order",1,mapOf("date" to "2026-12-09","buyer_id" to 8L,"store_id" to 0L,"total_cost" to 30))
        val line = row("purchase_item",2,mapOf("order_id" to 1L,"fruit_id" to 9L,"unit" to "件","quantity" to 2.0,"unit_price" to 10.0,"unit_weight_jin" to 0,"total_cost" to 20))
        val line2 = row("purchase_item",3,line.payload.filterKeys { it !in setOf("id","sync_id") } + mapOf("quantity" to 1,"total_cost" to 10))
        val activity = row("purchase_activity",4,mapOf("order_sync_id" to order.key.syncId,"purchase_type" to "TEMPORARY","recorder_username" to "owner"))
        return listOf(order,line,line2,activity)
    }
    @Test fun completeNewOrderOnly() {
        val g = group()
        assertTrue(p.validGroup(g,"owner"))
        assertFalse(p.validGroup(g,"other"))
        assertFalse(p.validGroup(g.dropLast(1),"owner"))
        assertFalse(p.validGroup(listOf(g[0],g[1],g[1],g[3]),"owner"))
        assertFalse(p.validGroup(g.reversed(),"owner"))
        assertFalse(p.validGroup(g.take(1)+List(31){g[1]}+g.last(),"owner"))
    }
    @Test fun rejectsChangedIdentityVersionFinanceInputsAndIncompleteTotals() {
        val g=group()
        fun changed(i: Int,k: String,v: Any?) = g.mapIndexed { j,r -> if (i==j) r.copy(payload=r.payload+(k to v)) else r }
        for ((i,k,v) in listOf(Triple(1,"order_id",2L),Triple(1,"fruit_id",9.0),
            Triple(1,"quantity",0),Triple(1,"unit_price",Double.NaN),Triple(1,"total_cost",19),
            Triple(1,"deleted",1),Triple(1,"row_version",2),Triple(0,"date","2026-02-30"),
            Triple(0,"store_id",1),Triple(3,"purchase_type","PLANNED"))) {
            assertFalse(k,p.validGroup(changed(i,k,v),"owner"))
        }
    }
    @Test fun receiptMustMatchAllVersionsAndIdentities() {
        val keys=group().map { it.key }
        val receipts=keys.map { AtomicPurchaseV92Policy.Receipt(it,"accepted") }
        assertTrue(p.exactReceipt(keys,receipts,0))
        assertTrue(p.exactReceipt(keys,receipts.map { it.copy(status="already_applied") },0))
        assertFalse(p.exactReceipt(keys,receipts,1))
        assertFalse(p.exactReceipt(keys,receipts.dropLast(1),0))
        assertFalse(p.exactReceipt(keys,receipts.dropLast(1)+receipts.first(),0))
        assertFalse(p.exactReceipt(keys,receipts.map { it.copy(key=it.key.copy(version=2)) },0))
        assertFalse(p.exactReceipt(keys,receipts.dropLast(1)+receipts.last().copy(status="unknown"),0))
    }
}
