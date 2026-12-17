"""Client source contract for old and managed servers; Kotlin CI remains required."""
import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit"
class PurchaseScope(unittest.TestCase):
    def test_metadata_optional_and_revoke_retained(self):
        for name in ("ScopedPurchaseInvitationClient.kt","SimpleSharedPurchaseClient.kt"):
            s=(ROOT/"sync"/name).read_text()
            self.assertIn('val effective: Boolean? = null',s)
            self.assertIn('effective != false',s)
            self.assertIn('effectiveFrom <= date',s)
        ui=(ROOT/"ui/SimpleSharedPurchaseUi.kt").read_text()
        self.assertIn('activeOutgoing.count { it.effectiveOn(date) }',ui)
        self.assertIn('if (inv.status in setOf("PENDING", "ACCEPTED"))',ui)
    def test_fresh_scope_batch_only_personal_import_unchanged(self):
        daily=(ROOT/"ui/DailySharedPurchaseUi.kt").read_text()
        ui=(ROOT/"ui/AppUi.kt").read_text()
        self.assertIn('opt("management_contract") == 1',daily)
        self.assertIn('state.managedScope = result.managedScope',daily)
        batch=ui.split("fun startBatchComplete()",1)[1].split("val local = ",1)[0]
        self.assertIn('dailyShared.managedScope && !dailyShared.stale',batch)
        self.assertIn('dailyShared.sources.isNotEmpty()',batch)
        self.assertIn('dailyShared.invitations.incoming.any',batch)
        self.assertIn('val stockImportActive = dailyShared.invitations.incoming.any',ui)
