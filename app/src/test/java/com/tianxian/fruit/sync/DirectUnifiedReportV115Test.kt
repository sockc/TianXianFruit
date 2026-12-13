package com.tianxian.fruit.sync
import org.junit.Assert.*
import org.junit.Test
class DirectUnifiedReportV115Test {
    private val own="12345678-1234-1234-1234-123456789012"
    private val shared="12345678-1234-1234-1234-123456789013"
    private val s=DirectBusinessV115.Scope("session",own,"2026-12-13","device")
    private val day=s.day
    private val base=mapOf("revenue" to 180000L,"own_revenue" to 100000L,"shared_revenue" to 80000L,"purchase" to 120000L,
        "expense" to 0L,"opening" to 0L,"closing" to 0L,"profit" to 60000L,"customers" to 0L)
    private fun loc(book:String,value:Long)=mapOf("source_book" to book,"location_id" to "same","name" to "同名","shared" to (book!=own),
        "revenue" to value,"expense" to 0L,"customers" to 0L,"records" to 1L)
    private val locations=listOf(loc(own,100000),loc(shared,80000))
    private val row=mapOf("day" to day,"operating_state" to "CURRENT_SERVER","operating" to (base+("locations" to locations)),
        "allocations" to null,"cash" to null)
    private val raw=mapOf("protocol" to 115L,"book_id" to s.book,"day" to day,"start" to day,"end" to day,
        "effective_day" to day,"can_settle" to false,"all_devices_synced" to false,"days" to listOf(row),
        "operating_count" to 1L,"allocation_count" to 0L,"cash_count" to 0L,"complete" to true,
        "operating_subtotal" to base,"locations" to locations.map{it+("business_days" to 1L)},"actual_allocations" to emptyList<Any>())
    private fun parse(r:Map<*,*> = raw)=DirectUnifiedReportV115.parse(s,day,day,r)
    @Test fun separatesSourcesAndActualAllocations(){
        val r=parse();assertEquals(2,r.locations.size);assertEquals(180000L,r.totals["revenue"]);assertEquals(0,r.allocationCount);assertTrue(r.allocations.isEmpty())
    }
    @Test fun rejectsDuplicatedLocationOrFalseTotal(){
        assertThrows(IllegalArgumentException::class.java){parse(raw+("locations" to listOf(locations[0]+("business_days" to 1L),locations[0]+("business_days" to 1L))))}
        assertThrows(IllegalArgumentException::class.java){parse(raw+("operating_subtotal" to (base+("profit" to 999L))))}
    }
    @Test fun verifiesActualRatiosSeparatelyFromCurrentProfit(){
        val actual=listOf(mapOf("date" to day,"partner_id" to "1","name" to "甲","earned" to 10000L,"milli_percent" to 100000L))
        val r=raw+mapOf("days" to listOf(row+("allocations" to actual)),"allocation_count" to 1L,
            "actual_allocations" to listOf(mapOf("partner_id" to "1","name" to "甲","allocated" to 10000L,"days" to 1L)))
        assertEquals(10000L,parse(r).allocations.single().amount)
        assertEquals(100000L,parse(r).days.single().allocations!!.single().ratio)
        assertThrows(IllegalArgumentException::class.java){
            parse(r+("days" to listOf(row+("allocations" to listOf(actual[0]+("milli_percent" to 90000L))))))
        }
    }
    @Test fun noFakeAllDeviceSync(){
        assertThrows(IllegalArgumentException::class.java){parse(raw+("all_devices_synced" to true))}
    }
}
