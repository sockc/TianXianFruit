"""Static contract checks; JVM and server acceptance are independent."""
from pathlib import Path
import unittest

B = Path(__file__).resolve().parents[1] / "app/src/main/java/com/tianxian/fruit"
UI = (B / "ui/SharedBusinessResetUi.kt").read_text()
C = (B / "sync/CloudSyncManager.kt").read_text()
R = (B / "sync/SharedBusinessReferenceV109.kt").read_text()

class HistoricalReferenceEvidenceTest(unittest.TestCase):
    def test_historical_proof_never_opens_mutation(self):
        body=C.split("private fun confirmCachedReferenceV129(",1)[1].split("private fun referenceScopeMatchesV109(",1)[0]
        self.assertIn('referenceOwnEditProtected(book.id,receipt.target)',body)
        self.assertEqual(body.count('SharedBusinessReferenceV109.matchesLocal('),2)
        self.assertNotIn('sharedBusinessResetRequest(',body)
        self.assertNotIn('scheduleReferenceReadbackV109(',body)
        self.assertIn('day<=com.tianxian.fruit.ui.BusinessDayClock.currentDay()',body)
        self.assertIn('val referenceAllowed=isCurrent && display.serverDay==selectedDay && display.online && !display.stale',UI)

    def test_daily_proof_is_bound_and_requires_native_match(self):
        self.assertIn('raw.getString("recipient")==book && raw.getString("day")==day',UI)
        self.assertIn('grouped[item.key]?.singleOrNull()',UI)
        self.assertIn('cache.evidence(day,items).filterValues { nativeAccess.cachedConfirmed(day,it) }',UI)
        self.assertIn('integer(raw,"source_version")==item.version && integer(raw,"grant_revision")==item.grant',R)
        self.assertIn('require(proof.native?.day==day)',R)
        self.assertIn('if(status.state!="SERVER_COMMITTED")return null',R)

    def test_only_complete_fresh_status_overwrites_evidence(self):
        self.assertIn('if(mappingEnabled && current && !stale && (references!=null || rows.all { it.rows.isEmpty() }))',UI)
        self.assertEqual(UI.count('cache.storeEvidence(day,references)'),1)
        self.assertIn('else client.confirmCachedNative(selectedDay,visibleReferenceItems)',UI)
        self.assertIn('if(confirmed) BusinessShareStatusIcon(Color(0xFF13A868),confirmed=true)',UI)

if __name__ == "__main__":
    unittest.main()
