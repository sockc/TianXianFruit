package com.tianxian.fruit.ui

import org.junit.Assert.*
import org.junit.Test

class PurchaseProgressDisplayTest {
    @Test fun accurateAmountsAndMissingValues() {
        assertEquals("¥33", purchaseProgressAmount(listOf("21","12")))
        assertEquals("¥142.5", purchaseProgressAmount(listOf("30.50","82","30")))
        assertEquals("¥0", purchaseProgressAmount(emptyList()))
        assertEquals("金额待核对", purchaseProgressAmount(listOf("12","")))
        assertEquals("金额待核对", purchaseProgressAmount(listOf(null)))
    }
    @Test fun sameNameDifferentSourceOrLocalIdentityDoesNotMerge() {
        assertNotEquals(PurchaseProgressKey("a","1","张三"), PurchaseProgressKey("b","1","张三"))
        assertNotEquals(PurchaseProgressKey("a","1","张三"), PurchaseProgressKey("a","2","张三"))
    }
}
