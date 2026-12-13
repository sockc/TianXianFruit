package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class DirectCutoffHistoryV115Test {
    private val s=DirectBusinessV115.Scope("session","12345678-1234-1234-1234-123456789012","2026-12-13","device")
    private val op="12345678-1234-1234-1234-123456789013"
    private val undo="12345678-1234-1234-1234-123456789014"
    private val t=mapOf("settlement_id" to 0L,"settlement_kind" to "CUTOFF_CENTER","batch_key" to op,
        "date" to s.day,"range_start_date" to "2026-12-01","range_end_date" to s.day,"business_day_count" to 5L,
        "focus_partner_id" to "1","from_partner_id" to "2","to_partner_id" to "1","from_partner_name" to "Center",
        "to_partner_name" to "A","amount_fen" to 65001L,"settled_fen" to 65001L,"confirmed_at" to 123456L)
    private val base=mapOf("protocol" to 115L,"book_id" to s.book,"day" to s.day,"can_settle" to false,
        "can_undo" to false,"start" to s.day,"end" to s.day)
    private val row=mapOf("operation_id" to op,"state" to "RECORDED","transfer" to t,"undo_operation_id" to null)
    private fun parse(r:Map<*,*>)=DirectCutoffHistoryV115.parse(s,s.day,s.day,r)
    @Test fun exactHistoryAndUndoState(){
        assertEquals(65001L,parse(base+("entries" to listOf(row))).single().amount)
        assertTrue(parse(base+("entries" to listOf(row+mapOf("state" to "UNDONE","undo_operation_id" to undo)))).single().undone)
    }
    @Test fun rejectsDuplicateOrUnprovedUndo(){
        assertThrows(IllegalArgumentException::class.java){parse(base+("entries" to listOf(row,row)))}
        assertThrows(IllegalArgumentException::class.java){parse(base+("entries" to listOf(row+("state" to "UNDONE"))))}
    }
    @Test fun previewMustMatchOriginal(){
        val e=parse(base+("entries" to listOf(row))).single()
        val r=base+mapOf("target_operation_id" to op,"can_undo" to true,"state" to "PREVIEW_READY",
            "reason" to null,"expected" to "a".repeat(64),"transfer" to t)
        assertTrue(DirectCutoffHistoryV115.undoCheck(s,e,r).ready)
        assertThrows(IllegalArgumentException::class.java){
            DirectCutoffHistoryV115.undoCheck(s,e,r+("transfer" to (t+mapOf("amount_fen" to 65002L,"settled_fen" to 65002L))))
        }
    }
}
