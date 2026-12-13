package com.tianxian.fruit.sync
import org.junit.Assert.*
import org.junit.Test
class DirectCutoffUndoRecoveryTest {
    private val s=DirectBusinessV115.Scope("session","12345678-1234-1234-1234-123456789012","2026-12-13","device")
    private val next=s.copy(day="2026-12-14")
    private val original="12345678-1234-1234-1234-123456789013"
    private val operation="12345678-1234-1234-1234-123456789014"
    private val token="a".repeat(64)
    private val entry=DirectCutoffHistoryV115.Entry(original,false,s.day,"2","1","1","Center","A",65001L,"2026-12-01",5L,123456L,null)
    private val command=DirectBusinessV115.cutoffUndo(s,token,entry,operation)
    private class Journal:DirectBusinessV115Operations.Journal {
        var pending:DirectBusinessV115.Pending?=null
        override fun load(scope:DirectBusinessV115.Scope)=pending
        override fun save(pending:DirectBusinessV115.Pending){check(this.pending==null);this.pending=pending}
        override fun clear(pending:DirectBusinessV115.Pending){check(this.pending==pending);this.pending=null}
    }
    private fun receipt(day:String=next.day):Map<String,Any?> = mapOf(
        "protocol" to 115,"book_id" to s.book,"day" to day,"operation_id" to operation,"can_settle" to false,"can_undo" to false,"state" to "UNDONE",
        "receipt" to mapOf("operation_id" to operation,"kind" to "undo","target" to original,"business_day" to s.day,
            "device_id" to s.device,"expected" to token,"output_proof" to "b".repeat(64),
            "transfer" to mapOf("settlement_id" to 0,"settlement_kind" to "CUTOFF_CENTER","batch_key" to original,
                "date" to s.day,"range_end_date" to s.day,"range_start_date" to entry.start,"business_day_count" to entry.businessDays,
                "confirmed_at" to entry.confirmedAt,"focus_partner_id" to entry.focus,"from_partner_id" to entry.from,
                "to_partner_id" to entry.to,"amount_fen" to entry.amount,"settled_fen" to entry.amount)))
    private fun expiry():Map<String,Any?> = command.expiryRequest(next)+mapOf(
        "protocol" to 115,"state" to "EXPIRED_NOT_RECORDED","can_settle" to false,"can_undo" to false,"actual_transfer_known" to false)
    @Test fun undoPersistsBeforeSendAndRecoversWithoutNewWrite(){
        val j=Journal();var writes=0
        val op=DirectBusinessV115Operations(j){_,path,body->
            if(path=="/finance/cutoff/undo"){
                assertEquals(command,j.pending);assertEquals(command.wireBody(),body);assertFalse(body.keys.any{it.startsWith("local_")})
                writes++;error("timeout")
            }
            assertEquals("/finance/cutoff/result",path);receipt()
        }
        assertThrows(IllegalStateException::class.java){op.submit(s,command)}
        assertEquals(command,j.pending)
        assertThrows(IllegalStateException::class.java){op.retrySameDay(next)}
        assertEquals("UNDONE",op.recover(next)!!["state"]);assertNull(j.pending);assertEquals(1,writes)
    }
    @Test fun rejectsWrongOriginalOrLiveState(){
        assertThrows(IllegalArgumentException::class.java){DirectBusinessV115.verifyCutoffResult(next,command,receipt()+("state" to "RECORDED"))}
        val r=receipt()
        assertThrows(IllegalArgumentException::class.java){DirectBusinessV115.verifyCutoffResult(next,command,r+("receipt" to ((r["receipt"] as Map<*,*>)+("target" to operation))))}
    }
    @Test fun expiryRequiresExplicitAckAndServerFence(){
        val j=Journal();j.save(command);var count=0
        val op=DirectBusinessV115Operations(j){_,path,body->
            count++;assertEquals("/finance/cutoff/expired",path);assertEquals(command.expiryRequest(next),body);expiry()
        }
        assertFalse(op.canReviewExpiry(s));assertTrue(op.canReviewExpiry(next))
        assertThrows(IllegalArgumentException::class.java){op.releaseExpired(next,false)}
        assertThrows(IllegalArgumentException::class.java){op.releaseExpired(s,true)}
        assertEquals(0,count);assertEquals(command,j.pending)
        assertEquals("EXPIRED_NOT_RECORDED",op.releaseExpired(next,true)["state"]);assertNull(j.pending);assertEquals(1,count)
    }
    @Test fun expiryWrongIdentityKeepsJournal(){
        val j=Journal();j.save(command)
        val op=DirectBusinessV115Operations(j){_,_,_->expiry()+("actual_transfer_known" to true)}
        assertThrows(IllegalArgumentException::class.java){op.releaseExpired(next,true)};assertEquals(command,j.pending)
    }
}
