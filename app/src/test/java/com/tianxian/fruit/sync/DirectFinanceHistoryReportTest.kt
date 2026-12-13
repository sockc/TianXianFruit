package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class DirectFinanceHistoryReportTest {
    private val book="00000000-0000-0000-0000-000000000001"
    private val scope=DirectBusinessV115.Scope("session",book,"2026-12-14","device")
    private fun day(date:String,paid:Long=0,status:Long=if(paid==0L)0L else if(paid==500L)1L else 2L):Map<String,Any?> {
        fun person(id:String,name:String,revenue:Long,profit:Long,sent:Long,received:Long):Map<String,Any?> {
            val purchase=500L;val expense=0L;val keep=purchase+expense+profit;val balance=keep-revenue
            return mapOf("partner_id" to id,"name" to name,"purchase_paid" to purchase,"expense_paid" to expense,
                "revenue_received" to revenue,"profit_share" to profit,"should_keep" to keep,"balance" to balance,
                "sent" to sent,"received" to received,"remaining" to balance+sent-received)
        }
        return mapOf("day" to date,"state" to "SAVED","revenue" to 2000L,"purchase" to 1000L,
            "expense" to 0L,"profit" to 1000L,"planned" to 500L,"paid" to paid,"status" to status,
            "partners" to listOf(person("A","甲",1500L,500L,paid,0L),person("B","乙",500L,500L,0L,paid)))
    }
    private fun gap(date:String,state:String="NO_SAVED_SETTLEMENT")=mapOf("day" to date,"state" to state)
    private fun raw(vararg rows:Map<String,Any?>):Map<String,Any?> {
        val saved=rows.filter{it["state"]=="SAVED"}
        return mapOf("book_id" to book,"day" to scope.day,"start" to rows.first()["day"],"end" to rows.last()["day"],
            "days" to rows.toList(),"requested_count" to rows.size,"saved_count" to saved.size,
            "complete" to (rows.size==saved.size),"saved_subtotal" to listOf("revenue","purchase","expense","profit","planned","paid")
                .associateWith { key->saved.sumOf { it[key] as Long } })
    }
    private fun parse(vararg rows:Map<String,Any?>):DirectFinanceHistoryReport.Report {
        val data=raw(*rows)
        return DirectFinanceHistoryReport.parse(scope,data["start"] as String,data["end"] as String,data)
    }
    private fun reject(block:()->Unit) {
        try { block(); fail("expected rejection") } catch(_:IllegalArgumentException) {}
    }
    @Test fun actualDailyDetailsAndPaidTotals() {
        val r=parse(day("2026-12-12",200),day("2026-12-13"))
        assertTrue(r.complete);assertEquals(4000L,r.totals["revenue"]);assertEquals(200L,r.totals["paid"])
        assertEquals(500L,r.days.first().people.first().purchase)
        assertEquals(-300L,r.days.first().people.first().remaining)
        assertNull(DirectFinanceHistoryReport.checkpoints(r).first().dailyCarry)
    }
    @Test fun fullyClearedDayResetsEarlierDailyDebt() {
        val r=parse(day("2026-12-11"),day("2026-12-12",500),day("2026-12-13"))
        val p=DirectFinanceHistoryReport.checkpoints(r).first()
        assertEquals("2026-12-12",p.clearedOn)
        assertEquals(-500L,p.dailyCarry)
        assertEquals(-1000L,r.partners.first().remaining)
    }
    @Test fun missingDateInvalidatesCarry() {
        val r=parse(day("2026-12-11",500),gap("2026-12-12"),day("2026-12-13"))
        assertFalse(r.complete)
        assertNull(DirectFinanceHistoryReport.checkpoints(r).first().dailyCarry)
    }
    @Test fun laterClearRestoresDailyTraceOnly() {
        val r=parse(gap("2026-12-11","PRE_CUTOVER"),day("2026-12-12",500),day("2026-12-13",200))
        val p=DirectFinanceHistoryReport.checkpoints(r).first()
        assertEquals("2026-12-12",p.clearedOn);assertEquals(-300L,p.dailyCarry)
    }
    @Test fun forgedPartnerReceiptFails() {
        val d=day("2026-12-13")
        @Suppress("UNCHECKED_CAST") val people=d["partners"] as List<Map<String,Any?>>
        reject { parse(d+("partners" to listOf(people.first()+("revenue_received" to 1501L),people.last()))) }
    }
    @Test fun wrongStatusAndDuplicatePartnerRejected() {
        reject { parse(day("2026-12-13",200,1)) }
        val d=day("2026-12-13")
        @Suppress("UNCHECKED_CAST") val people=d["partners"] as List<Map<String,Any?>>
        reject { parse(d+("partners" to listOf(people.first(),people.first()))) }
    }
    @Test fun explicitGapCannotCarryMoney() {
        reject { parse(gap("2026-12-13")+("revenue" to 0L)) }
    }
    @Test fun nonContiguousDaysRejected() {
        reject { parse(day("2026-12-11"),day("2026-12-13")) }
    }
}
