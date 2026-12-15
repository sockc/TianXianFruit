package com.tianxian.fruit.sync

import org.junit.Assert.*
import org.junit.Test
import com.tianxian.fruit.ui.DirectSettlementShareLines

class DirectFundBalanceV115Test {
    private val scope=DirectBusinessV115.Scope("session","12345678-1234-1234-1234-123456789012","2026-12-13","device")
    private val basis="a".repeat(64)
    private fun fixture():Map<String,Any?> = mapOf(
        "protocol" to 115L,"book_id" to scope.book,"day" to scope.day,"start" to scope.day,"end" to scope.day,
        "effective_day" to scope.day,"identity_kind" to "NATIVE_PARTNER_ID","can_settle" to false,"complete" to false,
        "opening" to null,"cumulative_balance" to null,
        "days" to listOf(mapOf("day" to scope.day,"state" to "CURRENT_RAW_PREVIEW","ratio_source" to "ZERO_PROFIT",
            "people" to listOf(mapOf("partner_id" to "1","name" to "A","raw_balance" to 5L,"settlement_balance" to null,
                "settlement_fully_cleared" to false,"daily_sent" to 0L,"daily_received" to 0L,"daily_residual" to 5L,
                "daily_clear_checkpoint" to false,"standalone_sent" to 0L,"standalone_received" to 0L,"cutoff_cleared" to false)))),
        "legacy_opening" to mapOf("state" to "SERVER_SNAPSHOT_ONLY","through" to "2026-12-12","basis" to basis,
            "balances" to mapOf("1" to 100L,"2" to -100L),"center_partner_id" to "2","unsaved_days" to emptyList<Any>()),
        "server_fund_snapshot" to mapOf("state" to "SERVER_SNAPSHOT_ONLY","through" to scope.day,"reason" to null,"blocked_day" to null,
            "balances" to mapOf("1" to 105L,"2" to -105L),"center_partner_id" to "2","opening_basis" to basis,
            "guarded_days" to emptyList<Any>(),"can_settle" to false))
    private fun parse(raw:Map<*,*>)=DirectFundBalanceV115.parse(scope,scope.day,scope.day,raw)
    @Test fun readsFullServerBalanceNotWindowResidual() {
        val r=parse(fixture());assertEquals(105L,r.balances!!.getValue("1"));assertEquals(5L,r.days.single().people!!.single().residual)
    }
    @Test fun blocksWrongBookAndTransferAuthority() {
        assertThrows(IllegalArgumentException::class.java){parse(fixture()+("book_id" to "other"))}
        assertThrows(IllegalArgumentException::class.java){parse(fixture()+("can_settle" to true))}
    }
    @Test fun blockedSnapshotNeverBecomesZero() {
        val raw=fixture()+("server_fund_snapshot" to mapOf("state" to "BLOCKED","through" to scope.day,
            "reason" to "UNSAVED_HISTORY","blocked_day" to "2026-12-12","balances" to null,"center_partner_id" to null))
        assertNull(parse(raw).balances)
    }
    private fun proposal():Map<String,Any?> = mapOf(
        "state" to "PREVIEW_ONLY","reason" to null,"through" to scope.day,"center_partner_id" to "2",
        "transfers" to listOf(mapOf("focus_partner_id" to "1","from_partner_id" to "2","to_partner_id" to "1","amount" to 105L)),
        "total" to 105L,"count" to 1L,"can_settle" to false)
    @Test fun validatesCenterProposalAndRejectsWrongAmountOrAuthority() {
        val raw=fixture()
        val plan=proposal()
        val result=parse(raw+("fund_transfer_plan" to plan)).transferPlan!!
        assertEquals(105L,result.total)
        assertEquals("2",result.transfers.single().from)
        assertThrows(IllegalArgumentException::class.java){
            parse(raw+("fund_transfer_plan" to (plan+("total" to 104L))))
        }
        assertThrows(IllegalArgumentException::class.java){
            parse(raw+("fund_transfer_plan" to (plan+("can_settle" to true))))
        }
        assertThrows(IllegalArgumentException::class.java){
            parse(raw+("fund_transfer_plan" to (plan+("transfers" to listOf(
                mapOf("focus_partner_id" to "1","from_partner_id" to "1","to_partner_id" to "2","amount" to 105L))))))
        }
    }
    @Test fun blockedSnapshotDoesNotAuthorizeAnyProposal() {
        val raw=fixture()+("server_fund_snapshot" to mapOf("state" to "BLOCKED","through" to scope.day,
            "reason" to "UNSAVED_HISTORY","blocked_day" to "2026-12-12","balances" to null,"center_partner_id" to null))
        assertThrows(IllegalArgumentException::class.java){parse(raw+("fund_transfer_plan" to proposal()))}
        val blocked=mapOf("state" to "BLOCKED","reason" to "FUND_EVIDENCE_INCOMPLETE","through" to scope.day,
            "center_partner_id" to null,"transfers" to emptyList<Any>(),"total" to null,"count" to null,"can_settle" to false)
        assertNull(parse(raw+("fund_transfer_plan" to blocked)).transferPlan)
    }
    @Test fun cutoffPreflightOnlyReturnsCheckAndRejectsChangedProposal() {
        val expected=DirectFundBalanceV115.Transfer("1","2","1",105L)
        val revision=mapOf("policy" to "ACCEPTED_REVISION_DELTA","book_id" to scope.book,"day" to scope.day,
            "focus_partner_id" to "1","all_devices_synced" to false,"can_settle" to false,"revision_proof" to basis,
            "accepted_cursor" to 12L,"amount" to 105L,"balance" to 105L)
        val raw=mapOf("protocol" to 115L,"book_id" to scope.book,"day" to scope.day,"focus_partner_id" to "1",
            "state" to "PREVIEW_READY","reason" to null,"blocked_day" to null,"can_settle" to true,"can_undo" to false,
            "expected" to basis,"accepted_revision" to revision,
            "proposal" to mapOf("focus_partner_id" to "1","from_partner_id" to "2","to_partner_id" to "1","amount" to 105L))
        assertTrue(DirectFundBalanceV115.cutoffCheck(scope,"1",expected,raw).ready)
        assertThrows(IllegalArgumentException::class.java){
            DirectFundBalanceV115.cutoffCheck(scope,"1",expected.copy(amount=106L),raw)
        }
        assertThrows(IllegalArgumentException::class.java){
            DirectFundBalanceV115.cutoffCheck(scope,"1",expected,raw+("accepted_revision" to (revision+("all_devices_synced" to true))))
        }
    }
    @Test fun rejectsUnbalancedCenter() {
        val raw=fixture();val snap=raw["server_fund_snapshot"] as Map<*,*>
        assertThrows(IllegalArgumentException::class.java){parse(raw+("server_fund_snapshot" to (snap+("balances" to mapOf("1" to 105L,"2" to 0L)))))}
    }
    @Test fun savedDetailRequiresMatchingDayPartnerBalanceAndTransfers() {
        val person=DirectFundBalanceV115.Person("1","A",5L,2L,0L,0L,0L,false,3L)
        val day=DirectFundBalanceV115.Day("2026-12-12","VERIFIED_SAVED",listOf(person),"SAVED_RATIOS")
        val detail=DirectFinanceHistoryReport.Person("1","A",10L,0L,7L,0L,10L,3L,2L,0L,5L)
        val row=DirectFinanceHistoryReport.Day(day.date,"SAVED",7L,0L,2L,2L,10L,0L,2L,listOf(detail))
        val report=DirectFinanceHistoryReport.Report(listOf(row),1,true,emptyMap(),emptyList())
        assertEquals(detail,DirectFundBalanceV115.savedDetail(day,person,report))
        assertNull(DirectFundBalanceV115.savedDetail(day,person.copy(savedBalance=4L),report))
        assertNull(DirectFundBalanceV115.savedDetail(day,person.copy(dailySent=3L),report))
        assertNull(DirectFundBalanceV115.savedDetail(day,person.copy(id="2"),report))
        assertNull(DirectFundBalanceV115.savedDetail(day.copy(state="CURRENT_PREVIEW"),person,report))
        assertNull(DirectFundBalanceV115.savedDetail(day.copy(date="2026-12-11"),person,report))
        assertNull(DirectFundBalanceV115.savedDetail(day,person,null))
    }
    @Test fun fundShareUsesServerCumulativeBalanceNotDailySum() {
        val day=DirectFundBalanceV115.Day("2026-12-15","VERIFIED_SAVED",
            listOf(DirectFundBalanceV115.Person("1","甲",50L,0L,0L,0L,0L,false)),"SAVED_RATIOS")
        val result=DirectFundBalanceV115.Result("2026-12-15",mapOf("1" to 200L,"2" to -200L),"2",null,null,
            listOf(day),0,0,null)
        val lines=DirectSettlementShareLines.fund(result,"2026-12-15",mapOf("1" to "甲","2" to "乙"),"1")
        assertTrue(lines.any{it.text=="甲" && it.rightText=="2"})
        assertTrue(lines.any{it.text.contains("当日剩余差额") && it.rightText=="0.5"})
        assertFalse(lines.any{it.text=="乙" && it.rightText=="-2"})
        assertThrows(IllegalArgumentException::class.java){
            DirectSettlementShareLines.fund(result.copy(balances=null),"2026-12-15",emptyMap(),null)
        }
    }
    @Test fun optionalRawOperatingAmountsMustMatchExactPartnerEvidence() {
        val raw=fixture()
        val day=(raw["days"] as List<*>).single() as Map<*,*>
        val person=(day["people"] as List<*>).single() as Map<*,*>
        val fullPerson=person+mapOf("purchase_paid" to 2L,"expense_paid" to 0L,
            "revenue_received" to 7L,"profit_share" to 10L,"should_keep" to 12L)
        val full=day+mapOf("people" to listOf(fullPerson),"purchase" to 2L,"expense" to 0L,
            "revenue" to 7L,"profit" to 10L,"opening" to 0L,"closing" to 5L,
            "own_revenue" to 7L,"shared_revenue" to 0L)
        val parsed=parse(raw+("days" to listOf(full)))
        assertEquals(7L,parsed.days.single().operating?.revenue)
        val invalid=parse(raw+("days" to listOf(full+("purchase" to 3L))))
        assertNull(invalid.days.single().operating)
        // Optional statistics must never replace or block verified balances.
        assertEquals(parsed.balances,invalid.balances)
        assertEquals(parsed.days.single().people,invalid.days.single().people)
    }
    @Test fun optionalSameSnapshotTimelineAndWindowMustMatchEndpoint() {
        val raw=fixture()
        val balances=mapOf("1" to 105L,"2" to -105L)
        val windows=mapOf("1" to mapOf("range_start" to "2026-12-12","business_days" to 2L,
            "last_checkpoint" to "2026-12-11","executed_since_checkpoint" to 10L,"total_sent" to 0L,"total_received" to 20L),
            "2" to mapOf("range_start" to "2026-12-12","business_days" to 2L,
            "last_checkpoint" to "2026-12-11","executed_since_checkpoint" to 10L,"total_sent" to 20L,"total_received" to 0L))
        val extension=mapOf("through" to scope.day,"opening_basis" to basis,"center_partner_id" to "2",
            "can_settle" to false,"count_policy" to "NATIVE_BUSINESS_OR_FINANCIAL_ACTIVITY",
            "days" to listOf(mapOf("day" to scope.day,"balances" to balances)),"windows" to windows)
        val parsed=parse(raw+("display_fund_history" to extension))
        assertEquals(balances,parsed.displayHistory?.days?.get(scope.day))
        assertEquals("2026-12-12",parsed.displayHistory?.windows?.get("1")?.rangeStart)
        for(invalid in listOf(extension+("can_settle" to true),extension+("opening_basis" to "b".repeat(64)),
            extension+("days" to listOf(mapOf("day" to scope.day,"balances" to mapOf("1" to 104L,"2" to -104L)))))) {
            val result=parse(raw+("display_fund_history" to invalid))
            assertNull(result.displayHistory);assertEquals(balances,result.balances)
        }
    }
    @Test fun legacyOptionalHistoryReadOnlyAndExactTransferCoverage() {
        val d="2026-12-12"
        val balance=mapOf("1" to 100L,"2" to -100L)
        fun person(id:String,sent:Long,received:Long,rev:Long,profit:Long,net:Long)=mapOf(
            "partner_id" to id,"name" to id,"residual" to net+sent-received,
            "daily_sent" to sent,"daily_received" to received,"standalone_sent" to 0L,"standalone_received" to 0L,
            "cleared" to false,"saved_balance" to net,
            "operating" to mapOf("purchase_paid" to 0L,"expense_paid" to 0L,"revenue_received" to rev,"profit_share" to profit,"balance" to net))
        val legacyRow=mapOf("day" to d,"balances" to balance,
            "people" to listOf(person("1",0,20,0,120,120),person("2",20,0,120,0,-120)),
            "operating" to mapOf("purchase" to 0L,"expense" to 0L,"revenue" to 120L,"profit" to 120L),
            "transfers" to listOf(mapOf("id" to "10","kind" to "DAILY","from_partner_id" to "2","to_partner_id" to "1","amount" to 20L,"confirmed_at" to null)))
        val legacy=mapOf("start" to d,"end" to d,"through" to d,"opening_basis" to basis,
            "center_partner_id" to "2","first_activity" to d,"can_settle" to false,"days" to listOf(legacyRow))
        val raw=fixture()+mapOf("start" to d,"end" to d,
            "days" to listOf(mapOf("day" to d,"state" to "PRE_CUTOVER","people" to null)),
            "server_fund_snapshot" to mapOf("state" to "BLOCKED","through" to d,"reason" to "FUND_BEFORE_CUTOVER",
                "blocked_day" to d,"balances" to null,"center_partner_id" to null),"display_legacy_history" to legacy)
        fun read(v:Map<*,*>)=DirectFundBalanceV115.parse(scope,d,d,v)
        val result=read(raw)
        assertNull(result.balances);assertNull(result.transferPlan)
        assertEquals("PRE_CUTOVER",result.days.single().state)
        assertEquals("LEGACY_DISPLAY",DirectFundBalanceV115.displayDays(result).single().state)
        assertEquals(100L,DirectFundAsOfV115.sameSnapshot(result,d)?.balances?.get("1"))
        assertEquals(120L,DirectFundPeriodV115.operating(result,null).revenue)
        assertEquals(20L,DirectFundPeriodV115.transfers(result).amount)
        assertEquals(20L,DirectFundTransferHistoryV115.build(result,null,null,"1").entries.single().amount)
        val bad=legacy+("days" to listOf(legacyRow+("transfers" to emptyList<Any>())))
        val invalid=read(raw+("display_legacy_history" to bad))
        assertNull(invalid.legacyDisplay);assertNull(invalid.balances)
        assertNull(DirectFundPeriodV115.operating(invalid,null).revenue)
        assertNull(read(raw+("display_legacy_history" to (legacy+("can_settle" to true)))).legacyDisplay)
    }
}
