package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class DirectDailyPaymentTargetsTest {
    private fun payment(status:Long=2L,stale:Boolean=false,historical:Boolean=false,cutoff:Boolean=false,
        transfers:Map<String,Pair<Long,Long>> = linkedMapOf("a" to (900L to 300L),"b" to (125L to 125L),"c" to (500L to 0L))) =
        DirectBusinessV115.Payment("test",status,status!=0L,stale,historical,transfers,cutoff)

    @Test fun fillsOnlyOutstandingTransfersUsingCumulativeTargets() {
        val proof=payment()
        assertEquals(mapOf("a" to 900L,"c" to 500L),DirectDailyPaymentTargets.outstanding(proof))
        assertEquals(300L,proof.transfers.getValue("a").second)
    }

    @Test fun blocksStaleHistoricalCutoffAndFullyPaid() {
        for(proof in listOf(payment(stale=true),payment(historical=true),payment(cutoff=true),payment(status=1L),
            payment(transfers=emptyMap()),payment(transfers=mapOf("a" to (500L to 500L))),
            payment(transfers=mapOf("a" to (500L to 501L))),payment(transfers=mapOf("a" to (500L to -1L))))) {
            assertTrue(runCatching{DirectDailyPaymentTargets.outstanding(proof)}.isFailure)
        }
    }

    @Test fun refusesOversizeInsteadOfSplittingWrite() {
        val rows=(1..101).associate { it.toString() to (100L to 0L) }
        assertTrue(runCatching{DirectDailyPaymentTargets.outstanding(payment(status=0,transfers=rows))}.isFailure)
    }

    @Test fun usesExistingOneShotJournalAndExactReplay() {
        val scope=DirectBusinessV115.Scope("session","11111111-1111-4111-8111-111111111111","2026-12-16","device")
        val idA="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
        val idB="bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        val idC="cccccccc-cccc-4ccc-8ccc-cccccccccccc"
        val journal=object:DirectBusinessV115Operations.Journal {
            var value:DirectBusinessV115.Pending?=null
            override fun load(scope:DirectBusinessV115.Scope)=value
            override fun save(pending:DirectBusinessV115.Pending){value=pending}
            override fun clear(pending:DirectBusinessV115.Pending){assertEquals(value,pending);value=null}
        }
        fun row(id:String,from:String,to:String,amount:Long,paid:Long):Map<String,Any?> =
            mapOf("sync_id" to id,"from_partner_id" to from,"to_partner_id" to to,"amount" to amount,"settled_amount" to paid)
        val sent=mutableListOf<Map<String,Any?>>()
        val controller=DirectBusinessV115Finance(journal,DirectBusinessV115Operations.Transport { _,endpoint,body ->
            when(endpoint) {
                "/payment/view" -> scope.body()+mapOf("settlement_token" to "a".repeat(64),"status" to 2L,"frozen" to true,
                    "needs_rebuild" to false,"historical" to false,"revenue" to 2000L,"profit" to 1000L,
                    "transfers" to listOf(row(idA,"1","2",900L,300L),row(idB,"3","2",125L,125L),row(idC,"2","4",500L,0L)))
                "/payment/commit" -> {
                    assertEquals("payment",journal.value?.kind)
                    assertEquals(body,journal.value?.wireBody())
                    sent.add(body.toMap())
                    if(sent.size==1) error("simulated lost response")
                    mapOf("book_id" to scope.book,"date" to scope.day,"kind" to "payment","operation_id" to body["operation_id"],"status" to "already_committed")
                }
                else -> error(endpoint)
            }
        })
        val proof=controller.readPayment(scope)
        assertTrue(runCatching{controller.recordAll(scope,proof,"2026-12-17")}.isFailure)
        assertTrue(runCatching{controller.recordAll(scope.copy(book="22222222-2222-4222-8222-222222222222"),proof,scope.day)}.isFailure)
        assertTrue(sent.isEmpty())
        assertTrue(runCatching{controller.recordAll(scope,proof,scope.day)}.isFailure)
        assertTrue(controller.hasPending(scope))
        assertEquals(mapOf(idA to 900L,idC to 500L),sent.single()["targets"])
        assertTrue(runCatching{controller.recordAll(scope,proof,scope.day)}.isFailure)
        assertEquals(1,sent.size)
        controller.retry(scope,scope.day)
        assertEquals(2,sent.size)
        assertEquals(sent[0],sent[1])
        assertFalse(controller.hasPending(scope))
    }
}
