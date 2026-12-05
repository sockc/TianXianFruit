package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class V69ReadOnlyPolicyTest {
    private val a = "43866149000000001"
    private val b = "43866149000000002"
    private fun group(date: String?, center: String, p: String, q: String) =
        V69ReadOnlyPolicy.Group(date, center, listOf(V69ReadOnlyPolicy.Ratio(a,p),V69ReadOnlyPolicy.Ratio(b,q)))
    private fun source() = V69ReadOnlyPolicy.Source(
        "11111111-2222-3333-4444-555555555555", "2026-12-10", "a".repeat(64), "b".repeat(64),
        "2026-12-05", listOf(V69ReadOnlyPolicy.Person(a,"a",true),V69ReadOnlyPolicy.Person(b,"b",true)),
        group(null,a,"50","50"), listOf(group("2026-12-06",a,"60","40"),group("2026-12-09",b,"30","70")))
    @Test fun exactIdentityAndScope() {
        assertTrue(V69ReadOnlyPolicy.isDedicated("iOS_TEST_V69_1"))
        assertFalse(V69ReadOnlyPolicy.isDedicated("iOS_TEST_normal"))
        assertFalse(V69ReadOnlyPolicy.isDedicated("正式账本"))
        assertTrue(V69ReadOnlyPolicy.validId(a)); assertTrue(V69ReadOnlyPolicy.validId(b))
        assertFalse(V69ReadOnlyPolicy.validId("0$a")); assertFalse(V69ReadOnlyPolicy.validId("9223372036854775808"))
        assertFalse(V69ReadOnlyPolicy.validDay("2026-02-29")); assertTrue(V69ReadOnlyPolicy.validDay("2028-02-29"))
    }
    @Test fun appendOnlyDateSelection() {
        val s = source()
        assertTrue(s.valid()); assertEquals(a,s.group("2026-12-05").center)
        assertEquals("60",s.group("2026-12-08").ratios.first().percent)
        assertEquals(b,s.group("2026-12-09").center)
        assertFalse(s.copy(versions=s.versions.reversed()).valid())
        assertFalse(s.copy(versions=listOf(group("2026-12-06",b,"60","40"))).valid())
        assertFalse(s.copy(versions=listOf(group("2026-12-06",a,"60","39"))).valid())
    }
    @Test fun exactDailyDirectionAndCents() {
        val p = V69ReadOnlyPolicy.Daily(5,"c".repeat(64),a,"100.00","0.00","0.00","100.00","0.00",
            listOf(V69ReadOnlyPolicy.Row(a,"甲","0.00","0.00","0.00","60.00","60.00","60.00"),
                   V69ReadOnlyPolicy.Row(b,"乙","0.00","0.00","100.00","40.00","40.00","-60.00")),
            listOf(V69ReadOnlyPolicy.Transfer(b,a,"60.00")))
        assertTrue(p.valid(source(),"2026-12-06"))
        assertFalse(p.copy(transfers=listOf(V69ReadOnlyPolicy.Transfer(a,b,"60.00"))).valid(source(),"2026-12-06"))
        assertFalse(p.copy(transfers=listOf(V69ReadOnlyPolicy.Transfer(b,a,"60.01"))).valid(source(),"2026-12-06"))
        assertFalse(p.valid(source(),"2026-12-09"))
    }
    @Test fun fundCenterAndZeroSum() {
        val s = source()
        val p = V69ReadOnlyPolicy.Balance(5,listOf(V69ReadOnlyPolicy.BalanceRow(a,"a","甲",true,"60.00"),
            V69ReadOnlyPolicy.BalanceRow(b,"b","乙",false,"-60.00")))
        assertTrue(p.valid(s,"2026-12-06")); assertFalse(p.valid(s,"2026-12-09"))
        assertFalse(p.copy(rows=p.rows.map { it.copy(amount="60.00") }).valid(s,"2026-12-06"))
        assertFalse(p.copy(rows=p.rows.take(1)).valid(s,"2026-12-06"))
    }
}
