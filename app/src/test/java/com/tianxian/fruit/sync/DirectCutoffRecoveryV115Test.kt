package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class DirectCutoffRecoveryV115Test {
    private val scope=DirectBusinessV115.Scope("session","12345678-1234-1234-1234-123456789012","2026-12-13","device")
    private val token="a".repeat(64)
    private val command=DirectBusinessV115.cutoffCommit(scope,token,DirectFundBalanceV115.Transfer("1","2","1",65001L),"12345678-1234-1234-1234-123456789013")
    private class Journal:DirectBusinessV115Operations.Journal {
        var pending:DirectBusinessV115.Pending?=null
        override fun load(scope:DirectBusinessV115.Scope)=pending
        override fun save(pending:DirectBusinessV115.Pending){check(this.pending==null);this.pending=pending}
        override fun clear(pending:DirectBusinessV115.Pending){check(this.pending==pending);this.pending=null}
    }
    private fun receipt(day:String=scope.day,state:String="RECORDED"):Map<String,Any?> = mapOf(
        "protocol" to 115,"book_id" to scope.book,"day" to day,"operation_id" to command.operationId,
        "can_settle" to false,"can_undo" to false,"state" to state,
        "receipt" to mapOf("operation_id" to command.operationId,"kind" to "confirm","target" to "1",
            "business_day" to scope.day,"device_id" to scope.device,"expected" to token,"output_proof" to "b".repeat(64),
            "transfer" to mapOf("settlement_id" to 0,"settlement_kind" to "CUTOFF_CENTER","batch_key" to command.operationId,
                "date" to scope.day,"range_end_date" to scope.day,"range_start_date" to "2026-12-01","business_day_count" to 8,
                "confirmed_at" to 12345L,"focus_partner_id" to "1","from_partner_id" to "2","to_partner_id" to "1",
                "amount_fen" to 65001L,"settled_fen" to 65001L)))
    @Test fun persistsBeforeSendAndOnlyClearsAfterNativeResult(){
        val j=Journal();val paths=mutableListOf<String>()
        val op=DirectBusinessV115Operations(j){s,p,b->
            assertEquals(command,j.pending);paths.add(p)
            if(p.endsWith("/commit")) {
                assertFalse(b.containsKey("local_from"));assertFalse(b.containsKey("local_to"))
                assertEquals(command.operationId,b["operation_id"]);mapOf("status" to "committed")
            } else receipt()
        }
        assertEquals("RECORDED",op.submit(scope,command)["state"]);assertNull(j.pending)
        assertEquals(listOf("/finance/cutoff/commit","/finance/cutoff/result"),paths)
    }
    @Test fun lostResponseAndCrossDayRecoveryNeverResend(){
        val j=Journal();var writes=0
        val op=DirectBusinessV115Operations(j){s,p,b->
            if(p.endsWith("/commit")){writes++;error("timeout")}
            assertEquals("2026-12-14",s.day);assertEquals(command.operationId,b["operation_id"])
            receipt(s.day)
        }
        assertThrows(IllegalStateException::class.java){op.submit(scope,command)}
        assertEquals(command,j.pending)
        val next=scope.copy(day="2026-12-14")
        assertThrows(IllegalStateException::class.java){op.retrySameDay(next)}
        assertEquals("RECORDED",op.recover(next)!!["state"]);assertNull(j.pending);assertEquals(1,writes)
    }
    @Test fun missingOrMismatchedResultRetainsJournal(){
        val j=Journal();j.save(command)
        val missing=DirectBusinessV115Operations(j){_,_,_->receipt()+("state" to "NOT_FOUND")}
        assertThrows(IllegalArgumentException::class.java){missing.recover(scope)}
        assertEquals(command,j.pending)
        val wrong=DirectBusinessV115Operations(j){_,_,_->val r=receipt();r+("receipt" to ((r["receipt"] as Map<*,*>)+("expected" to "c".repeat(64))))}
        assertThrows(IllegalArgumentException::class.java){wrong.recover(scope)}
        assertEquals(command,j.pending)
    }
    @Test fun undoneIsTerminalButNotRecorded(){
        val j=Journal();j.save(command)
        val op=DirectBusinessV115Operations(j){_,_,_->receipt(state="UNDONE")}
        assertEquals("UNDONE",op.recover(scope)!!["state"]);assertNull(j.pending)
    }
    @Test fun sameDayRetryUsesExactlyOriginalOperation(){
        val j=Journal();j.save(command);var count=0
        val op=DirectBusinessV115Operations(j){_,p,b->
            if(p.endsWith("/commit")){assertEquals(command.wireBody(),b);count++;mapOf("status" to "already_committed")}
            else receipt()
        }
        op.retrySameDay(scope);assertNull(j.pending);assertEquals(1,count)
    }
}
