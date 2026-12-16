"""V1.4.35 rollback source contract, not a substitute for device acceptance."""
import hashlib
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/tianxian/fruit"

class LegacySettlementRollbackTest(unittest.TestCase):
    def test_native_database_is_exact_pre_v115_baseline(self):
        # Git blob digest of V1.4.31.1 AppDatabase.kt. Any future change to
        # this stable core requires explicit review of this regression anchor.
        data = (JAVA / "data/AppDatabase.kt").read_bytes()
        digest = hashlib.sha1(b"blob " + str(len(data)).encode() + b"\0" + data).hexdigest()
        self.assertEqual("7b969b8cb19c37f7223478dde24c899f4ff3170c", digest)

    def test_legacy_cutoff_ui_and_native_write(self):
        ui = (JAVA / "ui/AppUi.kt").read_text()
        source = (JAVA / "data/AppDatabase.kt").read_text()
        dialog = ui.split("settleThroughPartnerId?.let { partnerId ->", 1)[1].split("private fun SettlementStatsContent", 1)[0]
        self.assertIn("db.settlePartnerThroughDate(", dialog)
        self.assertIn("if (result.success) onChanged()", dialog)
        cutoff = source.split("fun settlePartnerThroughDate(", 1)[1].split("private fun moneyForMessage", 1)[0]
        self.assertIn("getPartnerFundBalances(endDate)", cutoff)
        self.assertIn("截至 $endDate 已经结清，无需再次处理", cutoff)
        self.assertIn('put("settlement_kind", "CUTOFF_CENTER")', cutoff)
        self.assertIn('put("settled_amount", amount)', cutoff)
        self.assertEqual(cutoff.count('db.insert('), 1)
        self.assertIn("db.setTransactionSuccessful()", cutoff)
        self.assertIn("db.endTransaction()", cutoff)
        self.assertNotIn("DirectBusinessV115", ui)
        self.assertFalse(list(JAVA.rglob("Direct*V115*.kt")))

    def test_signed_candidate_uses_reviewed_ui(self):
        # Candidate only: pin the exact UI reviewed in PR #139 before signing.
        data = (JAVA / "ui/AppUi.kt").read_bytes()
        digest = hashlib.sha1(b"blob " + str(len(data)).encode() + b"\0" + data).hexdigest()
        self.assertEqual("a825bb0e00aef0f953bd84db5e86b3bdd4bfe22d", digest)

if __name__ == "__main__":
    unittest.main()
