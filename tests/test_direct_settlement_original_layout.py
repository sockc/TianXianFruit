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
