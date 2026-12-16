"""Original settlement shell must never restore legacy writers for a direct book."""
from pathlib import Path
import unittest
B=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit"
A=(B/"ui/AppUi.kt").read_text()
D=(B/"ui/DirectBusinessV115FinanceUi.kt").read_text()
C=(B/"sync/DirectBusinessV115Finance.kt").read_text()
S=A.split("private fun SettlementScreen(",1)[1].split("// Shared visual primitives from the original settlement page.",1)[0]
class OriginalSettlementLayoutContract(unittest.TestCase):
    def test_common_shell_keeps_mode_block_and_direct_writers(self):
        self.assertIn("DirectFinanceModeUnavailable()\n        return",S)
        self.assertIn("SettlementView.entries.forEach",S)
        self.assertIn("DirectBusinessV115FinancePanel(",S)
        self.assertIn("DirectFundBalancePanel(",S)
        self.assertIn("allowLegacyUndo = financeRoute == DirectFinanceRoute.LEGACY",S)
    def test_direct_history_cannot_call_legacy_undo(self):
        self.assertIn("undoCutoffKey?.takeIf { allowLegacyUndo }",A)
        self.assertIn("val ok = allowLegacyUndo && db.undoCutoffSettlement(batchKey)",A)
    def test_direct_panel_never_calls_local_finance_writers(self):
        for name in ("generateCashSettlement","confirmCashSettlement","undoCutoffSettlement","saveProfitDistribution","deleteCashSettlement","getDailySummary"):
            self.assertNotIn("db."+name+"(",D)
        self.assertIn("controller.save(scope,proof,BusinessDayClock.currentDay())",D)
        self.assertIn("controller.record(scope,proof,mapOf(requireNotNull(t.id) to value),BusinessDayClock.currentDay())",D)
    def test_original_daily_navigation_and_native_cash_details(self):
        for token in ("DirectSettlementPageHeader()","CompactDateNavigator(label=null,date=day","DirectSettlementSummaryCards(","p.cashRows.forEach","selected>BusinessDayClock.currentDay()"):
            self.assertIn(token,D)
        self.assertIn("DIRECT_CASH_DETAIL_TOTAL",C)
        self.assertIn("DIRECT_CASH_DETAIL_INCOMPLETE",C)
    def test_unavailable_saved_details_are_not_recomputed(self):
        self.assertIn("verifiedLocalDailyDisplay(p,local.getCashSettlement(day),local.getProfitDistribution(day))",D)
        self.assertIn('?: "—"',D)
        self.assertIn("未按零计入",D)

F=(B/"ui/DirectFundBalanceUi.kt").read_text()

class OriginalFundBalanceLayoutContract(unittest.TestCase):
    def test_direct_fund_overview_uses_validated_server_balances(self):
        for token in ("val balances=r.balances", "val others=balances.filterKeys{it!=r.center}.values", "中心待收", "中心待付", "待结人数", "累计余额来自服务端快照，不是所选日期明细的加总",):
            self.assertIn(token,F)

    def test_direct_fund_date_and_partner_navigation(self):
        for token in ("mutableStateOf(if(historyOnly)DirectFundDateRange.Filter.THIS_MONTH else DirectFundDateRange.Filter.LAST_7)", "CompactDateNavigator(label=null,date=end", "date<=today", "in 0L..30L", "Text(\"总览\")", "if(selected?.let{it !in available}==true) selected=null",):
            self.assertIn(token,F)

    def test_direct_fund_missing_daily_evidence_is_not_zero(self):
        for token in ("person?.let{directFundBalanceText(it.residual)} ?: \"—\"", "该日个人资金明细未核实，不按零处理", "当前证据未提供；不使用旧核算金额代替", "查看资金构成",):
            self.assertIn(token,F)

    def test_direct_fund_write_guards_retained(self):
        for token in ("controller.recordCutoff(scope,checked,BusinessDayClock.currentDay(),true)", "controller.undoCutoff(scope,checked,BusinessDayClock.currentDay(),true)", "controller.recordProfitBatch(scope,checked,BusinessDayClock.currentDay(),true)", "controller.retryCutoff(scope,BusinessDayClock.currentDay())", "requireLocalReady()", "actualTransferred && !writing && !cutoffBusy && !pendingUnknown && pendingKind==null", "end==today",):
            self.assertIn(token,F)

    def test_direct_fund_never_calls_legacy_finance_writers(self):
        for name in ("generateCashSettlement","confirmCashSettlement","undoCutoffSettlement","saveProfitDistribution","getDailySummary"):
            self.assertNotIn("db."+name+"(",F)

