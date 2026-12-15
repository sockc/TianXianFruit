package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test
import com.tianxian.fruit.ui.DirectSettlementShareLines

class DirectSettlementCashDisplayTest {
    private val scope=DirectBusinessV115.Scope("test","00000000-0000-0000-0000-000000000001","2026-12-15","test-device")
    private val rows=listOf(
        mapOf("partner_id" to "1","partner_name" to "甲","purchase_paid" to "1200.00","expense_paid" to "0.00",
            "revenue_received" to "0.00","profit_share" to "350.00","should_keep" to "1550.00","balance" to "1550.00"),
        mapOf("partner_id" to "2","partner_name" to "乙","purchase_paid" to "0.00","expense_paid" to "0.00",
            "revenue_received" to "1900.00","profit_share" to "350.00","should_keep" to "350.00","balance" to "-1550.00"))
    private fun read(detailsRows:List<Map<String,String>>):DirectBusinessV115Finance.Preview {
        val journal=object:DirectBusinessV115Operations.Journal {
            override fun load(scope:DirectBusinessV115.Scope):DirectBusinessV115.Pending?=null
            override fun save(pending:DirectBusinessV115.Pending) { error("display must not write") }
            override fun clear(pending:DirectBusinessV115.Pending) { error("display must not write") }
        }
        val transport=DirectBusinessV115Operations.Transport { actual,endpoint,_ ->
            assertEquals(scope,actual)
            assertEquals("/finance/preview",endpoint)
            mapOf("book_id" to scope.book,"day" to scope.day,"kind" to "cash","expected" to "a".repeat(64),
                "revenue" to 190000L,"purchase" to 120000L,"expense" to 0L,"profit" to 70000L,
                "allocations" to listOf(mapOf("partner" to "a","milli_percent" to 50000L),mapOf("partner" to "b","milli_percent" to 50000L)),
                "shares" to mapOf("a" to 35000L,"b" to 35000L),"unresolved_collectors" to emptyList<String>(),
                "partners" to listOf(mapOf("partner" to "a","native_id" to "1","name" to "甲"),mapOf("partner" to "b","native_id" to "2","name" to "乙")),
                "details" to mapOf("revenue" to "1900.00","purchase" to "1200.00","expense" to "0.00","profit" to "700.00",
                    "center_partner_id" to "1","rows" to detailsRows,
                    "transfers" to listOf(mapOf("from_partner_id" to "2","to_partner_id" to "1","amount" to "1550.00"))))
        }
        return DirectBusinessV115Finance(journal,transport).readPreview(scope,"cash",null)
    }
    @Test fun exactNativeRowsAndTransferDirection() {
        val p=read(rows)
        assertEquals("甲",p.cashCenterName)
        assertEquals(2,p.cashRows.size)
        assertEquals(155000L,p.cashRows[0].balance)
        assertEquals(-155000L,p.cashRows[1].balance)
        assertEquals(120000L,p.cashRows[0].purchasePaid)
        assertEquals("2",p.transfers.single().from)
        assertEquals("1",p.transfers.single().to)
        assertEquals(155000L,p.transfers.single().amount)
    }
    @Test fun absentDetailsAreUnavailableNotZero() {
        val p=read(rows.map{it.filterKeys{k->k in setOf("partner_id","partner_name")}})
        assertTrue(p.cashRows.isEmpty())
        assertEquals(155000L,p.transfers.single().amount)
    }
    @Test fun partialDetailFailsClosed() {
        assertThrows(IllegalArgumentException::class.java){read(listOf(rows[0]-"balance",rows[1]))}
    }
    @Test fun inconsistentBalanceFailsClosed() {
        assertThrows(IllegalArgumentException::class.java){read(listOf(rows[0]+("balance" to "1550.01"),rows[1]))}
    }
    @Test fun aggregateMismatchFailsClosedEvenWithInternallyConsistentRow() {
        assertThrows(IllegalArgumentException::class.java){
            read(listOf(rows[0]+mapOf("purchase_paid" to "1201.00","should_keep" to "1551.00","balance" to "1551.00"),rows[1]))
        }
    }
    @Test fun negativeReceiptFailsClosed() {
        assertThrows(IllegalArgumentException::class.java){
            read(listOf(rows[0]+mapOf("revenue_received" to "-1.00","balance" to "1551.00"),rows[1]))
        }
    }
    @Test fun sharePreviewUsesExactEvidenceAndLabelsUncommittedTransfers() {
        val p=read(rows)
        val lines=DirectSettlementShareLines.preview(p)
        assertTrue(lines.any{it.text.contains("未保存结算单")})
        assertTrue(lines.any{it.text=="营业额" && it.rightText=="1900"})
        assertTrue(lines.any{it.text=="乙 → 甲" && it.rightText=="1550"})
        assertFalse(lines.any{it.text=="实际已转"})
        assertThrows(IllegalArgumentException::class.java){
            DirectSettlementShareLines.preview(p.copy(value=p.value.copy(unresolved=listOf("unknown"))))
        }
    }
    @Test fun sharePreviewDoesNotInventMissingCashRows() {
        val p=read(rows.map{it.filterKeys{k->k in setOf("partner_id","partner_name")}})
        val lines=DirectSettlementShareLines.preview(p)
        assertTrue(lines.any{it.text.contains("个人明细未核实")})
        assertFalse(lines.any{it.text=="采购垫付"})
    }
}
