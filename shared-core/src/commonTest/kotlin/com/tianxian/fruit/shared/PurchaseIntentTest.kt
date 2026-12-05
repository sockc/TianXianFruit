package com.tianxian.fruit.shared

import kotlin.test.*

class PurchaseIntentTest {
    private val line = PurchaseLineValue(43_866_149_000_000_001L, "fruit", "红提", "件", 2.5, 100.0, 10.0)
    private val order = PurchaseOrderValue("order", "2026-12-05", 1, "buyer", "采购人", listOf(line), "")
    private fun evidence(date: String = order.date, complete: Boolean = true, paid: Boolean = false,
                         saved: Boolean = false) =
        PurchaseDateEvidence(date, complete, false, saved, paid, false, false)
    private fun intent(action: PurchaseAction = PurchaseAction.CREATE, next: PurchaseOrderValue? = order,
                       previous: PurchaseOrderValue? = null, version: Long? = null) =
        PurchaseIntent("account", "book", "operation", action, order.orderSyncId, previous, next, version)
    private fun route(intent: PurchaseIntent, evidence: List<PurchaseDateEvidence>, linked: Boolean = false) =
        PurchaseIntentPolicy.route(intent, evidence, true, true, linked)

    @Test fun ordinaryCreateAndZeroPrice() {
        assertEquals(40.0, line.unitPrice)
        assertEquals(100.0, order.totalCost)
        assertTrue(PurchaseIntentPolicy.validOrder(order.copy(lines = listOf(line.copy(totalCost = 0.0)))))
        assertEquals(PurchaseRoute.LOCAL_QUEUE, route(intent(), listOf(evidence())))
        assertFalse(PurchaseIntentPolicy.validOrder(order.copy(lines = listOf(line.copy(quantity = 0.0)))))
        assertFalse(PurchaseIntentPolicy.validOrder(order.copy(date = "2026-02-29")))
    }
    @Test fun historyRequiresEvidenceForBothDates() {
        val moved = order.copy(date = "2026-12-06")
        val edit = intent(PurchaseAction.EDIT, moved, order, 4)
        assertEquals(PurchaseRoute.NEEDS_EVIDENCE, route(edit, listOf(evidence())))
        assertEquals(PurchaseRoute.LOCAL_QUEUE, route(edit, listOf(evidence(), evidence(moved.date))))
        assertEquals(PurchaseRoute.ONLINE_PROTECTED, route(edit, listOf(evidence(paid = true), evidence(moved.date))))
        assertEquals(PurchaseRoute.ONLINE_PROTECTED, route(edit, listOf(evidence(), evidence(moved.date, saved = true))))
    }
    @Test fun deletionAndLinkedPlanAreNotGenericWrites() {
        val delete = intent(PurchaseAction.DELETE, null, order, 4)
        assertEquals(PurchaseRoute.LOCAL_QUEUE, route(delete, listOf(evidence())))
        assertEquals(PurchaseRoute.NEEDS_EVIDENCE, route(delete, listOf(evidence(complete = false))))
        assertEquals(PurchaseRoute.ONLINE_PROTECTED, route(delete, listOf(evidence()), linked = true))
        assertEquals(PurchaseRoute.INVALID, route(delete.copy(expectedVersion = null), listOf(evidence())))
    }
    @Test fun unknownOutcomeNeverBecomesNewPost() {
        val queued = PurchaseDispatchState.QUEUED
        val reserved = PurchaseDispatch.transition(queued, PurchaseDispatchEvent.RESERVE)!!
        assertEquals(PurchaseNextAction.LOOKUP_ORIGINAL, PurchaseDispatch.nextAction(reserved))
        val unknown = PurchaseDispatch.transition(reserved, PurchaseDispatchEvent.TRANSPORT_UNCERTAIN)!!
        assertNull(PurchaseDispatch.transition(unknown, PurchaseDispatchEvent.RESERVE))
        assertNull(PurchaseDispatch.transition(unknown, PurchaseDispatchEvent.CANCEL_UNSENT))
        val accepted = PurchaseDispatch.transition(unknown, PurchaseDispatchEvent.VERIFIED_ACCEPTANCE)!!
        assertEquals(PurchaseNextAction.VERIFY_READBACK, PurchaseDispatch.nextAction(accepted))
        assertEquals(PurchaseDispatchState.CONFIRMED, PurchaseDispatch.transition(accepted, PurchaseDispatchEvent.EXACT_READBACK))
        assertNull(PurchaseDispatch.transition(reserved, PurchaseDispatchEvent.EXACT_READBACK))
    }
}
