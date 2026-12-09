"""Static checks for the dual-account release adapter (not device tests)."""
from pathlib import Path
import unittest
BASE=Path(__file__).resolve().parents[1]/"app/src/main/java/com/tianxian/fruit"
class DualClientTest(unittest.TestCase):
    def test_exact_closed_summary(self):
        s=(BASE/"sync/UnifiedSharingClient.kt").read_text()
        self.assertIn('j.optBoolean("closed_reference",false)',s)
        self.assertIn('count==0 && !hasOwn',s)
        self.assertIn('else require(count in 1..24)',s)
    def test_entry_is_capability_gated(self):
        s=(BASE/"ui/DirectSharedBusinessDialog.kt").read_text()
        self.assertIn('client.closedReferenceOwnSupported()',s)
        self.assertIn('row.referenceRecordId==null',s)
        self.assertIn('SharedOwnPositionPanel(client,entry.day,target',s)
    def test_withdrawal_has_explicit_confirmation(self):
        s=(BASE/"ui/SharedBusinessReadPanel.kt").read_text()
        self.assertIn('client.referenceWithdrawalSupported()',s)
        self.assertIn('确认关闭',s)
        self.assertIn('历史账务不自动撤回',s)