class OriginalSettlementHistoryContract(unittest.TestCase):
    def test_direct_history_routes_to_native_controller_and_read_only_local_history(self):
        self.assertIn("historyOnly=true",S)
        self.assertIn("本机结算记录",S)
        self.assertIn("allowLegacyUndo=financeRoute == DirectFinanceRoute.LEGACY",S)
        self.assertIn("if(historyOnly) { busy=false;return@LaunchedEffect }",F)
        self.assertIn("DirectSettlementRecordsSection(",F)
        self.assertIn("controller.undoCutoff(scope,checked,BusinessDayClock.currentDay(),true)",F)
    def test_cutoff_history_preserves_same_day_and_server_preflight(self):
        H=(B/"ui/DirectCutoffHistoryUi.kt").read_text()
        for token in ("!e.undone && e.date==scope.day","/finance/cutoff/undo-preflight","DirectCutoffHistoryV115.undoCheck(scope,entry,raw)","allowCheck && !checkBusy && confirmed","onUndo(proof)"):
            self.assertIn(token,H)
    def test_saved_fund_detail_uses_only_verified_history(self):
        self.assertIn("DirectFinanceHistoryReport.parse(scope,start,last,raw)",F)
        self.assertIn("DirectFundBalanceV115.savedDetail(d,person,savedReport)",F)
        self.assertIn("截至该日累计未结未单独核实",F)

class DirectSettlementShareContract(unittest.TestCase):
    def test_share_is_read_only_and_snapshot_bound(self):
        E=(B/"ui/DirectSettlementShareUi.kt").read_text()
        for token in ("DirectSettlementShareLines","require(p.kind==\"cash\" && p.value.unresolved.isEmpty())",
                      "require(!p.value.stale)","requireNotNull(r.balances)","未保存结算单 · 不是实际转账凭证",
                      "未核实的逐日累计余额未计算","ReportGenerator.createPng","ReportGenerator.shareText","checkScope()"):
            self.assertIn(token,E)
        for forbidden in ("controller.","db.","financeCommit(","paymentCommit(","cutoffCommit("):
            self.assertNotIn(forbidden,E)
    def test_share_and_ratio_controls_use_existing_proof_path(self):
        for token in ("DirectSettlementShareLines.preview(p)","DirectSettlementShareLines.saved(pay",
                      "validRatios!=null","取消调整","Form.ratios(partners,inputs)"):
            self.assertIn(token,D)
        self.assertIn("DirectSettlementShareLines.fund(r,start,names+latestNames,selected,periodReport)",F)
    def test_sync_hint_preserves_active_edit_and_confirmation(self):
        self.assertIn("dataVersion = dataVersion",S)
        self.assertIn("dataVersion!=null && dataVersion!=observedDataVersion",D)
        self.assertIn('val idleRead by rememberUpdatedState(current && dataChanged && modeReady',D)
        self.assertIn('deleteProof==null && target==null && !pending && preview?.kind=="profit" && !confirmed',D)
        self.assertIn("delay(30000L)",D)
        self.assertIn("!pending && !dataChanged && confirmed",D)

class DirectFundPeriodContract(unittest.TestCase):
    def test_period_report_has_independent_read_and_coverage(self):
        P=(B/"sync/DirectFundPeriodV115.kt").read_text()
        for token in ("/finance/unified-report","DirectUnifiedReportV115.parse(scope,start,end,raw)",
                      "if(historyOnly || result==null)return@LaunchedEffect","仅核实小计","缺失日期不按零计入",
                      "DirectFundPeriodV115.transfers(r)"):
            self.assertIn(token,F)
        self.assertIn("Math.addExact(dailyOut,standaloneOut)",P)
        self.assertIn("dailyOut!=dailyIn || standaloneOut!=standaloneIn",P)
        for token in ("db.","controller.","getDailySummary(","getFundPeriodSummary("):
            self.assertNotIn(token,P)

