package com.tianxian.fruit.data

import org.junit.Assert.*
import org.junit.Test

class PartnerMoneyIdentityTest {
    @Test fun oldAndNewNameForOneIdentityRetainEveryAmount() {
        val result = PartnerMoneyIdentity.mergeHistoricalNames(listOf(
            PartnerMoneySummary(1L, "旧名", 40.0),
            PartnerMoneySummary(1L, "新名", 60.0),
            PartnerMoneySummary(2L, "新名", 20.0)
        )) { if (it == 1L) "新名" else null }
        assertEquals(2, result.size)
        assertEquals(100.0, result.single { it.partnerId == 1L }.amount, 0.0001)
        assertEquals(20.0, result.single { it.partnerId == 2L }.amount, 0.0001)
        assertEquals("新名", result.first().partnerName)
    }

    @Test fun retiredIdentityRemainsAndUnresolvedLabelsAreNotMerged() {
        val rows = listOf(
            PartnerMoneySummary(9L, "旧名", 8.0),
            PartnerMoneySummary(9L, "停用名", 12.0),
            PartnerMoneySummary(0L, "未指定", 5.0),
            PartnerMoneySummary(0L, "未知", 7.0)
        )
        val result = PartnerMoneyIdentity.mergeHistoricalNames(rows) { null }
        assertEquals(20.0, result.single { it.partnerId == 9L }.amount, 0.0001)
        assertEquals(2, result.count { it.partnerId == 0L })
        assertEquals(32.0, result.sumOf { it.amount }, 0.0001)
    }

    @Test fun existingUnambiguousResultsAreUnchanged() {
        val rows = listOf(PartnerMoneySummary(2L, "甲", 10.0),
            PartnerMoneySummary(1L, "乙", 9.0))
        assertSame(rows, PartnerMoneyIdentity.mergeHistoricalNames(rows) { error("No lookup needed") })
    }
}
