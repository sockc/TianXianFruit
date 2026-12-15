package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class DirectCashDeleteV115Test {
    private val scope=DirectBusinessV115.Scope("session","11111111-1111-4111-8111-111111111111","2026-12-16","device")
    private val parent="parent-1"
    private val transfer="transfer-1"
    private fun payment(canDelete:Boolean?=true,paid:Long=0L,historical:Boolean=false,cutoff:Boolean=false,stale:Boolean=false):Map<String,Any?> {
        val raw=scope.body()+mapOf("settlement_token" to "a".repeat(64),"settlement_sync_id" to parent,
            "status" to if(paid==0L)0L else if(paid==500L)1L else 2L,"frozen" to (paid>0L),
            "needs_rebuild" to stale,"historical" to historical,"cutoff_active" to cutoff,
            "revenue" to 1000L,"profit" to 500L,"transfers" to listOf(mapOf(
                "sync_id" to transfer,"from_partner_id" to "1","to_partner_id" to "2","amount" to 500L,"settled_amount" to paid)))
        return if(canDelete==null)raw else raw+("can_delete" to canDelete)
    }
    private fun change(table:String,id:String,cursor:Long)=mapOf("table_name" to table,"sync_id" to id,
        "row_version" to 2L,"operation" to "DELETE","cursor" to cursor)
    private fun receipt(op:Any?,changes:List<Map<String,Any?>> = listOf(
        change("daily_cash_settlement",parent,3L),change("settlement_partner","partner-1",1L),
        change("settlement_transfer",transfer,2L))):Map<String,Any?> =
        mapOf("status" to "committed","kind" to "cash_delete","date" to scope.day,"book_id" to scope.book,
            "operation_id" to op,"settlement_sync_id" to parent,"changes" to changes)

    @Test fun oldServerClosedGateAndProtectedCasesCannotDelete() {
        for(raw in listOf(payment(null),payment(false),payment(false,paid=100L),payment(false,historical=true),payment(false,cutoff=true))) {
            val proof=DirectBusinessV115.payment(raw)
            assertFalse(proof.mayDelete(true))
            assertTrue(runCatching{DirectBusinessV115.cashDelete(scope,proof)}.isFailure)
        }
        for(raw in listOf(payment(paid=100L),payment(paid=500L),payment(historical=true),payment(cutoff=true),
            payment()-"settlement_sync_id")) {
            assertTrue(runCatching{DirectBusinessV115.payment(raw)}.isFailure)
        }
        assertTrue(DirectBusinessV115.payment(payment(stale=true)).mayDelete(true))
        assertFalse(DirectBusinessV115.payment(payment()).mayDelete(false))
        assertTrue(DirectBusinessV115.payment(payment()+("transfers" to emptyList<Any>())).mayDelete(true))
    }

    @Test fun deletionWireBodyNeverSendsClientTargetIdsAndReceiptBindsExactRows() {
        val proof=DirectBusinessV115.payment(payment())
        val pending=DirectBusinessV115.cashDelete(scope,proof)
        assertEquals("/payment/delete",pending.endpoint)
        assertEquals(scope.body().keys+setOf("operation_id","expected"),pending.wireBody().keys)
        assertEquals(parent,pending.body["local_settlement_sync_id"])
        assertEquals(listOf(transfer),pending.body["local_transfer_sync_ids"])
        assertFalse(pending.isNativeJournal)
        DirectBusinessV115.verifyReceipt(pending,receipt(pending.operationId))
        for(bad in listOf(
            receipt(pending.operationId)+("settlement_sync_id" to "another"),
            receipt(pending.operationId)+("book_id" to "another"),
            receipt(pending.operationId,listOf(change("daily_cash_settlement",parent,1L),change("settlement_partner","p",2L))),
            receipt(pending.operationId,listOf(change("daily_cash_settlement",parent,1L),change("settlement_partner","p",2L),
                change("settlement_transfer",transfer,3L),change("profit_distribution","profit",4L))),
            receipt(pending.operationId,listOf(change("daily_cash_settlement",parent,1L),change("settlement_partner","p",1L),
                change("settlement_transfer",transfer,3L))))) {
            assertTrue(runCatching{DirectBusinessV115.verifyReceipt(pending,bad)}.isFailure)
        }
    }

    @Test fun lossOfResponseRetainsJournalAndRecoveryUsesOriginalRequest() {
        val journal=object:DirectBusinessV115Operations.Journal {
            var value:DirectBusinessV115.Pending?=null
            override fun load(scope:DirectBusinessV115.Scope)=value
            override fun save(pending:DirectBusinessV115.Pending){assertNull(value);value=pending}
            override fun clear(pending:DirectBusinessV115.Pending){assertEquals(value,pending);value=null}
        }
        val sent=mutableListOf<Map<String,Any?>>()
        var badReceipt=true
        val controller=DirectBusinessV115Finance(journal,DirectBusinessV115Operations.Transport { callScope,endpoint,body ->
            assertEquals(scope,callScope)
            when(endpoint) {
                "/payment/view" -> payment()
                "/payment/delete" -> {
                    assertEquals("cash_delete",journal.value?.kind)
                    assertEquals(journal.value?.wireBody(),body)
                    sent.add(body.toMap())
                    error("simulated lost result")
                }
                "/finance/result" -> {
                    assertEquals(journal.value?.resultRequest(),body)
                    val r=receipt(body["operation_id"])
                    if(badReceipt)r+("settlement_sync_id" to "wrong-parent") else r
                }
                else -> error(endpoint)
            }
        })
        val proof=controller.readPayment(scope)
        assertTrue(runCatching{controller.deleteCash(scope,proof,scope.day,false)}.isFailure)
        assertTrue(runCatching{controller.deleteCash(scope,proof,"2026-12-17",true)}.isFailure)
        assertTrue(runCatching{controller.deleteCash(scope.copy(book="22222222-2222-4222-8222-222222222222"),proof,scope.day,true)}.isFailure)
        assertTrue(sent.isEmpty())
        assertTrue(runCatching{controller.deleteCash(scope,proof,scope.day,true)}.isFailure)
        val pending=journal.value!!
        assertTrue(runCatching{controller.deleteCash(scope,proof,scope.day,true)}.isFailure)
        assertEquals(1,sent.size)
        assertTrue(runCatching{controller.recover(scope)}.isFailure)
        assertEquals(pending,journal.value)
        assertTrue(runCatching{controller.retry(scope,scope.day)}.isFailure)
        assertEquals(sent[0],sent[1])
        badReceipt=false
        controller.recover(scope.copy(day="2026-12-17"))
        assertNull(journal.value)
    }

    @Test fun refreshingInvalidatesOneShotProofBeforeDelete() {
        val journal=object:DirectBusinessV115Operations.Journal {
            override fun load(scope:DirectBusinessV115.Scope):DirectBusinessV115.Pending?=null
            override fun save(pending:DirectBusinessV115.Pending){error("must not journal stale proof")}
            override fun clear(pending:DirectBusinessV115.Pending){error("must not clear")}
        }
        val controller=DirectBusinessV115Finance(journal,DirectBusinessV115Operations.Transport { _,endpoint,_ ->
            assertEquals("/payment/view",endpoint);payment()
        })
        val old=controller.readPayment(scope)
        controller.readPayment(scope)
        assertTrue(runCatching{controller.deleteCash(scope,old,scope.day,true)}.isFailure)
    }
}