class DirectFundPersonalPeriodContract(unittest.TestCase):
    def test_personal_period_and_center_are_read_only(self):
        for token in ("DirectFundPeriodV115.personal(r,periodReport,focusId)", "期间个人采购", "期间营业收款",
                      "期间实际转出", "期间实际转入", "当前待收合伙人", "当前待付合伙人", "全部历史累计待补证据"):
            self.assertIn(token,F)
        P=(B/"sync/DirectFundPeriodV115.kt").read_text()
        for token in ("row.balance!=person.savedBalance", "sent!=person.dailySent", "received!=person.dailyReceived",
                      "day.personalOperating?.singleOrNull", "rows.takeIf{it.isNotEmpty()}", "balances.filterKeys{it!=center}"):
            self.assertIn(token,P)

class DirectFundAsOfContract(unittest.TestCase):
    def test_per_day_balance_is_an_independent_read(self):
        P=(B/"sync/DirectFundAsOfV115.kt").read_text()
        for token in ('scope.body()+mapOf("start" to date,"end" to date)',
                      "DirectFundAsOfV115.point(reference,DirectFundBalanceV115.parse(scope,date,date,raw),date)",
                      "截至当日累计未结","已核实日末归零","不等于完整历史最近归零日"):
            self.assertIn(token,F)
        for token in ("actual==expected","read.openingBasis==reference.openingBasis","read.balances.keys==reference.balances.keys"):
            self.assertIn(token,P)
        self.assertNotIn("daily_residual",P)
        self.assertNotIn("controller.",P)
    def test_optional_same_snapshot_trace_keeps_fallback(self):
        self.assertIn('raw["display_fund_history"]', (B/"sync/DirectFundBalanceV115.kt").read_text())
        for token in ("DirectFundAsOfV115.sameSnapshot(r,d.date)","未结时间范围","涉及营业日","最近归零/核对断点",
                      "累计已执行转账","累计代收合伙人","累计代付合伙人"):
            self.assertIn(token,F)

class DirectFundRangeAndTransfersContract(unittest.TestCase):
    def test_long_filters_only_load_bounded_page(self):
        R=(B/"sync/DirectFundDateRange.kt").read_text()
        for token in ("ALL", "TODAY", "YESTERDAY", "LAST_90", "THIS_MONTH", "LAST_MONTH", "CUSTOM", "minusDays(30)"):
            self.assertIn(token,R)
        for token in ("DirectFundDateRange.previous(filterRange,currentPage)", "DirectFundDateRange.next(filterRange,currentPage)", "期间统计、日期明细及分享只对应当前页"):
            self.assertIn(token,F)
    def test_actual_history_is_read_only_and_matches_evidence(self):
        H=(B/"sync/DirectFundTransferHistoryV115.kt").read_text()
        U=(B/"ui/DirectFundTransferHistoryUi.kt").read_text()
        self.assertIn("DirectFundTransferHistorySection(",F)
        for token in ("it.paid>0L", "!it.undone", "==p.dailySent", "==p.dailyReceived", "==p.standaloneSent", "==p.standaloneReceived"):
            self.assertIn(token,H)
        self.assertIn("/finance/cutoff/history",U)
        self.assertIn("确认时间",U)
        self.assertNotIn("controller.",U)


class DirectFundWholeRangeContract(unittest.TestCase):
    def test_explicit_bounded_whole_range_reads(self):
        R=(B/"sync/DirectFundRangeSummaryV115.kt").read_text()
        U=(B/"ui/DirectFundRangeSummaryUi.kt").read_text()
        for token in ("range.days in 1L..3660L","DirectFundDateRange.previous(range,it)","pages.map{it.range}.distinct()","ready.map{it.openingBasis}.distinct()"):
            self.assertIn(token,R)
        for token in ("核对完整筛选范围","分段读取，非同一事务快照","不参与累计余额、结清或当前页分享","/finance/fund-evidence","/finance/unified-report"):
            self.assertIn(token,U)
        self.assertNotIn("controller.",U)
        self.assertIn("DirectFundRangeSummarySection(",F)

class DirectFundLegacyDisplayContract(unittest.TestCase):
    def test_legacy_view_stays_separate_from_original_balance_and_authority(self):
        P=(B/"sync/DirectFundBalanceV115.kt").read_text()
        H=(B/"sync/DirectFundTransferHistoryV115.kt").read_text()
        for token in ('raw["display_legacy_history"]','openingBasis=legacy?.basis','legacyDisplay=legacy',
                      'flow("DAILY",true)==p.dailySent','flow("STANDALONE",false)==p.standaloneReceived',
                      'if(d.state=="PRE_CUTOVER")r.legacyDisplay'):
            self.assertIn(token,P)
        self.assertIn("knownFirstActivity ?: knownEffective",F)
        self.assertIn("已核实共享营业日",F)
        self.assertIn("本机及共享经营日（已核实）",F)
        self.assertIn("切换前原生日结",H)


