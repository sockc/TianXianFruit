package com.tianxian.fruit.sync
import org.junit.Assert.*
import org.junit.Test
import com.tianxian.fruit.ui.DirectFundSnapshotExport

class DirectRc8CompatibilityTest {
    @Test fun activeCutoffBlocksDailyPaymentWithoutChangingDailyAmounts() {
        val row=mapOf("sync_id" to "transfer","amount" to 65001L,"settled_amount" to 0L)
        val raw=mapOf("settlement_token" to "a".repeat(64),"status" to 0L,"frozen" to false,
            "needs_rebuild" to false,"historical" to false,"transfers" to listOf(row))
        val original=DirectBusinessV115.payment(raw)
        val protected=DirectBusinessV115.payment(raw+("cutoff_active" to true))
        assertEquals(original.transfers,protected.transfers)
        assertTrue(original.mayPay(true));assertFalse(protected.mayPay(true))
        assertFalse(DirectBusinessV115.payment(raw+("cutoff_active" to false)).cutoffActive)
    }
    @Test fun blockedFundsAreNotExportedAsZero(){
        val blocked=DirectFundBalanceV115.Result("2026-12-13",null,null,"2026-12-12","MISSING",emptyList(),0,0)
        assertThrows(IllegalArgumentException::class.java){DirectFundSnapshotExport.lines(blocked,emptyMap())}
    }
    @Test fun exportsIndependentSnapshotAndDirection(){
        val valid=DirectFundBalanceV115.Result("2026-12-13",mapOf("1" to -65001L,"2" to 65001L),"1",null,null,emptyList(),1,0,
            DirectFundBalanceV115.TransferPlan(listOf(DirectFundBalanceV115.Transfer("2","1","2",65001L)),65001L))
        assertTrue(DirectFundSnapshotExport.lines(valid,mapOf("1" to "中心","2" to "甲")).size>=8)
    }
}
