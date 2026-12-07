package com.tianxian.fruit.data

internal object InventoryEditEvidencePolicy {
    private fun equal(a: Double, b: Double): Boolean =
        a.isFinite() && b.isFinite() && kotlin.math.abs(a - b) < 0.000001

    fun sameSource(original: InventoryDayItemRecord, latest: InventoryDayItemRecord): Boolean =
        original.fruitId == latest.fruitId && original.unit == latest.unit &&
            original.saved == latest.saved &&
            equal(original.openingQuantity, latest.openingQuantity) &&
            equal(original.purchasedQuantity, latest.purchasedQuantity) &&
            equal(original.remainingQuantity, latest.remainingQuantity) &&
            equal(original.lossQuantity, latest.lossQuantity)

    fun validQuantity(remaining: Double, loss: Double, available: Double): Boolean =
        remaining.isFinite() && loss.isFinite() && available.isFinite() &&
            remaining >= 0.0 && loss >= 0.0 && available >= 0.0 &&
            remaining + loss <= available + 0.000001
}