class DirectSettlementOperatingDayContract(unittest.TestCase):
    def test_direct_only_clamps_natural_day_without_legacy_writer_change(self):
        self.assertIn("mutableStateOf(BusinessDayClock.settlementDate(workDate))", S)
        self.assertIn("cloudSyncManager, currentBook, directWorkDate, false, onChanged", S)
        self.assertIn("directWorkDate = selected", S)
        self.assertIn("workDate = workDate", S)
    def test_future_day_is_not_misreported_as_disabled_mode(self):
        self.assertLess(D.index("check(day<=operating)"), D.index("val liveScope=scope.copy(day=operating)"))
        self.assertIn("不能选择未来营业日；当前营业日", D)
        self.assertIn("if(p.mode==DirectBusinessV115.Mode.LEGACY)", D)
        self.assertIn("scope.day == BusinessDayClock.currentDay()", D)


class DirectDailySettlementRc1Contract(unittest.TestCase):
    def test_batch_confirmation_uses_existing_journal_and_not_a_legacy_writer(self):
        for token in ("全部确认当日资金已结清", "已核对并实际完成上述全部剩余转账",
                      "controller.recordAll(scope,proof,BusinessDayClock.currentDay())",
                      "canRecord && proof.value.mayPay(true) && targets!=null && actualTransferred"):
            self.assertIn(token,D)
        self.assertIn("record(current,proof,DirectDailyPaymentTargets.outstanding(proof.value),operatingDay)",C)
        P=(B/"sync/DirectDailyPaymentTargets.kt").read_text()
        self.assertIn("paid<amount",P)
        self.assertIn("value.first",P)
        self.assertIn("targets.size in 1..100",P)
        self.assertNotIn("db.",P)

    def test_recent_and_stale_comparison_are_display_only(self):
        for token in ('最近资金轧差记录','DirectFinanceHistoryReport.parse(scope,start,end,raw)',
                      'filter{it.state=="SAVED"}.take(7)','当前服务端预览利润',
                      'Math.subtractExact(fresh.profit,pay.profit)','DirectBusinessV115.financePreview(scope,"profit",null)'):
            self.assertIn(token,D)
        self.assertNotIn("db.deleteCashSettlement(",D)
        self.assertIn("未列入；累计结清状态请查资金余额",D)

    def test_data_generation_and_sync_fence_applies_to_payment(self):
        for token in ("val canRecord=canEdit && !dataChanged","!cloud.isSyncRunning()",
                      "scope.day == BusinessDayClock.currentDay()",
                      "canRecord && payment?.value?.mayPay(true)==true"):
            self.assertIn(token,D)

class DirectCashDeleteRC1BContract(unittest.TestCase):
    def test_delete_capability_and_original_scope_fences(self):
        W=(B/"sync/DirectBusinessV115.kt").read_text()
        for token in ('"/payment/delete"','if(data.containsKey("can_delete"))bool(data["can_delete"]) else false',
                      'fresh && canDelete && settlementSyncId!=null','!historical && !cutoffActive && !frozen && status==0L',
                      'proof.value.mayDelete(true) && !hasPending(current)'):
            self.assertIn(token,W+C)
        self.assertIn('originalDayLayout && current && pay.value.mayDelete(true)',D)
        self.assertIn('canRecord && payment===proof && proof.value.mayDelete(true)',D)
        self.assertIn('controller.deleteCash(scope,proof,BusinessDayClock.currentDay(),true)',D)
        self.assertIn('requireSyncReady()',D.split('deleteProof?.let { proof ->',1)[1].split('if(confirmAll',1)[0])
    def test_delete_has_persisted_exact_receipt_and_scope(self):
        W=(B/"sync/DirectBusinessV115.kt").read_text()
        for token in ('"cash_delete" -> endpoint=="/payment/delete"','"local_settlement_sync_id"','"local_transfer_sync_ids"',
                      'if(isNativeJournal || kind=="cash_delete")body.filterKeys','row["operation"]=="DELETE"',
                      'reply["settlement_sync_id"]==parent','keys.filter{it.first=="settlement_transfer"}'):
            self.assertIn(token,W)
        self.assertIn('return operations.submit(current,command)',C.split('fun deleteCash(',1)[1].split('fun pendingKind',1)[0])
        self.assertNotIn('db.deleteCashSettlement(',D)
    def test_delete_confirmation_blocks_auto_refresh_and_runs_one_shot(self):
        self.assertIn('deleteProof==null && target==null && !pending',D)
        self.assertIn('deleteProof=null;run {',D)
        self.assertIn('historyRefresh++;latestChanged();refresh()',D)

