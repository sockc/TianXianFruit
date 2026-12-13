package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test

class DirectOperatingViewV115Test {
    private val book = "00000000-0000-0000-0000-000000000001"
    private val source = "00000000-0000-0000-0000-000000000002"
    private val day = "2026-12-13"
    private val scope = DirectBusinessV115.Scope("session", book, day, "device")
    private val hash = "a".repeat(64)
    private fun mode(direct: Boolean, start: String = "2026-12-11") = mapOf<String, Any?>(
        "protocol" to 115, "book_id" to book, "day" to day,
        "mode" to if (direct) "DIRECT" else "LEGACY", "effective_day" to if (direct) start else null
    )
    private fun preview(profit: Long = 65000) = mapOf<String, Any?>(
        "book_id" to book, "day" to day, "kind" to "profit", "expected" to hash,
        "revenue" to 100000L, "purchase" to 30000L, "expense" to 5000L, "profit" to profit,
        "allocations" to emptyList<Any>(), "shares" to emptyMap<String, Long>(),
        "unresolved_collectors" to emptyList<String>()
    )
    private fun saved(date: String, frozen: Boolean, historical: Boolean, stale: Boolean = false) = mapOf<String, Any?>(
        "book_id" to book, "day" to date, "settlement_token" to hash,
        "status" to if (frozen) 1 else 0, "frozen" to frozen, "historical" to historical,
        "needs_rebuild" to stale, "revenue" to 90000L, "profit" to 60000L,
        "transfers" to listOf(mapOf("sync_id" to "transfer", "amount" to 10000L,
            "settled_amount" to if (frozen) 10000L else 0L))
    )
    private fun read(selected: String = day, owner: Boolean = true,
        reply: (String) -> Map<String, Any?>): DirectOperatingViewV115.State =
        DirectOperatingViewV115.read(scope, selected, owner, DirectBusinessV115Operations.Transport { s, path, body ->
            assertTrue(s.body().all { body[it.key] == it.value })
            assertTrue(path in setOf("/mode", "/finance/preview", "/payment/view", "/effective"))
            reply(path)
        })

    @Test fun legacyAndPreCutoverKeepNative() {
        val legacy = read { assertEquals("/mode", it); mode(false) }
        assertEquals(DirectOperatingViewV115.Source.NATIVE, legacy.source)
        assertEquals("123", legacy.amount(null, "123"))
        val before = read("2026-12-10") { assertEquals("/mode", it); mode(true) }
        assertEquals(DirectOperatingViewV115.Source.PRE_CUTOVER, before.source)
    }
    @Test fun liveUsesOneAuthoritativeFinancePreview() {
        val state = read { when (it) {
            "/mode" -> mode(true)
            "/finance/preview" -> preview()
            else -> error("unexpected")
        } }
        assertEquals(DirectOperatingViewV115.Source.LIVE, state.source)
        assertEquals("1000", state.amount(state.revenue, "123"))
        assertEquals("650", state.amount(state.profit, "123"))
        assertEquals(30000L, state.purchase)
        assertFalse(state.usesNative)
    }
    @Test fun nativeInventoryEstimatesRemainInAuthoritativeProfit() {
        val state = read { when (it) {
            "/mode" -> mode(true)
            "/finance/preview" -> preview(73000L) // native closing minus opening is +8000
            else -> error("unexpected")
        } }
        assertEquals(DirectOperatingViewV115.Source.LIVE, state.source)
        assertEquals(73000L, state.profit)
    }
    @Test fun paidDayUsesSavedSnapshotNotNative() {
        val state = read { when(it) {
            "/mode" -> mode(true)
            "/payment/view" -> saved(day, true, false)
            else -> error("protected")
        } }
        assertEquals(DirectOperatingViewV115.Source.FROZEN, state.source)
        assertEquals(90000L, state.revenue)
        assertEquals(60000L, state.profit)
        assertNull(state.purchase)
    }
    @Test fun historyDoesNotUseTodayGrantOrPreview() {
        val state = read("2026-12-12") { when (it) {
            "/mode" -> mode(true)
            "/payment/view" -> saved("2026-12-12", false, true)
            else -> error("must not recalculate")
        } }
        assertEquals(DirectOperatingViewV115.Source.SAVED_HISTORY, state.source)
        val missing = read("2026-12-12") { if (it == "/mode") mode(true) else error("missing") }
        assertEquals("—", missing.amount(missing.revenue, "123"))
        assertFalse(missing.usesNative)
    }
    @Test fun wrongScopeAndStaleUnpaidSnapshotCannotBeUsed() {
        val state = read { when(it) {
            "/mode" -> mode(true)
            "/finance/preview" -> preview() + ("book_id" to source)
            "/payment/view" -> saved(day, false, false, true)
            else -> error("offline")
        } }
        assertEquals(DirectOperatingViewV115.Source.UNAVAILABLE, state.source)
        assertEquals("—", state.amount(state.profit, "123"))
    }
    @Test fun effectiveFallbackProvesRevenueOnly() {
        val state = read { when(it) {
            "/mode" -> mode(true)
            "/effective" -> mapOf("day" to mapOf("scope" to mapOf("book" to book, "day" to day),
                "subscriptions" to listOf(mapOf("source" to source)),
                "rows" to listOf(mapOf("origin" to mapOf("book" to source, "record" to "r"),
                    "location" to listOf(source,"loc"), "amounts" to mapOf("wechat" to 15000L, "alipay" to 0L, "cash" to 0L)))),
                "own_revenue" to 0L, "shared_revenue" to 15000L, "revenue" to 15000L, "fingerprint" to hash)
            else -> error("unavailable")
        } }
        assertEquals(DirectOperatingViewV115.Source.LIVE_REVENUE_ONLY, state.source)
        assertEquals(15000L, state.revenue)
        assertNull(state.profit)
        assertNull(state.purchase)
    }
    @Test fun modeFailureAndNonOwnerDoNotClaimFullData() {
        val unknown = read { error("offline") }
        assertEquals(DirectOperatingViewV115.Source.MODE_UNVERIFIED, unknown.source)
        assertTrue(unknown.nativeAnalyticsOnly)
        assertTrue(unknown.label.isNotBlank())
        val member = read(owner = false) { assertEquals("/mode", it); mode(true) }
        assertEquals(DirectOperatingViewV115.Source.UNAVAILABLE, member.source)
        assertNull(member.revenue)
    }
    @Test fun wrongBookAndFutureDayRejected() {
        val invalid = read { if (it == "/mode") mode(true) + ("book_id" to source) else error("wrong scope") }
        assertEquals(DirectOperatingViewV115.Source.MODE_UNVERIFIED, invalid.source)
        val future = read("2026-12-14") { assertEquals("/mode", it); mode(true) }
        assertEquals(DirectOperatingViewV115.Source.UNAVAILABLE, future.source)
    }
}
