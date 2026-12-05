package com.tianxian.fruit.shared

enum class PurchaseDispatchState { QUEUED, RESERVED, UNKNOWN, ACCEPTED, CONFIRMED, REJECTED, CANCELLED }
enum class PurchaseDispatchEvent { RESERVE, TRANSPORT_UNCERTAIN, VERIFIED_ACCEPTANCE, VERIFIED_REJECTION, EXACT_READBACK, CANCEL_UNSENT }
enum class PurchaseNextAction { PREPARE, LOOKUP_ORIGINAL, VERIFY_READBACK, SHOW_CONFLICT, NONE }

/** Transition decisions only. Persist reservation and exact request BEFORE network dispatch. */
object PurchaseDispatch {
    fun nextAction(state: PurchaseDispatchState): PurchaseNextAction = when (state) {
        PurchaseDispatchState.QUEUED -> PurchaseNextAction.PREPARE
        PurchaseDispatchState.RESERVED, PurchaseDispatchState.UNKNOWN -> PurchaseNextAction.LOOKUP_ORIGINAL
        PurchaseDispatchState.ACCEPTED -> PurchaseNextAction.VERIFY_READBACK
        PurchaseDispatchState.REJECTED -> PurchaseNextAction.SHOW_CONFLICT
        PurchaseDispatchState.CONFIRMED, PurchaseDispatchState.CANCELLED -> PurchaseNextAction.NONE
    }

    fun transition(state: PurchaseDispatchState, event: PurchaseDispatchEvent): PurchaseDispatchState? =
        when (state to event) {
            PurchaseDispatchState.QUEUED to PurchaseDispatchEvent.RESERVE -> PurchaseDispatchState.RESERVED
            PurchaseDispatchState.QUEUED to PurchaseDispatchEvent.CANCEL_UNSENT -> PurchaseDispatchState.CANCELLED
            PurchaseDispatchState.RESERVED to PurchaseDispatchEvent.TRANSPORT_UNCERTAIN -> PurchaseDispatchState.UNKNOWN
            PurchaseDispatchState.RESERVED to PurchaseDispatchEvent.VERIFIED_ACCEPTANCE,
            PurchaseDispatchState.UNKNOWN to PurchaseDispatchEvent.VERIFIED_ACCEPTANCE -> PurchaseDispatchState.ACCEPTED
            PurchaseDispatchState.RESERVED to PurchaseDispatchEvent.VERIFIED_REJECTION,
            PurchaseDispatchState.UNKNOWN to PurchaseDispatchEvent.VERIFIED_REJECTION -> PurchaseDispatchState.REJECTED
            PurchaseDispatchState.ACCEPTED to PurchaseDispatchEvent.EXACT_READBACK -> PurchaseDispatchState.CONFIRMED
            else -> null
        }
}