class DirectFundOverviewRC2Contract(unittest.TestCase):
    def test_overview_uses_existing_personal_period_and_verified_window(self):
        overview=F.split('val periodByPartner=remember(r,periodReport)',1)[1].split('Text("累计余额来自服务端快照',1)[0]
        for token in ('DirectFundPeriodV115.personal(r,periodReport,id)',
                      'r.displayHistory?.windows?.get(id)','个人采购','个人收款','个人利润',
                      '期间已执行转账','未结范围','最近归零/核对断点','仅核实小计','未结范围待核实',
                      'v?.let(::amount) ?: "—"','当前默认利润规则，非已保存分配'):
            self.assertIn(token,overview)
        for forbidden in ('directBusinessV115Call','db.','controller.','getDailySummary','getFundPeriodSummary'):
            self.assertNotIn(forbidden,overview)
    def test_center_net_zero_does_not_hide_open_partner_obligations(self):
        self.assertIn('val centerHasOpen=id==r.center && balances.any{it.key!=id && it.value!=0L}',F)
        self.assertIn('else if(value!=0L || centerHasOpen)',F)
        self.assertIn('if(window?.rangeStart!=null)',F)
    def test_selected_balance_precedes_period_stats_and_missing_value_is_explicit(self):
        selected=F.split('val currentBalance=r.balances?.get(focusId)',1)[1].split('if(selected==null) Text("截至',1)[0]
        self.assertLess(selected.index('currentBalance?.let(::directFundBalanceText) ?: "待核实"'),
                        selected.index('Text("期间资金统计"'))
        self.assertIn('containerColor=balanceTint,contentColor=DirectFundInk',selected)
        self.assertIn('DirectFundPurple)',F)
        self.assertIn('DirectFundGreen)',F)
        self.assertIn('DirectFundOrange)',F)

class DirectSettlementRecordsRC3Contract(unittest.TestCase):
    def test_parent_uses_one_history_filter_and_effective_boundary(self):
        self.assertIn('if(historyOnly)DirectFundDateRange.Filter.THIS_MONTH else DirectFundDateRange.Filter.LAST_7',F)
        self.assertIn('DirectSettlementRecordsSection(cloud,session,book,scope,start,end,request,readGeneration,',F)
        self.assertIn('onEffectiveDay={knownEffective=it}',F)
        self.assertIn('enabled=option!=DirectFundDateRange.Filter.ALL || knownEffective!=null',F)
        self.assertNotIn('DirectFinanceHistoryReportSection(cloud,session,book,scope)',F)

    def test_both_verified_sources_reset_on_scope_date_refresh(self):
        U=(B/"ui/DirectSettlementRecordsUi.kt").read_text()
        for token in ('key(scope,start,end,request,dataVersion)', '/finance/unified-report','/finance/cutoff/history',
                      'DirectUnifiedReportV115.parse(scope,start,end,raw)','DirectCutoffHistoryV115.parse(scope,start,end,raw)',
                      'scope.body()+mapOf("start" to start,"end" to end)', '缺失证据不按零计入','非同一事务快照',
                      '切换前','查看无实转日结单','查看日结明细','已核实日结快照'):
            self.assertIn(token,U)
        self.assertEqual(2,U.count('BusinessDayClock.currentDay()==scope.day'))
        for name in ('db.','controller.','/payment/commit','/finance/cutoff/undo"'):
            self.assertNotIn(name,U)

    def test_record_totals_exclude_unpaid_and_undone_amounts(self):
        M=(B/"sync/DirectSettlementRecordsV115.kt").read_text()
        for token in ('it.status!=Status.UNPAID','if(e.undone)0L else e.amount','BigInteger.ZERO',
                      'if(savedDays==null && !cutoffRead)null','sum(transfers.map{it.paid})==cash.paid',
                      'report.days.map{it.date}==dates','cutoffs.all{it.date in start..end'):
            self.assertIn(token,M)
        self.assertIn('cashCount,cutover)',(B/"sync/DirectUnifiedReportV115.kt").read_text())

    def test_history_undo_reuses_one_checked_path(self):
        U=(B/"ui/DirectSettlementRecordsUi.kt").read_text()
        H=(B/"ui/DirectCutoffHistoryUi.kt").read_text()
        self.assertIn('DirectCutoffUndoDialog(cloud,session,book,scope,entry,allowCheck',U)
        self.assertIn('!e.undone && e.date==scope.day',U)
        self.assertIn('key(scope,entry,allowCheck)',H)
        self.assertEqual(1,H.count('/finance/cutoff/undo-preflight'))
        self.assertIn('cloud.session()?.let(::sharedBusinessSessionKey)==scope.sessionKey)onUndo(proof)',H)

class DirectSettlementRC4Contract(unittest.TestCase):
    def test_display_cache_does_not_store_authority(self):
        C=(B/"ui/DirectSettlementDisplayCache.kt").read_text()
        for token in ("active!=scope","funds.clear();histories.clear()","300000L","map.size>4","values.toMap()"):
            self.assertIn(token,C)
        for forbidden in ("controller.","SharedPreferences","paymentCommit","cutoffCheck"):
            self.assertNotIn(forbidden,C)
        self.assertIn("result?.takeIf{verifiedGeneration==(request to readGeneration)}",F)
        self.assertIn("上次核实余额 · 仅供查看",F)
    def test_share_records_only_fresh_evidence(self):
        U=(B/"ui/DirectSettlementRecordsUi.kt").read_text()
        self.assertIn("if(!dailyBusy && !cutoffBusy && report!=null && cutoffs!=null)",U)
        self.assertIn("DirectSettlementShareLines.records(start,end,view)",U)
        E=(B/"ui/DirectSettlementShareUi.kt").read_text()
        for token in ("期间统计 · 已核实小计","DirectFundBalanceV115.displayDays(r)","DirectFundAsOfV115.sameSnapshot","require(view.savedDays!=null && view.cutoffRead)"):
            self.assertIn(token,E)

class SettlementStabilityV135Contract(unittest.TestCase):
    def test_idle_read_is_rate_limited_and_preserves_display(self):
        self.assertIn("delay(30000L)",D)
        self.assertNotIn("delay(if(current && dataChanged) 500L else 15000L)",D)
        self.assertIn("refresh(preserveDisplay=true)",D)
        self.assertIn("if(!preserveDisplay)",D)
        self.assertIn("if(busy && !backgroundReading)",D)
        self.assertIn("modeReady=false",D)
        self.assertIn("if(!background)",D)
    def test_default_preview_is_server_only_and_rule_settings_separate(self):
        self.assertIn('first.value.ratios.isEmpty() && first.suggested.isNotEmpty()',D)
        self.assertIn('controller.readPreview(scope,"profit",defaults)',D)
        self.assertIn('if(profitOnly && !originalDayLayout && db != null)',D)
        self.assertIn('val ratio=inputs[partner.id]?.let',D)
        auto=D.split("suspend fun loadProfit",1)[1].split("suspend fun loadPayment",1)[0]
        self.assertNotIn("controller.save(",auto)
        self.assertNotIn("db.saveProfitDistribution(",auto)
    def test_sync_does_not_recreate_fund_or_history_range(self):
        self.assertIn("LaunchedEffect(scope,start,end,request,readGeneration)",F)
        self.assertNotIn("LaunchedEffect(scope,start,end,request,dataVersion)",F)
        self.assertIn("readGeneration=latestDataVersion;request++",F)
        self.assertIn("latestDataVersion==readGeneration && !controller.hasPending(scope)",F)
        self.assertIn("freshGeneration && actualTransferred",F)
        self.assertIn("freshGeneration && !busy && !writing && !pendingUnknown",F)
    def test_direct_mode_does_not_remount_on_each_sync(self):
        M=(B/"ui/DirectFinanceModeUi.kt").read_text()
        self.assertIn("if (directSeen && route == DirectFinanceRoute.DIRECT) return@LaunchedEffect",M)
        self.assertIn("route = DirectFinanceRoute.BLOCK",M)
